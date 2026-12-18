package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.vision.ImagePoint
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Owned, bounded downsampled RGB frame copied from CameraX YUV_420_888 planes before the
 * ImageProxy is closed. Only the downsampled ROI is retained; no references to ImageProxy
 * buffers survive. Sample grid is in raw cropped orientation and includes rotation metadata
 * so coordinates can be mapped back to upright full-resolution camera pixels.
 */
class OwnedColorSampleFrame(
    val frameId: Long,
    val cameraTimestampNanos: Long,
    val arrivalElapsedNanos: Long,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val rotationDegrees: Int,
    val sampleStride: Int,
    val sampleColumns: Int,
    val sampleRows: Int,
    val rgbBytes: ByteArray,
) {
    init {
        require(sourceWidth > 0 && sourceHeight > 0) { "source dimensions must be positive" }
        require(rotationDegrees in setOf(0, 90, 180, 270)) {
            "rotationDegrees must be 0, 90, 180 or 270, got $rotationDegrees"
        }
        require(sampleStride >= 1) { "sampleStride must be >= 1" }
        require(sampleColumns > 0 && sampleRows > 0) { "sample dimensions must be positive" }
        require(rgbBytes.size == sampleColumns * sampleRows * 3) {
            "rgbBytes size ${rgbBytes.size} != ${sampleColumns * sampleRows * 3}"
        }
    }

    val uprightWidth: Int
        get() = if (rotationDegrees == 90 || rotationDegrees == 270) sourceHeight else sourceWidth

    val uprightHeight: Int
        get() = if (rotationDegrees == 90 || rotationDegrees == 270) sourceWidth else sourceHeight

    fun red(column: Int, row: Int): Int = channel(column, row, 0)

    fun green(column: Int, row: Int): Int = channel(column, row, 1)

    fun blue(column: Int, row: Int): Int = channel(column, row, 2)

    private fun channel(column: Int, row: Int, offset: Int): Int =
        rgbBytes[((row * sampleColumns + column) * 3) + offset].toInt() and 0xFF

    /** Maps a raw cropped-image point to upright full-resolution camera pixel coordinates. */
    fun rawToUpright(rawX: Double, rawY: Double): ImagePoint {
        val x = rawX.coerceIn(0.0, (sourceWidth - 1).toDouble())
        val y = rawY.coerceIn(0.0, (sourceHeight - 1).toDouble())
        return when (rotationDegrees) {
            0 -> ImagePoint(x, y)
            90 -> ImagePoint((sourceHeight - 1).toDouble() - y, x)
            180 -> ImagePoint((sourceWidth - 1).toDouble() - x, (sourceHeight - 1).toDouble() - y)
            270 -> ImagePoint(y, (sourceWidth - 1).toDouble() - x)
            else -> ImagePoint(x, y)
        }
    }

    fun sampleToUpright(column: Double, row: Double): ImagePoint =
        rawToUpright(column * sampleStride, row * sampleStride)
}

object YuvColorFrameCopier {
    const val DEFAULT_MAX_SAMPLE_DIMENSION = 320

    fun copyDownsampledFrame(
        frameId: Long,
        cameraTimestampNanos: Long,
        arrivalElapsedNanos: Long,
        yBuffer: ByteBuffer,
        yRowStride: Int,
        yPixelStride: Int,
        uBuffer: ByteBuffer,
        uRowStride: Int,
        uPixelStride: Int,
        vBuffer: ByteBuffer,
        vRowStride: Int,
        vPixelStride: Int,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        rotationDegrees: Int,
        maxSampleDimension: Int = DEFAULT_MAX_SAMPLE_DIMENSION,
    ): OwnedColorSampleFrame {
        require(cropWidth > 0 && cropHeight > 0) { "Crop size must be positive" }
        require(cropLeft >= 0 && cropTop >= 0) { "Crop offset must be non-negative" }
        require(rotationDegrees in setOf(0, 90, 180, 270)) {
            "rotationDegrees must be 0, 90, 180 or 270, got $rotationDegrees"
        }
        require(maxSampleDimension >= 2) { "maxSampleDimension must be >= 2" }
        require(yRowStride >= 1 && yPixelStride >= 1) { "Y strides must be positive" }
        require(uRowStride >= 1 && uPixelStride >= 1) { "U strides must be positive" }
        require(vRowStride >= 1 && vPixelStride >= 1) { "V strides must be positive" }

        val stride = maxOf(
            1,
            ceil(maxOf(cropWidth, cropHeight).toDouble() / maxSampleDimension).toInt(),
        )
        val columns = (cropWidth + stride - 1) / stride
        val rows = (cropHeight + stride - 1) / stride
        val rgb = ByteArray(columns * rows * 3)
        val yBase = yBuffer.position()
        val uBase = uBuffer.position()
        val vBase = vBuffer.position()
        val yLimit = yBuffer.limit()
        val uLimit = uBuffer.limit()
        val vLimit = vBuffer.limit()
        require(yBase <= yLimit && uBase <= uLimit && vBase <= vLimit) {
            "Plane buffer position must not exceed limit"
        }

        var out = 0
        for (row in 0 until rows) {
            val rawRow = row * stride
            val sourceRow = cropTop + rawRow
            val uvRow = sourceRow / 2
            for (column in 0 until columns) {
                val rawColumn = column * stride
                val sourceColumn = cropLeft + rawColumn
                val uvColumn = sourceColumn / 2
                val yIndex = yBase + sourceRow * yRowStride + sourceColumn * yPixelStride
                val uIndex = uBase + uvRow * uRowStride + uvColumn * uPixelStride
                val vIndex = vBase + uvRow * vRowStride + uvColumn * vPixelStride
                require(yIndex < yLimit) {
                    "Y-plane index ${yIndex - yBase} outside buffer limit $yLimit"
                }
                require(uIndex < uLimit) {
                    "U-plane index ${uIndex - uBase} outside buffer limit $uLimit"
                }
                require(vIndex < vLimit) {
                    "V-plane index ${vIndex - vBase} outside buffer limit $vLimit"
                }
                val y = yBuffer.get(yIndex).toInt() and 0xFF
                val u = uBuffer.get(uIndex).toInt() and 0xFF
                val v = vBuffer.get(vIndex).toInt() and 0xFF
                val (red, green, blue) = yuvToRgb(y, u, v)
                rgb[out++] = red.toByte()
                rgb[out++] = green.toByte()
                rgb[out++] = blue.toByte()
            }
        }
        return OwnedColorSampleFrame(
            frameId = frameId,
            cameraTimestampNanos = cameraTimestampNanos,
            arrivalElapsedNanos = arrivalElapsedNanos,
            sourceWidth = cropWidth,
            sourceHeight = cropHeight,
            rotationDegrees = rotationDegrees,
            sampleStride = stride,
            sampleColumns = columns,
            sampleRows = rows,
            rgbBytes = rgb,
        )
    }

    private data class Rgb(val red: Int, val green: Int, val blue: Int)

    private fun yuvToRgb(y: Int, u: Int, v: Int): Rgb {
        val yScaled = ((y - 16) * 1.1643835616).coerceAtLeast(0.0)
        val uf = u - 128.0
        val vf = v - 128.0
        val red = (yScaled + 1.5960267857 * vf).roundToInt().coerceIn(0, 255)
        val green = (yScaled - 0.3917622901 * uf - 0.8129676472 * vf)
            .roundToInt()
            .coerceIn(0, 255)
        val blue = (yScaled + 2.0172321429 * uf).roundToInt().coerceIn(0, 255)
        return Rgb(red, green, blue)
    }
}
