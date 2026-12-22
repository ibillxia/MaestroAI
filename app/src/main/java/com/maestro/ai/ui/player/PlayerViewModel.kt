package com.maestro.ai.ui.player

import androidx.lifecycle.ViewModel
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.model.PlayHistoryEntry
import com.maestro.ai.data.model.Song
import com.maestro.ai.player.MusicPlayerManager
import kotlinx.coroutines.flow.StateFlow

/**
 * ViewModel for the player UI (P1 ViewModel batch, player first).
 *
 * Playback itself stays in the [MusicPlayerManager] singleton —
 * it must outlive any screen for background playback — so this
 * ViewModel is the UI-facing seam: screens observe [state] /
 * [history] and call actions here instead of touching the
 * singleton directly. That keeps PlayerScreen / MiniPlayerBar
 * testable and gives future DI a single place to land.
 */
class PlayerViewModel : ViewModel() {

    val state: StateFlow<MusicPlayerManager.PlaybackState> = MusicPlayerManager.state
    val history: StateFlow<List<PlayHistoryEntry>> = MusicPlayerManager.history

    val isEnglish: Boolean get() = PrefsManager.isEnglish

    fun recentPlaylists(): List<List<Song>> = PrefsManager.loadRecentPlaylists()

    fun togglePlayPause() = MusicPlayerManager.togglePlayPause()

    fun playNext() = MusicPlayerManager.playNext()

    fun playPrevious() = MusicPlayerManager.playPrevious()

    fun playAt(index: Int) = MusicPlayerManager.playAt(index)

    fun play(song: Song, playlist: List<Song>) = MusicPlayerManager.play(song, playlist)

    /** Seek from a 0f..1f slider fraction. */
    fun seekToFraction(fraction: Float) {
        val duration = state.value.duration
        MusicPlayerManager.seekTo(seekPositionMs(fraction, duration))
    }

    companion object {
        fun seekPositionMs(fraction: Float, durationMs: Long): Long =
            (fraction.coerceIn(0f, 1f) * durationMs.coerceAtLeast(0L)).toLong()
    }
}
