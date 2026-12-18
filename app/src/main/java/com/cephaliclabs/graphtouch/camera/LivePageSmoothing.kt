package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.vision.CanonicalGrayPage
import com.cephaliclabs.graphtouch.vision.CanonicalPage

/**
 * Live-only 3x3 binomial smoothing applied identically to baseline and candidate canonical
 * pages before ink comparison. This suppresses subpixel rectification/focus jitter along
 * thin printed grid lines while preserving 2-4 mm ink dots.
 */
object LivePageSmoothing {
    fun smooth(page: CanonicalGrayPage): CanonicalGrayPage {
        val width = CanonicalPage.WIDTH_PX
        val height = CanonicalPage.HEIGHT_PX
        val source = page.pixels
        val output = ByteArray(width * height)

        fun pixel(x: Int, y: Int): Int =
            source[y.coerceIn(0, height - 1) * width + x.coerceIn(0, width - 1)].toInt() and 0xFF

        for (y in 0 until height) {
            for (x in 0 until width) {
                val sum = 4 * pixel(x, y) +
                    2 * (pixel(x - 1, y) + pixel(x + 1, y) + pixel(x, y - 1) + pixel(x, y + 1)) +
                    pixel(x - 1, y - 1) + pixel(x + 1, y - 1) +
                    pixel(x - 1, y + 1) + pixel(x + 1, y + 1)
                output[y * width + x] = ((sum + 8) / 16).toByte()
            }
        }
        return CanonicalGrayPage(output)
    }
}
