package com.cephaliclabs.graphtouch.speech

import android.content.Context
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import java.util.Locale

/**
 * Local Android TextToSpeech adapter. It selects only an installed offline English voice
 * (`Voice.isNetworkConnectionRequired == false`), never enables network fallback, exposes
 * explicit unavailability/offline-voice-missing status, and supports explicit retry.
 */
class AndroidTextToSpeechOutput(
    context: Context,
    private val onStatusChanged: (SpeechEngineStatus) -> Unit,
) : SpeechOutput {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null
    private var closed = false

    @Volatile
    private var speaking = false
    @Volatile
    private var speakingSinceNanos = 0L
    @Volatile
    private var currentId: String? = null

    @Volatile
    override var status: SpeechEngineStatus = SpeechEngineStatus.Initializing
        private set

    override val isSpeaking: Boolean
        get() = speaking &&
            System.nanoTime() - speakingSinceNanos < SPEAKING_TIMEOUT_NANOS

    private fun markSpeaking() {
        speaking = true
        speakingSinceNanos = System.nanoTime()
    }

    private fun markNotSpeaking() {
        currentId = null
        speaking = false
        speakingSinceNanos = 0L
    }

    init {
        initialize()
    }

    private fun initialize() {
        updateStatus(SpeechEngineStatus.Initializing)
        tts = TextToSpeech(appContext) { result ->
            mainHandler.post {
                if (closed) return@post
                if (result == TextToSpeech.SUCCESS) {
                    configureOfflineEnglishVoice()
                } else {
                    updateStatus(SpeechEngineStatus.Unavailable("TextToSpeech initialisation failed"))
                }
            }
        }
    }

    private fun configureOfflineEnglishVoice() {
        val engine = tts
        if (engine == null) {
            updateStatus(SpeechEngineStatus.Unavailable("TextToSpeech engine is not attached"))
            return
        }
        val voices: List<Voice>? = try {
            engine.voices?.toList()
        } catch (_: Throwable) {
            null
        }
        if (voices == null) {
            updateStatus(SpeechEngineStatus.Unavailable("Could not query installed voices"))
            return
        }
        val offlineEnglish = voices.filter { voice ->
            voice.locale.language.equals("en", ignoreCase = true) &&
                !voice.isNetworkConnectionRequired
        }
        if (offlineEnglish.isEmpty()) {
            updateStatus(
                SpeechEngineStatus.OfflineVoiceMissing(
                    "no installed offline English voice reported by the TTS engine",
                ),
            )
            return
        }
        val ordered = offlineEnglish.sortedWith(
            compareByDescending<Voice> { it.locale.country.equals("US", ignoreCase = true) }
                .thenByDescending { it.quality }
                .thenBy { it.name },
        )
        var selected: Voice? = null
        for (candidate in ordered) {
            if (engine.setVoice(candidate) == TextToSpeech.SUCCESS) {
                selected = candidate
                break
            }
        }
        if (selected == null) {
            updateStatus(
                SpeechEngineStatus.OfflineVoiceMissing(
                    "installed offline English voice could not be selected",
                ),
            )
            return
        }
        val activeVoice = engine.voice
        if (activeVoice?.isNetworkConnectionRequired == true) {
            updateStatus(
                SpeechEngineStatus.OfflineVoiceMissing(
                    "selected voice requires a network connection",
                ),
            )
            return
        }
        engine.setSpeechRate(0.92f)
        engine.setPitch(1.0f)
        engine.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    mainHandler.post { if (!closed && currentId != null && currentId == utteranceId) markSpeaking() }
                }

                // QUEUE_FLUSH may deliver the old cue's stop after the new one starts.
                private fun finished(id: String?) {
                    mainHandler.post { if (currentId == id) markNotSpeaking() }
                }

                override fun onDone(utteranceId: String?) {
                    finished(utteranceId)
                }

                @Suppress("OVERRIDE_DEPRECATION")
                override fun onError(utteranceId: String?) {
                    finished(utteranceId)
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    finished(utteranceId)
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    finished(utteranceId)
                }
            },
        )
        try {
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
        } catch (_: Throwable) {
            // Audio attributes are best-effort; offline voice selection remains valid.
        }
        val locale = activeVoice?.locale ?: selected.locale
        updateStatus(SpeechEngineStatus.Ready("${activeVoice?.name ?: selected.name} (${locale.toLanguageTag()})"))
    }

    override fun speak(text: String, utteranceId: String): Boolean {
        if (closed || status !is SpeechEngineStatus.Ready) return false
        val engine = tts ?: return false
        return try {
            val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
            if (result == TextToSpeech.SUCCESS) {
                currentId = utteranceId
                markSpeaking()
                true
            } else {
                markNotSpeaking()
                updateStatus(SpeechEngineStatus.Unavailable("TextToSpeech speak() returned error"))
                false
            }
        } catch (error: Throwable) {
            markNotSpeaking()
            updateStatus(SpeechEngineStatus.Unavailable(error.message ?: "TextToSpeech error"))
            false
        }
    }

    override fun stop() {
        markNotSpeaking()
        try {
            tts?.stop()
        } catch (_: Throwable) {
        }
    }

    override fun shutdown() {
        if (closed) return
        closed = true
        markNotSpeaking()
        try {
            tts?.stop()
            tts?.shutdown()
        } catch (_: Throwable) {
        }
        tts = null
    }

    override fun retry() {
        if (closed) return
        mainHandler.post {
            if (closed) return@post
            markNotSpeaking()
            try {
                tts?.stop()
                tts?.shutdown()
            } catch (_: Throwable) {
            }
            tts = null
            initialize()
        }
    }

    private fun updateStatus(newStatus: SpeechEngineStatus) {
        if (status == newStatus) return
        status = newStatus
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (!closed) onStatusChanged(newStatus)
        } else {
            mainHandler.post {
                if (!closed) onStatusChanged(newStatus)
            }
        }
    }

    companion object {
        private const val SPEAKING_TIMEOUT_NANOS = 20_000_000_000L
        val preferredLanguage: Locale = Locale.US
    }
}
