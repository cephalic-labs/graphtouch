package com.cephaliclabs.graphtouch.speech

import com.cephaliclabs.graphtouch.camera.ObservedDot
import com.cephaliclabs.graphtouch.exercise.ExerciseMode
import com.cephaliclabs.graphtouch.geometry.GraphPoint
import com.cephaliclabs.graphtouch.geometry.Grid01
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseVoiceSessionTest {
    private class FakeSpeechOutput : SpeechOutput {
        val utterances = mutableListOf<String>()
        override val status: SpeechEngineStatus = SpeechEngineStatus.Ready("fake-offline-en")
        override fun speak(text: String, utteranceId: String): Boolean {
            utterances.add(text)
            return true
        }
        override fun stop() {}
        override fun shutdown() {}
    }

    private fun dotAt(gx: Double, gy: Double): ObservedDot {
        val page = Grid01.graphToPage(GraphPoint(gx, gy))
        return ObservedDot(page, Grid01.classify(page))
    }

    @Test
    fun guidedIncorrectThenCorrectionWithFakeSpeech() {
        val output = FakeSpeechOutput()
        val session = ExerciseVoiceSession(
            mode = ExerciseMode.START_PRACTICE,
            speech = SpeechController(output),
            directionsEnabled = true,
        )
        session.onPageReady(frameId = 1, nowNanos = 0)
        assertEquals(1, output.utterances.size)
        assertTrue(output.utterances[0].contains("From the origin"))

        session.onDotAccepted(frameId = 2, dot = dotAt(-1.0, 4.0), nowNanos = 1_000_000_000L)
        assertEquals(
            "Your dot is at minus one, four. Move one square left, then place a new dot on " +
                "minus two, four. Do not erase your first mark.",
            output.utterances.last(),
        )
        assertEquals(-1, session.exerciseState.lastAcceptedMark?.gx)
        assertEquals(4, session.exerciseState.lastAcceptedMark?.gy)
        assertFalse(session.exerciseState.targetReached)

        session.onDotAccepted(frameId = 3, dot = dotAt(-2.0, 4.0), nowNanos = 2_000_000_000L)
        assertEquals("Minus two, four. Correct.", output.utterances.last())
        assertTrue(session.exerciseState.targetReached)
        assertEquals(ExerciseMode.START_PRACTICE, session.exerciseState.mode)
        assertEquals("Minus two, four. Correct.", session.lastDisplayedText)
    }

    @Test
    fun freeModeBetweenGridAndUncertainNeverConfirm() {
        val output = FakeSpeechOutput()
        val session = ExerciseVoiceSession(
            mode = ExerciseMode.CHECK_A_POINT,
            speech = SpeechController(output),
        )
        session.onPageReady(frameId = 1, nowNanos = 0)
        assertFalse(output.utterances.last().contains("Correct"))

        session.onDotAccepted(frameId = 2, dot = dotAt(-1.5, 4.0), nowNanos = 1_000_000_000L)
        assertTrue(output.utterances.last().contains("between grid intersections"))
        assertFalse(output.utterances.last().contains("Correct"))

        session.onUncertain(frameId = 3, nowNanos = 2_000_000_000L)
        assertTrue(output.utterances.last().contains("not clear enough to confirm"))
        assertFalse(output.utterances.last().contains("Correct"))
    }

    @Test
    fun guidanceSuppressedPlusMinusControlsRepeatAndPauseWork() {
        val output = FakeSpeechOutput()
        val speech = SpeechController(output)
        val session = ExerciseVoiceSession(
            mode = ExerciseMode.START_PRACTICE,
            speech = speech,
            directionsEnabled = true,
        )
        session.onPageReady(frameId = 1, nowNanos = 0)
        session.adjustTarget(1, 0, nowNanos = 1_000_000_000L)
        assertEquals("Target minus one, four.", output.utterances.last())
        assertEquals(-1, session.exerciseState.target.gx)
        session.setDirectionsEnabled(false, nowNanos = 2_000_000_000L)
        assertEquals("Movement directions off.", output.utterances.last())
        session.onDotAccepted(frameId = 2, dot = dotAt(-2.0, 4.0), nowNanos = 3_000_000_000L)
        assertEquals(
            "Your dot is at minus two, four. Place a new dot on minus one, four. " +
                "Do not erase your first mark.",
            output.utterances.last(),
        )
        assertFalse(output.utterances.last().contains("Move"))

        session.repeatLast()
        assertEquals(
            "Your dot is at minus two, four. Place a new dot on minus one, four. " +
                "Do not erase your first mark.",
            output.utterances.last(),
        )
        session.pause()
        val count = output.utterances.size
        session.onUncertain(frameId = 3, nowNanos = 4_000_000_000L)
        assertEquals(count, output.utterances.size)
        session.resume()
        session.onUncertain(frameId = 4, nowNanos = 5_000_000_000L)
        assertEquals(count + 1, output.utterances.size)
    }

    @Test
    fun frameRestartClearsExerciseProgressButKeepsTarget() {
        val output = FakeSpeechOutput()
        val session = ExerciseVoiceSession(
            mode = ExerciseMode.START_PRACTICE,
            speech = SpeechController(output),
        )
        session.onPageReady(frameId = 1, nowNanos = 0)
        session.onDotAccepted(frameId = 2, dot = dotAt(-1.0, 4.0), nowNanos = 1_000_000_000L)
        session.onBaselineReset(generation = 1, nowNanos = 2_000_000_000L)
        assertFalse(session.exerciseState.targetReached)
        assertFalse(session.exerciseState.originDirectionsSpoken)
        assertEquals(-2, session.exerciseState.target.gx)
        assertTrue(output.utterances.last().contains("Baseline reset"))

        session.onPageReady(frameId = 3, nowNanos = 3_000_000_000L)
        assertTrue(output.utterances.last().contains("From the origin"))
    }

    @Test
    fun handAndUnclearHintsExplainWhatIsHappening() {
        val output = FakeSpeechOutput()
        val session = ExerciseVoiceSession(
            mode = ExerciseMode.START_PRACTICE,
            speech = SpeechController(output),
        )
        session.onHandHiding(nowNanos = 0L)
        assertTrue(output.utterances.last().contains("Your hand is hiding the page"))
        assertTrue(output.utterances.last().contains("Take your time to draw the dot"))
        session.onPageNotVisible(nowNanos = 500_000_000L)
        assertTrue(output.utterances.last().contains("cannot see all four page corners"))
        assertTrue(output.utterances.last().contains("adjust zoom if needed"))
        assertTrue(output.utterances.last().contains("No reset is needed"))
        session.onPageNotClearAfterHand(nowNanos = 1_000_000_000L)
        assertTrue(output.utterances.last().contains("page is not clear or not centred"))
        session.onUnclearAfterGrace(nowNanos = 2_000_000_000L)
        assertTrue(output.utterances.last().contains("not clear enough to read a dot yet"))
    }

    @Test
    fun trackingLostExplainsWhatToDoWithoutAskingForReset() {
        val output = FakeSpeechOutput()
        val session = ExerciseVoiceSession(
            mode = ExerciseMode.START_PRACTICE,
            speech = SpeechController(output),
        )
        session.onTrackingLost(frameId = 7, cue = null, nowNanos = 0L)
        val text = output.utterances.single()
        assertTrue(text.contains("Clear your hand or centre the page"))
        assertTrue(text.contains("No reset is needed"))
    }

    @Test
    fun repeatedAlignmentCueIsSpokenOnceUntilClearOrChanged() {
        val output = FakeSpeechOutput()
        val speech = SpeechController(
            output,
            SpeechConfig(
                alignmentRepeatIntervalNanos = 1L,
                alignmentGapAfterMeaningfulNanos = 0L,
            ),
        )
        val session = ExerciseVoiceSession(
            mode = ExerciseMode.START_PRACTICE,
            speech = speech,
        )
        val first = session.onAlignmentCue("Centre the page under the camera.", 0L)
        assertTrue(first.spoken)
        val repeated = session.onAlignmentCue(
            "Centre the page under the camera.",
            10_000_000_000L,
        )
        assertTrue(repeated.suppressed)
        assertEquals(1, output.utterances.size)

        val changed = session.onAlignmentCue(
            "Rotate the page upright before moving it.",
            20_000_000_000L,
        )
        assertTrue(changed.spoken)
        assertEquals(2, output.utterances.size)

        session.onAlignmentClear()
        val again = session.onAlignmentCue(
            "Rotate the page upright before moving it.",
            30_000_000_000L,
        )
        assertTrue(again.spoken)
        assertEquals(3, output.utterances.size)
    }
}
