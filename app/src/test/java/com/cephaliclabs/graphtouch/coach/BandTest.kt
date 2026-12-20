package com.cephaliclabs.graphtouch.coach

import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class BandTest {
    @Test fun oliveTapeBesidePurpleBackground() {
        val reader = BandReader(360, 480)
        val u = ByteBuffer.wrap(ByteArray(360 * 480) { 136.toByte() })
        val v = ByteBuffer.wrap(ByteArray(360 * 480) { 143.toByte() })
        for (y in 110..440) for (x in 76..280) {
            u.put(y * 360 + x, 126)
            v.put(y * 360 + x, 127)
        }
        assertNull(reader.read(u, 360, 1, v, 360, 1, 0).position)
        for (y in 301..309) for (x in 42..58) {
            u.put(y * 360 + x, 114)
            v.put(y * 360 + x, 125)
        }
        assertEquals(100.5, reader.read(u, 360, 1, v, 360, 1, 0).position!!.x, .01)
    }
    @Test fun stridedChromaRotationAndAmbiguity() {
        val reader = BandReader(64, 48)
        val u = ByteBuffer.wrap(ByteArray(140 * 48) { 128.toByte() })
        val v = ByteBuffer.wrap(ByteArray(140 * 48) { 128.toByte() })
        fun read() = reader.read(u, 140, 2, v, 140, 2, 90)
        fun paint(x: Int) {
            for (i in x..x + 2) for (j in 8..10) {
                u.put(j * 140 + 2 * i, 65)
                v.put(j * 140 + 2 * i, 72)
            }
        }
        assertNull(read().position)
        paint(20)
        assertEquals(76.5, read().position!!.x, .001)
        assertEquals(42.5, read().position!!.y, .001)
        paint(42)
        assertTrue(read().ambiguous)
        assertNull(read().position)
    }
}
