package com.maestro.ai.ai

/**
 * Pure parsing of Gemma's structured text output.
 *
 * Extracted from [SceneMusicRecommender] and [ChatRecommender]
 * (P0 batch 1) so the fragile string parsing can be unit-tested
 * on the JVM without Android, a model, or the network.
 *
 * Behaviour is intentionally identical to the original private
 * parsers — including the fallbacks. Change the parser and its
 * tests in `AiOutputParserTest` together.
 *
 * Expected formats:
 * ```
 * 场景: <one sentence>
 * 关键词: a,b,c
 * 氛围: <one word>
 * ```
 * and for chat:
 * ```
 * 回复: <1-2 sentences>
 * 关键词: a,b,c
 * ```
 * Both `:` and `：` are accepted as separators.
 */
object AiOutputParser {

    data class SceneParseResult(
        val scene: String,
        val keywords: List<String>,
        val mood: String
    )

    data class ChatParseResult(
        val reply: String,
        val keywords: List<String>
    )

    fun parseSceneOutput(text: String): SceneParseResult {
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
                    keywords = splitKeywords(kwText)
                }
                trimmed.startsWith("氛围:") || trimmed.startsWith("氛围：") -> {
                    mood = trimmed.substringAfter(":").substringAfter("：").trim()
                }
            }
        }

        // Fallback: if parsing failed, use the whole text as keywords.
        if (keywords.isEmpty() && scene.isBlank()) {
            val words = text.replace("\n", " ").split(" ", ",", "，")
                .map { it.trim() }.filter { it.isNotBlank() && it.length > 1 }
            keywords = words.take(5)
            scene = text.lines().firstOrNull()?.take(50) ?: text.take(50)
        }

        return SceneParseResult(scene = scene, keywords = keywords, mood = mood)
    }

    fun parseChatResponse(text: String): ChatParseResult {
        var reply = ""
        var keywords = listOf<String>()

        for (line in text.lines()) {
            val trimmed = line.trim()
            when {
                trimmed.startsWith("回复:") || trimmed.startsWith("回复：") ->
                    reply = trimmed.substringAfter(":").substringAfter("：").trim()
                trimmed.startsWith("关键词:") || trimmed.startsWith("关键词：") ->
                    keywords = splitKeywords(
                        trimmed.substringAfter(":").substringAfter("：").trim()
                    )
            }
        }
        return ChatParseResult(reply, keywords)
    }

    /**
     * Keyword fallback used when no Gemma model is available:
     * split the user's own message, drop single characters,
     * keep at most 5 keywords.
     */
    fun extractKeywords(text: String): List<String> {
        return text.replace("，", ",").replace("、", ",").replace("。", " ").replace("？", " ")
            .split(",", " ", "\n").map { it.trim() }
            .filter { it.isNotBlank() && it.length > 1 }.take(5)
    }

    private fun splitKeywords(kwText: String): List<String> =
        kwText.split(",", "，", " ").map { it.trim() }.filter { it.isNotBlank() }
}
