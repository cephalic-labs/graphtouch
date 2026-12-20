package com.cephaliclabs.graphtouch.coach

import com.cephaliclabs.graphtouch.vision.ImagePoint
import org.junit.Assert.*
import org.junit.Test

class CoachTest {
    @Test fun unpromptedShadowsAndDotsNeverStartInkChecking() {
        repeat(5) { coach.update(frame, null) }
        for (y in 115..390) frame.gray.fill(58, y * frame.w + 80, y * frame.w + 150)
        repeat(12) { assertTrue(coach.update(frame, null).text.contains("Show pen")) }
        sheet().gray.copyInto(frame.gray)
        assertTrue(dot(80, 123).text.contains("Show pen"))
        assertTrue(coach.update(frame, ImagePoint(25.0, 300.0)).movement)
        assertTrue(coach.update(frame, null).quiet)
        now += 700
        assertEquals("Show pen.", coach.update(frame, null).text)
        assertEquals(70.0, coach.destination!!.x, .01)
    }
    @Test fun noCornersStillReachesCalibrationAndChecksRealInk() {
        frame.gray.fill(210.toByte())
        repeat(16) { assertFalse(coach.update(frame, null).text.contains("edges")) }
        assertTrue(coach.relative)
        val move = coach.update(frame, ImagePoint(250.0, 340.0))
        assertEquals("Up.", move.text)
        assertTrue(hold(79, 77).text.contains("Dot now"))
        assertTrue(dot(73, 77).text.contains("Origin"))
        assertTrue(hold(256, 340).text.contains("Dot now"))
        assertTrue(dot(250, 340).text.contains("Next"))
    }

    @Test fun coveredLensCannotStartCalibration() {
        frame.gray.fill(20)
        repeat(25) { coach.update(frame, null) }
        assertFalse(coach.locked)
    }
    private val frame = sheet()
    private var now = 0L
    private val coach = Coach(plot(210.0, 297.0, 20.0, "1,1", false)) { now }
    private fun hold(x: Int, y: Int): Cue {
        val band = ImagePoint(x.toDouble() - 6, y.toDouble())
        coach.update(frame, band)
        return coach.update(frame, band)
    }
    private fun dot(x: Int, y: Int): Cue {
        now += 1500
        for (j in y - 2..y + 2) frame.gray.fill(0, j * frame.w + x - 2, j * frame.w + x + 3)
        repeat(2) { coach.update(frame, null) }
        return coach.update(frame, null)
    }

    @Test fun axesRequireBothInkStrokes() {
        val lesson = Coach(plot(210.0, 297.0, 20.0, "0,0", true)) { now }
        fun present(x: Int, y: Int): Cue {
            val band = ImagePoint(x.toDouble(), y.toDouble())
            lesson.update(frame, band)
            return lesson.update(frame, band)
        }
        fun check(): Cue {
            now += 1500
            repeat(2) { lesson.update(frame, null) }
            return lesson.update(frame, null)
        }
        repeat(5) { lesson.update(frame, null) }
        present(70, 70)
        for (y in 68..72) frame.gray.fill(0, y * frame.w + 68, y * frame.w + 73)
        assertTrue(check().text.contains("X axis"))
        assertEquals("Draw right.", present(60, 337).text)
        assertTrue(present(440, 337).text.contains("Stop"))
        frame.gray.fill(0, 337 * frame.w + 60, 337 * frame.w + 441)
        assertTrue(check().text.contains("Y axis"))
        assertEquals("Draw up.", present(250, 614).text)
        assertTrue(present(250, 60).text.contains("Stop"))
        for (y in 60..614) frame.gray[y * frame.w + 250] = 0
        assertTrue(check().text.contains("Origin"))
        present(250, 337)
        for (y in 335..339) frame.gray.fill(0, y * frame.w + 248, y * frame.w + 253)
        assertTrue(check().done)
    }

    @Test fun calibrationMissAndCorrection() {
        repeat(5) { coach.update(frame, null) }
        assertTrue(hold(76, 70).text.contains("Dot now"))
        assertTrue(dot(76, 70).text.contains("Origin"))
        assertTrue(coach.update(sheet(52), ImagePoint(244.0, 337.0)).quiet)
        now += 700
        assertTrue(coach.update(sheet(52), ImagePoint(244.0, 337.0)).text.contains("paper edges"))
        assertTrue(hold(250, 337).text.contains("Dot now"))
        assertTrue(coach.update(frame, ImagePoint(300.0, 300.0)).quiet)
        repeat(12) { assertFalse(coach.update(frame, null).done) }
        assertTrue(hold(250, 337).quiet)
        assertTrue(dot(272, 337).text.contains("Miss"))
        assertTrue(hold(250, 337).text.contains("Dot now"))
        assertTrue(dot(250, 337).text.contains("Next"))
        assertTrue(hold(290, 297).text.contains("Dot now"))
        assertTrue(dot(290, 297).done)
    }

    @Test fun reframeRetainsTaskWithoutAcceptingInk() {
        repeat(5) { coach.update(frame, null) }
        hold(76, 70)
        dot(76, 70)
        coach.retryMark()
        val shifted = sheet(52)
        repeat(6) { assertFalse(coach.update(shifted, null).done) }
        assertTrue(coach.update(shifted, null).text.contains("Origin"))
    }
}
