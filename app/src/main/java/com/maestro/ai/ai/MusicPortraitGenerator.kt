package com.maestro.ai.ai

import android.content.Context
import android.util.Log
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.model.ArtistStat
import com.maestro.ai.data.model.ArtistTagCacheEntry
import com.maestro.ai.data.model.GenreStat
import com.maestro.ai.data.model.LanguageStat
import com.maestro.ai.data.model.MusicPortrait
import com.maestro.ai.data.model.PortraitCoverage
import com.maestro.ai.data.model.Song
import com.maestro.ai.data.model.TagSource
import com.maestro.ai.data.repository.LocalMusicScanner
import com.maestro.ai.data.repository.MusicRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * Generates a MusicPortrait from the local library:
 * 1. Scan unique artists.
 * 2. For each: Last.fm tag lookup (200ms throttle); Gemma fallback if miss/error.
 * 3. Aggregate by genre (top tag per artist × song count) + language (CJK rules).
 * 4. Persist portrait + per-artist tag cache.
 */
object MusicPortraitGenerator {
    private const val TAG = "MusicPortraitGenerator"

    sealed class Progress {
        data object Idle : Progress()
        data class Running(val current: Int, val total: Int, val etaMs: Long) : Progress()
        data class Done(val portrait: MusicPortrait) : Progress()
        data class Error(val msg: String) : Progress()
    }

    private val _progress = MutableStateFlow<Progress>(Progress.Idle)
    val progress: StateFlow<Progress> = _progress

    suspend fun generate(context: Context) = withContext(Dispatchers.IO) {
        try {
            val songs = LocalMusicScanner.getCached()
            if (songs.isEmpty()) {
                _progress.value = Progress.Error("no_local_songs")
                return@withContext
            }
            val cache = PrefsManager.loadArtistTagCache().toMutableMap()
            val artists = songs.map { it.artist }.filter { it.isNotBlank() }.distinct()
            val total = artists.size
            val perArtistMs = mutableListOf<Long>()
            var lastFmCount = 0
            var gemmaCount = 0
            var unknownCount = 0

            artists.forEachIndexed { idx, artist ->
                val cached = cache[artist]
                if (cached == null) {
                    val started = System.currentTimeMillis()
                    val entry = lookupArtistOnLastFm(artist)
                        ?: gemmaFallback(context, artist)
                    cache[artist] = entry
                    perArtistMs.add(System.currentTimeMillis() - started)
                    if (entry.source == TagSource.LASTFM) {
                        // Throttle Last.fm: 200ms gap between requests
                        delay(200)
                    }
                    if ((idx + 1) % 5 == 0) {
                        PrefsManager.saveArtistTagCache(cache)
                    }
                }
                val resolved = cache[artist]!!
                when (resolved.source) {
                    TagSource.LASTFM -> lastFmCount++
                    TagSource.GEMMA -> gemmaCount++
                    TagSource.UNKNOWN -> unknownCount++
                }
                val avgMs = if (perArtistMs.isEmpty()) 200L
                            else perArtistMs.average().toLong()
                val eta = avgMs * (total - idx - 1)
                _progress.value = Progress.Running(idx + 1, total, eta)
            }
            PrefsManager.saveArtistTagCache(cache)

            val portrait = aggregate(songs, cache,
                PortraitCoverage(lastFmCount, gemmaCount, unknownCount))
            PrefsManager.saveMusicPortrait(portrait)
            _progress.value = Progress.Done(portrait)
        } catch (e: Exception) {
            Log.e(TAG, "generate failed: ${e.message}", e)
            _progress.value = Progress.Error(e.message ?: "unknown")
        }
    }

    private suspend fun lookupArtistOnLastFm(artist: String): ArtistTagCacheEntry? {
        val key = MusicRepository.lastFmApiKey
        if (key.isBlank()) return null
        return try {
            val tagsJson = MusicRepository.lastFmApi.getArtistTopTags(key, artist)
            val tagArr = tagsJson.getAsJsonObject("toptags")
                ?.getAsJsonArray("tag") ?: return null
            val genres = tagArr.take(3)
                .mapNotNull { it.asJsonObject.get("name")?.asString }
                .map { normalizeGenre(it) }
                .filter { it.isNotBlank() }
            if (genres.isEmpty()) return null

            val coverUrl = try {
                val info = MusicRepository.lastFmApi.getArtistInfo(key, artist)
                val images = info.getAsJsonObject("artist")?.getAsJsonArray("image")
                images?.lastOrNull()?.asJsonObject?.get("#text")?.asString.orEmpty()
            } catch (_: Exception) { "" }

            ArtistTagCacheEntry(
                artist = artist,
                genres = genres,
                coverUrl = coverUrl,
                source = TagSource.LASTFM,
                cachedAt = System.currentTimeMillis()
            )
        } catch (e: Exception) {
            Log.w(TAG, "Last.fm lookup failed for $artist: ${e.message}")
            null
        }
    }

