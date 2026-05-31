package com.maestro.ai.data.model

/**
 * Aggregated stats for a single ISO calendar week (Mon 00:00 — next Mon 00:00, local time).
 */
data class WeeklyReport(
    val weekStart: Long,
    val weekEnd: Long,
    val totalPlays: Int,
    val totalDurationMs: Long,
    val topSongs: List<SongPlayStat>,
    val topArtists: List<ArtistPlayStat>,
    val topGenres: List<GenreStat>,
    val topLanguages: List<LanguageStat>,
    val newArtists: List<String>,
    val hourlyDistribution: IntArray,   // size 24
    val keyword: String,
    val deltaVsLastWeek: WeeklyDelta?,
    val generatedAt: Long
)

data class SongPlayStat(val song: Song, val playCount: Int)
data class ArtistPlayStat(val artist: String, val playCount: Int, val coverUrl: String = "")
data class WeeklyDelta(val playsDeltaPct: Int, val newArtistsDelta: Int)
