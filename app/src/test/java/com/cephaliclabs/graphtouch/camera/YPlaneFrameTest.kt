package com.cephaliclabs.graphtouch.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.ByteBuffer

class YPlaneFrameTest {
    @Test
    fun copiesCropRespectingRowAndPixelStrides() {
        val rowStride = 12
        val pixelStride = 2
        val capacity = 48
        val buffer = ByteBuffer.allocateDirect(capacity)
        for (i in 0 until capacity) buffer.put(i, (i + 1).toByte())

        val frame = YPlaneFrameCopier.copyYPlane(
            frameId = 7L,
            timestampNanos = 123456L,
            buffer = buffer,
            rowStride = rowStride,
            pixelStride = pixelStride,
            cropLeft = 1,
            cropTop = 2,
            cropWidth = 3,
            cropHeight = 2,
            rotationDegrees = 90,
        )

        assertEquals(7L, frame.frameId)
        assertEquals(123456L, frame.timestampNanos)
        assertEquals(3, frame.width)
        assertEquals(2, frame.height)
        assertEquals(90, frame.rotationDegrees)
        // Row 2, columns 1..3 at pixelStride 2 => indices 2*12 + 1*2 + {0,2,4}
        // Row 3 => indices 3*12 + 1*2 + {0,2,4}
        val expected = intArrayOf(27, 29, 31, 39, 41, 43)
        assertEquals(expected.size, frame.pixels.size)
        for (i in expected.indices) {
            assertEquals(expected[i], frame.pixels[i].toInt() and 0xFF)
        }
    }

    @Test
    fun rejectsInvalidStridesAndNonRightAngleRotation() {
        val buffer = ByteBuffer.allocateDirect(32)
        assertThrows(IllegalArgumentException::class.java) {
            YPlaneFrameCopier.copyYPlane(
                frameId = 1,
                timestampNanos = 1,
                buffer = buffer,
                rowStride = 2,
                pixelStride = 1,
                cropLeft = 0,
                cropTop = 0,
                cropWidth = 4,
                cropHeight = 2,
                rotationDegrees = 0,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            YPlaneFrameCopier.copyYPlane(
                frameId = 1,
                timestampNanos = 1,
                buffer = buffer,
                rowStride = 8,
                pixelStride = 1,
                cropLeft = 0,
                cropTop = 0,
                cropWidth = 4,
                cropHeight = 2,
                rotationDegrees = 45,
            )
        }
    }
}
