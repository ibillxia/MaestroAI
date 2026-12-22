package com.maestro.ai.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiOutputParserTest {

    @Test
    fun parseSceneOutput_standardFormat() {
        val out = AiOutputParser.parseSceneOutput(
            "场景: 北京晴天的午后，咖啡馆里有人在看书\n" +
                "关键词: 咖啡,午后,爵士,轻音乐,放松\n" +
                "氛围: 轻松"
        )
        assertEquals("北京晴天的午后，咖啡馆里有人在看书", out.scene)
        assertEquals(listOf("咖啡", "午后", "爵士", "轻音乐", "放松"), out.keywords)
        assertEquals("轻松", out.mood)
    }

    @Test
    fun parseSceneOutput_fullWidthColonAndSpaces() {
        val out = AiOutputParser.parseSceneOutput(
            "场景： 深夜加班\n关键词： 深夜，民谣，安静\n氛围： 安静"
        )
        assertEquals("深夜加班", out.scene)
        assertEquals(listOf("深夜", "民谣", "安静"), out.keywords)
        assertEquals("安静", out.mood)
    }

    @Test
    fun parseSceneOutput_unstructuredTextFallsBackToWords() {
        val out = AiOutputParser.parseSceneOutput("just some free text here")
        assertTrue(out.keywords.isNotEmpty())
        assertTrue(out.keywords.size <= 5)
        assertTrue(out.scene.isNotBlank())
    }

    @Test
    fun parseSceneOutput_emptyInputGivesEmptyResult() {
        val out = AiOutputParser.parseSceneOutput("")
        assertEquals("", out.scene)
        assertEquals(emptyList<String>(), out.keywords)
        assertEquals("", out.mood)
    }

    @Test
    fun parseChatResponse_standardFormat() {
        val out = AiOutputParser.parseChatResponse(
            "回复: 跑步时就需要节奏感强的音乐！\n关键词: 跑步,运动,节奏感,电子,EDM"
        )
        assertEquals("跑步时就需要节奏感强的音乐！", out.reply)
        assertEquals(listOf("跑步", "运动", "节奏感", "电子", "EDM"), out.keywords)
    }

    @Test
    fun extractKeywords_dropsSingleCharsAndCapsAtFive() {
        val keywords = AiOutputParser.extractKeywords("我想听一些适合跑步时候听的歌，快节奏的")
        assertTrue(keywords.isNotEmpty())
        assertTrue(keywords.size <= 5)
        assertTrue(keywords.none { it.length <= 1 })
    }

    @Test
    fun extractKeywords_emptyInput() {
        assertEquals(emptyList<String>(), AiOutputParser.extractKeywords(""))
    }
}
