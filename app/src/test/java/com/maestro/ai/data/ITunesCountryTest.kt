package com.maestro.ai.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ITunesCountryTest {

    @Test
    fun supportedLocaleCountryWins() {
        assertEquals("cn", ITunesCountry.forLocale("CN", isEnglish = true))
        assertEquals("jp", ITunesCountry.forLocale("JP", isEnglish = false))
        assertEquals("us", ITunesCountry.forLocale("us", isEnglish = false))
    }

    @Test
    fun unsupportedOrBlankFallsBackByLanguage() {
        assertEquals("us", ITunesCountry.forLocale("", isEnglish = true))
        assertEquals("cn", ITunesCountry.forLocale("", isEnglish = false))
        assertEquals("us", ITunesCountry.forLocale("XX", isEnglish = true))
        assertEquals("cn", ITunesCountry.forLocale("XX", isEnglish = false))
    }
}
