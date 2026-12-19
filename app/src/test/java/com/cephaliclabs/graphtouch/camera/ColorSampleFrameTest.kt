package com.cephaliclabs.graphtouch.camera

import com.cephaliclabs.graphtouch.vision.ImagePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class ColorSampleFrameTest {
    @Test
    fun copiesGreenFromNonContiguousBuffersRespectingPositionsStridesAndCrop() {
        val sourceWidth = 8
        val sourceHeight = 6
        val cropLeft = 2
        val cropTop = 1
        val cropWidth = 4
        val cropHeight = 4

        val yBuffer = ByteBuffer.allocateDirect(160)
        val uBuffer = ByteBuffer.allocateDirect(120)
        val vBuffer = ByteBuffer.allocateDirect(120)
        yBuffer.position(7)
        uBuffer.position(5)
        vBuffer.position(3)
        // Fill only valid range after positions with white (Y=235, U=128, V=128).
        for (i in yBuffer.position() until yBuffer.limit()) yBuffer.put(i, 235.toByte())
        for (i in uBuffer.position() until uBuffer.limit()) uBuffer.put(i, 128.toByte())
        for (i in vBuffer.position() until vBuffer.limit()) vBuffer.put(i, 128.toByte())

        val yRowStride = 16
        val yPixelStride = 2
        val uvRowStride = 12
        val uvPixelStride = 2
        val greenLocalColumn = 1
        val greenLocalRow = 2
        val sourceColumn = cropLeft + greenLocalColumn
        val sourceRow = cropTop + greenLocalRow
        val yIndex = yBuffer.position() + sourceRow * yRowStride + sourceColumn * yPixelStride
        yBuffer.put(yIndex, 145.toByte())
        val uvColumn = sourceColumn / 2
        val uvRow = sourceRow / 2
        val uIndex = uBuffer.position() + uvRow * uvRowStride + uvColumn * uvPixelStride
        val vIndex = vBuffer.position() + uvRow * uvRowStride + uvColumn * uvPixelStride
        uBuffer.put(uIndex, 54.toByte())
        vBuffer.put(vIndex, 34.toByte())

        val frame = YuvColorFrameCopier.copyDownsampledFrame(
            frameId = 9L,
            cameraTimestampNanos = 111L,
            arrivalElapsedNanos = 222L,
            yBuffer = yBuffer,
            yRowStride = yRowStride,
            yPixelStride = yPixelStride,
            uBuffer = uBuffer,
            uRowStride = uvRowStride,
            uPixelStride = uvPixelStride,
            vBuffer = vBuffer,
            vRowStride = uvRowStride,
            vPixelStride = uvPixelStride,
            cropLeft = cropLeft,
            cropTop = cropTop,
            cropWidth = cropWidth,
            cropHeight = cropHeight,
            rotationDegrees = 90,
            maxSampleDimension = 4,
        )
        assertEquals(9L, frame.frameId)
        assertEquals(111L, frame.cameraTimestampNanos)
        assertEquals(222L, frame.arrivalElapsedNanos)
        assertEquals(1, frame.sampleStride)
        assertEquals(4, frame.sampleColumns)
        assertEquals(4, frame.sampleRows)
        assertEquals(4, frame.uprightWidth)
        assertEquals(4, frame.uprightHeight)
        val green = frame.green(greenLocalColumn, greenLocalRow)
        assertTrue("green channel was $green", green >= 245)
        val red = frame.red(greenLocalColumn, greenLocalRow)
        val blue = frame.blue(greenLocalColumn, greenLocalRow)
        assertTrue("red/blue were $red/$blue", red <= 10 && blue <= 10)
        val whiteRed = frame.red(0, 0)
        val whiteGreen = frame.green(0, 0)
        assertTrue("white was $whiteRed/$whiteGreen", whiteRed >= 245 && whiteGreen >= 245)
    }

    @Test
    fun downsamplingBoundsGridAndMapsRotationsToUprightCoordinates() {
        val rgb = ByteArray(21 * 30 * 3) { 255.toByte() }
        val frame = OwnedColorSampleFrame(
            frameId = 1L,
            cameraTimestampNanos = 10L,
            arrivalElapsedNanos = 20L,
            sourceWidth = 420,
            sourceHeight = 594,
            rotationDegrees = 90,
            sampleStride = 20,
            sampleColumns = 21,
            sampleRows = 30,
            rgbBytes = rgb,
        )
        assertEquals(594, frame.uprightWidth)
        assertEquals(420, frame.uprightHeight)
        // Raw (0,0) in a 420x594 image rotated 90° CW maps to (593, 0).
        assertEquals(ImagePoint(593.0, 0.0), frame.rawToUpright(0.0, 0.0))
        // Raw (419,593) maps to (0,419).
        assertEquals(ImagePoint(0.0, 419.0), frame.rawToUpright(419.0, 593.0))
        // Sample grid local (5,7) at stride 20 => raw (100,140).
        assertEquals(ImagePoint(453.0, 100.0), frame.sampleToUpright(5.0, 7.0))

        val frame180 = OwnedColorSampleFrame(
            frameId = 2L,
            cameraTimestampNanos = 10L,
            arrivalElapsedNanos = 20L,
            sourceWidth = 420,
            sourceHeight = 594,
            rotationDegrees = 180,
            sampleStride = 20,
            sampleColumns = 21,
            sampleRows = 30,
            rgbBytes = rgb,
        )
        assertEquals(ImagePoint(319.0, 453.0), frame180.rawToUpright(100.0, 140.0))

        val frame270 = OwnedColorSampleFrame(
            frameId = 3L,
            cameraTimestampNanos = 10L,
            arrivalElapsedNanos = 20L,
            sourceWidth = 420,
            sourceHeight = 594,
            rotationDegrees = 270,
            sampleStride = 20,
            sampleColumns = 21,
            sampleRows = 30,
            rgbBytes = rgb,
        )
        assertEquals(ImagePoint(140.0, 319.0), frame270.rawToUpright(100.0, 140.0))
        assertEquals(ImagePoint(0.0, 0.0), frame270.rawToUpright(419.0, 0.0))
    }

    @Test
    fun downsamplingUsesBoundedStrideAndRejectsOutOfRangeBuffers() {
        val cropWidth = 12
        val cropHeight = 8
        val yBuffer = ByteBuffer.allocateDirect(12 * 8).apply {
            for (i in 0 until limit()) put(i, 235.toByte())
        }
        val uv = ByteBuffer.allocateDirect(6 * 4).apply {
            for (i in 0 until limit()) put(i, 128.toByte())
        }
        val frame = YuvColorFrameCopier.copyDownsampledFrame(
            frameId = 1,
            cameraTimestampNanos = 1,
            arrivalElapsedNanos = 2,
            yBuffer = yBuffer,
            yRowStride = cropWidth,
            yPixelStride = 1,
            uBuffer = uv,
            uRowStride = 6,
            uPixelStride = 1,
            vBuffer = uv,
            vRowStride = 6,
            vPixelStride = 1,
            cropLeft = 0,
            cropTop = 0,
            cropWidth = cropWidth,
            cropHeight = cropHeight,
            rotationDegrees = 0,
            maxSampleDimension = 4,
        )
        assertEquals(3, frame.sampleStride)
        assertEquals(4, frame.sampleColumns)
        assertEquals(3, frame.sampleRows)
        assertThrows(IllegalArgumentException::class.java) {
            YuvColorFrameCopier.copyDownsampledFrame(
                frameId = 1,
                cameraTimestampNanos = 1,
                arrivalElapsedNanos = 2,
                yBuffer = yBuffer,
                yRowStride = cropWidth,
                yPixelStride = 1,
                uBuffer = uv,
                uRowStride = 6,
                uPixelStride = 1,
                vBuffer = uv,
                vRowStride = 6,
                vPixelStride = 1,
                cropLeft = 0,
                cropTop = 0,
                cropWidth = cropWidth,
                cropHeight = cropHeight,
                rotationDegrees = 45,
            )
        }
        val tooSmall = ByteBuffer.allocateDirect(8)
        assertThrows(IllegalArgumentException::class.java) {
            YuvColorFrameCopier.copyDownsampledFrame(
                frameId = 1,
                cameraTimestampNanos = 1,
                arrivalElapsedNanos = 2,
                yBuffer = tooSmall,
                yRowStride = cropWidth,
                yPixelStride = 1,
                uBuffer = uv,
                uRowStride = 6,
                uPixelStride = 1,
                vBuffer = uv,
                vRowStride = 6,
                vPixelStride = 1,
                cropLeft = 0,
                cropTop = 0,
                cropWidth = cropWidth,
                cropHeight = cropHeight,
                rotationDegrees = 0,
                maxSampleDimension = 8,
            )
        }
    }
}
