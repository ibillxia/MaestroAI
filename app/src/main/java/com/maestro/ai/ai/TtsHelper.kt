package com.maestro.ai.ai

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.S
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** Outcome of one utterance. [reason] is null only when the words were spoken. */
data class TtsResult(
    val spoken: Boolean,
    /** Human-readable cause when [spoken] is false. */
    val reason: String? = null,
    /** Non-fatal conditions that still let the voice through but are worth surfacing. */
    val warnings: List<String> = emptyList(),
    val elapsedMs: Long = 0L,
    /** One-line engine snapshot, for the debug panel. */
    val diag: String? = null
) {
    companion object {
        fun ok(elapsedMs: Long, warnings: List<String> = emptyList(), diag: String? = null) =
            TtsResult(true, null, warnings, elapsedMs, diag)

        fun failure(
            reason: String,
            elapsedMs: Long = 0L,
            warnings: List<String> = emptyList(),
            diag: String? = null
        ) = TtsResult(false, reason, warnings, elapsedMs, diag)
    }
}

/**
 * TTS helper wrapping Android TextToSpeech API.
 * Supports Chinese and English based on PrefsManager.language.
 *
 * The DJ speaks while the player owns the music stream, so every utterance grabs
 * transient duckable audio focus first — otherwise the engine's speech is mixed
 * under full-volume music and the caller hears nothing.
 *
 * Engine binding is asynchronous and, historically, silent about its failures: the
 * old code only knew "ready" or "not ready", which is exactly the state this app got
 * stuck in. Init now records its status code, the engine package and the voice that
 * was actually selected, waits longer, rebinds once, and reports which of them failed.
 *
 * Two Android-specific pitfalls are handled explicitly:
 *  - Package visibility: targeting API 30+ requires `<queries>` for
 *    `android.intent.action.TTS_SERVICE` in the manifest, or the engine is invisible
 *    to bindService() and init always fails (see AndroidManifest.xml).
 *  - Missing voice data is a warning, not a fatal error: most engines still speak
 *    with their default voice, and dropping the intro entirely is worse.
 *
 * Long text is split into chunks before being handed to the engine. A single long
 * utterance is the most common reason the DJ's voice dies halfway through a script:
 * engines drop or stop them, and one dropped utterance takes the whole intro with
 * it. Chunking also means a failure names the part that failed instead of blaming
 * `speak()` for everything.
 */
/** What the engine reported for one queued utterance. */
private data class SpeakOutcome(val spoken: Boolean, val reason: String?)

class TtsHelper(context: Context) {

    companion object {
        private const val TAG = "TtsHelper"
        /** How long one binding attempt gets before it is considered stuck. */
        private const val INIT_WAIT_MS = 6_000L
        /** A cold TTS service can miss the first budget, so binding is retried once. */
        private const val MAX_INIT_ATTEMPTS = 2

        /**
         * Utterances are capped at roughly 15 seconds of speech. Chinese engines run
         * around 4-5 characters per second, English ones are measured in words, hence
         * the two separate limits.
         */
        private const val CHUNK_CJK_CHARS = 60
        private const val CHUNK_LATIN_CHARS = 160

        /** Fixed cost per call: queuing, synthesis start-up, focus handover. */
        private const val SPEECH_OVERHEAD_MS = 20_000L

        /**
         * Rough speaking time per character, with room for a slow engine.
         *
         * Chinese engines speak about 4-5 characters per second; English ones are
         * closer to 15. Charging English the Chinese rate would make the safety
         * net so loose that a hung utterance sits there for a minute before
         * anyone calls it a timeout.
         */
        private const val SPEECH_MS_PER_CJK_CHAR = 300L
        private const val SPEECH_MS_PER_LATIN_CHAR = 120L
        /** Safety net: never hang the caller forever. */
        private const val SPEECH_MAX_MS = 120_000L

        /**
         * How many times a rejected `speak()` is retried on a freshly bound engine.
         *
         * `speak()` returns an error when the engine's service connection is gone —
         * the binder died in the background, or the engine never really bound. It
         * fires no callback at all, so the first rejection used to end the intro
         * silently. One rebind recovers it.
         */
        private const val MAX_SPEAK_ATTEMPTS = 2
    }

