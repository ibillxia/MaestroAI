package com.maestro.ai.ai

import com.maestro.ai.data.model.ArtistPlayStat
import com.maestro.ai.data.model.GenreStat
import com.maestro.ai.data.model.LanguageStat
import com.maestro.ai.data.model.PlayHistoryEntry
import com.maestro.ai.data.model.Song
import com.maestro.ai.data.model.SongPlayStat
import com.maestro.ai.data.model.WeeklyDelta
import java.util.Calendar
import java.util.TimeZone

/**
 * Pure weekly aggregation over [PlayHistoryEntry] lists.
 *
 * Extracted from [WeeklyReportGenerator.generate] (P0 batch 1).
 * No Android, no SharedPreferences, no Gemma, no network — the
 * only inputs are the two weeks' entries plus small lookup
 * functions, so it runs in a plain JVM unit test.
 *
 * [genreByArtist] maps artist → primary genre (the first tag in
 * the artist-tag cache, if any). [coverByArtist] maps artist →
 * cover URL. [languageCode] classifies a song, e.g.
 * `MusicPortraitGenerator::detectLanguage` on
 * `"${song.name} ${song.artist}"`; [languageDisplay] maps a
 * language code to its display name for the current locale.
 *
 * Ordering / caps mirror the original generator exactly:
 * top songs 5, top artists 5, top genres 3, hourly buckets 24.
 */
object WeeklyStats {

    data class Stats(
        val totalPlays: Int,
        val totalDurationMs: Long,
        val topSongs: List<SongPlayStat>,
        val topArtists: List<ArtistPlayStat>,
        val topGenres: List<GenreStat>,
        val topLanguages: List<LanguageStat>,
        val newArtists: List<String>,
        val hourlyDistribution: List<Int>,
        val deltaVsLastWeek: WeeklyDelta?
    )

    fun aggregate(
        thisWeek: List<PlayHistoryEntry>,
        lastWeek: List<PlayHistoryEntry>,
        genreByArtist: Map<String, String>,
        coverByArtist: Map<String, String>,
        languageCode: (Song) -> String,
        languageDisplay: (String) -> String
    ): Stats {
        val totalPlays = thisWeek.size
        val totalDurationMs = thisWeek.sumOf { it.song.duration }

        val topSongs = thisWeek.groupBy { it.song.id }
            .map { (_, plays) -> SongPlayStat(plays.first().song, plays.size) }
            .sortedByDescending { it.playCount }
            .take(5)

        val topArtists = thisWeek.groupBy { it.song.artist }
            .map { (artist, plays) ->
                ArtistPlayStat(artist, plays.size, coverByArtist[artist].orEmpty())
            }
            .sortedByDescending { it.playCount }
            .take(5)

        val genreCounts = mutableMapOf<String, Int>()
        thisWeek.forEach { entry ->
            genreByArtist[entry.song.artist]?.let { genre ->
                genreCounts.merge(genre, 1, Int::plus)
            }
        }
        val topGenres = genreCounts.entries
            .sortedByDescending { it.value }
            .take(3)
            .map { GenreStat(it.key, it.value) }

        val langCounts = mutableMapOf<String, Int>()
        thisWeek.forEach { entry ->
            langCounts.merge(languageCode(entry.song), 1, Int::plus)
        }
        val topLanguages = langCounts.entries
            .sortedByDescending { it.value }
            .map { LanguageStat(it.key, languageDisplay(it.key), it.value) }

        val lastWeekArtists = lastWeek.map { it.song.artist }.toSet()
        val newArtists = thisWeek.map { it.song.artist }.toSet()
            .filter { it !in lastWeekArtists }
            .toList()

        val hourly = IntArray(24)
        thisWeek.forEach { entry ->
            val cal = Calendar.getInstance(TimeZone.getDefault())
                .apply { timeInMillis = entry.playedAt }
            hourly[cal.get(Calendar.HOUR_OF_DAY)]++
        }

        val delta = if (lastWeek.isNotEmpty()) {
            val pct = ((totalPlays - lastWeek.size) * 100) /
                lastWeek.size.coerceAtLeast(1)
            WeeklyDelta(pct, newArtists.size)
        } else null

        return Stats(
            totalPlays = totalPlays,
            totalDurationMs = totalDurationMs,
            topSongs = topSongs,
            topArtists = topArtists,
            topGenres = topGenres,
            topLanguages = topLanguages,
            newArtists = newArtists,
            hourlyDistribution = hourly.toList(),
            deltaVsLastWeek = delta
        )
    }
}
