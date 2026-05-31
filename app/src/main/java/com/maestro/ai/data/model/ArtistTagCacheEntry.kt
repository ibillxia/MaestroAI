package com.maestro.ai.data.model

/**
 * Persisted per-artist tag cache used by the music portrait generator.
 * `genres` are normalized (lowercased, hyphens → spaces, trimmed).
 */
data class ArtistTagCacheEntry(
    val artist: String,
    val genres: List<String>,
    val coverUrl: String = "",
    val source: TagSource,
    val cachedAt: Long
)

enum class TagSource { LASTFM, GEMMA, UNKNOWN }
