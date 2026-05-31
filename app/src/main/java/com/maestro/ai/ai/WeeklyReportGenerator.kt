package com.maestro.ai.ai

import android.content.Context
import android.util.Log
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.model.ArtistPlayStat
import com.maestro.ai.data.model.GenreStat
import com.maestro.ai.data.model.LanguageStat
import com.maestro.ai.data.model.PlayHistoryEntry
import com.maestro.ai.data.model.SongPlayStat
import com.maestro.ai.data.model.WeeklyDelta
import com.maestro.ai.data.model.WeeklyReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.TimeZone

/**
 * Aggregates a single ISO calendar week (Mon 00:00 — next Mon 00:00, local time)
 * from PlayHistoryEntry data into a WeeklyReport.
 */
object WeeklyReportGenerator {
    private const val TAG = "WeeklyReportGenerator"
    private const val WEEK_MS = 7L * 24L * 3600L * 1000L

    /** Return Monday 00:00 (local time) for the week containing `now`. */
    fun currentWeekStart(now: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply {
            firstDayOfWeek = Calendar.MONDAY
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            // Roll back to Monday
            while (get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) {
                add(Calendar.DAY_OF_MONTH, -1)
            }
        }
        return cal.timeInMillis
    }

    /** Return up to N most recent week starts (descending), limited by available history. */
    fun availableWeekStarts(maxWeeks: Int = 4): List<Long> {
        val current = currentWeekStart()
        return (0 until maxWeeks).map { current - it * WEEK_MS }
    }

    suspend fun generate(context: Context, weekStart: Long): WeeklyReport = withContext(Dispatchers.IO) {
        val cached = PrefsManager.loadWeeklyReports()[weekStart]
        // Cache is valid for closed weeks; for the current week, allow 5min staleness
        val isCurrentWeek = weekStart == currentWeekStart()
        if (cached != null) {
            val isFresh = !isCurrentWeek ||
                System.currentTimeMillis() - cached.generatedAt < 5 * 60 * 1000
            if (isFresh) return@withContext cached
        }

        val history = PrefsManager.loadPlayHistoryV2()
        val weekEnd = weekStart + WEEK_MS
        val thisWeek = history.filter { !it.isLegacy && it.playedAt in weekStart until weekEnd }

        if (thisWeek.isEmpty()) {
            val empty = emptyReport(weekStart, weekEnd)
            PrefsManager.saveWeeklyReport(empty)
            return@withContext empty
        }

        val lastWeek = history.filter {
            !it.isLegacy && it.playedAt in (weekStart - WEEK_MS) until weekStart
        }

        val totalPlays = thisWeek.size
        val totalDuration = thisWeek.sumOf { it.song.duration }

        val topSongs = thisWeek.groupBy { it.song.id }
            .map { (_, plays) -> SongPlayStat(plays.first().song, plays.size) }
            .sortedByDescending { it.playCount }
            .take(5)

        val tagCache = PrefsManager.loadArtistTagCache()
        val topArtists = thisWeek.groupBy { it.song.artist }
            .map { (a, plays) ->
                ArtistPlayStat(a, plays.size, tagCache[a]?.coverUrl.orEmpty())
            }
            .sortedByDescending { it.playCount }
            .take(5)

        val genreCounts = mutableMapOf<String, Int>()
        thisWeek.forEach { entry ->
            tagCache[entry.song.artist]?.genres?.firstOrNull()?.let { g ->
                genreCounts.merge(g, 1, Int::plus)
            }
        }
        val topGenres = genreCounts.entries
            .sortedByDescending { it.value }
            .take(3)
            .map { GenreStat(it.key, it.value) }

        val isEn = PrefsManager.isEnglish
        val langCounts = mutableMapOf<String, Int>()
        thisWeek.forEach {
            val code = MusicPortraitGenerator.detectLanguage("${it.song.name} ${it.song.artist}")
            langCounts.merge(code, 1, Int::plus)
        }
        val topLanguages = langCounts.entries
            .sortedByDescending { it.value }
            .map { LanguageStat(it.key, languageDisplayName(it.key, isEn), it.value) }

        val lastWeekArtists = lastWeek.map { it.song.artist }.toSet()
        val newArtists = thisWeek.map { it.song.artist }.toSet()
            .filter { it !in lastWeekArtists }
            .toList()

        val hourly = IntArray(24)
        thisWeek.forEach { e ->
            val cal = Calendar.getInstance(TimeZone.getDefault())
                .apply { timeInMillis = e.playedAt }
            hourly[cal.get(Calendar.HOUR_OF_DAY)]++
        }
        val hourlyList = hourly.toList()

        val keyword = try {
            val gemmaResult = GemmaPortraitClient.summarizeWeek(context, topGenres, topArtists, hourlyList)
            gemmaResult.ifBlank { templateKeyword(topGenres, hourlyList, isEn) }
        } catch (e: Exception) {
            Log.w(TAG, "Gemma keyword failed: ${e.message}")
            templateKeyword(topGenres, hourlyList, isEn)
        }

        val delta = if (lastWeek.isNotEmpty()) {
            val pct = ((totalPlays - lastWeek.size) * 100) /
                      lastWeek.size.coerceAtLeast(1)
            WeeklyDelta(pct, newArtists.size)
        } else null

        val report = WeeklyReport(
            weekStart = weekStart,
            weekEnd = weekEnd,
            totalPlays = totalPlays,
            totalDurationMs = totalDuration,
            topSongs = topSongs,
            topArtists = topArtists,
            topGenres = topGenres,
            topLanguages = topLanguages,
            newArtists = newArtists,
            hourlyDistribution = hourlyList,
            keyword = keyword,
            deltaVsLastWeek = delta,
            generatedAt = System.currentTimeMillis()
        )
        PrefsManager.saveWeeklyReport(report)
        report
    }

