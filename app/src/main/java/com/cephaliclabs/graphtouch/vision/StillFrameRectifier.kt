package com.cephaliclabs.graphtouch.vision

import com.cephaliclabs.graphtouch.geometry.Grid01
import com.cephaliclabs.graphtouch.geometry.GridIntersection
import com.cephaliclabs.graphtouch.geometry.PageMm
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.geometry.Geometry
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Stateless still-frame rectification entry point shared with future CameraX analysis.
 *
 * Input may be 8-bit grayscale, BGR, or RGBA (Android Utils.bitmapToMat order). The
 * implementation converts it once to upright unmirrored CV_8UC1 grayscale, detects the four
 * Grid 01 ArUco markers, and fits an image-to-page homography with RANSAC in page-mm units:
 *
 * - source points: upright grayscale image pixels (origin top-left, +x right, +y down);
 * - destination points: page millimetres (origin top-left, +x right, +y down);
 * - RANSAC residual threshold and reprojection error checks are in page millimetres.
 *
 * No pose is cached between calls; every invocation re-detects and re-fits. On success the
 * caller owns [RectificationResult.Success.canonicalPage] and must release it.
 */
object StillFrameRectifier {
    private const val TOTAL_CORNERS = 16

    private data class Correspondence(
        val markerId: Int,
        val imagePoint: ImagePoint,
        val pagePoint: PageMm,
    )

