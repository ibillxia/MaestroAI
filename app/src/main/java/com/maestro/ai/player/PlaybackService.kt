package com.maestro.ai.player

import android.content.Intent
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Foreground media playback service (P1 MediaSession batch).
 *
 * Hosts the [MediaSession] for the shared ExoPlayer owned by
 * [MusicPlayerManager], which gives us:
 * - a media notification with play/pause/next/previous
 * - lock-screen and Bluetooth/headset controls
 * - background playback that survives the UI being swiped away
 *   (the service is started from [MusicPlayerManager.play] while
 *   the app is in the foreground)
 *
 * The player itself stays in [MusicPlayerManager] so the existing
 * synchronous UI API (state flows, play/pause/seek) is unchanged;
 * external controllers drive the same player through the session,
 * and the manager syncs its state from player listener events
 * (including media-item transitions for next/previous).
 */
class PlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = MusicPlayerManager.ensurePlayer(this)
        mediaSession = MediaSession.Builder(this, player).build()
        mediaSession?.let { addSession(it) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep playing in the background when the app is swiped
        // away; only stop when playback is paused/ended.
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            // Do not release the player here: MusicPlayerManager
            // owns it and may recreate the service on next play.
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
