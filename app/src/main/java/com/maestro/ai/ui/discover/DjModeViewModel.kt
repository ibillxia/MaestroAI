package com.maestro.ai.ui.discover

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.maestro.ai.ai.DjBrain
import com.maestro.ai.ai.Gemma4Client
import com.maestro.ai.ai.TtsHelper
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.model.Song
import com.maestro.ai.data.repository.MusicRepository
import com.maestro.ai.player.MusicPlayerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class DjState { IDLE, PLAYING_SONG, DJ_TALKING }

class DjModeViewModel(application: Application) : AndroidViewModel(application) {

    data class UiState(
        val djQueue: List<Song> = emptyList(),
        val isDjActive: Boolean = false,
        val djState: DjState = DjState.IDLE,
        val currentDjScript: String = "",
        val currentQueueIndex: Int = 0,
        val searchQuery: String = "",
        val searchResults: List<Song> = emptyList(),
        val isSearching: Boolean = false,
        val showSearch: Boolean = false
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private val djBrain = DjBrain()
    private val ttsHelper = TtsHelper(application)
    private val repository = MusicRepository()
    private val gemmaClient = Gemma4Client()
    private var djJob: Job? = null

    init {
        // Load DJ queue: persisted > current playlist > empty
        val saved = PrefsManager.loadDjQueue()
        val fallback = if (saved.isNotEmpty()) saved else MusicPlayerManager.state.value.playlist
        _uiState.update { it.copy(djQueue = fallback) }

        // Initialize Gemma model for DJ commentary
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val customDir = PrefsManager.modelDir.takeIf { it.isNotBlank() }
                if (Gemma4Client.isModelAvailable(false, application, customDir) ||
                    Gemma4Client.isModelAvailable(true, application, customDir)) {
                    val useFull = !Gemma4Client.isModelAvailable(false, application, customDir)
                    gemmaClient.initModel(application, useFull, customDir, PrefsManager.isEnglish)
                }
            } catch (e: Exception) {
                Log.w("DjMode", "Gemma init skipped: ${e.message}")
            }
        }
    }

    private fun setQueue(queue: List<Song>) {
        _uiState.update { it.copy(djQueue = queue) }
        PrefsManager.saveDjQueue(queue)
    }

    fun clearQueue() = setQueue(emptyList())

    fun removeFromQueue(index: Int) {
        setQueue(_uiState.value.djQueue.toMutableList().also { it.removeAt(index) })
    }

    fun toggleSearch() {
        _uiState.update { it.copy(showSearch = !it.showSearch) }
    }

    fun onSearchQueryChange(value: String) {
        _uiState.update { it.copy(searchQuery = value) }
    }

    fun searchSongs() {
        val query = _uiState.value.searchQuery
        if (query.isBlank()) return
        _uiState.update { it.copy(isSearching = true) }
        viewModelScope.launch {
            val results = try { repository.searchSongs(query, 10) } catch (_: Exception) { emptyList() }
            _uiState.update { it.copy(searchResults = results, isSearching = false) }
        }
    }

    fun addToQueue(song: Song) {
        val state = _uiState.value
        if (state.djQueue.any { it.id == song.id }) return
        setQueue(state.djQueue + song)
        // Generate and speak a brief intro for the added song
        if (!state.isDjActive) {
            viewModelScope.launch {
                val intro = djBrain.generateIntro(song, gemmaClient.takeIf { it.isInitialized })
                _uiState.update { it.copy(currentDjScript = intro, djState = DjState.DJ_TALKING) }
                ttsHelper.speakAndWait(intro)
                _uiState.update { it.copy(djState = DjState.IDLE, currentDjScript = "") }
            }
        }
    }

    fun startDj() {
        if (_uiState.value.djQueue.isEmpty()) return
        _uiState.update { it.copy(isDjActive = true, currentQueueIndex = 0) }

        djJob = viewModelScope.launch {
            while (isActive && _uiState.value.isDjActive &&
                _uiState.value.currentQueueIndex < _uiState.value.djQueue.size) {
                val queue = _uiState.value.djQueue
                val index = _uiState.value.currentQueueIndex
                val currentSong = queue[index]

                // DJ introduces the song BEFORE playing it
                _uiState.update { it.copy(djState = DjState.DJ_TALKING) }
                val prevSong = if (index > 0) queue[index - 1] else null
                val introScript = if (index == 0) {
                    djBrain.generateIntro(currentSong, gemmaClient.takeIf { it.isInitialized })
                } else {
                    djBrain.generateScript(prevSong, currentSong, gemmaClient.takeIf { it.isInitialized })
                }
                _uiState.update { it.copy(currentDjScript = introScript) }
                ttsHelper.speakAndWait(introScript)

                if (!_uiState.value.isDjActive || !isActive) break

                // Play the song after DJ intro
                _uiState.update { it.copy(djState = DjState.PLAYING_SONG, currentDjScript = "") }
                MusicPlayerManager.play(currentSong, queue)

                // Wait for song to finish (poll every 500ms)
                while (isActive && _uiState.value.isDjActive) {
                    delay(500)
                    val ps = MusicPlayerManager.state.value
                    if (!ps.isPlaying && ps.position > 0 && ps.duration > 0 &&
                        ps.position >= ps.duration - 500) break
                    if (!ps.isPlaying && ps.position == 0L && !ps.isLoading) {
                        delay(2000) // Wait for playback to start
                        if (!MusicPlayerManager.state.value.isPlaying) break
                    }
                }

                if (!_uiState.value.isDjActive || !isActive) break

                _uiState.update { it.copy(currentQueueIndex = it.currentQueueIndex + 1) }
            }

            _uiState.update {
                it.copy(isDjActive = false, djState = DjState.IDLE, currentDjScript = "")
            }
        }
    }

    fun stopDj() {
        _uiState.update {
            it.copy(isDjActive = false, djState = DjState.IDLE, currentDjScript = "")
        }
        djJob?.cancel()
        djJob = null
        ttsHelper.stop()
        MusicPlayerManager.pause()
    }

    override fun onCleared() {
        djJob?.cancel()
        ttsHelper.stop()
        ttsHelper.release()
        gemmaClient.releaseIfIdle()
    }
}