    private fun emptyReport(weekStart: Long, weekEnd: Long) = WeeklyReport(
        weekStart, weekEnd, 0, 0L,
        emptyList(), emptyList(), emptyList(), emptyList(),
        emptyList(), List(24) { 0 }, "", null,
        System.currentTimeMillis()
    )

    private fun templateKeyword(
        topGenres: List<GenreStat>,
        hourly: List<Int>,
        isEnglish: Boolean
    ): String {
        val genre = topGenres.firstOrNull()?.name?.let { displayGenre(it, isEnglish) }
            ?: if (isEnglish) "Mix" else "杂烩"
        val peakHour = hourly.withIndex().maxByOrNull { it.value }?.index ?: 12
        val timeLabel = when (peakHour) {
            in 0..5 -> if (isEnglish) "LateNight" else "深夜"
            in 6..8 -> if (isEnglish) "Morning" else "清晨"
            in 9..11 -> if (isEnglish) "Day" else "上午"
            in 12..17 -> if (isEnglish) "Day" else "午后"
            in 18..21 -> if (isEnglish) "Evening" else "晚间"
            else -> if (isEnglish) "LateNight" else "深夜"
        }
        return if (isEnglish) "$timeLabel $genre".take(12) else "$timeLabel$genre".take(4)
    }

    private fun displayGenre(g: String, isEnglish: Boolean): String {
        if (isEnglish) return g.replaceFirstChar { it.titlecase() }
        // Map a few common english tags to Chinese
        return when (g.lowercase()) {
            "pop" -> "流行"
            "rock" -> "摇滚"
            "folk" -> "民谣"
            "electronic", "edm" -> "电子"
            "classical" -> "古典"
            "hip-hop", "hiphop", "rap" -> "嘻哈"
            "jazz" -> "爵士"
            "country" -> "乡村"
            else -> g.replaceFirstChar { it.titlecase() }.take(4)
        }
    }

    private fun languageDisplayName(code: String, isEnglish: Boolean): String = when (code) {
        "zh" -> if (isEnglish) "Chinese" else "华语"
        "en" -> if (isEnglish) "English" else "英语"
        "ja" -> if (isEnglish) "Japanese" else "日语"
        "ko" -> if (isEnglish) "Korean" else "韩语"
        else -> if (isEnglish) "Other" else "其他"
    }
}
