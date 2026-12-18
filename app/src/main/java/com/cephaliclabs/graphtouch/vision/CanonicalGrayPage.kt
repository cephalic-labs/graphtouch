package com.cephaliclabs.graphtouch.vision

/**
 * Immutable canonical 840 x 1188 grayscale page (0 = black, 255 = white) at 4 px/mm.
 * Kept as a pure Kotlin buffer so ink detection has no Android/OpenCV dependency in tests
 * and can be reused by future CameraX analysis.
 */
class CanonicalGrayPage(pixels: ByteArray) {
    val width: Int = CanonicalPage.WIDTH_PX
    val height: Int = CanonicalPage.HEIGHT_PX
    val pixels: ByteArray = pixels.copyOf()

    init {
        require(this.pixels.size == width * height) {
            "CanonicalGrayPage must contain ${width * height} bytes, got ${this.pixels.size}"
        }
    }

    fun pixelAt(x: Int, y: Int): Int {
        require(x in 0 until width && y in 0 until height) {
            "Pixel ($x, $y) is outside ${width}x$height canonical page"
        }
        return pixels[y * width + x].toInt() and 0xFF
    }
}
