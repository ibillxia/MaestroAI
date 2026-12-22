package com.maestro.ai.ai

import android.content.Context
import android.util.Log
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.model.GenreStat
import com.maestro.ai.data.model.PlayHistoryEntry
import com.maestro.ai.data.model.WeeklyReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.TimeZone

/**
 * Aggregates a single ISO calendar week (Mon 00:00 — next Mon 00:00, local time)
 * from PlayHistoryEntry data into a WeeklyReport.
 *
 * Pure aggregation lives in [WeeklyStats] (unit-tested); this object
 * only owns caching, the Gemma keyword and persistence.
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

        val tagCache = PrefsManager.loadArtistTagCache()
        val isEn = PrefsManager.isEnglish
        val stats = WeeklyStats.aggregate(
            thisWeek = thisWeek,
            lastWeek = lastWeek,
            genreByArtist = tagCache.mapValues { it.value.genres.firstOrNull() }
                .filterValues { it != null }.mapValues { it.value!! },
            coverByArtist = tagCache.mapValues { it.value.coverUrl },
            languageCode = { song ->
                MusicPortraitGenerator.detectLanguage("${song.name} ${song.artist}")
            },
            languageDisplay = { code -> languageDisplayName(code, isEn) }
        )

        val keyword = try {
            val gemmaResult = GemmaPortraitClient.summarizeWeek(
                context, stats.topGenres, stats.topArtists, stats.hourlyDistribution
            )
            gemmaResult.ifBlank { templateKeyword(stats.topGenres, stats.hourlyDistribution, isEn) }
        } catch (e: Exception) {
            Log.w(TAG, "Gemma keyword failed: ${e.message}")
            templateKeyword(stats.topGenres, stats.hourlyDistribution, isEn)
        }

        val report = WeeklyReport(
            weekStart = weekStart,
            weekEnd = weekEnd,
            totalPlays = stats.totalPlays,
            totalDurationMs = stats.totalDurationMs,
            topSongs = stats.topSongs,
            topArtists = stats.topArtists,
            topGenres = stats.topGenres,
            topLanguages = stats.topLanguages,
            newArtists = stats.newArtists,
            hourlyDistribution = stats.hourlyDistribution,
            keyword = keyword,
            deltaVsLastWeek = stats.deltaVsLastWeek,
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
