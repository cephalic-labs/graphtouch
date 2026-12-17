package com.cephaliclabs.graphtouch.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.cephaliclabs.graphtouch.geometry.Grid01
import com.cephaliclabs.graphtouch.geometry.GridIntersection
import com.cephaliclabs.graphtouch.geometry.PageMm
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.geometry.Geometry
import org.opencv.imgproc.Imgproc
import org.opencv.objdetect.ArucoDetector
import org.opencv.objdetect.DetectorParameters
import org.opencv.objdetect.Objdetect
import org.opencv.objdetect.RefineParameters
import kotlin.math.hypot

internal object RectificationFixtures {
    const val TAG = "GraphTouchRectify"
    const val FIXTURE_DPI = 200.0
    const val PIXELS_PER_MM = FIXTURE_DPI / 25.4
    const val WORKSHEET_ASSET = "fixtures/worksheet_200dpi.png"

    enum class Rotation(val degreesClockwise: Int) {
        R0(0),
        R90(90),
        R180(180),
        R270(270),
    }

    data class PerspectiveFixture(
        val mat: Mat,
        val pageMmToImage: (PageMm) -> ImagePoint,
    )

    fun loadBaseMat(context: Context): Mat {
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = context.assets.open(WORKSHEET_ASSET).use { input ->
            BitmapFactory.decodeStream(input, null, options)
        } ?: error("Could not decode $WORKSHEET_ASSET")
        val mat = Mat()
        try {
            Utils.bitmapToMat(bitmap, mat)
        } finally {
            bitmap.recycle()
        }
        return mat
    }

    fun whiteScalar(channels: Int): Scalar =
        when (channels) {
            1 -> Scalar(255.0)
            3 -> Scalar(255.0, 255.0, 255.0)
            4 -> Scalar(255.0, 255.0, 255.0, 255.0)
            else -> error("Unsupported fixture channel count $channels")
        }

    fun rotateMat(
        base: Mat,
        rotation: Rotation,
        owned: MutableList<Mat>,
    ): Mat {
        if (rotation == Rotation.R0) {
            return base.clone().also(owned::add)
        }
        val code = when (rotation) {
            Rotation.R90 -> Core.ROTATE_90_CLOCKWISE
            Rotation.R180 -> Core.ROTATE_180
            Rotation.R270 -> Core.ROTATE_90_COUNTERCLOCKWISE
            Rotation.R0 -> error("Handled above")
        }
        val rotated = Mat()
        Core.rotate(base, rotated, code)
        owned.add(rotated)
        return rotated
    }

    fun flipHorizontal(base: Mat, owned: MutableList<Mat>): Mat {
        val flipped = Mat()
        Core.flip(base, flipped, 1)
        owned.add(flipped)
        return flipped
    }

    fun rotateCounterClockwise90(base: Mat, owned: MutableList<Mat>): Mat {
        val rotated = Mat()
        Core.rotate(base, rotated, Core.ROTATE_90_COUNTERCLOCKWISE)
        owned.add(rotated)
        return rotated
    }

    fun basePageToImage(page: PageMm): ImagePoint =
        ImagePoint(page.x * PIXELS_PER_MM, page.y * PIXELS_PER_MM)

    /**
     * Independent test ground-truth transform for rotated fixtures. Uses pixel-index rotation
     * math, not the OpenCV homography estimated by the code under test.
     */
    fun rotatedPageToImage(
        page: PageMm,
        rotation: Rotation,
        baseWidthPx: Int,
        baseHeightPx: Int,
    ): ImagePoint {
        val base = basePageToImage(page)
        return when (rotation) {
            Rotation.R0 -> base
            Rotation.R90 -> ImagePoint(baseHeightPx - 1.0 - base.y, base.x)
            Rotation.R180 -> ImagePoint(
                baseWidthPx - 1.0 - base.x,
                baseHeightPx - 1.0 - base.y,
            )
            Rotation.R270 -> ImagePoint(base.y, baseWidthPx - 1.0 - base.x)
        }
    }