    fun rectify(
        input: Mat,
        rotationDegrees: Int = 0,
        mirrorHorizontal: Boolean = false,
        config: RectificationConfig = RectificationConfig(),
        timingListener: ((RectificationTiming) -> Unit)? = null,
    ): RectificationResult {
        ensureOpenCvReady()?.let { failure ->
            return RectificationResult.Failure(failure)
        }

        val normalizedRotation = normalizeRotation(rotationDegrees)
            ?: return failure(
                RectificationFailure.InvalidInput(
                    "rotationDegrees must be 0, 90, 180, or 270 clockwise, got $rotationDegrees",
                ),
            )
        if (input.empty()) {
            return failure(RectificationFailure.InvalidInput("Input frame is empty"))
        }
        if (CvType.depth(input.type()) != CvType.CV_8U) {
            return failure(
                RectificationFailure.InvalidInput(
                    "Input frame must have 8-bit depth, got type ${input.type()}",
                ),
            )
        }
        if (input.channels() !in setOf(1, 3, 4)) {
            return failure(
                RectificationFailure.InvalidInput(
                    "Input frame must have 1, 3, or 4 channels, got ${input.channels()}",
                ),
            )
        }

        val ownedMats = ArrayList<Mat>()
        var pendingCanonical: Mat? = null
        val timingStartNanos = if (timingListener != null) System.nanoTime() else 0L
        var markerDetectionNanos = 0L

        try {
            val uprightGrayscale = UprightGrayscaleFrame.convert(
                input = input,
                rotationDegrees = normalizedRotation,
                mirrorHorizontal = mirrorHorizontal,
            )
            ownedMats.add(uprightGrayscale)

            val detectionStartNanos = if (timingListener != null) System.nanoTime() else 0L
            val rawDetections = Grid01MarkerDetector.detect(uprightGrayscale, ownedMats)
            if (timingListener != null) {
                markerDetectionNanos = System.nanoTime() - detectionStartNanos
            }
            val expectedDetections = rawDetections.filter { it.id in Grid01.MARKER_IDS }

            val countsById = expectedDetections.groupingBy { it.id }.eachCount()
            val duplicateIds = countsById.filterValues { it > 1 }.keys
            if (duplicateIds.isNotEmpty()) {
                return failure(RectificationFailure.DuplicateMarkerIds(duplicateIds))
            }

            val seenIds = expectedDetections.map { it.id }.toSet()
            val missingIds = Grid01.MARKER_IDS - seenIds
            if (missingIds.isNotEmpty()) {
                return failure(RectificationFailure.MissingMarkerIds(missingIds))
            }

            val markerById = expectedDetections.associateBy { it.id }
            val detectedMarkers = markerById.values
                .sortedBy { it.id }
                .map { DetectedMarker(it.id, it.cornersImage) }

            val correspondences = Grid01.MARKER_IDS.sorted().flatMap { markerId ->
                val marker = markerById.getValue(markerId)
                (0..3).map { cornerIndex ->
                    Correspondence(
                        markerId = markerId,
                        imagePoint = marker.cornersImage[cornerIndex],
                        pagePoint = Grid01.markerCorner(markerId, cornerIndex),
                    )
                }
            }
            check(correspondences.size == TOTAL_CORNERS)

            val sourcePoints = MatOfPoint2f(
                *correspondences.map { Point(it.imagePoint.x, it.imagePoint.y) }.toTypedArray(),
            )
            ownedMats.add(sourcePoints)
            val destinationPoints = MatOfPoint2f(
                *correspondences.map { Point(it.pagePoint.x, it.pagePoint.y) }.toTypedArray(),
            )
            ownedMats.add(destinationPoints)

            val inlierMask = Mat()
            ownedMats.add(inlierMask)
            val homographyMat = Geometry.findHomography(
                sourcePoints,
                destinationPoints,
                Geometry.RANSAC,
                config.ransacReprojectionThresholdMm,
                inlierMask,
            ) ?: return failure(
                RectificationFailure.HomographyEstimationFailed(
                    "findHomography returned null",
                ),
            )
            ownedMats.add(homographyMat)
            if (homographyMat.empty()) {
                return failure(
                    RectificationFailure.HomographyEstimationFailed(
                        "findHomography returned an empty matrix",
                    ),
                )
            }

            val homography = parseHomography(homographyMat)
                ?: return failure(
                    RectificationFailure.HomographyEstimationFailed(
                        "Homography matrix is not a finite 3x3 transform",
                    ),
                )
            val determinant = homography.determinant()
            if (!determinant.isFinite() || abs(determinant) < Homography3x3.DETERMINANT_EPSILON) {
                return failure(
                    RectificationFailure.DegenerateHomography(
                        "Homography determinant $determinant is near zero",
                    ),
                )
            }
            val inverse = homography.inverse()
                ?: return failure(
                    RectificationFailure.DegenerateHomography(
                        "Homography has no finite inverse",
                    ),
                )

            val inliers = readInlierMask(inlierMask, TOTAL_CORNERS)
                ?: return failure(
                    RectificationFailure.HomographyEstimationFailed(
                        "RANSAC inlier mask is missing or malformed",
                    ),
                )
            val inlierCountByMarker = Grid01.MARKER_IDS.sorted().associateWith { markerId ->
                correspondences.indices.count { index ->
                    correspondences[index].markerId == markerId && inliers[index]
                }
            }
            val totalInliers = inliers.count { it }
            if (inlierCountByMarker.values.any { it < config.minInliersPerMarker }) {
                return failure(
                    RectificationFailure.InsufficientInliers(
                        totalInliers = totalInliers,
                        inlierCountByMarker = inlierCountByMarker,
                        requiredPerMarker = config.minInliersPerMarker,
                    ),
                )
            }

            val errorsMm = DoubleArray(correspondences.size)
            for (index in correspondences.indices) {
                val correspondence = correspondences[index]
                val recovered = homography.mapImageToPageMm(correspondence.imagePoint)
                    ?: return failure(
                        RectificationFailure.HomographyEstimationFailed(
                            "Corner reprojection $index produced nonfinite page coordinates",
                        ),
                    )
                errorsMm[index] = hypot(
                    recovered.x - correspondence.pagePoint.x,
                    recovered.y - correspondence.pagePoint.y,
                )
            }
            val meanErrorMm = errorsMm.average()
            val maxErrorMm = errorsMm.maxOrNull() ?: 0.0
            if (maxErrorMm > config.maxReprojectionErrorMm) {
                return failure(
                    RectificationFailure.ReprojectionErrorTooHigh(
                        meanErrorMm = meanErrorMm,
                        maxErrorMm = maxErrorMm,
                        thresholdMm = config.maxReprojectionErrorMm,
                    ),
                )
            }

            for (marker in detectedMarkers) {
                val projectedCorners = marker.cornersImage.map { corner ->
                    homography.mapImageToPageMm(corner)
                        ?: return failure(
                            RectificationFailure.HomographyEstimationFailed(
                                "Winding projection failed for marker ${marker.id}",
                            ),
                        )
                }
                val signedAreaMm2 = signedPolygonAreaMm2(projectedCorners)
                if (!signedAreaMm2.isFinite() || signedAreaMm2 < config.minWindingAreaMm2) {
                    return failure(
                        RectificationFailure.InvalidWinding(
                            markerId = marker.id,
                            signedAreaMm2 = signedAreaMm2,
                            minimumAreaMm2 = config.minWindingAreaMm2,
                        ),
                    )
                }
            }

            val scaleValidation = validateProjectedScale(
                inverse = inverse,
                config = config,
            )
            if (scaleValidation is ScaleValidation.Failure) {
                return failure(scaleValidation.reason)
            }
            val scale = scaleValidation as ScaleValidation.Success

            val visibility = validateGridVisibility(
                inverse = inverse,
                imageWidthPx = uprightGrayscale.cols(),
                imageHeightPx = uprightGrayscale.rows(),
            )
            if (visibility != null) {
                return failure(visibility)
            }

            val canonical = Mat()
            pendingCanonical = canonical
            val transform = Mat(3, 3, CvType.CV_64FC1)
            ownedMats.add(transform)
            transform.put(0, 0, *CanonicalPage.imageToRasterMatrix(homography))
            Imgproc.warpPerspective(
                uprightGrayscale,
                canonical,
                transform,
                Size(CanonicalPage.WIDTH_PX.toDouble(), CanonicalPage.HEIGHT_PX.toDouble()),
                Imgproc.INTER_LINEAR,
                Core.BORDER_CONSTANT,
                Scalar(255.0),
            )
            if (canonical.empty() ||
                canonical.rows() != CanonicalPage.HEIGHT_PX ||
                canonical.cols() != CanonicalPage.WIDTH_PX ||
                canonical.channels() != 1
            ) {
                return failure(
                    RectificationFailure.ProcessingError(
                        "Warp produced unexpected canonical page: " +
                            "${canonical.rows()}x${canonical.cols()} channels=${canonical.channels()}",
                    ),
                )
            }

            val success = RectificationResult.Success(
                homographyImageToPage = homography,
                canonicalPage = canonical,
                detectedMarkers = detectedMarkers,
                inlierCountByMarker = inlierCountByMarker,
                meanReprojectionErrorMm = meanErrorMm,
                maxReprojectionErrorMm = maxErrorMm,
                projectedScalePxPerMmX = scale.pixelsPerMmX,
                projectedScalePxPerMmY = scale.pixelsPerMmY,
            )
            pendingCanonical = null
            return success
        } catch (error: Throwable) {
            return failure(
                RectificationFailure.ProcessingError(
                    "${error.javaClass.simpleName}: ${error.message ?: "no message"}",
                ),
            )
        } finally {
            for (index in ownedMats.indices.reversed()) {
                ownedMats[index].release()
            }
            pendingCanonical?.release()
            if (timingListener != null) {
                timingListener(
                    RectificationTiming(
                        totalNanos = System.nanoTime() - timingStartNanos,
                        markerDetectionNanos = markerDetectionNanos,
                    ),
                )
            }
        }
    }

