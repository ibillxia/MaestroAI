package com.maestro.ai.ai

import android.content.Context
import android.util.Log
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.model.ArtistPlayStat
import com.maestro.ai.data.model.GenreStat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Text-only Gemma inference helper. Shares the global Gemma engine via
 * GemmaCoordinator — only one feature (Scene / Portrait / Weekly) runs at a time.
 *
 * Usage:
 *   GemmaPortraitClient.inferGenre(context, "周杰伦")
 *   GemmaPortraitClient.summarizeWeek(context, genres, artists, hourly)
 */
object GemmaPortraitClient {
    private const val TAG = "GemmaPortraitClient"

    private val client = Gemma4Client()
    @Volatile private var initialized: Boolean = false

    private suspend fun ensureInitialized(context: Context) {
        if (initialized && client.isInitialized) return
        // initModel itself acquires the GemmaCoordinator — call OUTSIDE the
        // outer withOwner block.
        val customDir = PrefsManager.modelDir.ifBlank { null }
        client.initModel(
            context = context,
            useFull = false,                         // E2B (faster) is enough for text
            customModelDir = customDir,
            isEnglish = PrefsManager.isEnglish
        )
        initialized = true
    }

    /**
     * Infer the primary genre for an artist when Last.fm has no data.
     * Returns a normalized lowercase genre word, or empty string on failure.
     */
    suspend fun inferGenre(context: Context, artist: String): String {
        return try {
            ensureInitialized(context)
            GemmaCoordinator.withOwner(GemmaCoordinator.Owner.Portrait) {
                val prompt = if (PrefsManager.isEnglish) {
                    """Identify the primary music genre for the artist "$artist".
Output exactly ONE genre word, lowercase, no punctuation, no explanation.
Examples of valid output: pop, rock, folk, electronic, classical, hiphop, jazz, country.
Output:"""
                } else {
                    """请判断歌手"$artist"的主要音乐流派。
只输出一个流派词,小写,不要解释,不要标点。
有效输出示例: 流行, 摇滚, 民谣, 电子, 古典, 嘻哈, 爵士, 乡村。
输出:"""
                }
                client.generateText(prompt).trim().lowercase()
                    .take(20)            // safety cap
                    .replace(Regex("[^a-z\\u4e00-\\u9fff ]"), "")  // strip junk
            }
        } catch (e: Exception) {
            Log.w(TAG, "inferGenre failed for $artist: ${e.message}")
            ""
        }
    }

    /**
     * Summarize the week into a short keyword (≤4 CJK chars / ≤12 ASCII chars).
     * Empty string on failure — caller should fall back to template keyword.
     */
    suspend fun summarizeWeek(
        context: Context,
        topGenres: List<GenreStat>,
        topArtists: List<ArtistPlayStat>,
        hourlyDistribution: List<Int>
    ): String {
        return try {
            ensureInitialized(context)
            GemmaCoordinator.withOwner(GemmaCoordinator.Owner.Weekly) {
                val peakHour = hourlyDistribution.withIndex().maxByOrNull { it.value }?.index ?: 12
                val genresStr = topGenres.take(3).joinToString(", ") { "${it.name}(${it.count})" }
                val artistsStr = topArtists.take(3).joinToString(", ") { it.artist }
                val prompt = if (PrefsManager.isEnglish) {
                    """User's weekly listening data:
Top genres: $genresStr
Top artists: $artistsStr
Peak hour: $peakHour:00
Summarize the week in <= 12 ASCII characters as ONE catchy phrase.
Output the phrase only, no quotes, no explanation.
Output:"""
                } else {
                    """用户本周听歌数据:
Top 流派: $genresStr
Top 歌手: $artistsStr
听歌高峰: $peakHour:00
请用 ≤4 个汉字总结一个本周关键词,只输出关键词,不要解释,不要引号。
输出:"""
                }
                val raw = client.generateText(prompt).trim()
                truncateKeyword(raw, PrefsManager.isEnglish)
            }
        } catch (e: Exception) {
            Log.w(TAG, "summarizeWeek failed: ${e.message}")
            ""
        }
    }

    private fun truncateKeyword(raw: String, isEnglish: Boolean): String {
        val cleaned = raw
            .lines().firstOrNull().orEmpty()
            .trim()
            .trim('"', '\'', '「', '」', '“', '”')
        return if (isEnglish) cleaned.take(12) else cleaned.take(4)
    }

    /** Release engine if it's been idle (caller is responsible for choosing when). */
    suspend fun releaseIfIdle() = withContext(Dispatchers.IO) {
        if (initialized) {
            client.releaseSafely()
            initialized = false
        }
    }
}
