package com.cephaliclabs.graphtouch.camera

import android.os.SystemClock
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
    private val timingAggregator =
        if (debugLogging) LiveFrameTimingAggregator() else null

    private class FrameTimingState {
        var markerDetectionNanos: Long = 0L
        var rectificationNanos: Long = 0L
        var registrationNanos: Long = 0L
        var inkDetectionNanos: Long = 0L
        var rectificationFailed: Boolean = false
        var registrationFailed: Boolean = false
    }

    override fun analyze(image: ImageProxy) {
        if (!active) {
            image.close()
            return
        }
        val frameId = ++frameCounter
        val entryElapsedNanos =
            if (debugLogging) SystemClock.elapsedRealtimeNanos() else 0L
        val cameraTimestampNanos = image.imageInfo.timestamp
        val timing = if (debugLogging) FrameTimingState() else null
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
                timestampNanos = cameraTimestampNanos,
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
                timing?.rectificationFailed = true
                dispatchResult(
                    frameId = frameId,
                    state = controller.state,
                    events = emptyList(),
                    status = LiveFrameStatus(
                        frameId = frameId,
                        rectificationFailure =
                            "Could not copy camera frame: ${error.message ?: error.javaClass.simpleName}",
                    ),
                    entryElapsedNanos = entryElapsedNanos,
                    cameraTimestampNanos = cameraTimestampNanos,
                    timing = timing,
                )
            }
            null
        } finally {
            image.close()
        }
        if (frame != null && active) {
            processFrame(frame, entryElapsedNanos, cameraTimestampNanos, timing)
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
        timingAggregator?.recordEvents(events)
        return SessionUpdate(controller.state, events, null)
    }

    fun onCameraRestartInternal(reason: String): SessionUpdate {
        baselinePage = null
        baselineSmoothedPage = null
        previousPage = null
        val events = controller.onCameraRestart(reason)
        timingAggregator?.recordEvents(events)
        return SessionUpdate(controller.state, events, null)
    }

    fun close() {
        active = false
        baselinePage = null
        baselineSmoothedPage = null
        previousPage = null
    }

    private fun processFrame(
        frame: OwnedGrayFrame,
        entryElapsedNanos: Long,
        cameraTimestampNanos: Long,
        timing: FrameTimingState?,
    ) {
        val generation = controller.generation
        val frameMat = try {
            ownedFrameToMat(frame)
        } catch (error: Throwable) {
            timing?.rectificationFailed = true
            dispatchResult(
                frameId = frame.frameId,
                state = controller.state,
                events = emptyList(),
                status = LiveFrameStatus(
                    frameId = frame.frameId,
                    rectificationFailure = "Could not build frame Mat: ${error.message}",
                ),
                entryElapsedNanos = entryElapsedNanos,
                cameraTimestampNanos = cameraTimestampNanos,
                timing = timing,
            )
            return
        }

        val rectification = try {
            StillFrameRectifier.rectify(
                input = frameMat,
                rotationDegrees = frame.rotationDegrees,
                config = rectificationConfig,
                timingListener = if (timing != null) { rectTiming ->
                    timing.markerDetectionNanos += rectTiming.markerDetectionNanos
                    timing.rectificationNanos +=
                        (rectTiming.totalNanos - rectTiming.markerDetectionNanos)
                            .coerceAtLeast(0L)
                } else {
                    null
                },
            )
        } catch (error: Throwable) {
            null
        } finally {
            frameMat.release()
        }

        if (rectification !is RectificationResult.Success) {
            timing?.rectificationFailed = true
            val detail = when (rectification) {
                is RectificationResult.Failure -> rectification.reason.detail
                else -> "Rectification failed"
            }
            val probeStartNanos = if (timing != null) System.nanoTime() else 0L
            val framingMarkers = probeFramingMarkers(frame)
            if (timing != null) {
                timing.markerDetectionNanos += System.nanoTime() - probeStartNanos
            }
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
            dispatchResult(
                frameId = frame.frameId,
                state = controller.state,
                events = events,
                status = LiveFrameStatus(
                    frameId = frame.frameId,
                    rectificationFailure = detail,
                    inkSummary = "Not evaluated",
                    framingCue = framingCue,
                    pageOrientation = pageOrientation,
                ),
                entryElapsedNanos = entryElapsedNanos,
                cameraTimestampNanos = cameraTimestampNanos,
                timing = timing,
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
        if (baseline == null) {
            inkObservation = InkObservation.NotEvaluated
        } else {
            val registrationStartNanos = if (timing != null) System.nanoTime() else 0L
            val alignment = LivePageRegistration.align(baseline, canonicalPage, inspectionConfig)
            if (timing != null) {
                timing.registrationNanos += System.nanoTime() - registrationStartNanos
            }
            alignmentDescription =
                "shift=(${alignment.shiftXPx},${alignment.shiftYPx})" +
                    " subpixel=(${"%.2f".format(alignment.subpixelShiftXPx)}," +
                    "${"%.2f".format(alignment.subpixelShiftYPx)}) " +
                    "corr=(${"%.3f".format(alignment.correlationX)}," +
                    "${"%.3f".format(alignment.correlationY)})"
            if (!alignment.reliable || alignment.alignedPage == null) {
                registrationReliable = false
                timing?.registrationFailed = true
                inkObservation = InkObservation.Unreadable(
                    reason = "Residual registration unreliable: $alignmentDescription",
                    registrationReliable = false,
                )
                inkSummary = "Registration failed"
            } else {
                val inkStartNanos = if (timing != null) System.nanoTime() else 0L
                val smoothedAligned = LivePageSmoothing.smooth(alignment.alignedPage)
                val smoothedBaseline = baselineSmoothedPage
                    ?: LivePageSmoothing.smooth(baseline).also { baselineSmoothedPage = it }
                val inkResult = InkDetector.detectNewInk(
                    smoothedBaseline,
                    smoothedAligned,
                    inkConfig,
                )
                if (timing != null) {
                    timing.inkDetectionNanos += System.nanoTime() - inkStartNanos
                }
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
                        if (registrationFailure) {
                            registrationReliable = false
                            timing?.registrationFailed = true
                        }
                        inkObservation = InkObservation.Unreadable(
                            reason = "${inkResult.reason}: ${inkResult.detail}",
                            registrationReliable = !registrationFailure,
                        )
                        inkSummary = "Unreadable ${inkResult.reason}"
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

        dispatchResult(
            frameId = frame.frameId,
            state = controller.state,
            events = events,
            status = LiveFrameStatus(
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
            entryElapsedNanos = entryElapsedNanos,
            cameraTimestampNanos = cameraTimestampNanos,
            timing = timing,
        )
    }

    private fun dispatchResult(
        frameId: Long,
        state: LiveSessionState,
        events: List<LiveSessionEvent>,
        status: LiveFrameStatus,
        entryElapsedNanos: Long,
        cameraTimestampNanos: Long,
        timing: FrameTimingState?,
    ) {
        val dispatchStartElapsedNanos =
            if (debugLogging) SystemClock.elapsedRealtimeNanos() else 0L
        onUpdate(state, events, status)
        val aggregator = timingAggregator ?: return
        if (timing == null) return
        val dispatchEndElapsedNanos = SystemClock.elapsedRealtimeNanos()
        aggregator.recordEvents(events)
        val summary = aggregator.record(
            LiveFrameTimingSample(
                frameId = frameId,
                cameraTimestampNanos = cameraTimestampNanos,
                entryElapsedNanos = entryElapsedNanos,
                markerDetectionNanos = timing.markerDetectionNanos,
                rectificationNanos = timing.rectificationNanos,
                registrationNanos = timing.registrationNanos,
                inkDetectionNanos = timing.inkDetectionNanos,
                dispatchStartElapsedNanos = dispatchStartElapsedNanos,
                dispatchEndElapsedNanos = dispatchEndElapsedNanos,
                rectificationFailed = timing.rectificationFailed,
                registrationFailed = timing.registrationFailed,
            ),
        )
        if (summary != null) {
            Log.d(TAG, summary.toLogLine())
        }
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
