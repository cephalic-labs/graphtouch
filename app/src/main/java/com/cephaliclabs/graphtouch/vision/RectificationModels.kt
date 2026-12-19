package com.cephaliclabs.graphtouch.vision

import com.cephaliclabs.graphtouch.geometry.Grid01
import org.opencv.core.Mat

data class ImagePoint(val x: Double, val y: Double) {
    init {
        require(x.isFinite() && y.isFinite()) {
            "ImagePoint coordinates must be finite: ($x, $y)"
        }
    }
}

data class DetectedMarker(
    val id: Int,
    val cornersImage: List<ImagePoint>,
) {
    init {
        require(id in Grid01.MARKER_IDS) { "Unexpected marker id $id" }
        require(cornersImage.size == 4) {
            "Marker $id must have 4 decoded corners, got ${cornersImage.size}"
        }
    }
}

/** Monotonic debug timing breakdown for one rectification attempt. */
data class RectificationTiming(
    val totalNanos: Long,
    val markerDetectionNanos: Long,
)

/**
 * Tunable rectification thresholds. Every length threshold is explicitly in page
 * millimetres or image pixels per millimetre; RANSAC and reprojection residuals are
 * expressed in destination page millimetres.
 */
data class RectificationConfig(
    val ransacReprojectionThresholdMm: Double = 1.5,
    val maxReprojectionErrorMm: Double = 2.0,
    val minInliersPerMarker: Int = 4,
    val minWindingAreaMm2: Double = 100.0,
    val minPixelsPerMm: Double = 0.5,
    val maxPixelsPerMm: Double = 200.0,
    val maxScaleAspectRatio: Double = 5.0,
) {
    init {
        require(ransacReprojectionThresholdMm.isFinite() && ransacReprojectionThresholdMm > 0.0) {
            "ransacReprojectionThresholdMm must be finite and positive"
        }
        require(maxReprojectionErrorMm.isFinite() && maxReprojectionErrorMm > 0.0) {
            "maxReprojectionErrorMm must be finite and positive"
        }
        require(minInliersPerMarker in 1..4) {
            "minInliersPerMarker must be in 1..4"
        }
        require(minWindingAreaMm2.isFinite() && minWindingAreaMm2 > 0.0) {
            "minWindingAreaMm2 must be finite and positive"
        }
        require(minPixelsPerMm.isFinite() && minPixelsPerMm > 0.0) {
            "minPixelsPerMm must be finite and positive"
        }
        require(maxPixelsPerMm.isFinite() && maxPixelsPerMm > minPixelsPerMm) {
            "maxPixelsPerMm must be finite and greater than minPixelsPerMm"
        }
        require(maxScaleAspectRatio.isFinite() && maxScaleAspectRatio >= 1.0) {
            "maxScaleAspectRatio must be finite and at least 1"
        }
    }
}

sealed class RectificationFailure(
    val code: String,
    open val detail: String,
) {
    data class OpenCvUnavailable(val reason: String) : RectificationFailure(
        code = "OPENCV_UNAVAILABLE",
        detail = "OpenCV unavailable: $reason",
    )

    data class InvalidInput(val reason: String) : RectificationFailure(
        code = "INVALID_INPUT",
        detail = reason,
    )

    data class MissingMarkerIds(val missingIds: Set<Int>) : RectificationFailure(
        code = "MISSING_MARKER_IDS",
        detail = "Missing required Grid 01 marker IDs: ${missingIds.sorted()}",
    )

    data class DuplicateMarkerIds(val duplicateIds: Set<Int>) : RectificationFailure(
        code = "DUPLICATE_MARKER_IDS",
        detail = "Duplicate expected Grid 01 marker IDs: ${duplicateIds.sorted()}",
    )

    data class HomographyEstimationFailed(val reason: String) : RectificationFailure(
        code = "HOMOGRAPHY_ESTIMATION_FAILED",
        detail = reason,
    )

    data class InsufficientInliers(
        val totalInliers: Int,
        val inlierCountByMarker: Map<Int, Int>,
        val requiredPerMarker: Int,
    ) : RectificationFailure(
        code = "INSUFFICIENT_INLIERS",
        detail = "Insufficient inliers: total=$totalInliers perMarker=$inlierCountByMarker " +
            "requiredPerMarker=$requiredPerMarker",
    )

    data class DegenerateHomography(val reason: String) : RectificationFailure(
        code = "DEGENERATE_HOMOGRAPHY",
        detail = reason,
    )

    data class InvalidWinding(
        val markerId: Int,
        val signedAreaMm2: Double,
        val minimumAreaMm2: Double,
    ) : RectificationFailure(
        code = "INVALID_WINDING",
        detail = "Marker $markerId projected winding area $signedAreaMm2 mm^2 is below " +
            "minimum $minimumAreaMm2 mm^2",
    )

    data class InvalidProjectedScale(
        val pixelsPerMmX: Double,
        val pixelsPerMmY: Double,
        val aspectRatio: Double,
        val minPixelsPerMm: Double,
        val maxPixelsPerMm: Double,
        val maxAspectRatio: Double,
    ) : RectificationFailure(
        code = "INVALID_PROJECTED_SCALE",
        detail = "Projected scale px/mm=($pixelsPerMmX, $pixelsPerMmY) aspect=$aspectRatio " +
            "outside allowed range [$minPixelsPerMm..$maxPixelsPerMm], aspect<=$maxAspectRatio",
    )

    data class ReprojectionErrorTooHigh(
        val meanErrorMm: Double,
        val maxErrorMm: Double,
        val thresholdMm: Double,
    ) : RectificationFailure(
        code = "REPROJECTION_ERROR_TOO_HIGH",
        detail = "Reprojection error mean=$meanErrorMm mm max=$maxErrorMm mm exceeds $thresholdMm mm",
    )

    data class GridNotVisible(
        val visibleIntersections: Int,
        val totalIntersections: Int,
    ) : RectificationFailure(
        code = "GRID_NOT_VISIBLE",
        detail = "Only $visibleIntersections of $totalIntersections grid intersections are inside the frame",
    )

    data class ProcessingError(val reason: String) : RectificationFailure(
        code = "PROCESSING_ERROR",
        detail = reason,
    )
}

sealed interface RectificationResult {
    data class Success(
        val homographyImageToPage: Homography3x3,
        val canonicalPage: Mat,
        val detectedMarkers: List<DetectedMarker>,
        val inlierCountByMarker: Map<Int, Int>,
        val meanReprojectionErrorMm: Double,
        val maxReprojectionErrorMm: Double,
        val projectedScalePxPerMmX: Double,
        val projectedScalePxPerMmY: Double,
    ) : RectificationResult {
        /** Caller owns [canonicalPage] and must release it when done. */
        fun release() {
            canonicalPage.release()
        }
    }

    data class Failure(val reason: RectificationFailure) : RectificationResult
}
