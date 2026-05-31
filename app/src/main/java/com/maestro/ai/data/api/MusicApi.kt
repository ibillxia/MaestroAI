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
