package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.vision.DetectedMarker
import com.cephaliclabs.graphtouch.vision.ImagePoint
import kotlin.math.hypot

data class PenMotionConfig(
    val maxConsistencyGapNanos: Long = 1_000_000_000L,
    val maxJumpFractionOfDiagonal: Double = 0.5,
) {
    init {
        require(maxConsistencyGapNanos > 0L) { "maxConsistencyGapNanos must be positive" }
        require(maxJumpFractionOfDiagonal > 0.0 && maxJumpFractionOfDiagonal <= 1.0) {
            "maxJumpFractionOfDiagonal must be in (0, 1]"
        }
    }
}

data class PenFrameObservationInput(
    val frameId: Long,
    val generation: Long,
    val arrivalTimestampNanos: Long,
    val cameraTimestampNanos: Long,
    val uprightWidth: Int,
    val uprightHeight: Int,
    val rotationDegrees: Int,
    val colorFrame: OwnedColorSampleFrame?,
    val colorFailureReason: String? = null,
    val orientationUpright: Boolean?,
    val freshGeometry: FreshPenGeometry? = null,
    val visibleMarkers: List<DetectedMarker> = emptyList(),
)

/**
 * Pure target-free pen-band observation pipeline for debug evaluation. It consumes colour
 * samples and trustworthy geometry evidence only; no scoring state, target coordinate or
 * accepted-ink path is reachable from this class.
 */
