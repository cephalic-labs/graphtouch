package com.cephaliclabs.graphtouch.vision

import com.cephaliclabs.graphtouch.geometry.GraphPoint
import com.cephaliclabs.graphtouch.geometry.GridClassification
import com.cephaliclabs.graphtouch.geometry.PageMm

/**
 * Tunable Phase 04 ink detection configuration. All thresholds are expressed in physical
 * units (millimetres, square millimetres) or normalized 8-bit gray levels (0..255).
 */
data class InkDetectionConfig(
    /** Extra inspection border around the printed grid, in page millimetres. */
    val roiBorderMm: Double = 5.0,
    /** Signed darkening in normalized gray levels required for a newly darkened pixel. */
    val darkeningThresholdGray: Double = 35.0,
    /** Normalized later-page pixel must still be this dark to count as ink, not shadow. */
    val maxInkPixelNormalizedGray: Double = 190.0,
    /** Radius in canonical pixels for closing gaps where ink overlaps grid lines. */
    val closingRadiusPx: Int = 2,
    /** Minimum changed connected-component area in square millimetres. */
    val minComponentAreaMm2: Double = 1.5,
    /** Maximum changed connected-component area in square millimetres. */
    val maxComponentAreaMm2: Double = 22.0,
    /** Minimum candidate bounding-box extent in millimetres. */
    val minDotBoundingExtentMm: Double = 1.4,
    /** Maximum candidate bounding-box extent in millimetres. */
    val maxDotBoundingExtentMm: Double = 5.5,
    /** Maximum candidate bounding-box aspect ratio. */
    val maxDotAspectRatio: Double = 1.8,
    /** Minimum filled area / bounding-box area ratio for dot-like shape. */
    val minDotFillRatio: Double = 0.45,
    /** Minimum mean gray-level darkening over the component. */
    val minMeanDarkeningGray: Double = 45.0,
    /** Maximum mean normalized later-page intensity over the component. */
    val maxMeanNormalizedLaterGray: Double = 180.0,
    /** Registration search half-range in canonical pixels (4 px/mm). */
    val maxRegistrationSearchPx: Int = 16,
    /** Allowed absolute integer shift before the frame is treated as misregistered. */
    val maxAllowedRegistrationShiftPx: Double = 0.25,
    /** Minimum normalized grid-profile correlation for reliable registration. */
    val minRegistrationCorrelation: Double = 0.65,
    /** Accepted mean gray range for each canonical page. */
    val minMeanGray: Double = 25.0,
    val maxMeanGray: Double = 255.0,
    /** Minimum gray-level standard deviation (contrast) for each page. */
    val minContrastStdDevGray: Double = 5.0,
    /** Minimum mean absolute 3x3 Laplacian response over sampled ROI pixels. */
    val minSharpnessLaplacianGray: Double = 0.75,
    /** Accepted linear illumination gain mapping later -> baseline. */
    val minIlluminationGain: Double = 0.4,
    val maxIlluminationGain: Double = 2.5,
    /** Only pixels with both intensities at/above this floor are used for illumination fit. */
    val illuminationFitMinGray: Double = 120.0,
    /** Residual tolerance in gray levels for illumination RANSAC inliers. */
    val illuminationInlierToleranceGray: Double = 8.0,
    /** Deterministic RANSAC trial count for illumination fit. */
    val illuminationRansacTrials: Int = 96,
    /** Maximum sampled pixel pairs used for robust illumination fit. */
    val illuminationMaxSamples: Int = 20000,
) {
    init {
        require(roiBorderMm.isFinite() && roiBorderMm >= 0.0) {
            "roiBorderMm must be finite and non-negative"
        }
        require(darkeningThresholdGray.isFinite() && darkeningThresholdGray > 0.0) {
            "darkeningThresholdGray must be finite and positive"
        }
        require(maxInkPixelNormalizedGray.isFinite() && maxInkPixelNormalizedGray in 1.0..255.0) {
            "maxInkPixelNormalizedGray must be in 1..255"
        }
        require(closingRadiusPx in 0..8) { "closingRadiusPx must be in 0..8" }
        require(minComponentAreaMm2.isFinite() && minComponentAreaMm2 > 0.0) {
            "minComponentAreaMm2 must be finite and positive"
        }
        require(maxComponentAreaMm2.isFinite() && maxComponentAreaMm2 > minComponentAreaMm2) {
            "maxComponentAreaMm2 must be finite and greater than minComponentAreaMm2"
        }
        require(minDotBoundingExtentMm.isFinite() && minDotBoundingExtentMm > 0.0) {
            "minDotBoundingExtentMm must be finite and positive"
        }
        require(maxDotBoundingExtentMm.isFinite() && maxDotBoundingExtentMm > minDotBoundingExtentMm) {
            "maxDotBoundingExtentMm must be finite and greater than minDotBoundingExtentMm"
        }
        require(maxDotAspectRatio.isFinite() && maxDotAspectRatio >= 1.0) {
            "maxDotAspectRatio must be finite and at least 1"
        }
        require(minDotFillRatio.isFinite() && minDotFillRatio in 0.0..1.0) {
            "minDotFillRatio must be in 0..1"
        }
        require(minMeanDarkeningGray.isFinite() && minMeanDarkeningGray >= 0.0) {
            "minMeanDarkeningGray must be finite and non-negative"
        }
        require(maxMeanNormalizedLaterGray.isFinite() && maxMeanNormalizedLaterGray in 0.0..255.0) {
            "maxMeanNormalizedLaterGray must be in 0..255"
        }
        require(maxRegistrationSearchPx in 1..64) {
            "maxRegistrationSearchPx must be in 1..64"
        }
        require(maxAllowedRegistrationShiftPx.isFinite() && maxAllowedRegistrationShiftPx >= 0.0) {
            "maxAllowedRegistrationShiftPx must be finite and non-negative"
        }
        require(minRegistrationCorrelation.isFinite() && minRegistrationCorrelation in -1.0..1.0) {
            "minRegistrationCorrelation must be in -1..1"
        }
        require(minMeanGray.isFinite() && maxMeanGray.isFinite() && maxMeanGray > minMeanGray) {
            "Mean gray range must be finite with max > min"
        }
        require(minContrastStdDevGray.isFinite() && minContrastStdDevGray >= 0.0) {
            "minContrastStdDevGray must be finite and non-negative"
        }
        require(minSharpnessLaplacianGray.isFinite() && minSharpnessLaplacianGray >= 0.0) {
            "minSharpnessLaplacianGray must be finite and non-negative"
        }
        require(minIlluminationGain.isFinite() && maxIlluminationGain.isFinite() &&
            minIlluminationGain > 0.0 && maxIlluminationGain > minIlluminationGain) {
            "Illumination gain range must be finite with max > min > 0"
        }
        require(illuminationFitMinGray.isFinite() && illuminationFitMinGray in 0.0..255.0) {
            "illuminationFitMinGray must be in 0..255"
        }
        require(illuminationInlierToleranceGray.isFinite() &&
            illuminationInlierToleranceGray > 0.0 &&
            illuminationInlierToleranceGray <= 255.0
        ) {
            "illuminationInlierToleranceGray must be in (0..255]"
        }
        require(illuminationRansacTrials in 8..512) {
            "illuminationRansacTrials must be in 8..512"
        }
        require(illuminationMaxSamples in 100..100000) {
            "illuminationMaxSamples must be in 100..100000"
        }
    }
}

