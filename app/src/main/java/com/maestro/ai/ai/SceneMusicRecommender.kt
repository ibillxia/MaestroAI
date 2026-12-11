package com.maestro.ai.ai

import android.util.Log
import com.maestro.ai.data.model.Song
import com.maestro.ai.data.repository.MusicRepository

/**
 * Bridges AI scene analysis output to music recommendations.
 * Parses Gemma 4's structured output, extracts keywords,
 * and calls MusicRepository (local → iTunes → Deezer) to search
 * for matching songs.
 *
 * Output parsing lives in [AiOutputParser] (unit-tested); this
 * class only owns the search + result assembly.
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
        val parsed = AiOutputParser.parseSceneOutput(text)
        return SceneResult(
            scene = parsed.scene,
            keywords = parsed.keywords,
            mood = parsed.mood,
            songs = emptyList()
        )
    }
}