class PenObservationEngine(
    private val detectionConfig: PenDetectionConfig = PenDetectionConfig(),
    private val geometryConfig: PenGeometryConfig = PenGeometryConfig(),
    private val motionConfig: PenMotionConfig = PenMotionConfig(),
) {
    private val detector = GreenBandDetector(detectionConfig)
    private val geometryCache = PenGeometryCache(geometryConfig)

    private data class PreviousBand(
        val generation: Long,
        val timestampNanos: Long,
        val imageLocation: ImagePoint,
    )

    private var previousBand: PreviousBand? = null
    private var lastGeneration: Long? = null
    private var lastTimestampNanos: Long? = null
    private var lastRotationDegrees: Int? = null

    fun reset() {
        geometryCache.invalidate()
        previousBand = null
        lastGeneration = null
        lastTimestampNanos = null
        lastRotationDegrees = null
    }

    fun invalidateGeometry() {
        geometryCache.invalidate()
    }

    fun observeFrame(input: PenFrameObservationInput): PenObservation {
        val previousGeneration = lastGeneration
        if (previousGeneration != null && input.generation != previousGeneration) {
            geometryCache.invalidate()
            previousBand = null
        }
        val previousTimestamp = lastTimestampNanos
        if (previousGeneration == input.generation &&
            previousTimestamp != null &&
            input.arrivalTimestampNanos < previousTimestamp
        ) {
            geometryCache.invalidate()
            previousBand = null
            return unavailableObservation(
                input = input,
                state = PenObservationState.STALE,
                reason = "non-monotonic observation timestamp",
            )
        }
        val previousRotation = lastRotationDegrees
        if (previousGeneration == input.generation &&
            previousRotation != null &&
            input.rotationDegrees != previousRotation
        ) {
            geometryCache.invalidate()
            previousBand = null
        }
        lastGeneration = input.generation
        lastTimestampNanos = input.arrivalTimestampNanos
        lastRotationDegrees = input.rotationDegrees

        val geometryResolution = geometryCache.resolve(
            generation = input.generation,
            timestampNanos = input.arrivalTimestampNanos,
            orientationUpright = input.orientationUpright,
            freshGeometry = input.freshGeometry,
            visibleMarkers = input.visibleMarkers,
        )

        val colorFrame = input.colorFrame
        if (colorFrame == null) {
            previousBand = null
            return unavailableObservation(
                input = input,
                state = PenObservationState.MISSING,
                reason = input.colorFailureReason ?: "no colour sample frame",
            )
        }
        val detection = detector.detect(colorFrame)
        val baseQuality = PenQualityEvidence(
            greenSampleCount = detection.greenSampleCount,
            sampleStride = colorFrame.sampleStride,
            rejectedSmallComponents = detection.rejectedSmallComponents,
        )
        when (detection.state) {
            GreenBandDetectionState.MISSING -> {
                previousBand = null
                return unavailableObservation(
                    input = input,
                    state = PenObservationState.MISSING,
                    reason = detection.reason,
                    quality = baseQuality,
                )
            }
            GreenBandDetectionState.AMBIGUOUS -> {
                previousBand = null
                return unavailableObservation(
                    input = input,
                    state = PenObservationState.AMBIGUOUS,
                    reason = detection.reason,
                    quality = baseQuality.copy(componentAreaSamples = 0),
                )
            }
            GreenBandDetectionState.USABLE -> Unit
        }
        val component = detection.component
            ?: return unavailableObservation(
                input = input,
                state = PenObservationState.AMBIGUOUS,
                reason = "green band result missing component",
                quality = baseQuality,
            )
        val quality = PenQualityEvidence(
            greenSampleCount = detection.greenSampleCount,
            componentAreaSamples = component.areaSamples,
            meanSaturation = component.meanSaturation,
            meanValue = component.meanValue,
            sampleStride = colorFrame.sampleStride,
            imageUncertaintyPx = colorFrame.sampleStride / 2.0,
            rejectedSmallComponents = detection.rejectedSmallComponents,
        )

        when (geometryResolution) {
            is PenGeometryResolution.Unavailable -> {
                previousBand = null
                val location = if (geometryResolution.state == PenObservationState.UNCALIBRATED) {
                    component.imageLocation
                } else {
                    null
                }
                return PenObservation(
                    frameId = input.frameId,
                    generation = input.generation,
                    timestampNanos = input.arrivalTimestampNanos,
                    cameraTimestampNanos = input.cameraTimestampNanos,
                    state = geometryResolution.state,
                    reason = geometryResolution.reason,
                    imageLocation = location,
                    pageMm = null,
                    quality = quality,
                    uprightImageWidth = input.uprightWidth,
                    uprightImageHeight = input.uprightHeight,
                )
            }
            is PenGeometryResolution.Available -> Unit
        }
        val availableGeometry = geometryResolution as PenGeometryResolution.Available
        val pageMm = availableGeometry.homography.mapImageToPageMm(component.imageLocation)
        if (pageMm == null) {
            previousBand = null
            return unavailableObservation(
                input = input,
                state = PenObservationState.UNCALIBRATED,
                reason = "cached homography could not map band to page",
                quality = quality,
                imageLocation = component.imageLocation,
            )
        }

        val previous = previousBand
        if (previous != null && previous.generation == input.generation) {
            if (input.arrivalTimestampNanos <= previous.timestampNanos) {
                previousBand = null
                return unavailableObservation(
                    input = input,
                    state = PenObservationState.STALE,
                    reason = "non-monotonic band timestamp",
                    quality = quality,
                )
            }
            val gapNanos = input.arrivalTimestampNanos - previous.timestampNanos
            val jumpPx = hypot(
                component.imageLocation.x - previous.imageLocation.x,
                component.imageLocation.y - previous.imageLocation.y,
            )
            val diagonal = hypot(
                input.uprightWidth.toDouble(),
                input.uprightHeight.toDouble(),
            )
            if (gapNanos <= motionConfig.maxConsistencyGapNanos &&
                diagonal > 0.0 &&
                jumpPx > motionConfig.maxJumpFractionOfDiagonal * diagonal
            ) {
                previousBand = null
                return unavailableObservation(
                    input = input,
                    state = PenObservationState.AMBIGUOUS,
                    reason = "band jump inconsistent with previous observation",
                    quality = quality,
                )
            }
        }
        previousBand = PreviousBand(
            generation = input.generation,
            timestampNanos = input.arrivalTimestampNanos,
            imageLocation = component.imageLocation,
        )
        return PenObservation(
            frameId = input.frameId,
            generation = input.generation,
            timestampNanos = input.arrivalTimestampNanos,
            cameraTimestampNanos = input.cameraTimestampNanos,
            state = PenObservationState.USABLE,
            reason = "single saturated green band mapped to page",
            imageLocation = component.imageLocation,
            pageMm = pageMm,
            quality = quality.copy(
                geometryLandmarksUsed = availableGeometry.landmarksUsed,
                geometryMaxLandmarkResidualMm = availableGeometry.maxLandmarkResidualMm,
            ),
            geometrySource = availableGeometry.source,
            geometryAgeNanos = availableGeometry.ageNanos,
            geometryUncertaintyMm = availableGeometry.uncertaintyMm,
            uprightImageWidth = input.uprightWidth,
            uprightImageHeight = input.uprightHeight,
        )
    }

    private fun unavailableObservation(
        input: PenFrameObservationInput,
        state: PenObservationState,
        reason: String,
        quality: PenQualityEvidence = PenQualityEvidence(),
        imageLocation: ImagePoint? = null,
    ): PenObservation = PenObservation(
        frameId = input.frameId,
        generation = input.generation,
        timestampNanos = input.arrivalTimestampNanos,
        cameraTimestampNanos = input.cameraTimestampNanos,
        state = state,
        reason = reason,
        imageLocation = imageLocation,
        pageMm = null,
        quality = quality,
        uprightImageWidth = input.uprightWidth,
        uprightImageHeight = input.uprightHeight,
    )
}
