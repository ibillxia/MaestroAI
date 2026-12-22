package com.maestro.ai.ui.recommend

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.model.Playlist
import com.maestro.ai.data.model.Song
import com.maestro.ai.data.repository.MusicRepository
import com.maestro.ai.player.MusicPlayerManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** In-memory + disk cache so data survives tab switches and app restarts. */
private object RecommendCache {
    var playlists: List<Playlist> = emptyList()
    var newSongs: List<Song> = emptyList()
    var forYouGenrePlaylists: List<Playlist> = emptyList()
    var forYouArtistPlaylists: List<Playlist> = emptyList()
    var forYouPortraitGeneratedAt: Long = 0L
    var loaded: Boolean = false

    fun initFromDisk() {
        if (loaded) return
        val diskPlaylists = PrefsManager.loadRecommendPlaylists()
        val diskSongs = PrefsManager.loadRecommendSongs()
        if (diskPlaylists.isNotEmpty() || diskSongs.isNotEmpty()) {
            playlists = diskPlaylists
            newSongs = diskSongs
            loaded = true
        }
    }

    fun saveToDisk() {
        PrefsManager.saveRecommendPlaylists(playlists)
        PrefsManager.saveRecommendSongs(newSongs)
    }
}

class RecommendViewModel(
    private val repository: MusicRepository = MusicRepository()
) : ViewModel() {

    data class UiState(
        val playlists: List<Playlist> = emptyList(),
        val newSongs: List<Song> = emptyList(),
        val isLoading: Boolean = true,
        val error: String? = null,
        val forYouGenres: List<Playlist> = emptyList(),
        val forYouArtists: List<Playlist> = emptyList(),
        val showApiKeyHint: Boolean = false,
        val selectedPlaylistSongs: List<Song> = emptyList(),
        val selectedPlaylistName: String? = null,
        val loadingPlaylist: Boolean = false
    )

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    init {
        RecommendCache.initFromDisk()
        _uiState.update {
            it.copy(
                playlists = RecommendCache.playlists,
                newSongs = RecommendCache.newSongs,
                isLoading = !RecommendCache.loaded,
                forYouGenres = RecommendCache.forYouGenrePlaylists,
                forYouArtists = RecommendCache.forYouArtistPlaylists
            )
        }
        if (!RecommendCache.loaded) loadData()
        loadForYou()
    }

    fun loadData() {
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            try {
                val p = repository.getRecommendedPlaylists(6)
                val ns = repository.getNewSongs(20)
                val enrichedPlaylists = p.map { playlist ->
                    if (playlist.coverUrl.isNotBlank()) playlist
                    else {
                        try {
                            val songs = repository.getPlaylistSongs(playlist.id)
                            val cover = songs.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl ?: ""
                            playlist.copy(coverUrl = cover, songs = songs)
                        } catch (_: Exception) { playlist }
                    }
                }
                RecommendCache.playlists = enrichedPlaylists
                RecommendCache.newSongs = ns
                RecommendCache.loaded = true
                RecommendCache.saveToDisk()
                _uiState.update {
                    it.copy(playlists = enrichedPlaylists, newSongs = ns, isLoading = false)
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(error = e.message, isLoading = false) }
            }
        }
    }

    private fun loadForYou() {
        viewModelScope.launch {
            val portrait = PrefsManager.loadMusicPortrait()
            when {
                portrait != null && MusicRepository.lastFmApiKey.isNotBlank() -> {
                    if (RecommendCache.forYouPortraitGeneratedAt != portrait.generatedAt
                        || RecommendCache.forYouGenrePlaylists.isEmpty()) {
                        val genres = repository.getForYouGenrePlaylists(portrait, max = 3)
                        val artists = repository.getForYouArtistPlaylists(portrait, max = 3)
                        RecommendCache.forYouGenrePlaylists = genres
                        RecommendCache.forYouArtistPlaylists = artists
                        RecommendCache.forYouPortraitGeneratedAt = portrait.generatedAt
                        _uiState.update { it.copy(forYouGenres = genres, forYouArtists = artists) }
                    }
                }
                portrait != null && MusicRepository.lastFmApiKey.isBlank() -> {
                    _uiState.update { it.copy(showApiKeyHint = true) }
                }
                else -> Unit
            }
        }
    }

    fun openPlaylist(playlist: Playlist, updateCoverIfMissing: Boolean = false) {
        _uiState.update { it.copy(loadingPlaylist = true, selectedPlaylistName = playlist.name) }
        viewModelScope.launch {
            val songs = repository.getPlaylistSongs(playlist.id)
            _uiState.update { it.copy(selectedPlaylistSongs = songs, loadingPlaylist = false) }
            if (updateCoverIfMissing && playlist.coverUrl.isBlank()) {
                val cover = songs.firstOrNull { it.coverUrl.isNotBlank() }?.coverUrl
                if (!cover.isNullOrBlank()) {
                    val updated = _uiState.value.playlists.map {
                        if (it.id == playlist.id) it.copy(coverUrl = cover) else it
                    }
                    RecommendCache.playlists = updated
                    RecommendCache.saveToDisk()
                    _uiState.update { it.copy(playlists = updated) }
                }
            }
        }
    }

    fun play(song: Song, playlist: List<Song>) = MusicPlayerManager.play(song, playlist)
}
