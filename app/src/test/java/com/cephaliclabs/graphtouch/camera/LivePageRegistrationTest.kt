package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.vision.CanonicalGrayPage
import com.cephaliclabs.graphtouch.vision.CanonicalPage
import com.cephaliclabs.graphtouch.vision.InkDetectionConfig
import com.cephaliclabs.graphtouch.vision.InkDetectionResult
import com.cephaliclabs.graphtouch.vision.InkDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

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
    fun subpixelJitterAlignsWithoutFalseInkMisregistration() {
        val base = gridPageForInk()
        val shifted = shiftPageBilinear(base, dx = 0.35, dy = -0.45)
        val result = LivePageRegistration.align(base, shifted, config)
        assertTrue(result.reliable)
        assertNotNull(result.alignedPage)
        assertTrue(
            "subpixel shift was (${result.subpixelShiftXPx}, ${result.subpixelShiftYPx})",
            abs(result.subpixelShiftXPx - 0.35) < 0.2,
        )
        assertTrue(
            "subpixel shift was (${result.subpixelShiftXPx}, ${result.subpixelShiftYPx})",
            abs(result.subpixelShiftYPx + 0.45) < 0.2,
        )

        val inkResult = InkDetector.detectNewInk(
            LivePageSmoothing.smooth(base),
            LivePageSmoothing.smooth(result.alignedPage!!),
            InkDetectionConfig(),
        )
        assertTrue(
            "Expected registered clear page but got $inkResult",
            inkResult is InkDetectionResult.NoNewInk,
        )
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

    private fun gridPageForInk(): CanonicalGrayPage {
        val pixels = ByteArray(width * height) { 0xFF.toByte() }
        fun set(x: Int, y: Int, value: Int) {
            if (x in 0 until width && y in 0 until height) {
                pixels[y * width + x] = value.toByte()
            }
        }
        for (x in 100..740 step 80) {
            for (y in 194..994) {
                set(x, y, 70)
                set(x + 1, y, 70)
            }
        }
        for (y in 194..994 step 80) {
            for (x in 100..740) {
                set(x, y, 70)
                set(x, y + 1, 70)
            }
        }
        return CanonicalGrayPage(pixels)
    }

    private fun shiftPageBilinear(
        page: CanonicalGrayPage,
        dx: Double,
        dy: Double,
    ): CanonicalGrayPage {
        val output = ByteArray(width * height)
        fun sample(x: Int, y: Int): Int =
            if (x in 0 until width && y in 0 until height) {
                page.pixels[y * width + x].toInt() and 0xFF
            } else {
                255
            }
        for (y in 0 until height) {
            val sy = y - dy
            val y0 = floor(sy).toInt()
            val fy = sy - y0
            for (x in 0 until width) {
                val sx = x - dx
                val x0 = floor(sx).toInt()
                val fx = sx - x0
                val top = sample(x0, y0) * (1.0 - fx) + sample(x0 + 1, y0) * fx
                val bottom = sample(x0, y0 + 1) * (1.0 - fx) + sample(x0 + 1, y0 + 1) * fx
                val value = top * (1.0 - fy) + bottom * fy
                output[y * width + x] = value.roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return CanonicalGrayPage(output)
    }
}
