package com.maestro.ai.data.api

import com.google.gson.JsonObject
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * iTunes Search API - free, no authentication needed.
 * Base URL: https://itunes.apple.com
 * Provides 30-second preview URLs for all tracks.
 */
interface ITunesApi {

    @GET("/search")
    suspend fun search(
        @Query("term") term: String,
        @Query("media") media: String = "music",
        @Query("entity") entity: String = "song",
        @Query("limit") limit: Int = 20,
        @Query("country") country: String = "cn",
        @Query("lang") lang: String = "zh_cn"
    ): JsonObject
}

/**
 * Deezer API - free, no authentication needed.
 * Base URL: https://api.deezer.com
 * Provides 30-second preview URLs for all tracks.
 */
interface DeezerApi {

    @GET("/search")
    suspend fun search(
        @Query("q") query: String,
        @Query("limit") limit: Int = 20
    ): JsonObject

    @GET("/chart/0/tracks")
    suspend fun getChartTracks(
        @Query("limit") limit: Int = 20
    ): JsonObject
}

/**
 * NetEase Cloud Music's legacy web API — free, no API key, and reachable from
 * mainland China, unlike Wikipedia.
 *
 * Wikipedia is the better source where it works, but every language edition has
 * been blocked on mainland networks since 2019, which silently left the DJ with no
 * narrative facts for most users. This carries artist biographies (简介) that fill
 * the same role: it is what lets the DJ say something about the artist rather than
 * just announcing the title.
 *
 * Undocumented and unofficial, so it may break without notice — every caller
 * routes through a timeout and degrades to "no facts" instead of failing.
 */
interface NeteaseApi {

    /** type=100 searches artists. Returns `result.artists[]` with id/name. */
    @GET("/api/search/get/web")
    suspend fun searchArtist(
        @Query("s") keyword: String,
        @Query("type") type: Int = 100,
        @Query("limit") limit: Int = 3
    ): JsonObject

    /** Returns `briefDesc` plus `introduction[]` (each with `txt`). */
    @GET("/api/artist/desc")
    suspend fun artistDesc(
        @Query("id") id: Long
    ): JsonObject
}

/**
 * Wikipedia Action API — free, no API key, no quota.
 * Base URL: https://zh.wikipedia.org or https://en.wikipedia.org
 *
 * The richest keyless source of *narrative* facts (创作背景 / 幕后故事) when it is
 * reachable. iTunes only carries genre/year/album, and Last.fm's wiki needs an API
 * key that most users never configure.
 *
 * Note: blocked on mainland Chinese networks — see [NeteaseApi] for the fallback.
 * The base host is user-overridable so a mirror or proxy can be substituted.
 *
 * Uses `generator=search` + `prop=extracts` so one round trip both finds the best
 * page and returns its intro paragraph as plain text.
 */
interface WikipediaApi {

    @GET("/w/api.php")
    suspend fun searchExtract(
        @Query("gsrsearch") search: String,
        @Query("gsrlimit") limit: Int = 3,
        @Query("exlimit") exLimit: Int = 3,
        @Query("action") action: String = "query",
        @Query("format") format: String = "json",
        @Query("formatversion") formatVersion: Int = 2,
        @Query("generator") generator: String = "search",
        @Query("prop") prop: String = "extracts",
        @Query("exintro") exIntro: Int = 1,
        @Query("explaintext") exPlainText: Int = 1,
        @Query("redirects") redirects: Int = 1
    ): JsonObject
}

/**
 * Last.fm API - requires API key.
 * Base URL: https://ws.audioscrobbler.com/2.0/
 * Provides chart data, tag-based browsing, artist/track info.
 * No playback URLs — used for discovery data, paired with iTunes/Deezer for playback.
 */
interface LastFmApi {

    /** Global top tracks chart */
    @GET("/2.0/?method=chart.gettoptracks&format=json")
    suspend fun getChartTopTracks(
        @Query("api_key") apiKey: String,
        @Query("limit") limit: Int = 20,
        @Query("page") page: Int = 1
    ): JsonObject

    /** Top tracks for a tag (genre) */
    @GET("/2.0/?method=tag.gettoptracks&format=json")
    suspend fun getTagTopTracks(
        @Query("api_key") apiKey: String,
        @Query("tag") tag: String,
        @Query("limit") limit: Int = 20
    ): JsonObject

    /** Get top tags (genres) */
    @GET("/2.0/?method=chart.gettoptags&format=json")
    suspend fun getTopTags(
        @Query("api_key") apiKey: String,
        @Query("limit") limit: Int = 20
    ): JsonObject

    /** Search tracks */
    @GET("/2.0/?method=track.search&format=json")
    suspend fun searchTrack(
        @Query("api_key") apiKey: String,
        @Query("track") track: String,
        @Query("limit") limit: Int = 20
    ): JsonObject

    /** Get track info (includes album art) */
    @GET("/2.0/?method=track.getInfo&format=json")
    suspend fun getTrackInfo(
        @Query("api_key") apiKey: String,
        @Query("artist") artist: String,
        @Query("track") track: String
    ): JsonObject

    /** Artist top tags (used as primary genre source for music portrait) */
    @GET("/2.0/?method=artist.gettoptags&format=json")
    suspend fun getArtistTopTags(
        @Query("api_key") apiKey: String,
        @Query("artist") artist: String,
        @Query("autocorrect") autocorrect: Int = 1
    ): JsonObject

    /** Artist info (image, listeners) */
    @GET("/2.0/?method=artist.getinfo&format=json")
    suspend fun getArtistInfo(
        @Query("api_key") apiKey: String,
        @Query("artist") artist: String,
        @Query("autocorrect") autocorrect: Int = 1
    ): JsonObject

    /** Similar artists (used for "For You" similar picks) */
    @GET("/2.0/?method=artist.getsimilar&format=json")
    suspend fun getSimilarArtists(
        @Query("api_key") apiKey: String,
        @Query("artist") artist: String,
        @Query("limit") limit: Int = 8,
        @Query("autocorrect") autocorrect: Int = 1
    ): JsonObject

    /** Artist top tracks (used for "For You" similar picks track list) */
    @GET("/2.0/?method=artist.gettoptracks&format=json")
    suspend fun getArtistTopTracks(
        @Query("api_key") apiKey: String,
        @Query("artist") artist: String,
        @Query("limit") limit: Int = 5,
        @Query("autocorrect") autocorrect: Int = 1
    ): JsonObject
}
