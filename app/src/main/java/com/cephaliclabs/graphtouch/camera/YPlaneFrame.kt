package com.cephaliclabs.graphtouch.camera

import java.nio.ByteBuffer

/**
 * Owned copy of one CameraX Y-plane frame after respecting rowStride, pixelStride, and
 * cropRect. The ImageProxy is closed before asynchronous work uses this object.
 */
class OwnedGrayFrame(
    val frameId: Long,
    val timestampNanos: Long,
    val width: Int,
    val height: Int,
    val pixels: ByteArray,
    val rotationDegrees: Int,
)

object YPlaneFrameCopier {
    fun copyYPlane(
        frameId: Long,
        timestampNanos: Long,
        buffer: ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
        cropLeft: Int,
        cropTop: Int,
        cropWidth: Int,
        cropHeight: Int,
        rotationDegrees: Int,
    ): OwnedGrayFrame {
        require(cropWidth > 0 && cropHeight > 0) { "Crop size must be positive" }
        require(cropLeft >= 0 && cropTop >= 0) { "Crop offset must be non-negative" }
        require(pixelStride >= 1) { "pixelStride must be >= 1" }
        require(rowStride >= (cropLeft + cropWidth - 1) * pixelStride + 1) {
            "rowStride $rowStride too small for cropped row width $cropWidth, pixelStride $pixelStride"
        }
        require(rotationDegrees % 90 == 0) {
            "rotationDegrees must be a multiple of 90, got $rotationDegrees"
        }

        val output = ByteArray(cropWidth * cropHeight)
        val capacity = buffer.limit()
        val lastSourceRow = cropTop + cropHeight - 1
        val lastSourceColumn = cropLeft + cropWidth - 1
        val maxSourceIndex = lastSourceRow * rowStride + lastSourceColumn * pixelStride
        require(maxSourceIndex < capacity) {
            "Y-plane index $maxSourceIndex outside buffer capacity $capacity"
        }
        if (pixelStride == 1) {
            val duplicate = buffer.duplicate()
            for (row in 0 until cropHeight) {
                val rowBase = (cropTop + row) * rowStride + cropLeft
                duplicate.position(rowBase)
                duplicate.get(output, row * cropWidth, cropWidth)
            }
        } else {
            for (row in 0 until cropHeight) {
                val sourceRow = cropTop + row
                val rowBase = sourceRow * rowStride
                val outBase = row * cropWidth
                for (col in 0 until cropWidth) {
                    val sourceIndex = rowBase + (cropLeft + col) * pixelStride
                    output[outBase + col] = buffer.get(sourceIndex)
                }
            }
        }
        return OwnedGrayFrame(
            frameId = frameId,
            timestampNanos = timestampNanos,
            width = cropWidth,
            height = cropHeight,
            pixels = output,
            rotationDegrees = rotationDegrees,
        )
    }
}
