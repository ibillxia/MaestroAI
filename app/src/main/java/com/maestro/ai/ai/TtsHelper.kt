package com.maestro.ai.ai

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.maestro.ai.data.PrefsManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume

/**
 * TTS helper wrapping Android TextToSpeech API.
 * Supports Chinese and English based on PrefsManager.language.
 */
class TtsHelper(context: Context) {

    companion object {
        private const val TAG = "TtsHelper"
        private const val MAX_WAIT_MS = 5000L // Max wait for TTS engine init
    }

    private var tts: TextToSpeech? = null
    private var ready = false

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ready = true
                updateLanguage()
                Log.d(TAG, "TTS initialized")
            } else {
                Log.e(TAG, "TTS init failed: $status")
            }
        }
    }

    fun updateLanguage() {
        val locale = if (PrefsManager.isEnglish) Locale.US else Locale.CHINA
        tts?.language = locale
    }

    /** Wait for TTS engine to be ready (up to MAX_WAIT_MS). */
    private suspend fun awaitReady(): Boolean {
        if (ready) return true
        val start = System.currentTimeMillis()
        while (!ready && System.currentTimeMillis() - start < MAX_WAIT_MS) {
            delay(100)
        }
        return ready
    }

    fun speak(text: String) {
        if (!ready) return
        updateLanguage()
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "maestro_tts_${System.currentTimeMillis()}")
    }

    /**
     * Speak text and suspend until TTS finishes or is cancelled.
     * Waits for TTS engine initialization if needed.
     */
    suspend fun speakAndWait(text: String): Boolean {
        if (!awaitReady()) {
            Log.w(TAG, "TTS not ready after waiting, skipping: $text")
            return false
        }
        updateLanguage()
        val id = "maestro_tts_${System.currentTimeMillis()}"

        return suspendCancellableCoroutine { cont ->
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == id && cont.isActive) cont.resume(true)
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == id && cont.isActive) cont.resume(false)
                }
            })
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
            cont.invokeOnCancellation { tts?.stop() }
        }
    }

    val isSpeaking: Boolean get() = tts?.isSpeaking == true

    fun stop() { tts?.stop() }

    fun release() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        ready = false
    }
}
