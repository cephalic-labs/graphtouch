package com.cephaliclabs.graphtouch.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechControllerTest {
    private class FakeSpeechOutput(
        initialStatus: SpeechEngineStatus = SpeechEngineStatus.Ready("fake-offline-English"),
    ) : SpeechOutput {
        var currentStatus: SpeechEngineStatus = initialStatus
        var speakSucceeds: Boolean = true
        var speakingFlag: Boolean = false
        val utterances = mutableListOf<String>()
        var stopCount = 0
        var shutdownCalled = false
        var retryCalled = false

        override val status: SpeechEngineStatus
            get() = currentStatus

        override val isSpeaking: Boolean
            get() = speakingFlag

        override fun speak(text: String, utteranceId: String): Boolean {
            if (!speakSucceeds || currentStatus !is SpeechEngineStatus.Ready) return false
            utterances.add(text)
            return true
        }

        override fun stop() {
            stopCount++
        }

        override fun shutdown() {
            shutdownCalled = true
        }

        override fun retry() {
            retryCalled = true
        }
    }

    @Test
    fun safetyCuePrioritizesAndInterruptsStaleSpeechWhileTransitionsSpeakOnce() {
        val output = FakeSpeechOutput()
        val controller = SpeechController(output)

        val first = controller.submit(
            SpeechRequest("Centre the page under the camera.", SpeechPriority.ALIGNMENT, nowNanos = 0),
        )
        assertTrue(first.spoken)
        assertEquals(1, output.utterances.size)

        val direction = controller.submit(
            SpeechRequest(
                "Your dot is at minus one, four. Move one square left.",
                SpeechPriority.EXERCISE,
                transitionKey = "dot-1",
                nowNanos = 100_000_000L,
            ),
        )
        assertTrue(direction.spoken)
        val stopsBeforeSafety = output.stopCount
        val duplicate = controller.submit(
            SpeechRequest(
                "Your dot is at minus one, four. Move one square left.",
                SpeechPriority.EXERCISE,
                transitionKey = "dot-1",
                nowNanos = 200_000_000L,
            ),
        )
        assertTrue(duplicate.suppressed)
        assertEquals(2, output.utterances.size)

        val safety = controller.submit(
            SpeechRequest(
                "Your hand is covering the page. Move it clear.",
                SpeechPriority.SAFETY,
                transitionKey = "safety-1",
                nowNanos = 300_000_000L,
            ),
        )
        assertTrue(safety.spoken)
        assertTrue(output.stopCount > stopsBeforeSafety)
        assertEquals(
            "Your hand is covering the page. Move it clear.",
            output.utterances.last(),
        )
    }

    @Test
    fun alignmentPromptsAreThrottledAndUseALowerPriority() {
        val output = FakeSpeechOutput()
        val controller = SpeechController(
            output,
            SpeechConfig(
                alignmentRepeatIntervalNanos = 2_000_000_000L,
                alignmentGapAfterMeaningfulNanos = 1_000_000_000L,
            ),
        )
        val first = controller.submit(
            SpeechRequest("Centre the page under the camera.", SpeechPriority.ALIGNMENT, nowNanos = 0),
        )
        assertTrue(first.spoken)
        val repeated = controller.submit(
            SpeechRequest(
                "Centre the page under the camera.",
                SpeechPriority.ALIGNMENT,
                nowNanos = 1_000_000_000L,
            ),
        )
        assertTrue(repeated.suppressed)
        val changedTooSoon = controller.submit(
            SpeechRequest(
                "Rotate the page upright before moving it.",
                SpeechPriority.ALIGNMENT,
                nowNanos = 1_500_000_000L,
            ),
        )
        assertTrue(changedTooSoon.suppressed)
        val later = controller.submit(
            SpeechRequest(
                "Centre the page under the camera.",
                SpeechPriority.ALIGNMENT,
                nowNanos = 2_100_000_000L,
            ),
        )
        assertTrue(later.spoken)

        val exercise = controller.submit(
            SpeechRequest("Your dot is at minus one, four.", SpeechPriority.EXERCISE, nowNanos = 5_000_000_000L),
        )
        assertTrue(exercise.spoken)
        val tooSoonAfterMeaningful = controller.submit(
            SpeechRequest(
                "Move the page slightly left.",
                SpeechPriority.ALIGNMENT,
                nowNanos = 5_500_000_000L,
            ),
        )
        assertTrue(tooSoonAfterMeaningful.suppressed)
        val afterGap = controller.submit(
            SpeechRequest(
                "Move the page slightly left.",
                SpeechPriority.ALIGNMENT,
                nowNanos = 6_500_000_000L,
            ),
        )
        assertTrue(afterGap.spoken)
    }

    @Test
    fun alignmentDoesNotInterruptActiveSpeech() {
        val output = FakeSpeechOutput()
        output.speakingFlag = true
        val controller = SpeechController(
            output,
            SpeechConfig(
                alignmentRepeatIntervalNanos = 1L,
                alignmentGapAfterMeaningfulNanos = 0L,
            ),
        )
        val suppressed = controller.submit(
            SpeechRequest(
                "Centre the page under the camera.",
                SpeechPriority.ALIGNMENT,
                nowNanos = 0L,
            ),
        )
        assertTrue(suppressed.suppressed)
        assertTrue(output.utterances.isEmpty())

        output.speakingFlag = false
        val spoken = controller.submit(
            SpeechRequest(
                "Centre the page under the camera.",
                SpeechPriority.ALIGNMENT,
                nowNanos = 1_000_000L,
            ),
        )
        assertTrue(spoken.spoken)
        assertEquals("Centre the page under the camera.", output.utterances.single())
    }

    @Test
    fun repeatReplaysLastMeaningfulCueNotAlignment() {
        val output = FakeSpeechOutput()
        val controller = SpeechController(output)
        controller.submit(
            SpeechRequest("Centre the page under the camera.", SpeechPriority.ALIGNMENT, nowNanos = 0),
        )
        assertNull(controller.lastMeaningfulText)
        assertTrue(controller.repeatLast().suppressed)

        controller.submit(
            SpeechRequest("Minus two, four. Correct.", SpeechPriority.EXERCISE, nowNanos = 1_000_000_000L),
        )
        val repeated = controller.repeatLast()
        assertTrue(repeated.spoken)
        assertEquals("Minus two, four. Correct.", repeated.text)
        assertEquals("Minus two, four. Correct.", controller.lastDisplayedText)
        assertEquals("Minus two, four. Correct.", output.utterances.last())
    }

    @Test
    fun pauseStopsSpeechSuppressesAutomaticCuesAndResumeRestoresThem() {
        val output = FakeSpeechOutput()
        val controller = SpeechController(output)
        controller.submit(SpeechRequest("Page ready.", SpeechPriority.READY, nowNanos = 0))
        controller.pause()
        assertTrue(controller.isPaused)
        assertTrue(output.stopCount >= 2)
        val suppressedExercise = controller.submit(
            SpeechRequest("Your dot is at zero, zero.", SpeechPriority.EXERCISE, nowNanos = 1_000_000_000L),
        )
        assertTrue(suppressedExercise.suppressed)
        assertNull(suppressedExercise.text)
        val suppressedSafety = controller.submit(
            SpeechRequest("Safety cue", SpeechPriority.SAFETY, nowNanos = 2_000_000_000L),
        )
        assertTrue(suppressedSafety.suppressed)
        // Explicit Repeat still works while paused.
        assertTrue(controller.repeatLast().spoken)
        controller.resume()
        assertFalse(controller.isPaused)
        val resumed = controller.submit(
            SpeechRequest("Your dot is at minus one, four.", SpeechPriority.EXERCISE, nowNanos = 3_000_000_000L),
        )
        assertTrue(resumed.spoken)
    }

    @Test
    fun stopTransientStopsStaleGuidanceButNotExerciseFeedback() {
        val output = FakeSpeechOutput()
        val controller = SpeechController(
            output,
            SpeechConfig(
                alignmentRepeatIntervalNanos = 0L,
                alignmentGapAfterMeaningfulNanos = 0L,
            ),
        )
        val guidance = controller.submit(
            SpeechRequest(
                text = "Can't see all four corners.",
                priority = SpeechPriority.ALIGNMENT,
                nowNanos = 0L,
                transient = true,
            ),
        )
        assertTrue(guidance.spoken)
        val beforeStop = output.stopCount
        controller.stopTransient()
        assertTrue(output.stopCount > beforeStop)

        controller.submit(
            SpeechRequest(
                text = "Correct.",
                priority = SpeechPriority.EXERCISE,
                nowNanos = 1_000_000_000L,
            ),
        )
        val afterFeedback = output.stopCount
        controller.stopTransient()
        assertEquals(afterFeedback, output.stopCount)
    }

    @Test
    fun unavailableOfflineVoiceStillShowsCueVisiblyWithoutClaimingSpeech() {
        val output = FakeSpeechOutput(
            initialStatus = SpeechEngineStatus.OfflineVoiceMissing("no installed voice"),
        )
        val controller = SpeechController(output)
        val cue = SpeechRequest(
            "Your dot is at minus one, four. Move one square left.",
            SpeechPriority.EXERCISE,
            nowNanos = 0,
        )
        val submission = controller.submit(cue)
        assertFalse(submission.spoken)
        assertFalse(submission.suppressed)
        assertEquals(cue.text, submission.text)
        assertEquals(cue.text, controller.lastDisplayedText)
        val status = controller.output.status
        assertTrue(status is SpeechEngineStatus.OfflineVoiceMissing)
        assertTrue(status.visibleMessage.contains("offline", ignoreCase = true))
        assertTrue(status.visibleMessage.contains("Retry", ignoreCase = true))
        assertTrue(output.utterances.isEmpty())
    }
}
