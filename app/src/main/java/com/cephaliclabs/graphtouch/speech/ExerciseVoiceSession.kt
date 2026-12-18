package com.cephaliclabs.graphtouch.speech

import com.cephaliclabs.graphtouch.camera.FramingCue
import com.cephaliclabs.graphtouch.camera.ObservedDot
import com.cephaliclabs.graphtouch.exercise.ExerciseLogic
import com.cephaliclabs.graphtouch.exercise.ExerciseMode
import com.cephaliclabs.graphtouch.exercise.ExerciseState
import com.cephaliclabs.graphtouch.geometry.GridIntersection

/**
 * Pure coordinator joining accepted live observations to exercise feedback and the speech
 * policy. All cue text is deterministic and testable with a fake SpeechOutput/fake clock;
 * no raw frames or target coordinates from vision ever enter here.
 */
class ExerciseVoiceSession(
    private val mode: ExerciseMode,
    private val speech: SpeechController,
    initialTarget: GridIntersection = ExerciseLogic.DEFAULT_GUIDED_TARGET,
    directionsEnabled: Boolean = true,
) {
    var exerciseState: ExerciseState =
        ExerciseLogic.initial(mode, initialTarget, directionsEnabled)
        private set

    private var lastAlignmentCueText: String? = null

    val lastDisplayedText: String?
        get() = speech.lastDisplayedText

    val isPaused: Boolean
        get() = speech.isPaused

    val canRepeat: Boolean
        get() = speech.lastMeaningfulText != null

    val speechStatus: SpeechEngineStatus
        get() = speech.output.status

    fun onPageReady(frameId: Long, nowNanos: Long): SpeechSubmission {
        lastAlignmentCueText = null
        val response = ExerciseLogic.onPageReady(exerciseState)
        exerciseState = response.state
        return speech.submit(
            SpeechRequest(
                text = response.spokenText,
                priority = SpeechPriority.READY,
                transitionKey = "page-ready-$frameId",
                nowNanos = nowNanos,
            ),
        )
    }

    fun onDotAccepted(frameId: Long, dot: ObservedDot, nowNanos: Long): SpeechSubmission {
        lastAlignmentCueText = null
        val response = ExerciseLogic.onDotAccepted(exerciseState, dot)
        exerciseState = response.state
        return speech.submit(
            SpeechRequest(
                text = response.spokenText,
                priority = SpeechPriority.EXERCISE,
                transitionKey = "dot-$frameId",
                nowNanos = nowNanos,
            ),
        )
    }

    fun onUncertain(frameId: Long, nowNanos: Long): SpeechSubmission =
        speech.submit(
            SpeechRequest(
                text = "Ink result is not clear enough to confirm. Keep steady, clear your hand " +
                    "or pen, or press Check now.",
                priority = SpeechPriority.SAFETY,
                transitionKey = "uncertain-$frameId",
                nowNanos = nowNanos,
            ),
        )

    fun onHandHiding(nowNanos: Long): SpeechSubmission =
        speech.submit(
            SpeechRequest(
                text = "Your hand is hiding the page. Take your time to draw the dot, then " +
                    "move your hand clear.",
                priority = SpeechPriority.SAFETY,
                nowNanos = nowNanos,
            ),
        )

    fun onPageNotVisible(nowNanos: Long): SpeechSubmission =
        speech.submit(
            SpeechRequest(
                text = "I cannot see all four page corners clearly. If your hand is clear, keep " +
                    "the whole page inside the camera view, hold steady, and adjust zoom if " +
                    "needed. No reset is needed.",
                priority = SpeechPriority.SAFETY,
                nowNanos = nowNanos,
            ),
        )

    fun onPageNotClearAfterHand(nowNanos: Long): SpeechSubmission =
        speech.submit(
            SpeechRequest(
                text = "If your hand is clear, the page is not clear or not centred. Centre " +
                    "the page under the camera, keep the whole sheet visible, or press New " +
                    "sheet if the paper moved.",
                priority = SpeechPriority.SAFETY,
                nowNanos = nowNanos,
            ),
        )

    fun onUnclearAfterGrace(nowNanos: Long): SpeechSubmission =
        speech.submit(
            SpeechRequest(
                text = "The page is not clear enough to read a dot yet. Keep the page steady, " +
                    "move your hand and pen clear, and place one dark dot. Press Check now " +
                    "when ready.",
                priority = SpeechPriority.EXERCISE,
                nowNanos = nowNanos,
            ),
        )

    fun onTrackingLost(
        frameId: Long,
        cue: FramingCue?,
        nowNanos: Long,
    ): SpeechSubmission =
        speech.submit(
            SpeechRequest(
                text = cue?.text
                    ?: "Part of the page is covered or outside the camera view. Clear your hand " +
                    "or centre the page so the whole sheet is visible. No reset is needed.",
                priority = SpeechPriority.SAFETY,
                transitionKey = "tracking-lost-$frameId",
                nowNanos = nowNanos,
            ),
        )

    fun onResetRequired(frameId: Long, nowNanos: Long): SpeechSubmission =
        speech.submit(
            SpeechRequest(
                text = "The page moved or stayed out of registration. Press New sheet or Reset " +
                    "baseline when ready. Existing dots will become background.",
                priority = SpeechPriority.SAFETY,
                transitionKey = "reset-required-$frameId",
                nowNanos = nowNanos,
            ),
        )

    fun onBaselineReset(generation: Long, nowNanos: Long): SpeechSubmission {
        lastAlignmentCueText = null
        exerciseState = ExerciseLogic.restart(exerciseState)
        return speech.submit(
            SpeechRequest(
                text = "Baseline reset. Existing dots are now background. Show a clear sheet.",
                priority = SpeechPriority.SAFETY,
                transitionKey = "baseline-reset-$generation",
                nowNanos = nowNanos,
            ),
        )
    }

    fun onCameraRestarted(generation: Long, nowNanos: Long): SpeechSubmission {
        lastAlignmentCueText = null
        exerciseState = ExerciseLogic.restart(exerciseState)
        return speech.submit(
            SpeechRequest(
                text = "Camera restarted. Show a clear sheet.",
                priority = SpeechPriority.SAFETY,
                transitionKey = "camera-restarted-$generation",
                nowNanos = nowNanos,
            ),
        )
    }

    fun onCheckNowNoInk(frameId: Long, nowNanos: Long): SpeechSubmission {
        lastAlignmentCueText = null
        return speech.submit(
            SpeechRequest(
                text = "No new ink found. Hold still, then place one new dot and remove your hand.",
                priority = SpeechPriority.EXERCISE,
                transitionKey = "check-now-no-ink-$frameId",
                nowNanos = nowNanos,
            ),
        )
    }

    fun onCheckNowNotSafe(frameId: Long, nowNanos: Long): SpeechSubmission {
        lastAlignmentCueText = null
        return speech.submit(
            SpeechRequest(
                text = "Check now: the page is not clear, stable, or registered yet. Keep the " +
                    "sheet steady and fully visible, clear your hand or pen, or press New " +
                    "sheet only if the paper itself moved.",
                priority = SpeechPriority.SAFETY,
                transitionKey = "check-now-not-safe-$frameId",
                nowNanos = nowNanos,
            ),
        )
    }

    fun onAlignmentCue(text: String, nowNanos: Long): SpeechSubmission {
        if (text == lastAlignmentCueText) {
            return SpeechSubmission(text = null, spoken = false, suppressed = true)
        }
        val submission = speech.submit(
            SpeechRequest(
                text = text,
                priority = SpeechPriority.ALIGNMENT,
                nowNanos = nowNanos,
            ),
        )
        if (submission.spoken) {
            lastAlignmentCueText = text
        }
        return submission
    }

    /** Re-arms the current framing cue once the view is clear or framing changes. */
    fun onAlignmentClear() {
        lastAlignmentCueText = null
    }

    fun onFramingCue(cue: FramingCue, nowNanos: Long): SpeechSubmission =
        onAlignmentCue(cue.text, nowNanos)

    fun adjustTarget(deltaGx: Int, deltaGy: Int, nowNanos: Long): SpeechSubmission {
        val response = ExerciseLogic.adjustTarget(exerciseState, deltaGx, deltaGy)
        exerciseState = response.state
        return speech.submit(
            SpeechRequest(
                text = response.spokenText,
                priority = SpeechPriority.EXERCISE,
                nowNanos = nowNanos,
            ),
        )
    }

    fun setDirectionsEnabled(enabled: Boolean, nowNanos: Long): SpeechSubmission {
        val response = ExerciseLogic.setDirectionsEnabled(exerciseState, enabled)
        exerciseState = response.state
        return speech.submit(
            SpeechRequest(
                text = response.spokenText,
                priority = SpeechPriority.EXERCISE,
                nowNanos = nowNanos,
            ),
        )
    }

    fun repeatLast(): SpeechSubmission = speech.repeatLast()

    fun pause() {
        speech.pause()
    }

    fun resume() {
        speech.resume()
    }

    fun shutdown() {
        speech.shutdown()
    }
}