    private val appContext = context.applicationContext
    private val audioManager: AudioManager by lazy {
        appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    private val lock = Any()

    /** In-flight utterances, so the single progress listener can route completions. */
    private val pending = ConcurrentHashMap<String, CompletableDeferred<SpeakOutcome>>()

    /** Serialises callers of [speakAndWait]; see the guard there for why. */
    private val speechInProgress = AtomicBoolean(false)

    private var tts: TextToSpeech? = null

    @Volatile
    private var ready = false

    /** Result of the last OnInitListener callback; null while still binding. */
    @Volatile
    private var initStatus: Int? = null

    @Volatile
    private var attempts = 0

    @Volatile
    private var engineName: String? = null

    @Volatile
    private var voiceLocale: String? = null

    /** Guards against finalizing the same binding twice (async vs. synchronous init). */
    @Volatile
    private var finalized = false

    @Volatile
    private var released = false

    init {
        ensureEngine()
    }

    /** Start binding if it hasn't started. Safe to call repeatedly; no-op after [release]. */
    fun start() = ensureEngine()

    /** True once the engine has bound and a voice has been selected. */
    val isReady: Boolean get() = ready

    private fun ensureEngine() {
        synchronized(lock) {
            if (released || tts != null) return
            attempts++
            ready = false
            finalized = false
            initStatus = null
            appliedLanguage = null // a fresh engine needs its voice set again
        }

        // A synchronous failure (no engine found) dispatches onInit before this
        // returns, so the status is recorded before the field is assigned below.
        val engine = TextToSpeech(appContext) { status -> onInit(status) }

        synchronized(lock) {
            if (released) {
                runCatching { engine.shutdown() }
                return
            }
            tts = engine
        }
        // Re-check in case the callback arrived while `tts` was still null.
        if (initStatus == TextToSpeech.SUCCESS) finalizeInit(engine)
    }

    private fun onInit(status: Int) {
        val engine: TextToSpeech?
        synchronized(lock) {
            initStatus = status
            engine = tts
        }
        when (status) {
            TextToSpeech.SUCCESS -> {
                Log.i(TAG, "TTS bound (attempt $attempts)")
                engine?.let { finalizeInit(it) }
            }
            TextToSpeech.ERROR -> Log.e(TAG, "TTS binding failed (attempt $attempts): ERROR")
            else -> Log.e(TAG, "TTS binding failed (attempt $attempts): status=$status")
        }
    }

    private fun finalizeInit(engine: TextToSpeech) {
        synchronized(lock) {
            if (finalized) return
            finalized = true
        }
        engineName = engine.defaultEngine?.takeIf { it.isNotBlank() }
            ?: engine.engines?.firstOrNull()?.name
        installListener(engine)
        routeToMusicStream(engine)
        val lang = applyVoice(engine)
        ready = true
        Log.i(TAG, "TTS ready: engine=$engineName voice=$voiceLocale lang=${lang.message ?: "ok"}")
    }

    /**
     * One listener for the life of the engine, instead of one per utterance: installing
     * it inside the coroutine raced with the engine's own callbacks and occasionally
     * dropped onDone, leaving the caller suspended until the safety timeout.
     */
    private fun installListener(engine: TextToSpeech) {
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) = finish(utteranceId, SpeakOutcome(true, null))

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) =
                finish(utteranceId, SpeakOutcome(false, S.ttsEngineError(-1)))

            override fun onError(utteranceId: String?, errorCode: Int) {
                Log.e(TAG, "utterance error: $utteranceId code=$errorCode")
                finish(utteranceId, SpeakOutcome(false, S.ttsEngineError(errorCode)))
            }