enum class UnreadableReason {
    LOW_CONTRAST,
    BLURRY,
    EXPOSURE_OUT_OF_RANGE,
    REGISTRATION_FAILED,
    MISREGISTERED_FRAME,
    ILLUMINATION_MISMATCH,
    BROAD_CHANGE,
    REJECTED_CHANGE_SHAPE,
}

data class ImageQualityMetrics(
    val meanGray: Double,
    val stdDevGray: Double,
    val sharpnessLaplacianGray: Double,
    val sampledPixels: Int,
)

data class RegistrationCheck(
    val shiftXPx: Double,
    val shiftYPx: Double,
    val correlationX: Double,
    val correlationY: Double,
)

data class IlluminationFit(
    val gain: Double,
    val offset: Double,
)

data class RejectedRegion(
    val reason: String,
    val areaMm2: Double,
    val centroidPageMm: PageMm?,
    val detail: String,
)

data class InkCandidate(
    val positionMm: PageMm,
    val graphPoint: GraphPoint,
    val classification: GridClassification,
    val centroidRaster: RasterPoint,
    val areaPx: Int,
    val areaMm2: Double,
    val equivalentDiameterMm: Double,
    val boundingWidthMm: Double,
    val boundingHeightMm: Double,
    val aspectRatio: Double,
    val fillRatio: Double,
    val meanDarkeningGray: Double,
    val meanNormalizedLaterGray: Double,
)

data class InkDiagnostics(
    val roiLeftPx: Int = 0,
    val roiTopPx: Int = 0,
    val roiRightPx: Int = 0,
    val roiBottomPx: Int = 0,
    val baselineQuality: ImageQualityMetrics? = null,
    val laterQuality: ImageQualityMetrics? = null,
    val registration: RegistrationCheck? = null,
    val illumination: IlluminationFit? = null,
    val changedPixelCount: Int = 0,
    val rawComponentCount: Int = 0,
    val candidates: List<InkCandidate> = emptyList(),
    val rejectedRegions: List<RejectedRegion> = emptyList(),
)

sealed interface InkDetectionResult {
    /** No newly darkened ink-like component was found. */
    data class NoNewInk(
        val diagnostics: InkDiagnostics,
    ) : InkDetectionResult

    /**
     * Exactly one dot-like new ink component. [positionMm] is the continuous centroid in
     * page millimetres; it is never snapped or clamped to a grid intersection.
     */
    data class OneDot(
        val positionMm: PageMm,
        val diagnostics: InkDiagnostics,
    ) : InkDetectionResult

    /** More than one competing dot-like ink component; confirmation is withheld. */
    data class Ambiguous(
        val candidates: List<InkCandidate>,
        val diagnostics: InkDiagnostics,
    ) : InkDetectionResult

    /** Image quality, registration, lighting, or broad-change safety checks failed. */
    data class Unreadable(
        val reason: UnreadableReason,
        val detail: String,
        val diagnostics: InkDiagnostics? = null,
    ) : InkDetectionResult
}
