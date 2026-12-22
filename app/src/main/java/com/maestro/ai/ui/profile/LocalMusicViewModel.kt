package com.maestro.ai.ui.profile

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.maestro.ai.ai.GemmaCoordinator
import com.maestro.ai.ai.MusicPortraitGenerator
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.model.MusicPortrait
import com.maestro.ai.data.model.Song
import com.maestro.ai.data.repository.LocalMusicScanner
import com.maestro.ai.player.MusicPlayerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LocalMusicViewModel(application: Application) : AndroidViewModel(application) {

    data class UiState(
        val localSongCount: Int = LocalMusicScanner.getCachedCount(),
        val lastScanTime: Long = LocalMusicScanner.getLastScanTime(),
        val isScanning: Boolean = false,
        val showLocalSongs: Boolean = false,
        val localSongs: List<Song> = LocalMusicScanner.getCached(),
        val portrait: MusicPortrait? = PrefsManager.loadMusicPortrait(),
        val isEnglish: Boolean = PrefsManager.isEnglish
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    val portraitProgress = MusicPortraitGenerator.progress
    val gemmaOwner = GemmaCoordinator.currentOwner

    fun scan() {
        _uiState.update { it.copy(isScanning = true) }
        viewModelScope.launch {
            val songs = withContext(Dispatchers.IO) {
                LocalMusicScanner.scan(getApplication())
            }
            _uiState.update {
                it.copy(localSongs = songs, localSongCount = songs.size,
                    lastScanTime = System.currentTimeMillis(), isScanning = false)
            }
        }
    }

    fun generatePortrait() {
        viewModelScope.launch {
            MusicPortraitGenerator.generate(getApplication())
            _uiState.update { it.copy(portrait = PrefsManager.loadMusicPortrait()) }
        }
    }

    fun toggleShowLocalSongs() {
        _uiState.update { it.copy(showLocalSongs = !it.showLocalSongs) }
    }

    fun play(song: Song, playlist: List<Song>) = MusicPlayerManager.play(song, playlist)
}
