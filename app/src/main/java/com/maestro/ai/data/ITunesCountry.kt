package com.maestro.ai.data

/**
 * Pick the iTunes storefront country code for search.
 *
 * Previously hardcoded to "us" at both call sites, which gives
 * Chinese-UI users US catalog results (and vice versa). Prefer
 * the device locale's country when iTunes has that storefront;
 * otherwise fall back by UI language (en -> us, otherwise cn).
 *
 * Pure function, unit-tested in ITunesCountryTest.
 */
object ITunesCountry {

    // Storefronts we are confident iTunes search supports.
    private val SUPPORTED = setOf(
        "cn", "us", "hk", "tw", "jp", "kr", "gb", "de", "fr",
        "ca", "au", "sg", "my", "in", "br", "mx", "es", "it",
        "nl", "se", "no", "dk", "fi", "pl", "tr", "id", "th",
        "vn", "ph", "nz", "ie", "pt", "gr", "cz", "hu", "il",
        "ae", "sa", "za", "ar", "cl", "co", "pe", "ru", "ua"
    )

    fun forLocale(localeCountry: String, isEnglish: Boolean): String {
        val country = localeCountry.lowercase()
        if (country in SUPPORTED) return country
        return if (isEnglish) "us" else "cn"
    }
}