    private suspend fun gemmaFallback(context: Context, artist: String): ArtistTagCacheEntry {
        val genre = try {
            GemmaPortraitClient.inferGenre(context, artist)
        } catch (e: Exception) {
            Log.w(TAG, "Gemma fallback failed for $artist: ${e.message}")
            ""
        }
        val normalized = normalizeGenre(genre)
        return if (normalized.isNotBlank()) {
            ArtistTagCacheEntry(artist, listOf(normalized), "", TagSource.GEMMA, System.currentTimeMillis())
        } else {
            ArtistTagCacheEntry(artist, emptyList(), "", TagSource.UNKNOWN, System.currentTimeMillis())
        }
    }

    /** lowercase + hyphen→space + trim. No semantic merging. */
    fun normalizeGenre(raw: String): String =
        raw.lowercase().replace('-', ' ').trim()

    private fun aggregate(
        songs: List<Song>,
        cache: Map<String, ArtistTagCacheEntry>,
        coverage: PortraitCoverage
    ): MusicPortrait {
        // Language distribution
        val langCounts = mutableMapOf<String, Int>()
        songs.forEach {
            val code = detectLanguage("${it.name} ${it.artist}")
            langCounts.merge(code, 1, Int::plus)
        }
        val isEn = PrefsManager.isEnglish
        val langDist = langCounts.entries
            .sortedByDescending { it.value }
            .map { LanguageStat(it.key, languageDisplayName(it.key, isEn), it.value) }

        // Genre distribution: each song counts under its artist's PRIMARY tag
        val genreCounts = mutableMapOf<String, Int>()
        songs.forEach { song ->
            val primary = cache[song.artist]?.genres?.firstOrNull() ?: return@forEach
            genreCounts.merge(primary, 1, Int::plus)
        }
        val genreDist = genreCounts.entries
            .sortedByDescending { it.value }
            .take(5)
            .map { GenreStat(it.key, it.value) }

        // Top artists by song count
        val artistCounts = songs.groupingBy { it.artist }.eachCount()
        val topArtists = artistCounts.entries
            .sortedByDescending { it.value }
            .take(10)
            .map {
                ArtistStat(
                    name = it.key,
                    songCount = it.value,
                    coverUrl = cache[it.key]?.coverUrl.orEmpty()
                )
            }

        return MusicPortrait(
            totalSongs = songs.size,
            totalArtists = artistCounts.size,
            totalDurationMs = songs.sumOf { it.duration },
            languageDist = langDist,
            genreDist = genreDist,
            topArtists = topArtists,
            generatedAt = System.currentTimeMillis(),
            coverage = coverage
        )
    }

    fun detectLanguage(text: String): String {
        // Order matters: Japanese kana before generic CJK, Hangul before generic CJK.
        if (Regex("[\\u3040-\\u309F\\u30A0-\\u30FF]").containsMatchIn(text)) return "ja"
        if (Regex("[\\uAC00-\\uD7AF]").containsMatchIn(text)) return "ko"
        if (Regex("[\\u4E00-\\u9FFF]").containsMatchIn(text)) return "zh"
        if (text.matches(Regex("[A-Za-z\\d\\s'.,!?\\-&()/]+"))) return "en"
        return "other"
    }

    private fun languageDisplayName(code: String, isEnglish: Boolean): String = when (code) {
        "zh" -> if (isEnglish) "Chinese" else "华语"
        "en" -> if (isEnglish) "English" else "英语"
        "ja" -> if (isEnglish) "Japanese" else "日语"
        "ko" -> if (isEnglish) "Korean" else "韩语"
        else -> if (isEnglish) "Other" else "其他"
    }
}
