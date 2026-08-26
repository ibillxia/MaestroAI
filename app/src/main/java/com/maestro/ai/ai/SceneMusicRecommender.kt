package com.maestro.ai.ai

import android.util.Log
import com.maestro.ai.data.model.Song
import com.maestro.ai.data.repository.MusicRepository

/**
 * Bridges AI scene analysis output to music recommendations.
 * Parses Gemma 4's structured output, extracts keywords,
 * and calls NeteaseCloudMusicApi to search for matching songs.
 */
class SceneMusicRecommender {

    companion object {
        private const val TAG = "SceneMusicRec"
    }

    private val repository = MusicRepository()

    data class SceneResult(
        val scene: String,      // Scene description
        val keywords: List<String>,
        val mood: String,
        val songs: List<Song>
    )

    /**
     * Parse AI output and fetch recommended songs.
     */
    suspend fun recommend(aiOutput: String): SceneResult {
        val parsed = parseAiOutput(aiOutput)
        val searchQuery = parsed.keywords.take(3).joinToString(" ")

        Log.d(TAG, "Scene: ${parsed.scene}, Keywords: ${parsed.keywords}, Query: $searchQuery")

        val songs = if (searchQuery.isNotBlank()) {
            try {
                repository.searchSongs(searchQuery, limit = 15)
            } catch (e: Exception) {
                Log.e(TAG, "Search failed: ${e.message}")
                emptyList()
            }
        } else {
            emptyList()
        }

        return parsed.copy(songs = songs)
    }

    /**
     * Recommend based on manually entered scene text (fallback when no AI model).
     */
    suspend fun recommendFromText(sceneText: String): SceneResult {
        val songs = try {
            repository.searchSongs(sceneText, limit = 15)
        } catch (e: Exception) {
            Log.e(TAG, "Search failed: ${e.message}")
            emptyList()
        }

        return SceneResult(
            scene = sceneText,
            keywords = sceneText.split(" ", ",", "，").filter { it.isNotBlank() },
            mood = "自定义",
            songs = songs
        )
    }

    /**
     * Parse structured AI output:
     * 场景: xxx
     * 关键词: a,b,c
     * 氛围: xxx
     */
    private fun parseAiOutput(text: String): SceneResult {
        var scene = ""
        var keywords = listOf<String>()
        var mood = ""

        for (line in text.lines()) {
            val trimmed = line.trim()
            when {
                trimmed.startsWith("场景:") || trimmed.startsWith("场景：") -> {
                    scene = trimmed.substringAfter(":").substringAfter("：").trim()
                }
                trimmed.startsWith("关键词:") || trimmed.startsWith("关键词：") -> {
                    val kwText = trimmed.substringAfter(":").substringAfter("：").trim()
                    keywords = kwText.split(",", "，", " ").map { it.trim() }.filter { it.isNotBlank() }
                }
                trimmed.startsWith("氛围:") || trimmed.startsWith("氛围：") -> {
                    mood = trimmed.substringAfter(":").substringAfter("：").trim()
                }
            }
        }

        // Fallback: if parsing failed, use the whole text as keywords
        if (keywords.isEmpty() && scene.isBlank()) {
            val words = text.replace("\n", " ").split(" ", ",", "，")
                .map { it.trim() }.filter { it.isNotBlank() && it.length > 1 }
            keywords = words.take(5)
            scene = text.lines().firstOrNull()?.take(120) ?: text.take(120)
        }

        return SceneResult(scene = scene, keywords = keywords, mood = mood, songs = emptyList())
    }
}