    private fun failure(reason: RectificationFailure): RectificationResult =
        RectificationResult.Failure(reason)

    private fun ensureOpenCvReady(): RectificationFailure.OpenCvUnavailable? {
        val state = if (OpenCvRuntime.state is OpenCvState.Ready) {
            OpenCvRuntime.state
        } else {
            OpenCvRuntime.initialize()
        }
        return if (state is OpenCvState.Ready) {
            null
        } else {
            RectificationFailure.OpenCvUnavailable(state.accessibleMessage)
        }
    }

    private fun normalizeRotation(rotationDegrees: Int): Int? {
        val normalized = ((rotationDegrees % 360) + 360) % 360
        return when (normalized) {
            0, 90, 180, 270 -> normalized
            else -> null
        }
    }

    private fun parseHomography(mat: Mat): Homography3x3? {
        if (mat.rows() != 3 || mat.cols() != 3) return null
        val values = DoubleArray(9)
        for (row in 0..2) {
            for (col in 0..2) {
                val raw = mat.get(row, col)
                if (raw.isEmpty() || !raw[0].isFinite()) return null
                values[row * 3 + col] = raw[0]
            }
        }
        return Homography3x3.fromRowMajor(values)
    }

    private fun readInlierMask(mask: Mat, count: Int): BooleanArray? {
        if (mask.empty() || mask.total() < count.toLong()) return null
        val byRow = mask.rows() >= count
        return BooleanArray(count) { index ->
            val raw = if (byRow) {
                mask.get(index, 0)
            } else {
                mask.get(0, index)
            }
            raw.isNotEmpty() && raw[0] != 0.0
        }
    }