    fun removeMarker(
        base: Mat,
        markerId: Int,
        owned: MutableList<Mat>,
    ): Mat {
        val out = base.clone().also(owned::add)
        val centre = Grid01.markerCentre(markerId)
        val paddingMm = 3.0
        val x0 = ((centre.x - Grid01.MARKER_HALF_SIZE_MM - paddingMm) * PIXELS_PER_MM)
            .toInt()
            .coerceIn(0, out.cols() - 1)
        val y0 = ((centre.y - Grid01.MARKER_HALF_SIZE_MM - paddingMm) * PIXELS_PER_MM)
            .toInt()
            .coerceIn(0, out.rows() - 1)
        val x1 = ((centre.x + Grid01.MARKER_HALF_SIZE_MM + paddingMm) * PIXELS_PER_MM)
            .toInt()
            .coerceIn(0, out.cols() - 1)
        val y1 = ((centre.y + Grid01.MARKER_HALF_SIZE_MM + paddingMm) * PIXELS_PER_MM)
            .toInt()
            .coerceIn(0, out.rows() - 1)
        Imgproc.rectangle(
            out,
            Point(x0.toDouble(), y0.toDouble()),
            Point(x1.toDouble(), y1.toDouble()),
            whiteScalar(out.channels()),
            Imgproc.FILLED,
        )
        return out
    }

    fun duplicateMarker(
        base: Mat,
        markerId: Int,
        owned: MutableList<Mat>,
    ): Mat {
        val out = base.clone().also(owned::add)
        val centre = Grid01.markerCentre(markerId)
        val halfMm = Grid01.MARKER_HALF_SIZE_MM + 5.0
        val srcX0 = ((centre.x - halfMm) * PIXELS_PER_MM).toInt().coerceIn(0, base.cols() - 1)
        val srcY0 = ((centre.y - halfMm) * PIXELS_PER_MM).toInt().coerceIn(0, base.rows() - 1)
        val srcX1 = ((centre.x + halfMm) * PIXELS_PER_MM).toInt().coerceIn(0, base.cols() - 1)
        val srcY1 = ((centre.y + halfMm) * PIXELS_PER_MM).toInt().coerceIn(0, base.rows() - 1)
        val width = srcX1 - srcX0
        val height = srcY1 - srcY0

        val dstX0 = (70.0 * PIXELS_PER_MM).toInt().coerceIn(0, out.cols() - width - 1)
        val dstY0 = (185.0 * PIXELS_PER_MM).toInt().coerceIn(0, out.rows() - height - 1)

        val sourceRegion = base.submat(Rect(srcX0, srcY0, width, height))
        val destinationRegion = out.submat(Rect(dstX0, dstY0, width, height))
        try {
            sourceRegion.copyTo(destinationRegion)
        } finally {
            sourceRegion.release()
            destinationRegion.release()
        }
        return out
    }

    fun perspectiveSkewFixture(
        base: Mat,
        owned: MutableList<Mat>,
    ): PerspectiveFixture {
        val baseWidth = base.cols()
        val baseHeight = base.rows()
        val canvasWidth = baseWidth + 360
        val canvasHeight = baseHeight + 360

        val sourceCorners = MatOfPoint2f(
            Point(0.0, 0.0),
            Point(baseWidth.toDouble(), 0.0),
            Point(baseWidth.toDouble(), baseHeight.toDouble()),
            Point(0.0, baseHeight.toDouble()),
        ).also(owned::add)
        val destinationCorners = MatOfPoint2f(
            Point(240.0, 190.0),
            Point(canvasWidth - 70.0, 110.0),
            Point(canvasWidth - 40.0, canvasHeight - 160.0),
            Point(110.0, canvasHeight - 90.0),
        ).also(owned::add)
        val transform = Geometry.getPerspectiveTransform(sourceCorners, destinationCorners)
            .also(owned::add)
        val out = Mat(
            canvasHeight,
            canvasWidth,
            base.type(),
            whiteScalar(base.channels()),
        ).also(owned::add)
        Imgproc.warpPerspective(
            base,
            out,
            transform,
            Size(canvasWidth.toDouble(), canvasHeight.toDouble()),
            Imgproc.INTER_LINEAR,
            Core.BORDER_CONSTANT,
            whiteScalar(base.channels()),
        )

        val m = DoubleArray(9)
        for (row in 0..2) {
            for (col in 0..2) {
                m[row * 3 + col] = transform.get(row, col)[0]
            }
        }
        val pageToImage: (PageMm) -> ImagePoint = { page ->
            val basePoint = basePageToImage(page)
            val w = m[6] * basePoint.x + m[7] * basePoint.y + m[8]
            ImagePoint(
                x = (m[0] * basePoint.x + m[1] * basePoint.y + m[2]) / w,
                y = (m[3] * basePoint.x + m[4] * basePoint.y + m[5]) / w,
            )
        }
        return PerspectiveFixture(mat = out, pageMmToImage = pageToImage)
    }

