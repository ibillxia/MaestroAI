package com.maestro.ai.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One stage of the DJ loop, in execution order. */
enum class DjStep {
    /** Load the on-device Gemma engine (once per screen). */
    MODEL,
    /** Look up song background from iTunes / Last.fm / Wikipedia. */
    FACTS,
    /** Turn facts into a spoken script (Gemma, or the template fallback). */
    SCRIPT,
    /** Pause playback + grab audio focus so the voice isn't buried under music. */
    DUCK,
    /** Text-to-speech the script. */
    SPEAK,
    /** Start the song. */
    PLAY,
    /** Wait for the song to end before introducing the next one. */
    WAIT_END
}

enum class DjStepStatus { PENDING, RUNNING, DONE, FAILED, SKIPPED }

data class DjStepState(
    val step: DjStep,
    val status: DjStepStatus = DjStepStatus.PENDING,
    val message: String = "",
    val elapsedMs: Long = 0L,
    val error: String? = null
)

/** Severity of a trace log line — drives the colour in the debug panel. */
enum class DjLogLevel { INFO, WARN, ERROR }

data class DjLogLine(
    val timeMs: Long,
    val level: DjLogLevel,
    val message: String
)

/**
 * Observability for the DJ pipeline.
 *
 * The DJ loop is one long coroutine with several network calls, a multi-second
 * on-device inference and a TTS round trip inside it. When the intro is missing or
 * bland, the only symptom is silence — so every stage reports its status, elapsed
 * time and failure reason here, and the DJ screen renders it.
 *
 * Not thread-confined on purpose: stages run on Main and IO dispatchers, and the
 * worst case for a progress indicator is a lost update, not a torn read.
 */
class DjTrace {

    private val _steps = MutableStateFlow(DjStep.entries.map { DjStepState(it) })
    val steps: StateFlow<List<DjStepState>> = _steps.asStateFlow()

    private val _log = MutableStateFlow<List<DjLogLine>>(emptyList())
    val log: StateFlow<List<DjLogLine>> = _log.asStateFlow()

    private val _currentSong = MutableStateFlow("")
    val currentSong: StateFlow<String> = _currentSong.asStateFlow()

    /** Errors from the current pass — surfaced even when debug mode is off. */
    val errors: List<DjStepState>
        get() = _steps.value.filter { it.status == DjStepStatus.FAILED }

    val activeStep: DjStepState?
        get() = _steps.value.firstOrNull { it.status == DjStepStatus.RUNNING }
            ?: _steps.value.lastOrNull { it.status != DjStepStatus.PENDING }

    /** Start a new pass for [songLabel], clearing previous per-song results. */
    fun beginSong(songLabel: String) {
        _currentSong.value = songLabel
        _steps.value = DjStep.entries.map { DjStepState(it) }
        note(DjLogLevel.INFO, "── $songLabel ──")
    }

    /**
     * Run [block] as [step]. Failures are recorded and swallowed (returning null) so
     * one broken stage doesn't kill the whole DJ session; cancellation propagates.
     */
    suspend fun <T> track(step: DjStep, message: String, block: suspend () -> T): T? {
        setRunning(step, message)
        val start = System.currentTimeMillis()
        return try {
            val value = block()
            setDone(step, System.currentTimeMillis() - start, message)
            value
        } catch (e: CancellationException) {
            setStatus(step, DjStepStatus.SKIPPED, message)
            throw e
        } catch (e: Exception) {
            val reason = e.message?.take(200) ?: e.javaClass.simpleName
            setFailed(step, System.currentTimeMillis() - start, reason)
            note(DjLogLevel.ERROR, "${label(step)}: $reason")
            null
        }
    }

    /** Mark a stage as running outside of [track] (e.g. a polling wait loop). */
    fun running(step: DjStep, message: String = "") {
        setStatus(step, DjStepStatus.RUNNING, message)
    }

    /** Mark a stage as done outside of [track] (e.g. a stage driven by callbacks). */
    fun success(step: DjStep, message: String = "") {
        setStatus(step, DjStepStatus.DONE, message)
    }

    fun skip(step: DjStep, message: String = "") {
        setStatus(step, DjStepStatus.SKIPPED, message)
    }

    /** Record a non-fatal problem: the stage still succeeded, but degraded. */
    fun warn(step: DjStep, reason: String) {
        note(DjLogLevel.WARN, "${label(step)}: $reason")
        _steps.value = _steps.value.map {
            if (it.step == step) it.copy(message = reason) else it
        }
    }

    fun fail(step: DjStep, reason: String) {
        setFailed(step, 0L, reason)
        note(DjLogLevel.ERROR, "${label(step)}: $reason")
    }

    fun note(level: DjLogLevel, message: String) {
        val line = DjLogLine(System.currentTimeMillis(), level, message)
        // Rolling window — a long DJ session would otherwise grow unbounded.
        _log.value = (_log.value + line).takeLast(80)
    }

    fun clearLog() { _log.value = emptyList() }

    fun reset() {
        _steps.value = DjStep.entries.map { DjStepState(it) }
        _currentSong.value = ""
    }

    private fun setRunning(step: DjStep, message: String) =
        setStatus(step, DjStepStatus.RUNNING, message)

    private fun setDone(step: DjStep, elapsedMs: Long, message: String) {
        _steps.value = _steps.value.map {
            if (it.step == step) it.copy(
                status = DjStepStatus.DONE, elapsedMs = elapsedMs, message = message, error = null)
            else it
        }
    }

    private fun setFailed(step: DjStep, elapsedMs: Long, reason: String) {
        _steps.value = _steps.value.map {
            if (it.step == step) it.copy(
                status = DjStepStatus.FAILED, elapsedMs = elapsedMs, error = reason, message = reason)
            else it
        }
    }

    private fun setStatus(step: DjStep, status: DjStepStatus, message: String) {
        _steps.value = _steps.value.map {
            if (it.step == step) it.copy(status = status, message = message) else it
        }
    }

    private fun label(step: DjStep) = when (step) {
        DjStep.MODEL -> "MODEL"
        DjStep.FACTS -> "FACTS"
        DjStep.SCRIPT -> "SCRIPT"
        DjStep.DUCK -> "DUCK"
        DjStep.SPEAK -> "SPEAK"
        DjStep.PLAY -> "PLAY"
        DjStep.WAIT_END -> "WAIT_END"
    }
}
