package com.maestro.ai.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.annotation.MainThread
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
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
 *
 * Since the P1 MediaSession batch the whole queue is loaded into
 * ExoPlayer as media items (with metadata), and [PlaybackService]
 * hosts a MediaSession on this player for notification /
 * lock-screen / headset controls and background playback.
 * External next/previous therefore arrive as media-item
 * transitions, which the listener below syncs back into [state]
 * and play history.
 */
object MusicPlayerManager {

    private const val TAG = "MusicPlayer"
    private const val MAX_HISTORY = 5000
    private var player: ExoPlayer? = null
    private var appContext: Context? = null

    /** Songs actually loaded into ExoPlayer (non-blank URL), in queue order. */
    private var playableQueue: List<Song> = emptyList()

    // Guards against double-recording history when play() and the
    // resulting media-item transition both fire for one song.
    private var lastHistorySongId: Long = Long.MIN_VALUE
    private var lastHistoryAtMs: Long = 0L

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    data class PlaybackState(
        val currentSong: Song? = null,
        val isPlaying: Boolean = false,
        val position: Long = 0L,
        val duration: Long = 0L,
        val playlist: List<Song> = emptyList(),
        val currentIndex: Int = -1,
        val isLoading: Boolean = false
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

    fun init(context: Context) {
        appContext = context.applicationContext
        if (player != null) return

        // Restore persisted history (v2, with timestamps)
        _history.value = PrefsManager.loadPlayHistoryV2()

        // Restore persisted current playlist
        val savedPlaylist = PrefsManager.loadCurrentPlaylist()
        if (savedPlaylist.isNotEmpty()) {
            _state.value = _state.value.copy(playlist = savedPlaylist)
        }

        ensurePlayer(context)
    }

    /**
     * Create the shared player if needed. Called from [init] and
     * from [PlaybackService] (service may start before the UI).
     */
    fun ensurePlayer(context: Context): ExoPlayer {
        appContext = context.applicationContext
        player?.let { return it }
        val created = ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        created.repeatMode = Player.REPEAT_MODE_ALL
        created.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                updateState()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updateState()
                if (isPlaying) startProgressTracking() else stopProgressTracking()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // Next/previous from notification, lock screen or
                // auto-advance: sync UI state + history. The
                // playlist-changed transition from play() is
                // already handled there (history guard dedups).
                val song = playableQueue.getOrNull(created.currentMediaItemIndex)
                    ?: return
                if (_state.value.currentSong?.id != song.id) {
                    _state.value = _state.value.copy(
                        currentSong = song,
                        currentIndex = _state.value.playlist.indexOf(song)
                            .coerceAtLeast(0),
                        isLoading = false
                    )
                }
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                    addToHistory(song)
                }
            }
        })
        player = created
        return created
    }

    private fun startPlaybackService() {
        val ctx = appContext ?: return
        try {
            ContextCompat.startForegroundService(
                ctx,
                Intent(ctx, PlaybackService::class.java)
            )
        } catch (e: Exception) {
            // Background-start restrictions etc.: playback still
            // works in-app, just without the media notification.
            Log.w(TAG, "Could not start PlaybackService: ${e.message}")
        }
    }

    private fun Song.toMediaItem(): MediaItem =
        MediaItem.Builder()
            .setUri(url)
            .setMediaId(id.toString())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(name)
                    .setArtist(artist)
                    .setAlbumTitle(album.ifBlank { null })
                    .setArtworkUri(coverUrl.takeIf { it.isNotBlank() }?.let(Uri::parse))
                    .build()
            )
            .build()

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

        if (song.url.isNullOrBlank()) {
            Log.e(TAG, "No playback URL for ${song.name}")
            _state.value = _state.value.copy(isLoading = false)
            return
        }
        try {
            // Load the whole queue so notification / lock-screen
            // next-previous and auto-advance work through the
            // MediaSession. Songs without a URL cannot be media
            // items and are skipped in the player queue (they
            // stay visible in the UI playlist).
            playableQueue = queue.filter { !it.url.isNullOrBlank() }
            val startIndex = playableQueue.indexOf(song).coerceAtLeast(0)
            player?.let { p ->
                p.setMediaItems(
                    playableQueue.map { it.toMediaItem() },
                    startIndex,
                    /* startPositionMs = */ 0L
                )
                p.prepare()
                p.play()
                _state.value = _state.value.copy(
                    currentSong = song,
                    isLoading = false
                )
            }
            startPlaybackService()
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
        val p = player
        if (p != null && p.mediaItemCount > 0) {
            // REPEAT_MODE_ALL wraps at the end, as before.
            p.seekToNextMediaItem()
            p.play()
            return
        }
        val s = _state.value
        if (s.playlist.isEmpty()) return
        val nextIdx = (s.currentIndex + 1) % s.playlist.size
        play(s.playlist[nextIdx], s.playlist)
    }

    fun playPrevious() {
        val p = player
        if (p != null && p.mediaItemCount > 0) {
            p.seekToPreviousMediaItem()
            p.play()
            return
        }
        val s = _state.value
        if (s.playlist.isEmpty()) return
        val prevIdx = if (s.currentIndex <= 0) s.playlist.size - 1 else s.currentIndex - 1
        play(s.playlist[prevIdx], s.playlist)
    }

    /** Play a specific song from the current playlist by index */
    fun playAt(index: Int) {
        val s = _state.value
        if (index !in s.playlist.indices) return
        val song = s.playlist[index]
        val p = player
        val playableIndex = playableQueue.indexOf(song)
        if (p != null && p.mediaItemCount > 0 && playableIndex >= 0) {
            p.seekTo(playableIndex, 0L)
            p.play()
        } else {
            play(song, s.playlist)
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
        if (song.id == lastHistorySongId && now - lastHistoryAtMs < 2_000L) return
        lastHistorySongId = song.id
        lastHistoryAtMs = now
        val current = _history.value.toMutableList()
        // De-dup: drop any prior entries for this song id (keeps history visit-recency clean)
        current.removeAll { it.song.id == song.id }
        current.add(0, PlayHistoryEntry(song, now))
        if (current.size > MAX_HISTORY) current.subList(MAX_HISTORY, current.size).clear()
        _history.value = current

        // Persist off the main thread. History lives in Room now
        // (single-row insert + dedup + trim); the snapshot is only
        // used if Room is unavailable and we fall back to JSON.
        // The in-memory StateFlow above is already updated, so a
        // slow / failed write never blocks playback.
        val entry = current.first()
        val snapshot = current.toList()
        scope.launch(Dispatchers.IO) { PrefsManager.appendPlayHistory(entry, snapshot) }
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