    fun knownPagePoints(): List<PageMm> = buildList {
        for (gx in Grid01.MIN_GX..Grid01.MAX_GX) {
            for (gy in Grid01.MIN_GY..Grid01.MAX_GY) {
                add(GridIntersection(gx, gy).pageMm)
            }
        }
        for (markerId in Grid01.MARKER_IDS.sorted()) {
            add(Grid01.markerCentre(markerId))
            for (cornerIndex in 0..3) {
                add(Grid01.markerCorner(markerId, cornerIndex))
            }
        }
    }

    /**
     * Maps known page points to input-image positions using an independent fixture transform,
     * then measures how far the recovered homography moves them back in page millimetres.
     */
    fun maxRecoveryErrorMm(
        recovered: Homography3x3,
        pageToImage: (PageMm) -> ImagePoint,
    ): Double {
        var maxError = 0.0
        for (expected in knownPagePoints()) {
            val imagePoint = pageToImage(expected)
            val actual = recovered.mapImageToPageMm(imagePoint)
                ?: error("Recovered homography returned nonfinite page point for $expected")
            val error = hypot(actual.x - expected.x, actual.y - expected.y)
            maxError = maxOf(maxError, error)
        }
        return maxError
    }

    fun grayscaleMatToBitmap(gray: Mat): Bitmap {
        val bitmap = Bitmap.createBitmap(gray.cols(), gray.rows(), Bitmap.Config.ARGB_8888)
        val rgba = Mat()
        try {
            Imgproc.cvtColor(gray, rgba, Imgproc.COLOR_GRAY2RGBA)
            Utils.matToBitmap(rgba, bitmap)
        } finally {
            rgba.release()
        }
        return bitmap
    }

    /**
     * Detects markers in the canonical rectified page and compares decoded corner positions
     * to Grid 01's known canonical raster corners. Returns +infinity if any ID is missing.
     */
    fun canonicalMarkerCornerMaxErrorMm(canonicalPage: Mat): Double {
        val dictionary = Objdetect.getPredefinedDictionary(Objdetect.DICT_4X4_50)
        val detector = ArucoDetector(dictionary, DetectorParameters(), RefineParameters())
        val cornerMats = ArrayList<Mat>()
        val rejected = ArrayList<Mat>()
        val idsMat = Mat()
        try {
            detector.detectMarkers(canonicalPage, cornerMats, idsMat, rejected)
            val count = idsMat.total().toInt()
            if (count == 0) return Double.POSITIVE_INFINITY
            val byRow = idsMat.rows() == count
            val detected = HashMap<Int, List<ImagePoint>>()
            for (index in 0 until count) {
                val rawId = if (byRow) idsMat.get(index, 0) else idsMat.get(0, index)
                val id = rawId[0].toInt()
                if (id !in Grid01.MARKER_IDS) continue
                val cornerMat = cornerMats[index]
                val corners = (0 until 4).map { cornerIndex ->
                    val raw = if (cornerMat.rows() == 1) {
                        cornerMat.get(0, cornerIndex)
                    } else {
                        cornerMat.get(cornerIndex, 0)
                    }
                    ImagePoint(raw[0], raw[1])
                }
                detected[id] = corners
            }
            if (detected.keys != Grid01.MARKER_IDS) return Double.POSITIVE_INFINITY
            var maxErrorMm = 0.0
            for (id in Grid01.MARKER_IDS.sorted()) {
                val corners = detected.getValue(id)
                for (cornerIndex in 0..3) {
                    val expectedRaster = CanonicalPage.pageMmToRaster(
                        Grid01.markerCorner(id, cornerIndex),
                    )
                    val actual = corners[cornerIndex]
                    val errorPx = hypot(actual.x - expectedRaster.x, actual.y - expectedRaster.y)
                    maxErrorMm = maxOf(maxErrorMm, errorPx / CanonicalPage.PX_PER_MM)
                }
            }
            return maxErrorMm
        } finally {
            cornerMats.forEach { it.release() }
            rejected.forEach { it.release() }
            idsMat.release()
        }
    }
}
