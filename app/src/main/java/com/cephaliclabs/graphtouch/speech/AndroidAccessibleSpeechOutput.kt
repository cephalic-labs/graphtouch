package com.cephaliclabs.graphtouch.speech

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityManager

/**
 * Routes speech to Android accessibility announcements when TalkBack/touch exploration is
 * active, and to the local offline TextToSpeech adapter otherwise. This prevents app speech
 * and TalkBack from talking over each other while keeping all cues available visibly.
 */
class AndroidAccessibleSpeechOutput(
    context: Context,
    private val announceForTalkBack: (String) -> Unit,
    onStatusChanged: (SpeechEngineStatus) -> Unit,
) : SpeechOutput {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ttsOutput = AndroidTextToSpeechOutput(appContext, onStatusChanged)
    @Volatile
    private var closed = false

    override val status: SpeechEngineStatus
        get() = ttsOutput.status

    override val isSpeaking: Boolean
        get() = ttsOutput.isSpeaking

    override fun speak(text: String, utteranceId: String): Boolean {
        if (closed) return false
        val accessibilityManager =
            appContext.getSystemService(AccessibilityManager::class.java)
        if (accessibilityManager?.isTouchExplorationEnabled == true) {
            mainHandler.post {
                if (!closed) announceForTalkBack(text)
            }
            return true
        }
        return ttsOutput.speak(text, utteranceId)
    }

    override fun stop() {
        ttsOutput.stop()
    }

    override fun shutdown() {
        if (closed) return
        closed = true
        ttsOutput.shutdown()
    }

    override fun retry() {
        ttsOutput.retry()
    }
}
