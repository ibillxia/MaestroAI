package com.maestro.ai.ai

import android.util.Log
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.model.Song

/**
 * AI DJ brain — generates DJ commentary scripts between songs.
 * Uses Gemma4Client for on-device inference, or provides template-based fallback.
 */
class DjBrain {

    companion object {
        private const val TAG = "DjBrain"
    }

    /**
     * Generate DJ script to introduce the next song.
     * Target: 10-15 seconds of speech (~40-60 words).
     */
    suspend fun generateScript(
        justPlayed: Song?,
        nextSong: Song,
        gemmaClient: Gemma4Client?
    ): String {
        val isEn = PrefsManager.isEnglish

        // Try Gemma if available
        if (gemmaClient?.isInitialized == true) {
            try {
                val prompt = if (isEn) buildEnglishPrompt(justPlayed, nextSong)
                else buildChinesePrompt(justPlayed, nextSong)

                val result = gemmaClient.analyzeScene(
                    android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888),
                    audioContext = null,
                    locationWeatherContext = prompt
                )
                val script = result.lines()
                    .filterNot { it.trim().startsWith("场景:") || it.trim().startsWith("关键词:") || it.trim().startsWith("氛围:") }
                    .joinToString(" ").trim()
                if (script.length > 10) return script
            } catch (e: Exception) {
                Log.w(TAG, "Gemma DJ script failed: ${e.message}")
            }
        }

        // Fallback: template-based script
        return if (isEn) generateEnglishTemplate(justPlayed, nextSong)
        else generateChineseTemplate(justPlayed, nextSong)
    }

    private fun buildChinesePrompt(prev: Song?, next: Song): String = buildString {
        append("你是一个电台 DJ，正在为听众串联歌曲。")
        if (prev != null) {
            append("刚才播放的是 ${prev.artist} 的《${prev.name}》。")
        }
        append("接下来要播放 ${next.artist} 的《${next.name}》")
        if (next.album.isNotBlank()) append("，收录在专辑《${next.album}》中")
        append("。请用2-3句话自然地介绍这首歌，像真正的电台DJ一样有感染力。不要输出任何格式标记，直接输出DJ口播文字。")
    }

    private fun buildEnglishPrompt(prev: Song?, next: Song): String = buildString {
        append("You are a radio DJ introducing songs to listeners.")
        if (prev != null) {
            append(" We just heard \"${prev.name}\" by ${prev.artist}.")
        }
        append(" Up next is \"${next.name}\" by ${next.artist}")
        if (next.album.isNotBlank()) append(" from the album \"${next.album}\"")
        append(". Write 2-3 sentences to introduce this song naturally, with the energy of a real radio DJ. Output only the DJ script text, no formatting.")
    }

    private fun generateChineseTemplate(prev: Song?, next: Song): String {
        val templates = listOf(
            "好的，接下来让我们一起听${next.artist}带来的《${next.name}》，希望你会喜欢这首歌！",
            "下一首送给大家的是来自${next.artist}的《${next.name}》，让音乐继续陪伴你！",
            "${if (prev != null) "刚才${prev.artist}的歌是不是很棒？" else ""}现在为你播放${next.artist}的《${next.name}》，享受音乐的美好时光！",
            "好歌不断！这首${next.artist}的《${next.name}》${if (next.album.isNotBlank()) "来自专辑《${next.album}》，" else ""}一定会让你感到惊喜！"
        )
        return templates.random()
    }

    private fun generateEnglishTemplate(prev: Song?, next: Song): String {
        val templates = listOf(
            "Alright! Coming up next, here's \"${next.name}\" by ${next.artist}. Hope you love this one!",
            "${if (prev != null) "What a track that was! " else ""}Now let's keep the vibes going with ${next.artist} and their song \"${next.name}\"!",
            "Up next on your playlist, it's ${next.artist} with \"${next.name}\"${if (next.album.isNotBlank()) " from the album \"${next.album}\"" else ""}. Enjoy!",
            "And now, something special — \"${next.name}\" by ${next.artist}. Turn it up and let the music take you away!"
        )
        return templates.random()
    }
}
