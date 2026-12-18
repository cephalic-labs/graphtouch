package com.cephaliclabs.graphtouch.speech

enum class SpeechPriority {
    SAFETY,
    READY,
    EXERCISE,
    ALIGNMENT,
}

sealed interface SpeechEngineStatus {
    data object Initializing : SpeechEngineStatus

    data class Ready(val voiceName: String) : SpeechEngineStatus

    data class Unavailable(val reason: String) : SpeechEngineStatus

    data class OfflineVoiceMissing(val reason: String) : SpeechEngineStatus

    val visibleMessage: String
        get() = when (this) {
            Initializing -> "Preparing the local English voice."
            is Ready -> "Offline English voice ready: $voiceName."
            is Unavailable ->
                "Offline English voice unavailable: $reason. Install or configure an offline " +
                    "English Text-to-Speech voice, then press Retry voice."
            is OfflineVoiceMissing ->
                "No installed offline English voice was found: $reason. Install an offline " +
                    "English Text-to-Speech voice in Android settings, then press Retry voice."
        }

    val isReady: Boolean get() = this is Ready
}

/**
 * Speech output boundary. Implementations may use local Android TextToSpeech or an
 * accessibility announcement route; no implementation may enable network fallback.
 * [speak] always replaces/cancels any utterance in progress to avoid overlapping cues.
 */
interface SpeechOutput {
    val status: SpeechEngineStatus

    /** True while the output is still speaking a cue, where the engine reports progress. */
    val isSpeaking: Boolean
        get() = false

    fun speak(text: String, utteranceId: String): Boolean

    fun stop()

    fun shutdown()

    fun retry() {}
}

data class SpeechSubmission(
    val text: String?,
    val spoken: Boolean,
    val suppressed: Boolean,
)

data class SpeechConfig(
    val alignmentRepeatIntervalNanos: Long = 4_000_000_000L,
    val alignmentGapAfterMeaningfulNanos: Long = 5_000_000_000L,
)

data class SpeechRequest(
    val text: String,
    val priority: SpeechPriority,
    val transitionKey: String? = null,
    val nowNanos: Long = 0L,
)

/**
 * Pure speech policy: safety cues prioritise/interrupt stale directions, transitions are
 * spoken once by key, alignment prompts are throttled, Pause stops/suppresses automatic
 * speech, Repeat replays the last meaningful (safety/ready/exercise) cue, and all decided
 * text remains available for visible display even if the speech engine is unavailable.
 */
class SpeechController(
    val output: SpeechOutput,
    private val config: SpeechConfig = SpeechConfig(),
) {
    var isPaused: Boolean = false
        private set

    var lastMeaningfulText: String? = null
        private set

    var lastDisplayedText: String? = null
        private set

    private var lastAlignmentAtNanos: Long? = null
    private var lastMeaningfulAtNanos: Long? = null
    private var lastTransitionKey: String? = null
    private var utteranceCounter: Long = 0L

    fun submit(request: SpeechRequest): SpeechSubmission {
        if (isPaused) {
            return SpeechSubmission(text = null, spoken = false, suppressed = true)
        }
        when (request.priority) {
            SpeechPriority.ALIGNMENT -> {
                val lastTime = lastAlignmentAtNanos
                val tooSoonAfterAlignment = lastTime != null &&
                    request.nowNanos - lastTime < config.alignmentRepeatIntervalNanos
                val afterMeaningful = lastMeaningfulAtNanos != null &&
                    request.nowNanos - lastMeaningfulAtNanos!! <
                    config.alignmentGapAfterMeaningfulNanos
                if (tooSoonAfterAlignment || afterMeaningful || output.isSpeaking) {
                    return SpeechSubmission(text = null, spoken = false, suppressed = true)
                }
                lastAlignmentAtNanos = request.nowNanos
                return dispatch(request.text)
            }

            SpeechPriority.SAFETY,
            SpeechPriority.READY,
            SpeechPriority.EXERCISE,
            -> {
                if (request.transitionKey != null && request.transitionKey == lastTransitionKey) {
                    return SpeechSubmission(text = null, spoken = false, suppressed = true)
                }
                if (request.transitionKey != null) {
                    lastTransitionKey = request.transitionKey
                }
                lastMeaningfulText = request.text
                lastMeaningfulAtNanos = request.nowNanos
                return dispatch(request.text)
            }
        }
    }

    fun repeatLast(): SpeechSubmission {
        val text = lastMeaningfulText
            ?: return SpeechSubmission(text = null, spoken = false, suppressed = true)
        return dispatch(text)
    }

    fun pause() {
        isPaused = true
        output.stop()
    }

    fun resume() {
        isPaused = false
    }

    fun shutdown() {
        output.stop()
        output.shutdown()
    }

    private fun dispatch(text: String): SpeechSubmission {
        lastDisplayedText = text
        val utteranceId = "gt-${++utteranceCounter}"
        output.stop()
        val spoken = output.speak(text, utteranceId)
        return SpeechSubmission(text = text, spoken = spoken, suppressed = false)
    }
}
