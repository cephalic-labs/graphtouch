package com.cephaliclabs.graphtouch.vision

import com.cephaliclabs.graphtouch.geometry.PageMm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CanonicalHomographyTest {
    private companion object {
        private const val EPS = 1e-9
    }

    @Test
    fun canonicalPageIsEightFortyByElevenEightyEightAtFourPixelsPerMillimetre() {
        assertEquals(4.0, CanonicalPage.PX_PER_MM, 0.0)
        assertEquals(840, CanonicalPage.WIDTH_PX)
        assertEquals(1188, CanonicalPage.HEIGHT_PX)

        val originRaster = CanonicalPage.pageMmToRaster(PageMm(105.0, 148.5))
        assertEquals(420.0, originRaster.x, EPS)
        assertEquals(594.0, originRaster.y, EPS)

        val roundTrip = CanonicalPage.rasterToPageMm(originRaster)
        assertEquals(105.0, roundTrip.x, EPS)
        assertEquals(148.5, roundTrip.y, EPS)
    }

    @Test
    fun homographyMapsImagePixelsToPageMmAndInverts() {
        // Simple image-pixel to page-mm mapping: scale 0.5 mm/px with offset (10, 20) mm.
        val homography = Homography3x3(
            m00 = 0.5, m01 = 0.0, m02 = 10.0,
            m10 = 0.0, m11 = 0.5, m12 = 20.0,
            m20 = 0.0, m21 = 0.0, m22 = 1.0,
        )
        val page = homography.mapImageToPageMm(ImagePoint(100.0, 200.0))
        assertNotNull(page)
        page!!
        assertEquals(60.0, page.x, EPS)
        assertEquals(120.0, page.y, EPS)

        val image = homography.mapPageMmToImage(PageMm(60.0, 120.0))
        assertNotNull(image)
        image!!
        assertEquals(100.0, image.x, EPS)
        assertEquals(200.0, image.y, EPS)

        val inverse = homography.inverse()
        assertNotNull(inverse)
        assertEquals(2.0, inverse!!.m00, EPS)
        assertEquals(2.0, inverse.m11, EPS)
        assertEquals(-20.0, inverse.m02, EPS)
        assertEquals(-40.0, inverse.m12, EPS)
    }

    @Test
    fun canonicalRasterMatrixComposesPageScaleWithHomography() {
        val homography = Homography3x3(
            m00 = 0.5, m01 = 0.0, m02 = 10.0,
            m10 = 0.0, m11 = 0.5, m12 = 20.0,
            m20 = 0.0, m21 = 0.0, m22 = 1.0,
        )
        val matrix = CanonicalPage.imageToRasterMatrix(homography)
        // 100 px -> 60 mm -> 240 raster px; 200 px -> 120 mm -> 480 raster px.
        assertEquals(2.0, matrix[0], EPS)
        assertEquals(40.0, matrix[2], EPS)
        assertEquals(2.0, matrix[4], EPS)
        assertEquals(80.0, matrix[5], EPS)
        assertEquals(1.0, matrix[8], EPS)
    }

    @Test
    fun singularHomographyHasNoInverseOrProjection() {
        val singular = Homography3x3(
            m00 = 1.0, m01 = 2.0, m02 = 3.0,
            m10 = 2.0, m11 = 4.0, m12 = 6.0,
            m20 = 0.0, m21 = 0.0, m22 = 1.0,
        )
        assertNull(singular.inverse())
        assertNull(singular.mapPageMmToImage(PageMm(10.0, 10.0)))
    }

    @Test
    fun inverseReturnsNullRatherThanThrowingWhenComponentsOverflow() {
        val large = 1e154
        val tiny = 2e-320
        val overflowInverse = Homography3x3(
            m00 = large, m01 = 0.0, m02 = 0.0,
            m10 = 0.0, m11 = large, m12 = 0.0,
            m20 = 0.0, m21 = 0.0, m22 = tiny,
        )
        assertTrue(overflowInverse.determinant() >= Homography3x3.DETERMINANT_EPSILON)
        assertNull(overflowInverse.inverse())
        assertNull(overflowInverse.mapPageMmToImage(PageMm(10.0, 10.0)))
    }
}
