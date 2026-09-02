package com.maestro.ai.player

import android.content.Context
import android.util.Log
import androidx.annotation.MainThread
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.model.PlayHistoryEntry
import com.maestro.ai.data.model.Song
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Singleton ExoPlayer manager. Handles playback, queue, state, and persistence.
 */
object MusicPlayerManager {

    private const val TAG = "MusicPlayer"
    private const val MAX_HISTORY = 5000
    private var player: ExoPlayer? = null
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    data class PlaybackState(
        val currentSong: Song? = null,
        val isPlaying: Boolean = false,
        val position: Long = 0L,
        val duration: Long = 0L,
        val playlist: List<Song> = emptyList(),
        val currentIndex: Int = -1,
        val isLoading: Boolean = false,
        /**
         * Monotonic marker bumped to [System.currentTimeMillis] every time a song
         * reaches the end. Callers (AI DJ) snapshot it before [play] and wait for the
         * value to change instead of guessing from position/duration.
         */
        val songEndedAt: Long = 0L
    )

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    // Play history — persisted via PrefsManager
    /** Play history entries — newest first. Includes timestamps (Task 3+). */
    private val _history = MutableStateFlow<List<PlayHistoryEntry>>(emptyList())
    val history: StateFlow<List<PlayHistoryEntry>> = _history.asStateFlow()

    /**
     * Backwards-compatible flat song list for legacy UI consumers (e.g. ProfileScreen
     * before Task 22 rewrite). New code should consume `history` directly to retain timestamps.
     */
    val historySongs: StateFlow<List<Song>> = _history
        .map { entries -> entries.map(PlayHistoryEntry::song) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private var progressJob: Job? = null

    /**
     * When true (default) the player jumps to the next track on [Player.STATE_ENDED].
     * AI DJ drives its own queue and needs the player to simply stop, so it turns
     * this off while a session is running — otherwise the DJ's "wait for song end"
     * loop never observes an end and never gets to talk again.
     */
    @Volatile
    private var autoAdvance = true

    fun setAutoAdvanceEnabled(enabled: Boolean) {
        autoAdvance = enabled
    }

    fun init(context: Context) {
        if (player != null) return

        // Restore persisted history (v2, with timestamps)
        _history.value = PrefsManager.loadPlayHistoryV2()

        // Restore persisted current playlist
        val savedPlaylist = PrefsManager.loadCurrentPlaylist()
        if (savedPlaylist.isNotEmpty()) {
            _state.value = _state.value.copy(playlist = savedPlaylist)
        }

        player = ExoPlayer.Builder(context).build().apply {
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    updateState()
                    if (playbackState == Player.STATE_ENDED) {
                        // Always publish the end marker; advance only when we own the queue.
                        _state.value = _state.value.copy(songEndedAt = System.currentTimeMillis())
                        if (autoAdvance) playNext()
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    updateState()
                    if (isPlaying) startProgressTracking() else stopProgressTracking()
                }
            })
        }
    }

    fun play(song: Song, playlist: List<Song> = emptyList()) {
        val idx = if (playlist.isNotEmpty()) playlist.indexOf(song).coerceAtLeast(0) else 0
        val queue = if (playlist.isNotEmpty()) playlist else listOf(song)

        // Save old playlist to recent history before switching
        val oldPlaylist = _state.value.playlist
        if (oldPlaylist.isNotEmpty() && oldPlaylist != queue) {
            PrefsManager.pushToRecentPlaylists(oldPlaylist)
        }

        _state.value = _state.value.copy(
            currentSong = song,
            playlist = queue,
            currentIndex = idx,
            isLoading = true
        )

        // Persist current playlist
        PrefsManager.saveCurrentPlaylist(queue)

        addToHistory(song)

        val url = song.url
        if (url.isNullOrBlank()) {
            Log.e(TAG, "No playback URL for ${song.name}")
            _state.value = _state.value.copy(isLoading = false)
            return
        }
        try {
            player?.let { p ->
                p.setMediaItem(MediaItem.fromUri(url))
                p.prepare()
                p.play()
                _state.value = _state.value.copy(
                    currentSong = song,
                    isLoading = false
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "play failed: ${e.message}")
            _state.value = _state.value.copy(isLoading = false)
        }
    }

    fun togglePlayPause() {
        player?.let {
            if (it.isPlaying) it.pause() else it.play()
        }
    }

    fun pause() { player?.pause() }
    fun resume() { player?.play() }

    fun seekTo(position: Long) {
        player?.seekTo(position)
        _state.value = _state.value.copy(position = position)
    }

    fun playNext() {
        val s = _state.value
        if (s.playlist.isEmpty()) return
        val nextIdx = (s.currentIndex + 1) % s.playlist.size
        play(s.playlist[nextIdx], s.playlist)
    }

    fun playPrevious() {
        val s = _state.value
        if (s.playlist.isEmpty()) return
        val prevIdx = if (s.currentIndex <= 0) s.playlist.size - 1 else s.currentIndex - 1
        play(s.playlist[prevIdx], s.playlist)
    }

    /** Play a specific song from the current playlist by index */
    fun playAt(index: Int) {
        val s = _state.value
        if (index in s.playlist.indices) {
            play(s.playlist[index], s.playlist)
        }
    }

    private fun updateState() {
        val p = player ?: return
        _state.value = _state.value.copy(
            isPlaying = p.isPlaying,
            position = p.currentPosition.coerceAtLeast(0),
            duration = p.duration.coerceAtLeast(0)
        )
    }

    private fun startProgressTracking() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                player?.let { p ->
                    _state.value = _state.value.copy(
                        position = p.currentPosition.coerceAtLeast(0),
                        duration = p.duration.coerceAtLeast(0)
                    )
                }
                delay(500)
            }
        }
    }

    private fun stopProgressTracking() {
        progressJob?.cancel()
        progressJob = null
    }

    @MainThread
    private fun addToHistory(song: Song) {
        val now = System.currentTimeMillis()
        val current = _history.value.toMutableList()
        // De-dup: drop any prior entries for this song id (keeps history visit-recency clean)
        current.removeAll { it.song.id == song.id }
        current.add(0, PlayHistoryEntry(song, now))
        if (current.size > MAX_HISTORY) current.subList(MAX_HISTORY, current.size).clear()
        _history.value = current

        // Persist to disk (PrefsManager.savePlayHistoryV2 also caps to MAX_HISTORY)
        PrefsManager.savePlayHistoryV2(current)
    }

    fun release() {
        // NOTE: We deliberately do NOT cancel `scope`. It powers the long-lived
        // `historySongs` derived flow (stateIn). Cancelling here would render
        // `historySongs` permanently dead if the player is later re-init'd.
        // `scope` lives for the process lifetime alongside this object singleton.
        stopProgressTracking()
        player?.release()
        player = null
    }
}
