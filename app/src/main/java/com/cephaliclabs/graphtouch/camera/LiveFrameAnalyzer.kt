package com.cephaliclabs.graphtouch.camera

import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.cephaliclabs.graphtouch.geometry.Grid01
import com.cephaliclabs.graphtouch.geometry.PageMm
import com.cephaliclabs.graphtouch.vision.CanonicalGrayPage
import com.cephaliclabs.graphtouch.vision.DetectedMarker
import com.cephaliclabs.graphtouch.vision.Grid01MarkerDetector
import com.cephaliclabs.graphtouch.vision.InkDetectionConfig
import com.cephaliclabs.graphtouch.vision.InkDetectionResult
import com.cephaliclabs.graphtouch.vision.InkDetector
import com.cephaliclabs.graphtouch.vision.OpenCvCanonicalPage
import com.cephaliclabs.graphtouch.vision.RectificationConfig
import com.cephaliclabs.graphtouch.vision.RectificationFailure
import com.cephaliclabs.graphtouch.vision.RectificationResult
import com.cephaliclabs.graphtouch.vision.StillFrameRectifier
import com.cephaliclabs.graphtouch.vision.UnreadableReason
import com.cephaliclabs.graphtouch.vision.UprightGrayscaleFrame
import org.opencv.core.CvType
import org.opencv.core.Mat

/**
 * CameraX ImageAnalysis analyzer that copies the Y plane into owned memory, closes the
 * ImageProxy exactly once in finally, rectifies each still frame with Phase 03, inspects
 * canonical-page visibility/quality, runs target-free Phase 04 ink detection against a
 * frozen baseline, and feeds timestamped observations into LiveSessionController.
 *
 * All methods run on the dedicated single-thread analysis executor owned by the session.
 */
