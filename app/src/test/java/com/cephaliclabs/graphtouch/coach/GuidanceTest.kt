package com.cephaliclabs.graphtouch.coach

import com.cephaliclabs.graphtouch.geometry.PageMm
import com.cephaliclabs.graphtouch.vision.ImagePoint
import org.junit.Assert.*
import org.junit.Test

class GuidanceTest {
    @Test fun oneDirectionAtATimeWithOvershootAndThresholdJitter() {
        val approach = Approach()
        fun at(x: Double, y: Double) = approach.step(PageMm(x, y), PageMm(0.0, 0.0)).text
        assertEquals("Right.", at(-375.0, 60.0))
        assertEquals("Right slowly.", at(-25.0, 60.0))
        assertEquals("Right slowly.", at(-31.0, 60.0))
        assertEquals("Nudge right.", at(-7.0, 60.0))
        assertEquals("Nudge right.", at(-10.5, 60.0))
        assertEquals("Nudge left.", at(6.0, 60.0))
        assertEquals("Up.", at(2.0, 60.0))
        assertEquals("Up.", at(3.0, 45.0))
        assertEquals("Nudge down.", at(1.0, -7.0))
    }

    @Test fun onlySpeakStableChangesAndLetDotInterruptImmediately() {
        val speech = CuePolicy()
        val right = Cue("Right.", movement = true)
        assertFalse(speech.allow(right, 0, false))
        assertTrue(speech.allow(right, 100, false))
        assertFalse(speech.allow(right, 6500, false))
        assertFalse(speech.allow(Cue("Left.", movement = true), 6600, false))
        assertFalse(speech.allow(right, 6700, false))
        val draw = Cue("Dot now. Then lift.", true)
        assertTrue(speech.allow(draw, 6800, true))
        repeat(150) { assertFalse(speech.allow(draw, 6900 + it * 100L, false)) }
        assertTrue(speech.allow(draw, 22000, false, force = true))
    }

    @Test fun loweringPenAndOcclusionCannotInterruptDotOrTriggerFalseSuccess() {
        var now = 0L
        val coach = Coach(plot(210.0, 297.0, 20.0, "0,0", false)) { now }
        val frame = sheet()
        repeat(5) { coach.update(frame, null) }
        val here = ImagePoint(70.0, 70.0)
        coach.update(frame, here)
        now += 100
        assertEquals("Dot now. Then lift.", coach.update(frame, here).text)
        assertNull(coach.destination)
        var reminders = 0
        val covered = Frame(frame.w, frame.h)
        repeat(180) { i ->
            now += 100
            val cue = when (i % 5) {
                0 -> coach.update(frame, ImagePoint(133.0, 270.0))
                1 -> coach.update(covered, null)
                2 -> coach.update(frame, null, ambiguous = true)
                else -> coach.update(frame, null)
            }
            if (!cue.quiet) reminders++
            assertFalse(cue.movement || cue.done)
            assertNull(coach.destination)
        }
        assertEquals(0, reminders)
        for (y in 68..72) frame.gray.fill(0, y * frame.w + 68, y * frame.w + 73)
        repeat(2) { assertTrue(coach.update(frame, null).quiet) }
        coach.update(covered, null)
        repeat(2) { assertTrue(coach.update(frame, null).quiet) }
        assertEquals("Next. Origin.", coach.update(frame, null).text)
    }

    @Test fun adviceChangesOncePerPersistentBlockerAndCanResumeSameDot() {
        var now = 0L
        val coach = Coach(plot(210.0, 297.0, 20.0, "0,0", false)) { now }
        val frame = sheet()
        val p = ImagePoint(70.0, 70.0)
        repeat(5) { coach.update(frame, null) }
        repeat(2) { coach.update(frame, p) }
        assertTrue(coach.canGuideAgain)
        val spoken = mutableListOf<String>()
        repeat(200) { i ->
            now += 100
            val cue = coach.update(frame, if (i < 90) p else null)
            if (!cue.quiet) spoken += cue.text
        }
        assertEquals(listOf("Move pen off paper.", "No dot. Try darker."), spoken)
        coach.guideAgain()
        coach.update(frame, null)
        assertNotNull(coach.destination)
        assertTrue(coach.locked)
        assertFalse(coach.canGuideAgain)
    }

    @Test fun penParkedOutsidePaperDoesNotBlockVisibleDot() {
        var now = 0L
        val coach = Coach(plot(210.0, 297.0, 20.0, "0,0", false)) { now }
        val frame = sheet()
        repeat(5) { coach.update(frame, null) }
        repeat(2) { coach.update(frame, ImagePoint(70.0, 70.0)) }
        now = 2000
        val parked = ImagePoint(8.0, 420.0)
        assertTrue(coach.needsPixels(parked))
        for (y in 68..72) frame.gray.fill(0, y * frame.w + 68, y * frame.w + 73)
        frame.gray[200 * frame.w + 129] = 0
        repeat(2) { coach.update(frame, parked) }
        assertEquals("Next. Origin.", coach.update(frame, parked).text)
    }

    @Test fun shortBandLossDoesNotRestartGuidanceOrGuessArrival() {
        var now = 0L
        val coach = Coach(plot(210.0, 297.0, 20.0, "0,0", false)) { now }
        val frame = sheet()
        repeat(5) { coach.update(frame, null) }
        assertTrue(coach.update(frame, ImagePoint(100.0, 80.0)).movement)
        repeat(6) {
            now += 100
            assertTrue(coach.update(frame, null).quiet)
        }
        now += 100
        assertTrue(coach.update(frame, ImagePoint(76.0, 70.0)).quiet)
        now += 100
        assertTrue(coach.update(frame, ImagePoint(74.0, 71.0)).text.startsWith("Dot now"))
        coach.retryMark()
        assertTrue(coach.update(frame, null).text.contains("Retry"))
        assertFalse(coach.locked)
    }
}