            /**
             * Fires both when we silence the engine ourselves and when something
             * external takes the audio focus away. Only the latter is a real failure,
             * but neither delivers `onDone`, so both have to release the caller.
             */
            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                Log.w(TAG, "utterance stopped: $utteranceId interrupted=$interrupted")
                finish(utteranceId, SpeakOutcome(false, S.ttsInterrupted))
            }
        })
    }

    private fun finish(utteranceId: String?, outcome: SpeakOutcome) {
        val id = utteranceId ?: return
        pending.remove(id)?.complete(outcome)
    }

    /**
     * Speech goes out on the music stream: it is then ducked by the audio focus
     * request below and follows the media volume the listener is already using.
     */
    private fun routeToMusicStream(engine: TextToSpeech) {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        if (engine.setAudioAttributes(attrs) != TextToSpeech.SUCCESS) {
            Log.w(TAG, "engine rejected setAudioAttributes; using its default routing")
        }
    }

    /** Result of picking a voice: [fatal] blocks speaking, [message] is surfaced either way. */
    private data class LangResult(val fatal: Boolean, val message: String?)

    /**
     * App language the current engine was configured for. `setLanguage()` is not
     * free — and calling it while the engine is mid-utterance can cut the speech
     * short — so it runs once per engine and language instead of once per chunk.
     */
    @Volatile
    private var appliedLanguage: String? = null

    @Volatile
    private var lastLangResult = LangResult(false, null)

    /** Configure the voice for the current app language, once per engine + language. */
    private fun applyVoice(engine: TextToSpeech): LangResult {
        val key = if (PrefsManager.isEnglish) "en" else "zh"
        if (appliedLanguage == key) return lastLangResult
        appliedLanguage = key
        lastLangResult = selectVoice(engine)
        return lastLangResult
    }

    /** Pick the best available voice for the current app language. */
    @Suppress("DEPRECATION")
    private fun selectVoice(engine: TextToSpeech): LangResult {
        val candidates = LinkedHashSet<Locale>().apply {
            if (PrefsManager.isEnglish) {
                add(Locale.US); add(Locale.ENGLISH); add(Locale.UK)
            } else {
                add(Locale.SIMPLIFIED_CHINESE); add(Locale.CHINESE); add(Locale.CHINA)
            }
        }

        var missing: String? = null
        for (loc in candidates) {
            when (val r = engine.setLanguage(loc)) {
                TextToSpeech.LANG_AVAILABLE,
                TextToSpeech.LANG_COUNTRY_AVAILABLE,
                TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE -> {
                    voiceLocale = loc.toLanguageTag()
                    return LangResult(false, null)
                }
                TextToSpeech.LANG_MISSING_DATA -> {
                    missing = missing ?: S.ttsLangMissing(loc.displayLanguage)
                    Log.w(TAG, "no voice data for $loc")
                }
                else -> Log.w(TAG, "setLanguage($loc) -> $r")
            }
        }

        voiceLocale = null
        val requested = if (PrefsManager.isEnglish) Locale.US else Locale.SIMPLIFIED_CHINESE
        return if (missing != null) LangResult(false, missing)
        else LangResult(true, S.ttsLangNotSupported(requested.displayLanguage))
    }

    /**
     * Wait until the engine reports success or fails, up to [INIT_WAIT_MS].
     * Returns as soon as a definitive status is known rather than burning the budget.
     */
    private suspend fun waitForInit() {
        val start = System.currentTimeMillis()
        while (System.currentTimeMillis() - start < INIT_WAIT_MS) {
            if (ready) return
            val status = initStatus
            if (status != null && status != TextToSpeech.SUCCESS) return
            delay(100)
        }
    }

    /**
     * Make sure the engine is usable, rebinding once if the first attempt failed or
     * stalled. Returns a readable reason when it isn't.
     */
    private suspend fun ensureReady(): String? {
        if (ready) return null
        waitForInit()
        if (ready) return null

        while (attempts < MAX_INIT_ATTEMPTS) {
            val before = attempts
            Log.w(TAG, "TTS init attempt $before incomplete (status=$initStatus); rebinding")
            restart()
            if (attempts == before) break // released, or an engine already exists
            waitForInit()
            if (ready) return null
        }

        val status = initStatus
        return if (status != null && status != TextToSpeech.SUCCESS) S.ttsInitFailed(status)
        else S.ttsNotReady
    }

    /** Drop the current engine and bind a fresh one. */
    private suspend fun restart() {
        val previous = synchronized(lock) {
            val t = tts
            tts = null
            ready = false
            initStatus = null
            t
        }
        if (previous != null) {
            withContext(Dispatchers.IO) { runCatching { previous.stop(); previous.shutdown() } }
        }
        withContext(Dispatchers.Main.immediate) { ensureEngine() }
    }

    /** Duck whatever else holds the music stream (ExoPlayer) while we talk. */
    private fun requestFocus(): Boolean {
        if (focusRequest != null) return true
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setOnAudioFocusChangeListener { }
            .build()
        val granted = audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (granted) {
            focusRequest = request
        } else {
            Log.w(TAG, "Audio focus denied; speech may be mixed under playback")
        }
        return granted
    }

    private var focusRequest: AudioFocusRequest? = null

    private fun abandonFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    /** True when the media stream is muted — speech would be inaudible regardless. */
    fun isMediaMuted(): Boolean =
        audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0

    fun speak(text: String) {
        if (text.isBlank() || !ready) return
        val engine = tts ?: return
        applyVoice(engine)
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "maestro_tts_${System.nanoTime()}")
    }

    /**
     * Speak [text] and suspend until it has been read out, fails, or the budget
     * runs out. Waits for (and if necessary retries) engine initialization, and holds
     * duckable audio focus for the whole utterance.
     *
     * The text is split into chunks first (see [splitForSpeech]) and every chunk is
     * queued before the first one finishes, so the parts play back-to-back without a
     * gap while the caller still gets a result per chunk.
     */
    suspend fun speakAndWait(text: String): TtsResult {
        if (text.isBlank()) return TtsResult.failure("empty script")

        // One utterance at a time. The first chunk is queued with QUEUE_FLUSH, so a
        // second caller would cut the first one off mid-sentence. This is not a
        // theoretical case: the debug panel's "test voice" button sits right next
        // to a running DJ, and tapping it is the obvious thing to try.
        if (!speechInProgress.compareAndSet(false, true)) {
            Log.w(TAG, "speakAndWait called while another utterance is in flight; ignored")
            return TtsResult.failure(S.ttsBusy, 0L, diag = diagnostics())
        }

        return try {
            speakOnce(text)
        } finally {
            speechInProgress.set(false)
        }
    }

    private suspend fun speakOnce(text: String): TtsResult {
        val start = System.currentTimeMillis()
        fun elapsed() = System.currentTimeMillis() - start

        val trimmed = text.trim()
        val cjk = isMostlyCjk(trimmed)
        val chunks = splitForSpeech(trimmed)
        val perChar = if (cjk) SPEECH_MS_PER_CJK_CHAR else SPEECH_MS_PER_LATIN_CHAR
        val budget = (SPEECH_OVERHEAD_MS + trimmed.length * perChar).coerceAtMost(SPEECH_MAX_MS)
        if (chunks.size > 1) {
            Log.d(TAG, "speaking ${trimmed.length} chars as ${chunks.size} chunks (budget ${budget}ms)")
        }

        val warnings = mutableListOf<String>()

        // A rejected speak() means the engine's service connection is gone — it
        // fires no callback, so without a retry the whole intro is lost silently
        // and the DJ just goes quiet. One rebind on a fresh engine recovers it.
        for (attempt in 0 until MAX_SPEAK_ATTEMPTS) {
            val unavailable = ensureReady()
            if (unavailable != null) {
                Log.w(TAG, "TTS unavailable: $unavailable")
                return TtsResult.failure(unavailable, elapsed(), warnings, diagnostics())
            }

            val engine = tts
                ?: return TtsResult.failure(S.ttsNotReady, elapsed(), warnings, diagnostics())

            val lang = applyVoice(engine)
            if (lang.fatal) {
                return TtsResult.failure(
                    lang.message ?: S.ttsFailed("language"), elapsed(), warnings, diagnostics()
                )
            }
            lang.message?.let { if (it !in warnings) warnings += it }

            if (!requestFocus() && S.ttsFocusDenied !in warnings) warnings += S.ttsFocusDenied
            if (isMediaMuted() && S.ttsVolumeZero !in warnings) warnings += S.ttsVolumeZero

            val spoken = try {
                speakChunks(engine, chunks, budget, start, attempt, warnings)
            } finally {
                abandonFocus()
            }
            if (spoken != null) return spoken

            // No point rebinding for an attempt that isn't going to happen.
            if (attempt + 1 < MAX_SPEAK_ATTEMPTS) {
                Log.w(TAG, "speak() rejected; rebinding engine (attempt ${attempt + 1})")
                restart()
            }
        }

        // Every attempt was turned away before a single word reached the engine.
        return TtsResult.failure(
            S.ttsRejected(TextToSpeech.ERROR), elapsed(), warnings, diagnostics()
        )
    }

    /**
     * Queue every [chunks] on [engine] up front, then wait for them in order.
     *
     * Returns the outcome, or **null when the engine refused the text**. A rejected
     * `speak()` delivers no callback of any kind, so "no news" here is not the same
     * as "still speaking" — only the caller knows whether a rebind is worth trying.
     */
    private suspend fun speakChunks(
        engine: TextToSpeech,
        chunks: List<String>,
        budget: Long,
        start: Long,
        attempt: Int,
        warnings: List<String>
    ): TtsResult? {
        fun elapsed() = System.currentTimeMillis() - start
        val ids = List(chunks.size) { "maestro_tts_${System.nanoTime()}_${attempt}_$it" }
        val waits = ids.map { id -> CompletableDeferred<SpeakOutcome>().also { pending[id] = it } }

        return try {
            withTimeout(budget) {
                // Queue everything before waiting on any of it: queueing the next
                // chunk only after the previous one finished leaves an audible gap.
                for (i in chunks.indices) {
                    val mode = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
                    val code = engine.speak(chunks[i], mode, null, ids[i])
                    if (code != TextToSpeech.SUCCESS) {
                        Log.e(TAG, "speak() rejected (code=$code) for ${ids[i]}")
                        dropPending(ids)
                        engine.stop()
                        return@withTimeout null
                    }
                }

                for (i in waits.indices) {
                    val outcome = waits[i].await()
                    if (!outcome.spoken) {
                        // Drop the rest so the DJ can't resume mid-sentence.
                        dropPending(ids)
                        engine.stop()
                        val reason = outcome.reason ?: S.ttsFailed("unknown")
                        return@withTimeout TtsResult.failure(
                            if (chunks.size > 1) "${S.ttsChunkFailed(i, chunks.size)}：$reason"
                            else reason,
                            elapsed(), warnings, diagnostics()
                        )
                    }
                }
                TtsResult.ok(elapsed(), warnings, diagnostics())
            }
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "TTS timed out after ${budget}ms (${chunks.size} chunk(s))")
            dropPending(ids)
            engine.stop()
            TtsResult.failure(S.ttsTimedOut, elapsed(), warnings, diagnostics())
        } catch (e: CancellationException) {
            // Stop button, or leaving the screen: the voice has to actually go quiet.
            Log.d(TAG, "utterance cancelled (${ids.size} chunk(s))")
            dropPending(ids)
            engine.stop()
            throw e
        }
    }

    private fun dropPending(ids: List<String>) {
        ids.forEach { pending.remove(it)?.cancel() }
    }

    /**
     * Cut [text] into utterance-sized chunks at sentence boundaries.
     *
     * A single long utterance is the most common reason an intro dies halfway
     * through — engines stop or drop them, and one lost utterance takes the whole
     * script with it. Chunks are also what make a failure reportable per part.
     */
    private fun splitForSpeech(text: String): List<String> {
        val limit = if (isMostlyCjk(text)) CHUNK_CJK_CHARS else CHUNK_LATIN_CHARS
        if (text.length <= limit) return listOf(text)

        val sentences = mutableListOf<String>()
        var start = 0
        for (i in text.indices) {
            if (isSentenceEnd(text, i)) {
                val piece = text.substring(start, i + 1)
                if (piece.isNotBlank()) sentences += piece
                start = i + 1
            }
        }
        if (start < text.length) {
            val tail = text.substring(start)
            if (tail.isNotBlank()) sentences += tail
        }

        val chunks = mutableListOf<String>()
        var current = StringBuilder()
        for (sentence in sentences) {
            if (sentence.length > limit) {
                // A rambling sentence must not become one oversized utterance,
                // wherever it appears. Flush what is queued first, then break it up:
                // carrying it in `current` instead would emit the whole thing at the
                // end of the loop, which is the exact failure chunking exists to
                // prevent. "Short opener, then one enormous run-on" is a very common
                // shape for a small model that has lost the thread.
                if (current.isNotBlank()) {
                    chunks += current.toString()
                    current = StringBuilder()
                }
                sentence.chunked(limit).forEach { chunks += it }
            } else if (current.length + sentence.length > limit) {
                chunks += current.toString()
                current = StringBuilder(sentence)
            } else {
                current.append(sentence)
            }
        }
        if (current.isNotBlank()) chunks += current.toString()

        return chunks.filter { it.isNotBlank() }.ifEmpty { listOf(text) }
    }

    private fun isSentenceEnd(text: String, i: Int): Boolean {
        val ch = text[i]
        if (ch in "。！？；!?;\n") return true
        // English: only a period that ends a word, so "3.5" and "U.S." stay intact.
        return ch == '.' && (i == text.lastIndex || text[i + 1].isWhitespace())
    }

    private fun isMostlyCjk(text: String): Boolean {
        var cjk = 0
        for (ch in text) if (ch in '\u4e00'..'\u9fff') cjk++
        return cjk * 2 >= text.length
    }

    /**
     * Bring the engine up ahead of the first utterance. Call this while the song is
     * still being prepared: binding can take a second or two, and doing it inline
     * would put that delay between "the music stops" and "the DJ starts talking".
     * Returns a readable reason when the engine cannot be brought up.
     */
    suspend fun prewarm(): String? = ensureReady()

    /** One-line engine snapshot for the debug panel. */
    fun diagnostics(): String {
        val vol = try { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) } catch (_: Exception) { -1 }
        val max = try { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) } catch (_: Exception) { -1 }
        return S.ttsDiag(
            ready = ready,
            status = initStatus?.toString() ?: "…",
            engine = engineName ?: "—",
            locale = voiceLocale ?: "—",
            volume = "$vol/$max"
        )
    }

    val isSpeaking: Boolean get() = tts?.isSpeaking == true

    fun stop() {
        tts?.stop()
    }

    fun release() {
        synchronized(lock) {
            released = true
        }
        val engine = synchronized(lock) {
            val t = tts
            tts = null
            t
        }
        pending.values.forEach { it.cancel() }
        pending.clear()
        abandonFocus()
        engine?.let { runCatching { it.stop(); it.shutdown() } }
        ready = false
        initStatus = null
        appliedLanguage = null
    }
}
