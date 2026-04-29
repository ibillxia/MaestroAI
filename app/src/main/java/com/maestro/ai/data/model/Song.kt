package com.maestro.ai.data.model

/**
 * Song data model used across the entire app.
 */
data class Song(
    val id: Long,
    val name: String,
    val artist: String,
    val album: String = "",
    val coverUrl: String = "",
    val duration: Long = 0L, // milliseconds
    val url: String? = null  // playback URL, fetched on demand
)

/**
 * Playlist / songlist model.
 */
data class Playlist(
    val id: Long,
    val name: String,
    val coverUrl: String = "",
    val description: String = "",
    val songs: List<Song> = emptyList()
)
