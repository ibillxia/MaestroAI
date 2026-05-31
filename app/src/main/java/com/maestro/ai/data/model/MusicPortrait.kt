package com.maestro.ai.data.model

/**
 * Aggregated profile of the user's local library, generated from the
 * scanned songs + Last.fm/Gemma enrichment.
 */
data class MusicPortrait(
    val totalSongs: Int,
    val totalArtists: Int,
    val totalDurationMs: Long,
    val languageDist: List<LanguageStat>,
    val genreDist: List<GenreStat>,
    val topArtists: List<ArtistStat>,
    val generatedAt: Long,
    val coverage: PortraitCoverage
)

data class LanguageStat(
    val code: String,        // "zh" / "en" / "ja" / "ko" / "other"
    val displayName: String, // localized display name
    val count: Int
)

data class GenreStat(
    val name: String,
    val count: Int
)

data class ArtistStat(
    val name: String,
    val songCount: Int,
    val coverUrl: String = ""
)

data class PortraitCoverage(
    val genreFromLastFm: Int,
    val genreFromGemma: Int,
    val genreUnknown: Int
)
