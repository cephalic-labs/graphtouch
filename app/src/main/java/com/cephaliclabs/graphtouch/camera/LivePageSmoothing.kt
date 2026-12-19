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
        val previousColumn = IntArray(width) { if (it > 0) it - 1 else 0 }
        val nextColumn = IntArray(width) { if (it < width - 1) it + 1 else width - 1 }
        for (y in 0 until height) {
            val previousRow = (if (y > 0) y - 1 else 0) * width
            val currentRow = y * width
            val nextRow = (if (y < height - 1) y + 1 else height - 1) * width
            for (x in 0 until width) {
                val previousX = previousColumn[x]
                val nextX = nextColumn[x]
                val sum = 4 * (source[currentRow + x].toInt() and 0xFF) +
                    2 * (
                        (source[currentRow + previousX].toInt() and 0xFF) +
                            (source[currentRow + nextX].toInt() and 0xFF) +
                            (source[previousRow + x].toInt() and 0xFF) +
                            (source[nextRow + x].toInt() and 0xFF)
                        ) +
                    (source[previousRow + previousX].toInt() and 0xFF) +
                    (source[previousRow + nextX].toInt() and 0xFF) +
                    (source[nextRow + previousX].toInt() and 0xFF) +
                    (source[nextRow + nextX].toInt() and 0xFF)
                output[currentRow + x] = ((sum + 8) / 16).toByte()
            }
        }
        return CanonicalGrayPage(output)
    }
}
