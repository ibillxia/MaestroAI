package com.maestro.ai.ai

import android.util.Log
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.model.Song
import com.maestro.ai.data.repository.MusicRepository

/**
 * Chat-based music recommender. Maintains multi-turn conversation context
 * and extracts search keywords from user messages via Gemma or keyword fallback.
 */
class ChatRecommender {

    companion object {
        private const val TAG = "ChatRecommender"

        private const val SYSTEM_PROMPT_ZH = """你是一个音乐推荐助手。用户会告诉你他们想听什么类型的音乐，或者描述心情、场景、活动等。
你需要理解用户意图，输出适合搜索音乐的关键词。

输出格式(严格遵守):
回复: [用1-2句话回应用户，像朋友聊天一样自然]
关键词: [3-5个音乐搜索关键词，逗号分隔]

示例:
用户: 我想听一些适合跑步时候听的歌
回复: 跑步时就需要节奏感强的音乐来带动你！给你找些劲爆的
关键词: 跑步,运动,节奏感,电子,EDM"""

        private const val SYSTEM_PROMPT_EN = """You are a music recommendation assistant. Users describe what they want to listen to — genres, moods, activities, etc.
Understand their intent and output music search keywords.

Output format (strictly follow):
回复: [1-2 sentence friendly response]
关键词: [3-5 music search keywords, comma-separated]

Example:
User: I want some chill music for studying
回复: Perfect study vibes coming up! Let me find some focus-friendly tracks
关键词: study,lo-fi,chill,focus,ambient"""
    }

    data class ChatResult(
        val reply: String,
        val keywords: List<String>,
        val songs: List<Song>
    )

    private val repository = MusicRepository()
    private val conversationHistory = mutableListOf<Pair<String, String>>() // role → content

    /**
     * Process user message using keyword extraction (no Gemma model needed).
     * For when Gemma model is not available.
     */
    suspend fun chat(userMessage: String): ChatResult {
        conversationHistory.add("user" to userMessage)

        // Extract keywords from message directly
        val keywords = extractKeywords(userMessage)
        val searchQuery = keywords.take(3).joinToString(" ")

        val songs = if (searchQuery.isNotBlank()) {
            try {
                repository.searchSongs(searchQuery, limit = 10)
            } catch (e: Exception) {
                Log.e(TAG, "Search failed: ${e.message}")
                emptyList()
            }
        } else emptyList()

        val reply = if (PrefsManager.isEnglish) {
            if (songs.isNotEmpty()) "Found ${songs.size} tracks for you!"
            else "Let me try different keywords..."
        } else {
            if (songs.isNotEmpty()) "找到 ${songs.size} 首歌推荐给你!"
            else "让我换个方式搜索..."
        }

        conversationHistory.add("assistant" to reply)
        return ChatResult(reply, keywords, songs)
    }

    /**
     * Process user message with Gemma model for better understanding.
     */
    suspend fun chatWithGemma(userMessage: String, gemmaClient: Gemma4Client): ChatResult {
        conversationHistory.add("user" to userMessage)

        val isEn = PrefsManager.isEnglish
        val systemPrompt = if (isEn) SYSTEM_PROMPT_EN else SYSTEM_PROMPT_ZH

        // Build context from recent history
        val contextPrompt = buildString {
            append("$systemPrompt\n\n")
            // Include last 4 turns for context
            conversationHistory.takeLast(8).forEach { (role, content) ->
                append(if (role == "user") "用户: " else "助手: ")
                append(content)
                append("\n")
            }
            append("\n请根据以上对话回复用户并推荐音乐关键词。")
        }

        return try {
            // Use Gemma's text-only analysis
            val response = gemmaClient.analyzeScene(
                // Create a tiny placeholder bitmap since analyzeScene requires one
                android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888),
                audioContext = null,
                locationWeatherContext = contextPrompt
            )

            val parsed = parseResponse(response)
            val songs = if (parsed.keywords.isNotEmpty()) {
                val query = parsed.keywords.take(3).joinToString(" ")
                try { repository.searchSongs(query, limit = 10) } catch (_: Exception) { emptyList() }
            } else emptyList()

            val result = ChatResult(
                reply = parsed.reply.ifBlank {
                    if (isEn) "Here are some recommendations!" else "给你推荐这些歌！"
                },
                keywords = parsed.keywords,
                songs = songs
            )
            conversationHistory.add("assistant" to result.reply)
            result
        } catch (e: Exception) {
            Log.w(TAG, "Gemma chat failed, fallback: ${e.message}")
            chat(userMessage) // Fallback to keyword extraction
        }
    }

    private fun parseResponse(text: String): ChatResult {
        var reply = ""
        var keywords = listOf<String>()

        for (line in text.lines()) {
            val trimmed = line.trim()
            when {
                trimmed.startsWith("回复:") || trimmed.startsWith("回复：") ->
                    reply = trimmed.substringAfter(":").substringAfter("：").trim()
                trimmed.startsWith("关键词:") || trimmed.startsWith("关键词：") ->
                    keywords = trimmed.substringAfter(":").substringAfter("：").trim()
                        .split(",", "，", " ").map { it.trim() }.filter { it.isNotBlank() }
            }
        }
        return ChatResult(reply, keywords, emptyList())
    }

    private fun extractKeywords(text: String): List<String> {
        return text.replace("，", ",").replace("、", ",").replace("。", " ").replace("？", " ")
            .split(",", " ", "\n").map { it.trim() }.filter { it.isNotBlank() && it.length > 1 }.take(5)
    }

    fun clearHistory() {
        conversationHistory.clear()
    }
}
