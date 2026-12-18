package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.vision.CanonicalGrayPage
import com.cephaliclabs.graphtouch.vision.CanonicalPage
import com.cephaliclabs.graphtouch.vision.InkDetector
import com.cephaliclabs.graphtouch.vision.InkDetectionResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.floor

class LiveFrameInspectionTest {
    private val width = CanonicalPage.WIDTH_PX
    private val height = CanonicalPage.HEIGHT_PX

    @Test
    fun inspectsPageQualityAndDetectsLargeForeground() {
        val clean = pageWithGrid()
        val inspection = LiveFrameInspector.inspect(clean, LiveFrameInspectionConfig())
        assertTrue(inspection.meanGray > 200.0)
        assertTrue(inspection.sharpnessLaplacianGray > 0.75)
        assertTrue(inspection.foregroundFraction < 0.10)

        val covered = pageWithGrid()
        val pixels = covered.pixels.copyOf()
        for (y in 300 until 520) {
            for (x in 200 until 500) {
                pixels[y * width + x] = 60
            }
        }
        val coveredInspection = LiveFrameInspector.inspect(
            CanonicalGrayPage(pixels),
            LiveFrameInspectionConfig(),
        )
        assertTrue(coveredInspection.foregroundFraction > 0.10)
    }

    @Test
    fun frameChangedFractionIsZeroForIdenticalPagesAndDetectsMovedChange() {
        val base = pageWithGrid()
        val config = LiveFrameInspectionConfig(maxMotionFraction = 0.03)
        assertEquals(0.0, LiveFrameInspector.frameChangedFraction(base, base, config), 1e-12)

        val pixels = base.pixels.copyOf()
        for (y in 250 until 470) {
            for (x in 200 until 420) {
                pixels[y * width + x] = 0
            }
        }
        val changed = CanonicalGrayPage(pixels)
        assertTrue(LiveFrameInspector.frameChangedFraction(base, changed, config) > 0.03)
    }

    @Test
    fun smoothingSuppressesSubpixelJitterFalseChangesWhileKeepingDotsVisible() {
        val base = pageWithGrid()
        val jittered = subpixelShift(base, dx = 0.45, dy = -0.35)

        // Without smoothing, subpixel grid-line jitter can look like change; smoothing removes it.
        val smoothedBase = LivePageSmoothing.smooth(base)
        val smoothedJitter = LivePageSmoothing.smooth(jittered)
        val cleanResult = InkDetector.detectNewInk(smoothedBase, smoothedJitter)
        assertTrue(
            "Smoothed jitter should be NoNewInk, got $cleanResult",
            cleanResult is InkDetectionResult.NoNewInk,
        )

        // A real 3 mm dot remains detectable after smoothing.
        val pixels = base.pixels.copyOf()
        val cx = (85.0 * CanonicalPage.PX_PER_MM).toInt()
        val cy = (68.5 * CanonicalPage.PX_PER_MM).toInt()
        val radius = 6
        for (dy in -radius..radius) {
            for (dx in -radius..radius) {
                if (dx * dx + dy * dy <= radius * radius) {
                    pixels[(cy + dy) * width + (cx + dx)] = 0
                }
            }
        }
        val withDot = CanonicalGrayPage(pixels)
        val dotResult = InkDetector.detectNewInk(smoothedBase, LivePageSmoothing.smooth(withDot))
        assertTrue(
            "Smoothed 3 mm dot should be OneDot, got $dotResult",
            dotResult is InkDetectionResult.OneDot,
        )
    }

    private fun subpixelShift(page: CanonicalGrayPage, dx: Double, dy: Double): CanonicalGrayPage {
        val output = ByteArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val sx = x - dx
                val sy = y - dy
                val x0 = floor(sx).toInt()
                val y0 = floor(sy).toInt()
                val fx = sx - x0
                val fy = sy - y0
                fun p(px: Int, py: Int): Double =
                    if (px in 0 until width && py in 0 until height) {
                        (page.pixels[py * width + px].toInt() and 0xFF).toDouble()
                    } else {
                        255.0
                    }
                val value = p(x0, y0) * (1 - fx) * (1 - fy) +
                    p(x0 + 1, y0) * fx * (1 - fy) +
                    p(x0, y0 + 1) * (1 - fx) * fy +
                    p(x0 + 1, y0 + 1) * fx * fy
                output[y * width + x] = value.toInt().coerceIn(0, 255).toByte()
            }
        }
        return CanonicalGrayPage(output)
    }

    private fun pageWithGrid(): CanonicalGrayPage {
        val pixels = ByteArray(width * height) { 0xFF.toByte() }
        fun set(x: Int, y: Int, value: Int) {
            if (x in 0 until width && y in 0 until height) {
                pixels[y * width + x] = value.toByte()
            }
        }
        for (x in 100..740 step 80) {
            for (y in 194..994) set(x, y, 180)
        }
        for (y in 194..994 step 80) {
            for (x in 100..740) set(x, y, 180)
        }
        return CanonicalGrayPage(pixels)
    }
}
