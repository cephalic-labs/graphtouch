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
                text = "Dot unclear. Try again or press Check now.",
                priority = SpeechPriority.SAFETY,
                transitionKey = "uncertain-$frameId",
                nowNanos = nowNanos,
                transient = true,
            ),
        )

    fun onHandHiding(nowNanos: Long): SpeechSubmission =
        speech.submit(
            SpeechRequest(
                text = "Hand hiding page. Finish your dot, then move your hand clear.",
                priority = SpeechPriority.SAFETY,
                nowNanos = nowNanos,
                transient = true,
            ),
        )

    fun onPageNotVisible(nowNanos: Long): SpeechSubmission =
        speech.submit(
            SpeechRequest(
                text = "Can't see all four corners. Hold steady or adjust zoom.",
                priority = SpeechPriority.SAFETY,
                nowNanos = nowNanos,
                transient = true,
            ),
        )

    fun onPageNotClearAfterHand(nowNanos: Long): SpeechSubmission =
        speech.submit(
            SpeechRequest(
                text = "If hand is clear, keep whole page in view and centre it.",
                priority = SpeechPriority.SAFETY,
                nowNanos = nowNanos,
                transient = true,
            ),
        )

    fun onUnclearAfterGrace(nowNanos: Long): SpeechSubmission =
        speech.submit(
            SpeechRequest(
                text = "Can't read a dot yet. Hold steady or press Check now.",
                priority = SpeechPriority.EXERCISE,
                nowNanos = nowNanos,
                transient = true,
            ),
        )

    fun onTrackingLost(
        frameId: Long,
        cue: FramingCue?,
        nowNanos: Long,
    ): SpeechSubmission =
        speech.submit(
            SpeechRequest(
                text = cue?.text ?: "Page hidden or moved. Clear hand or keep page in view.",
                priority = SpeechPriority.SAFETY,
                transitionKey = "tracking-lost-$frameId",
                nowNanos = nowNanos,
                transient = true,
            ),
        )

    fun onResetRequired(frameId: Long, nowNanos: Long): SpeechSubmission =
        speech.submit(
            SpeechRequest(
                text = "Page moved. Press New sheet.",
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
                text = "New baseline. Show clear page.",
                priority = SpeechPriority.READY,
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
                text = "Camera restarted. Show clear page.",
                priority = SpeechPriority.READY,
                transitionKey = "camera-restarted-$generation",
                nowNanos = nowNanos,
            ),
        )
    }

    fun onCheckNowNoInk(frameId: Long, nowNanos: Long): SpeechSubmission {
        lastAlignmentCueText = null
        return speech.submit(
            SpeechRequest(
                text = "No new dot yet.",
                priority = SpeechPriority.EXERCISE,
                transitionKey = "check-now-no-ink-$frameId",
                nowNanos = nowNanos,
                transient = true,
            ),
        )
    }

    fun onCheckNowNotSafe(frameId: Long, nowNanos: Long): SpeechSubmission {
        lastAlignmentCueText = null
        return speech.submit(
            SpeechRequest(
                text = "Not clear yet. Hold steady.",
                priority = SpeechPriority.SAFETY,
                transitionKey = "check-now-not-safe-$frameId",
                nowNanos = nowNanos,
                transient = true,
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
                transient = true,
            ),
        )
        if (submission.spoken) {
            lastAlignmentCueText = text
        }
        return submission
    }

    /** Stops stale framing/guidance speech immediately once the condition resolves. */
    fun silenceTransient() {
        speech.stopTransient()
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
