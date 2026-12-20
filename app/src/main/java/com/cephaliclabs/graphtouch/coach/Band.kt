package com.cephaliclabs.graphtouch.coach

import com.cephaliclabs.graphtouch.vision.ImagePoint
import java.nio.ByteBuffer

internal data class Band(val position: ImagePoint? = null, val ambiguous: Boolean = false)

/** Read YUV chroma directly; reuse one small connected-component workspace. */
internal class BandReader(private val w: Int, private val h: Int) {
    private val mask = BooleanArray(w * h)
    private val strong = BooleanArray(w * h)
    private val queue = IntArray(w * h)

    fun read(u: ByteBuffer, us: Int, up: Int, v: ByteBuffer, vs: Int, vp: Int, rotation: Int): Band {
        val u0 = u.position()
        val v0 = v.position()
        for (y in 0 until h) for (x in 0 until w) {
            val cb = u.get(u0 + y * us + x * up).toInt() and 255
            val cr = v.get(v0 + y * vs + x * vp).toInt() and 255
            val i = y * w + x
            strong[i] = cb < 125 && cr < 105 && cb + cr < 212
            // Muted olive tape has little red chroma contrast. Use both green-minus-red
            // and green-minus-blue from the YUV conversion, independent of exposure.
            val blue = 128 - cb
            val red = 128 - cr
            mask[i] = strong[i] || (blue + 6 * red >= 21 && 3 * blue + red >= 34)
        }
        var result: ImagePoint? = null
        for (start in mask.indices) {
            if (!mask[start]) continue
            mask[start] = false
            queue[0] = start
            var n = 1
            var head = 0
            var sx = 0.0
            var sy = 0.0
            var left = w
            var right = 0
            var top = h
            var bottom = 0
            var saturated = 0
            while (head < n) {
                val i = queue[head++]
                if (strong[i]) saturated++
                val x = i % w
                val y = i / w
                sx += x
                sy += y
                left = minOf(left, x)
                right = maxOf(right, x)
                top = minOf(top, y)
                bottom = maxOf(bottom, y)
                for (row in maxOf(0, y - 1)..minOf(h - 1, y + 1)) {
                    for (col in maxOf(0, x - 1)..minOf(w - 1, x + 1)) {
                        val j = row * w + col
                        if (mask[j]) {
                            mask[j] = false
                            queue[n++] = j
                        }
                    }
                }
            }
            if (n < 6) continue
            if (saturated < 3 && (n < 14 || right - left < 2 || bottom - top < 2 ||
                    n * 4 < (right - left + 1) * (bottom - top + 1))) continue
            if (result != null || n > w * h / 100 || maxOf(right - left, bottom - top) > 32 ||
                left == 0 || top == 0 || right == w - 1 || bottom == h - 1
            ) return Band(ambiguous = true)
            val x = 2 * sx / n + .5
            val y = 2 * sy / n + .5
            result = when (rotation) {
                90 -> ImagePoint(2 * h - 1 - y, x)
                180 -> ImagePoint(2 * w - 1 - x, 2 * h - 1 - y)
                270 -> ImagePoint(y, 2 * w - 1 - x)
                else -> ImagePoint(x, y)
            }
        }
        return Band(result)
    }
}
