package com.maestro.ai.data.repository

import android.util.Log
import com.google.gson.JsonObject
import com.maestro.ai.data.PrefsManager
import com.maestro.ai.data.S
import com.maestro.ai.data.api.DeezerApi
import com.maestro.ai.data.api.ITunesApi
import com.maestro.ai.data.api.LastFmApi
import com.maestro.ai.data.api.NeteaseApi
import com.maestro.ai.data.api.WikipediaApi
import com.maestro.ai.data.model.MusicPortrait
import com.maestro.ai.data.model.Playlist
import com.maestro.ai.data.model.Song
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

class MusicRepository {

    companion object {
        private const val TAG = "MusicRepository"
        private const val ITUNES_BASE = "https://itunes.apple.com"
        private const val DEEZER_BASE = "https://api.deezer.com"
        private const val LASTFM_BASE = "https://ws.audioscrobbler.com"
        private const val WIKI_ZH_BASE = "https://zh.wikipedia.org"
        private const val WIKI_EN_BASE = "https://en.wikipedia.org"
        private const val NETEASE_BASE = "https://music.163.com"

        /** Wikipedia host override — lets a user point at an accessible mirror. */
        var wikipediaHost: String? = null

        /**
         * Read lazily, never at class-init time: [PrefsManager] is initialised by the
         * Application and this companion can be touched before that happens.
         */
        private fun wikiHostOverride(): String? =
            wikipediaHost?.trim()?.takeIf { it.isNotBlank() }
                ?: PrefsManager.wikipediaHost.takeIf { it.isNotBlank() }

        /** Last.fm API key — set via ProfileScreen or hardcode for demo */
        var lastFmApiKey: String = ""

        private val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
            })
            .build()

        val iTunesApi: ITunesApi by lazy {
            Retrofit.Builder().baseUrl(ITUNES_BASE).client(client)
                .addConverterFactory(GsonConverterFactory.create()).build()
                .create(ITunesApi::class.java)
        }

        val deezerApi: DeezerApi by lazy {
            Retrofit.Builder().baseUrl(DEEZER_BASE).client(client)
                .addConverterFactory(GsonConverterFactory.create()).build()
                .create(DeezerApi::class.java)
        }

        val lastFmApi: LastFmApi by lazy {
            Retrofit.Builder().baseUrl(LASTFM_BASE).client(client)
                .addConverterFactory(GsonConverterFactory.create()).build()
                .create(LastFmApi::class.java)
        }

        /**
         * NetEase rejects the default OkHttp user agent, and this endpoint is only
         * ever reached as a best-effort fallback, so it gets its own short timeouts
         * too — a mainland-unreachable Wikipedia should not make the DJ wait longer.
         */
        private val neteaseClient by lazy {
            client.newBuilder()
                .connectTimeout(6, TimeUnit.SECONDS)
                .readTimeout(6, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    val req = chain.request().newBuilder()
                        .header("User-Agent",
                            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                                "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36")
                        .header("Referer", "https://music.163.com/")
                        .build()
                    chain.proceed(req)
                }
                .build()
        }

        val neteaseApi: NeteaseApi by lazy {
            Retrofit.Builder().baseUrl(NETEASE_BASE).client(neteaseClient)
                .addConverterFactory(GsonConverterFactory.create()).build()
                .create(NeteaseApi::class.java)
        }

        /**
         * Wikipedia clients, cached per base URL. Two built-ins (zh / en) plus any
         * host the user configured as a reachable mirror.
         */
        private val wikiClients = mutableMapOf<String, WikipediaApi>()
        private val wikiLock = Any()

        /** Wikipedia endpoint for a query; [cjk] picks the Chinese edition. */
        fun wikipediaApi(cjk: Boolean): WikipediaApi {
            val base = wikiHostOverride() ?: if (cjk) WIKI_ZH_BASE else WIKI_EN_BASE
            wikiClients[base]?.let { return it }
            return synchronized(wikiLock) {
                wikiClients.getOrPut(base) {
                    Retrofit.Builder()
                        .baseUrl(if (base.endsWith("/")) base else "$base/")
                        .client(client)
                        .addConverterFactory(GsonConverterFactory.create())
                        .build()
                        .create(WikipediaApi::class.java)
                }
            }
        }

        /** The mirror to try when the primary edition is unreachable. */
        fun wikipediaFallbackApi(cjk: Boolean): WikipediaApi =
            wikipediaApi(!cjk)
    }

    // ─── Recommended playlists (Last.fm tags / genres) ───

    private val defaultGenres = listOf(
        Playlist(1, "Pop", description = "流行音乐"),
        Playlist(2, "Rock", description = "摇滚"),
        Playlist(3, "Electronic", description = "电子舞曲"),
        Playlist(4, "Jazz", description = "爵士"),
        Playlist(5, "Hip-Hop", description = "嘻哈"),
        Playlist(6, "Classical", description = "古典"),
    )

    suspend fun getRecommendedPlaylists(limit: Int = 6): List<Playlist> {
        if (lastFmApiKey.isBlank()) return defaultGenres.take(limit)
        return try {
            val json = lastFmApi.getTopTags(lastFmApiKey, limit = limit)
            val tags = json.getAsJsonObject("tags")?.getAsJsonArray("tag") ?: return defaultGenres.take(limit)
            tags.take(limit).mapIndexed { idx, item ->
                val obj = item.asJsonObject
                Playlist(
                    id = idx.toLong() + 1,
                    name = obj.get("name")?.asString ?: "",
                    description = "Reach: ${obj.get("reach")?.asString ?: ""}",
                    coverUrl = "" // Last.fm tags don't have cover images
                )
            }.ifEmpty { defaultGenres.take(limit) }
        } catch (e: Exception) {
            Log.e(TAG, "getRecommendedPlaylists failed: ${e.message}")
            defaultGenres.take(limit)
        }
    }

    // ─── Playlist songs (Last.fm tag top tracks → enriched with iTunes preview) ───

    suspend fun getPlaylistSongs(playlistId: Long): List<Song> {
        // Negative id → For You. Resolve via portrait (loaded from prefs).
        if (playlistId < 0) {
            val portrait = PrefsManager.loadMusicPortrait() ?: return emptyList()
            // Try genre match
            portrait.genreDist.forEach { g ->
                if (forYouGenreId(g.name) == playlistId) {
                    return getTagTopTracks(g.name, limit = 25)
                }
            }
            // Try artist match
            portrait.topArtists.forEach { a ->
                if (forYouArtistId(a.name) == playlistId) {
                    return getSimilarArtistTracks(a.name, limit = 25)
                }
            }
            return emptyList()
        }

        val tagName = getTagNameForPlaylist(playlistId)
        return getTagTopTracks(tagName, limit = 25)
    }

    private fun getTagNameForPlaylist(id: Long): String {
        // Check defaultGenres first, fallback to dynamic tag names
        return defaultGenres.find { it.id == id }?.name ?: "pop"
    }

    private suspend fun getTagTopTracks(tag: String, limit: Int): List<Song> {
        if (lastFmApiKey.isBlank()) return searchSongs(tag, limit)
        return try {
            val json = lastFmApi.getTagTopTracks(lastFmApiKey, tag, limit)
            val tracks = json.getAsJsonObject("tracks")?.getAsJsonArray("track")
                ?: return searchSongs(tag, limit)
            val lastFmSongs = tracks.mapNotNull { parseLastFmTrack(it.asJsonObject) }
            enrichWithPlaybackUrls(lastFmSongs)
        } catch (e: Exception) {
            Log.w(TAG, "Last.fm tag tracks failed: ${e.message}")
            searchSongs(tag, limit)
        }
    }

    // ─── New / trending songs (Last.fm chart → iTunes/Deezer for playback) ───

    suspend fun getNewSongs(limit: Int = 20): List<Song> {
        // Try Last.fm chart first
        if (lastFmApiKey.isNotBlank()) {
            try {
                val json = lastFmApi.getChartTopTracks(lastFmApiKey, limit)
                val tracks = json.getAsJsonObject("tracks")?.getAsJsonArray("track")
                if (tracks != null && tracks.size() > 0) {
                    val songs = tracks.mapNotNull { parseLastFmTrack(it.asJsonObject) }
                    val enriched = enrichWithPlaybackUrls(songs)
                    if (enriched.isNotEmpty()) return enriched
                }
            } catch (e: Exception) {
                Log.w(TAG, "Last.fm chart failed: ${e.message}")
            }
        }

        // Fallback to Deezer chart
        return try {
            val json = deezerApi.getChartTracks(limit)
            val data = json.getAsJsonArray("data") ?: return searchSongs("pop hits", limit)
            data.mapNotNull { parseDeezerTrack(it.asJsonObject) }
        } catch (e: Exception) {
            Log.w(TAG, "Deezer chart failed: ${e.message}")
            searchSongs("pop hits", limit)
        }
    }

    // ─── Search (local + iTunes + Deezer) ───

    suspend fun searchSongs(keywords: String, limit: Int = 20): List<Song> {
        val results = mutableListOf<Song>()

        // 1. Local songs first (instant, no network)
        val localResults = LocalMusicScanner.search(keywords, limit = limit / 2)
        results.addAll(localResults)

        val remoteLimit = limit - results.size

        // 2. Try iTunes
        if (remoteLimit > 0) {
            try {
                val json = iTunesApi.search(term = keywords, limit = remoteLimit, country = "us")
                val r = json.getAsJsonArray("results")
                if (r != null && r.size() > 0) {
                    results.addAll(r.mapNotNull { parseITunesTrack(it.asJsonObject) })
                    return results.take(limit)
                }
            } catch (e: Exception) {
                Log.w(TAG, "iTunes search failed: ${e.message}")
            }
        }

        // 3. Fallback to Deezer
        if (results.size < limit) {
            try {
                val json = deezerApi.search(query = keywords, limit = limit - results.size)
                val data = json.getAsJsonArray("data")
                if (data != null) {
                    results.addAll(data.mapNotNull { parseDeezerTrack(it.asJsonObject) })
                }
            } catch (e: Exception) {
                Log.e(TAG, "Deezer search also failed: ${e.message}")
            }
        }

        return results.take(limit)
    }

    // ─── Enrich Last.fm songs with playback URLs from iTunes/Deezer ───

    private suspend fun enrichWithPlaybackUrls(songs: List<Song>): List<Song> {
        return songs.mapNotNull { song ->
            if (!song.url.isNullOrBlank()) return@mapNotNull song
            // Search iTunes for a matching track to get preview URL + cover
            try {
                val query = "${song.artist} ${song.name}"
                val json = iTunesApi.search(term = query, limit = 3, country = "us")
                val results = json.getAsJsonArray("results")
                val match = results?.firstOrNull()?.asJsonObject
                if (match != null) {
                    val previewUrl = match.get("previewUrl")?.asString
                    if (!previewUrl.isNullOrBlank()) {
                        return@mapNotNull song.copy(
                            url = previewUrl,
                            coverUrl = song.coverUrl.ifBlank {
                                match.get("artworkUrl100")?.asString
                                    ?.replace("100x100bb", "600x600bb") ?: ""
                            },
                            album = song.album.ifBlank {
                                match.get("collectionName")?.asString ?: ""
                            },
                            duration = if (song.duration == 0L) match.get("trackTimeMillis")?.asLong ?: 0L else song.duration
                        )
                    }
                }
            } catch (_: Exception) {}

            // Fallback: try Deezer
            try {
                val json = deezerApi.search(query = "${song.artist} ${song.name}", limit = 1)
                val data = json.getAsJsonArray("data")
                val match = data?.firstOrNull()?.asJsonObject
                if (match != null) {
                    val preview = match.get("preview")?.asString
                    if (!preview.isNullOrBlank()) {
                        val album = match.getAsJsonObject("album")
                        return@mapNotNull song.copy(
                            url = preview,
                            coverUrl = song.coverUrl.ifBlank {
                                album?.get("cover_medium")?.asString ?: ""
                            }
                        )
                    }
                }
            } catch (_: Exception) {}

            null // No playback URL found, skip
        }
    }

    // ─── Song URL (already embedded in Song.url) ───

    suspend fun getSongUrl(songId: Long): String? = null

    // ─── Parse Last.fm track ───

    private fun parseLastFmTrack(obj: JsonObject): Song? {
        return try {
            val name = obj.get("name")?.asString ?: return null
            val artist = obj.getAsJsonObject("artist")?.get("name")?.asString
                ?: obj.get("artist")?.asString ?: "Unknown"
            val listeners = obj.get("listeners")?.asString?.toLongOrNull() ?: 0L
            val playcount = obj.get("playcount")?.asString?.toLongOrNull() ?: 0L

            // Extract image (prefer large)
            val images = obj.getAsJsonArray("image")
            val coverUrl = images?.lastOrNull()?.asJsonObject?.get("#text")?.asString ?: ""

            Song(
                id = (name + artist).hashCode().toLong(),
                name = name,
                artist = artist,
                album = "",
                coverUrl = coverUrl.takeIf { it.isNotBlank() && !it.contains("2a96cbd8b46e442fc41c2b86b821562f") } ?: "",
                duration = (obj.get("duration")?.asString?.toLongOrNull() ?: 0L) * 1000,
                url = null // Will be enriched by iTunes/Deezer
            )
        } catch (e: Exception) {
            null
        }
    }

    // ─── Parse iTunes track ───

    private fun parseITunesTrack(obj: JsonObject): Song? {
        return try {
            val trackId = obj.get("trackId")?.asLong ?: return null
            val previewUrl = obj.get("previewUrl")?.asString
            if (previewUrl.isNullOrBlank()) return null
            Song(
                id = trackId,
                name = obj.get("trackName")?.asString ?: "",
                artist = obj.get("artistName")?.asString ?: "Unknown",
                album = obj.get("collectionName")?.asString ?: "",
                coverUrl = obj.get("artworkUrl100")?.asString
                    ?.replace("100x100bb", "600x600bb") ?: "",
                duration = obj.get("trackTimeMillis")?.asLong ?: 0L,
                url = previewUrl
            )
        } catch (e: Exception) { null }
    }

    // ─── Parse Deezer track ───

    private fun parseDeezerTrack(obj: JsonObject): Song? {
        return try {
            val id = obj.get("id")?.asLong ?: return null
            val preview = obj.get("preview")?.asString
            if (preview.isNullOrBlank()) return null
            val artist = obj.getAsJsonObject("artist")
            val album = obj.getAsJsonObject("album")
            Song(
                id = id,
                name = obj.get("title")?.asString ?: "",
                artist = artist?.get("name")?.asString ?: "Unknown",
                album = album?.get("title")?.asString ?: "",
                coverUrl = album?.get("cover_medium")?.asString ?: "",
                duration = (obj.get("duration")?.asLong ?: 0L) * 1000,
                url = preview
            )
        } catch (e: Exception) { null }
    }

    // ─── For You (portrait-driven) ───

    /** Stable negative id for a genre playlist; collision-free with default Long ids. */
    private fun forYouGenreId(genre: String): Long {
        val raw = "genre:$genre".hashCode().toLong()
        // Always negative; map MIN_VALUE/0 to -1L; positives are negated.
        return when {
            raw == Long.MIN_VALUE -> -1L
            raw == 0L -> -1L
            raw > 0 -> -raw
            else -> raw
        }
    }

    /** Stable negative id for an artist similar-picks playlist. */
    private fun forYouArtistId(artist: String): Long {
        val raw = "artist:$artist".hashCode().toLong()
        return when {
            raw == Long.MIN_VALUE -> -1L
            raw == 0L -> -1L
            raw > 0 -> -raw
            else -> raw
        }
    }

    /** Build genre-based playlists from portrait Top genres. */
    fun getForYouGenrePlaylists(portrait: MusicPortrait, max: Int = 3): List<Playlist> {
        return portrait.genreDist.take(max).map { genre ->
            Playlist(
                id = forYouGenreId(genre.name),
                name = "${genre.name} · ${S.yourFavorite}",
                description = S.songsInLibrary(genre.count)
            )
        }
    }

    /** Build artist-similar playlists from portrait Top artists. */
    fun getForYouArtistPlaylists(portrait: MusicPortrait, max: Int = 3): List<Playlist> {
        return portrait.topArtists.take(max).map { artist ->
            Playlist(
                id = forYouArtistId(artist.name),
                name = "${artist.name} ${S.similarPicks}",
                coverUrl = artist.coverUrl,
                description = artist.name
            )
        }
    }

    /** For "{artist} 相似精选" — returns ~25 tracks from similar artists, enriched. */
    suspend fun getSimilarArtistTracks(seedArtist: String, limit: Int = 25): List<Song> {
        if (lastFmApiKey.isBlank()) return emptyList()
        return try {
            val similarJson = lastFmApi.getSimilarArtists(lastFmApiKey, seedArtist, limit = 8)
            val arr = similarJson.getAsJsonObject("similarartists")
                ?.getAsJsonArray("artist") ?: return emptyList()
            val similarArtists = arr.mapNotNull { it.asJsonObject.get("name")?.asString }
            val songs = mutableListOf<Song>()
            for (artist in similarArtists) {
                if (songs.size >= limit) break
                try {
                    val tracksJson = lastFmApi.getArtistTopTracks(lastFmApiKey, artist, limit = 3)
                    val tracksArr = tracksJson.getAsJsonObject("toptracks")
                        ?.getAsJsonArray("track") ?: continue
                    tracksArr.forEach { item ->
                        if (songs.size >= limit) return@forEach
                        parseLastFmTrack(item.asJsonObject)?.let { songs.add(it) }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "getArtistTopTracks failed for $artist: ${e.message}")
                }
            }
            enrichWithPlaybackUrls(songs)
        } catch (e: Exception) {
            Log.w(TAG, "getSimilarArtistTracks failed: ${e.message}")
            emptyList()
        }
    }
}