class LiveFrameAnalyzer(
    private val rectificationConfig: RectificationConfig = RectificationConfig(
        ransacReprojectionThresholdMm = 2.4,
        maxReprojectionErrorMm = 3.0,
        minInliersPerMarker = 3,
    ),
    private val inkConfig: InkDetectionConfig = InkDetectionConfig(),
    private val inspectionConfig: LiveFrameInspectionConfig = LiveFrameInspectionConfig(),
    private val sessionConfig: LiveSessionConfig = LiveSessionConfig(),
    private val debugLogging: Boolean = false,
    private val onUpdate: (LiveSessionState, List<LiveSessionEvent>, LiveFrameStatus) -> Unit,
) : ImageAnalysis.Analyzer {
    private val controller = LiveSessionController(sessionConfig)
    private var baselinePage: CanonicalGrayPage? = null
    private var baselineSmoothedPage: CanonicalGrayPage? = null
    private var previousPage: CanonicalGrayPage? = null
    private var frameCounter: Long = 0L
    @Volatile
    private var active: Boolean = true
    private var loggedFirstFrame = false

    override fun analyze(image: ImageProxy) {
        if (!active) {
            image.close()
            return
        }
        val frameId = ++frameCounter
        val frame: OwnedGrayFrame? = try {
            val plane = image.planes.firstOrNull() ?: error("Image has no Y plane")
            val crop = image.cropRect
            val rotationDegrees = image.imageInfo.rotationDegrees
            if (debugLogging && !loggedFirstFrame) {
                Log.d(
                    TAG,
                    "Y-plane ${image.width}x${image.height} crop=${crop.width()}x${crop.height()}" +
                        "@(${crop.left},${crop.top}) rowStride=${plane.rowStride} " +
                        "pixelStride=${plane.pixelStride} rotation=$rotationDegrees format=${image.format}",
                )
                loggedFirstFrame = true
            }
            YPlaneFrameCopier.copyYPlane(
                frameId = frameId,
                timestampNanos = image.imageInfo.timestamp,
                buffer = plane.buffer,
                rowStride = plane.rowStride,
                pixelStride = plane.pixelStride,
                cropLeft = crop.left,
                cropTop = crop.top,
                cropWidth = crop.width(),
                cropHeight = crop.height(),
                rotationDegrees = rotationDegrees,
            )
        } catch (error: Throwable) {
            if (active) {
                onUpdate(
                    controller.state,
                    emptyList(),
                    LiveFrameStatus(
                        frameId = frameId,
                        rectificationFailure =
                            "Could not copy camera frame: ${error.message ?: error.javaClass.simpleName}",
                    ),
                )
            }
            null
        } finally {
            image.close()
        }
        if (frame != null && active) {
            processFrame(frame)
        }
    }

    fun requestCheckNowInternal() {
        controller.requestCheckNow()
    }

    fun resetBaselineInternal(reason: String): SessionUpdate {
        baselinePage = null
        baselineSmoothedPage = null
        previousPage = null
        val events = controller.resetBaseline(reason)
        return SessionUpdate(controller.state, events, null)
    }

    fun onCameraRestartInternal(reason: String): SessionUpdate {
        baselinePage = null
        baselineSmoothedPage = null
        previousPage = null
        val events = controller.onCameraRestart(reason)
        return SessionUpdate(controller.state, events, null)
    }

    fun close() {
        active = false
        baselinePage = null
        baselineSmoothedPage = null
        previousPage = null
    }

    private fun processFrame(frame: OwnedGrayFrame) {
        val generation = controller.generation
        val frameMat = try {
            ownedFrameToMat(frame)
        } catch (error: Throwable) {
            onUpdate(
                controller.state,
                emptyList(),
                LiveFrameStatus(
                    frameId = frame.frameId,
                    rectificationFailure = "Could not build frame Mat: ${error.message}",
                ),
            )
            return
        }

        val rectification = try {
            StillFrameRectifier.rectify(
                input = frameMat,
                rotationDegrees = frame.rotationDegrees,
                config = rectificationConfig,
            )
        } catch (error: Throwable) {
            null
        } finally {
            frameMat.release()
        }

        if (rectification !is RectificationResult.Success) {
            val detail = when (rectification) {
                is RectificationResult.Failure -> rectification.reason.detail
                else -> "Rectification failed"
            }
            val framingMarkers = probeFramingMarkers(frame)
            val pageOrientation = FramingGuidance.orientationOf(framingMarkers)
            val framingCue = FramingGuidance.cueFor(framingMarkers)
                ?: FramingCue.CornersNotClear
            previousPage = null
            val observation = SessionObservation(
                frameId = frame.frameId,
                timestampNanos = frame.timestampNanos,
                generation = generation,
                geometryReliable = false,
                geometryStable = false,
                blurry = false,
                largeForeground = false,
                motionDetected = false,
                registrationReliable = true,
                orientationUpright = pageOrientation == PageOrientation.UPRIGHT,
                ink = InkObservation.NotEvaluated,
                detail = detail,
            )
            val events = controller.onObservation(observation)
            if (debugLogging && (frame.frameId % 10 == 1L || events.isNotEmpty())) {
                Log.d(
                    TAG,
                    "frame=${frame.frameId} state=${controller.state} " +
                        "events=${events.map { it::class.simpleName }} " +
                        "rectFail=$detail orient=$pageOrientation framingCue=$framingCue",
                )
            }
            onUpdate(
                controller.state,
                events,
                LiveFrameStatus(
                    frameId = frame.frameId,
                    rectificationFailure = detail,
                    inkSummary = "Not evaluated",
                    framingCue = framingCue,
                    pageOrientation = pageOrientation,
                ),
            )
            return
        }

        val canonicalPage: CanonicalGrayPage = try {
            OpenCvCanonicalPage.fromMat(rectification.canonicalPage)
        } finally {
            rectification.release()
        }
        val framingMarkers = rectification.detectedMarkers
        val pageOrientation = FramingGuidance.orientationOf(framingMarkers)
        val orientationUpright = pageOrientation == PageOrientation.UPRIGHT
        val framingCue = FramingGuidance.cueFor(framingMarkers)

        val inspection = LiveFrameInspector.inspect(canonicalPage, inspectionConfig)
        val previous = previousPage
        val motionFraction = if (previous != null) {
            LiveFrameInspector.frameChangedFraction(previous, canonicalPage, inspectionConfig)
        } else {
            0.0
        }
        val motionDetected = previous != null && motionFraction > inspectionConfig.maxMotionFraction
        val geometryStable = previous != null && !motionDetected
        val largeForeground =
            inspection.foregroundFraction > inspectionConfig.maxForegroundFraction
        val blurry = inspection.sharpnessLaplacianGray <
            inspectionConfig.minSharpnessLaplacianGray ||
            inspection.meanGray !in inspectionConfig.minMeanGray..inspectionConfig.maxMeanGray ||
            inspection.stdDevGray < inspectionConfig.minContrastStdDevGray

        val baseline = baselinePage
        var registrationReliable = true
        var alignmentDescription = "none"
        val inkObservation: InkObservation
        var inkSummary = "Not evaluated"
        var inkDetail = ""
        if (baseline == null) {
            inkObservation = InkObservation.NotEvaluated
        } else {
            val alignment = LivePageRegistration.align(baseline, canonicalPage, inspectionConfig)
            alignmentDescription =
                "shift=(${alignment.shiftXPx},${alignment.shiftYPx})" +
                    " subpixel=(${"%.2f".format(alignment.subpixelShiftXPx)}," +
                    "${"%.2f".format(alignment.subpixelShiftYPx)}) " +
                    "corr=(${"%.3f".format(alignment.correlationX)}," +
                    "${"%.3f".format(alignment.correlationY)})"
            if (!alignment.reliable || alignment.alignedPage == null) {
                registrationReliable = false
                inkObservation = InkObservation.Unreadable(
                    reason = "Residual registration unreliable: $alignmentDescription",
                    registrationReliable = false,
                )
                inkSummary = "Registration failed"
            } else {
                val smoothedAligned = LivePageSmoothing.smooth(alignment.alignedPage)
                val smoothedBaseline = baselineSmoothedPage
                    ?: LivePageSmoothing.smooth(baseline).also { baselineSmoothedPage = it }
                val inkResult = InkDetector.detectNewInk(
                    smoothedBaseline,
                    smoothedAligned,
                    inkConfig,
                )
                when (inkResult) {
                    is InkDetectionResult.NoNewInk -> {
                        inkObservation = InkObservation.NoNewInk
                        inkSummary = "No new ink"
                    }
                    is InkDetectionResult.OneDot -> {
                        val candidate = inkResult.diagnostics.candidates.single()
                        inkObservation = InkObservation.OneDot(
                            ObservedDot(
                                positionMm = inkResult.positionMm,
                                classification = candidate.classification,
                            ),
                        )
                        inkSummary = "One dot at ${formatPageMm(inkResult.positionMm)}"
                    }
                    is InkDetectionResult.Ambiguous -> {
                        inkObservation = InkObservation.Ambiguous
                        inkSummary = "Ambiguous: ${inkResult.candidates.size} candidates"
                    }
                    is InkDetectionResult.Unreadable -> {
                        val registrationFailure =
                            inkResult.reason == UnreadableReason.REGISTRATION_FAILED ||
                                inkResult.reason == UnreadableReason.MISREGISTERED_FRAME
                        if (registrationFailure) registrationReliable = false
                        inkObservation = InkObservation.Unreadable(
                            reason = "${inkResult.reason}: ${inkResult.detail}",
                            registrationReliable = !registrationFailure,
                        )
                        inkSummary = "Unreadable ${inkResult.reason}"
                        inkDetail = inkResult.detail
                    }
                }
            }
        }

        val observation = SessionObservation(
            frameId = frame.frameId,
            timestampNanos = frame.timestampNanos,
            generation = generation,
            geometryReliable = true,
            geometryStable = geometryStable,
            blurry = blurry,
            largeForeground = largeForeground,
            motionDetected = motionDetected,
            registrationReliable = registrationReliable,
            orientationUpright = orientationUpright,
            ink = inkObservation,
            detail = buildString {
                if (!orientationUpright) append("rotated-page ")
                if (blurry) append("blurry/low-quality ")
                if (largeForeground) append("large-foreground ")
                if (motionDetected) append("motion=${"%.3f".format(motionFraction)} ")
            }.trim(),
        )

        val events = controller.onObservation(observation)
        for (event in events) {
            when (event) {
                is LiveSessionEvent.PageReady -> {
                    baselinePage = canonicalPage
                    baselineSmoothedPage = LivePageSmoothing.smooth(canonicalPage)
                }
                is LiveSessionEvent.DotAccepted -> {
                    baselinePage = canonicalPage
                    baselineSmoothedPage = LivePageSmoothing.smooth(canonicalPage)
                }
                else -> Unit
            }
        }
        previousPage = canonicalPage

        if (debugLogging && (frame.frameId % 10 == 1L || events.isNotEmpty())) {
            Log.d(
                TAG,
                "frame=${frame.frameId} state=${controller.state} events=${events.map { it::class.simpleName }} " +
                    "motion=${"%.4f".format(motionFraction)} fg=${"%.4f".format(inspection.foregroundFraction)} " +
                    "sharp=${"%.3f".format(inspection.sharpnessLaplacianGray)} blurry=$blurry " +
                    "largeFg=$largeForeground orient=$pageOrientation framingCue=$framingCue " +
                    "align=$alignmentDescription ink=$inkSummary" +
                    if (inkDetail.isBlank()) "" else " inkDetail=$inkDetail",
            )
        }

        onUpdate(
            controller.state,
            events,
            LiveFrameStatus(
                frameId = frame.frameId,
                rectificationFailure = null,
                geometryStable = geometryStable,
                blurry = blurry,
                largeForeground = largeForeground,
                motionDetected = motionDetected,
                motionFraction = motionFraction,
                foregroundFraction = inspection.foregroundFraction,
                sharpnessLaplacianGray = inspection.sharpnessLaplacianGray,
                inkSummary = inkSummary,
                framingCue = framingCue,
                pageOrientation = pageOrientation,
            ),
        )
    }

    private fun probeFramingMarkers(frame: OwnedGrayFrame): List<DetectedMarker> {
        val ownedMats = ArrayList<Mat>()
        var inputMat: Mat? = null
        var upright: Mat? = null
        return try {
            inputMat = ownedFrameToMat(frame)
            upright = UprightGrayscaleFrame.convert(
                input = inputMat,
                rotationDegrees = frame.rotationDegrees,
            )
            val raw = Grid01MarkerDetector.detect(upright, ownedMats)
            raw.filter { it.id in Grid01.MARKER_IDS }
                .map { DetectedMarker(it.id, it.cornersImage) }
        } catch (_: Throwable) {
            emptyList()
        } finally {
            for (index in ownedMats.indices.reversed()) ownedMats[index].release()
            upright?.release()
            inputMat?.release()
        }
    }

    private fun ownedFrameToMat(frame: OwnedGrayFrame): Mat {
        val mat = Mat(frame.height, frame.width, CvType.CV_8UC1)
        try {
            for (row in 0 until frame.height) {
                mat.put(row, 0, frame.pixels, row * frame.width, frame.width)
            }
            return mat
        } catch (error: Throwable) {
            mat.release()
            throw error
        }
    }

    private fun formatPageMm(page: PageMm): String {
        val graph = page.toGraphPoint()
        return "(${"%.1f".format(page.x)}, ${"%.1f".format(page.y)})mm" +
            " graph(${"%.2f".format(graph.gx)}, ${"%.2f".format(graph.gy)})"
    }

    companion object {
        private const val TAG = "GraphTouchCamera"
    }
}