    private fun signedPolygonAreaMm2(points: List<PageMm>): Double {
        var sum = 0.0
        for (index in points.indices) {
            val current = points[index]
            val next = points[(index + 1) % points.size]
            sum += current.x * next.y - next.x * current.y
        }
        return sum / 2.0
    }

    private sealed interface ScaleValidation {
        data class Success(
            val pixelsPerMmX: Double,
            val pixelsPerMmY: Double,
        ) : ScaleValidation

        data class Failure(val reason: RectificationFailure) : ScaleValidation
    }

    private fun validateProjectedScale(
        inverse: Homography3x3,
        config: RectificationConfig,
    ): ScaleValidation {
        val centre = PageMm(Grid01.ORIGIN_X_MM, Grid01.ORIGIN_Y_MM)
        val centreImage = inverse.mapRawPoint(centre.x, centre.y)
        val plusXImage = inverse.mapRawPoint(centre.x + 1.0, centre.y)
        val plusYImage = inverse.mapRawPoint(centre.x, centre.y + 1.0)
        if (centreImage == null || plusXImage == null || plusYImage == null) {
            return ScaleValidation.Failure(
                RectificationFailure.InvalidProjectedScale(
                    pixelsPerMmX = Double.NaN,
                    pixelsPerMmY = Double.NaN,
                    aspectRatio = Double.NaN,
                    minPixelsPerMm = config.minPixelsPerMm,
                    maxPixelsPerMm = config.maxPixelsPerMm,
                    maxAspectRatio = config.maxScaleAspectRatio,
                ),
            )
        }

        val scaleX = hypot(plusXImage.x - centreImage.x, plusXImage.y - centreImage.y)
        val scaleY = hypot(plusYImage.x - centreImage.x, plusYImage.y - centreImage.y)
        val maxScale = max(scaleX, scaleY)
        val minScale = min(scaleX, scaleY)
        val aspect = if (minScale > 0.0 && minScale.isFinite()) {
            maxScale / minScale
        } else {
            Double.POSITIVE_INFINITY
        }
        val valid = scaleX.isFinite() &&
            scaleY.isFinite() &&
            scaleX in config.minPixelsPerMm..config.maxPixelsPerMm &&
            scaleY in config.minPixelsPerMm..config.maxPixelsPerMm &&
            aspect.isFinite() &&
            aspect <= config.maxScaleAspectRatio
        return if (valid) {
            ScaleValidation.Success(scaleX, scaleY)
        } else {
            ScaleValidation.Failure(
                RectificationFailure.InvalidProjectedScale(
                    pixelsPerMmX = scaleX,
                    pixelsPerMmY = scaleY,
                    aspectRatio = aspect,
                    minPixelsPerMm = config.minPixelsPerMm,
                    maxPixelsPerMm = config.maxPixelsPerMm,
                    maxAspectRatio = config.maxScaleAspectRatio,
                ),
            )
        }
    }

    private fun validateGridVisibility(
        inverse: Homography3x3,
        imageWidthPx: Int,
        imageHeightPx: Int,
    ): RectificationFailure.GridNotVisible? {
        val maxX = (imageWidthPx - 1).toDouble()
        val maxY = (imageHeightPx - 1).toDouble()
        var visible = 0
        var total = 0
        for (gx in Grid01.MIN_GX..Grid01.MAX_GX) {
            for (gy in Grid01.MIN_GY..Grid01.MAX_GY) {
                total++
                val page = GridIntersection(gx, gy).pageMm
                val image = inverse.mapRawPoint(page.x, page.y)
                if (image != null &&
                    image.x >= 0.0 &&
                    image.x <= maxX &&
                    image.y >= 0.0 &&
                    image.y <= maxY
                ) {
                    visible++
                }
            }
        }
        return if (visible == total) {
            null
        } else {
            RectificationFailure.GridNotVisible(visible, total)
        }
    }
}
