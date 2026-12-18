package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.geometry.PageMm
import com.cephaliclabs.graphtouch.vision.ImagePoint

enum class PenObservationState {
    MISSING,
    AMBIGUOUS,
    UNCALIBRATED,
    STALE,
    USABLE,
}

enum class PenClockSource {
    ELAPSED_REALTIME_NANOS,
}

enum class PenGeometrySource {
    FRESH_FOUR_TAG,
    CACHED_PARTIAL_OBSTRUCTION,
}

/**
 * Quality and geometry evidence for one target-free pen-band observation. The reported
 * image/page location is the centre of the green band, never a claimed nib/tip position.
 */
data class PenQualityEvidence(
    val greenSampleCount: Int = 0,
    val componentAreaSamples: Int = 0,
    val meanSaturation: Float = 0f,
    val meanValue: Float = 0f,
    val sampleStride: Int = 0,
    val imageUncertaintyPx: Double? = null,
    val geometryLandmarksUsed: Int? = null,
    val geometryMaxLandmarkResidualMm: Double? = null,
    val rejectedSmallComponents: Int = 0,
)

data class PenObservation(
    val frameId: Long,
    val generation: Long,
    val timestampNanos: Long,
    val clockSource: PenClockSource = PenClockSource.ELAPSED_REALTIME_NANOS,
    val cameraTimestampNanos: Long? = null,
    val state: PenObservationState,
    val reason: String,
    val imageLocation: ImagePoint? = null,
    val pageMm: PageMm? = null,
    val quality: PenQualityEvidence = PenQualityEvidence(),
    val geometrySource: PenGeometrySource? = null,
    val geometryAgeNanos: Long? = null,
    val geometryUncertaintyMm: Double? = null,
    val uprightImageWidth: Int = 0,
    val uprightImageHeight: Int = 0,
)
