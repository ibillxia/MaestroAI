package com.maestro.ai.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class MusicPortraitGeneratorTest {

    @Test
    fun detectLanguage_chinese() {
        assertEquals("zh", MusicPortraitGenerator.detectLanguage("夜曲 周杰伦"))
    }

    @Test
    fun detectLanguage_japaneseKanaBeforeCjk() {
        assertEquals("ja", MusicPortraitGenerator.detectLanguage("夜に駆ける YOASOBI"))
    }

    @Test
    fun detectLanguage_korean() {
        assertEquals("ko", MusicPortraitGenerator.detectLanguage("밤하늘 아이유"))
    }

    @Test
    fun detectLanguage_english() {
        assertEquals("en", MusicPortraitGenerator.detectLanguage("Shape of You Ed Sheeran"))
    }

    @Test
    fun normalizeGenre_lowercasesAndHyphens() {
        assertEquals("hip hop", MusicPortraitGenerator.normalizeGenre("Hip-Hop"))
        assertEquals("pop", MusicPortraitGenerator.normalizeGenre("  Pop "))
    }
}
