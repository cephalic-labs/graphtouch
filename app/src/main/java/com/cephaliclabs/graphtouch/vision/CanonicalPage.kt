package com.cephaliclabs.graphtouch.vision

import com.cephaliclabs.graphtouch.geometry.Grid01
import com.cephaliclabs.graphtouch.geometry.PageMm
import kotlin.math.roundToInt

data class RasterPoint(val x: Double, val y: Double) {
    init {
        require(x.isFinite() && y.isFinite()) {
            "RasterPoint coordinates must be finite: ($x, $y)"
        }
    }
}

/**
 * Canonical rectified page definition: A4 at exactly 4 px/mm, giving 840 x 1188 pixels.
 *
 * This object is the single definition of page-mm to raster conversion. All warping,
 * overlays, tests, and later scoring code must use these helpers rather than duplicating
 * the scale factor.
 */
object CanonicalPage {
    const val PX_PER_MM = 4.0
    val WIDTH_PX: Int = (Grid01.SHEET_WIDTH_MM * PX_PER_MM).roundToInt()
    val HEIGHT_PX: Int = (Grid01.SHEET_HEIGHT_MM * PX_PER_MM).roundToInt()

    fun pageMmToRaster(page: PageMm): RasterPoint =
        RasterPoint(page.x * PX_PER_MM, page.y * PX_PER_MM)

    fun rasterToPageMm(point: RasterPoint): PageMm =
        PageMm(point.x / PX_PER_MM, point.y / PX_PER_MM)

    /**
     * Composes an image-pixel -> page-mm homography with the canonical page-mm -> raster
     * scale. Returns row-major 3x3 matrix values for OpenCV.
     */
    fun imageToRasterMatrix(imageToPage: Homography3x3): DoubleArray {
        val scale = PX_PER_MM
        return doubleArrayOf(
            scale * imageToPage.m00,
            scale * imageToPage.m01,
            scale * imageToPage.m02,
            scale * imageToPage.m10,
            scale * imageToPage.m11,
            scale * imageToPage.m12,
            imageToPage.m20,
            imageToPage.m21,
            imageToPage.m22,
        )
    }
}
