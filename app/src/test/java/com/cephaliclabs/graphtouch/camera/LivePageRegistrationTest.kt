package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.vision.CanonicalGrayPage
import com.cephaliclabs.graphtouch.vision.CanonicalPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePageRegistrationTest {
    private val width = CanonicalPage.WIDTH_PX
    private val height = CanonicalPage.HEIGHT_PX
    private val config = LiveFrameInspectionConfig(maxAlignmentShiftPx = 3)

    @Test
    fun alignsSmallWholePixelShiftAndRejectsLargerShift() {
        val base = gridPage()
        val shifted = shiftPage(base, dx = 2, dy = -1)
        val result = LivePageRegistration.align(base, shifted, config)
        assertTrue(result.reliable)
        assertEquals(2, result.shiftXPx)
        assertEquals(-1, result.shiftYPx)
        assertNotNull(result.alignedPage)
        val aligned = result.alignedPage!!
        assertEquals(0.0, LiveFrameInspector.frameChangedFraction(base, aligned, config), 1e-12)
        assertTrue(result.correlationX > 0.9)
        assertTrue(result.correlationY > 0.9)

        val tooFar = shiftPage(base, dx = 5, dy = 0)
        val failed = LivePageRegistration.align(base, tooFar, config)
        assertFalse(failed.reliable)
    }

    @Test
    fun mispatternedPageFailsRegistrationReliably() {
        val base = gridPage()
        val other = gridPage(lineOffsetPx = 40)
        val result = LivePageRegistration.align(base, other, config)
        assertFalse(result.reliable)
        assertFalse(result.alignedPage != null)
    }

    private fun gridPage(lineOffsetPx: Int = 0): CanonicalGrayPage {
        val pixels = ByteArray(width * height) { 0xFF.toByte() }
        fun set(x: Int, y: Int, value: Int) {
            if (x in 0 until width && y in 0 until height) {
                pixels[y * width + x] = value.toByte()
            }
        }
        for (x in 100..740 step 80) {
            val sx = x + lineOffsetPx
            for (y in 194..994) set(sx, y, 180)
        }
        for (y in 194..994 step 80) {
            val sy = y + lineOffsetPx
            for (x in 100..740) set(x, sy, 180)
        }
        return CanonicalGrayPage(pixels)
    }

    private fun shiftPage(page: CanonicalGrayPage, dx: Int, dy: Int): CanonicalGrayPage {
        val output = ByteArray(width * height) { 0xFF.toByte() }
        for (y in 0 until height) {
            val sy = y - dy
            if (sy !in 0 until height) continue
            for (x in 0 until width) {
                val sx = x - dx
                if (sx !in 0 until width) continue
                output[y * width + x] = page.pixels[sy * width + sx]
            }
        }
        return CanonicalGrayPage(output)
    }
}
