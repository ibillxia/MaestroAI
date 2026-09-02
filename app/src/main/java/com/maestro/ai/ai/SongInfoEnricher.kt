package com.maestro.ai.ai

import android.util.Log
import com.google.gson.JsonObject
import com.maestro.ai.data.S
import com.maestro.ai.data.model.Song
import com.maestro.ai.data.repository.MusicRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Collects background facts about a song so the DJ can talk about more than its title.
 *
 * Three sources, all queried in parallel and each independently bounded by
 * [FETCH_TIMEOUT_MS] so one slow source never delays the others:
 *
 * | Source    | Key? | What it gives the DJ                                  |
 * |-----------|------|-------------------------------------------------------|
 * | iTunes    | no   | genre, release year, album                            |
 * | Last.fm   | yes  | track wiki, artist bio, listener tags                 |
 * | Wikipedia | no   | **song creation background + artist story**           |
 *
 * Wikipedia is the important one: it is the only keyless source of *narrative*
 * facts. Last.fm's wiki needs an API key most users never configure, and iTunes
 * only carries metadata — so without Wikipedia the DJ has no story to tell and
 * every intro collapses into "here's <title> by <artist>, enjoy".
 *
 * Performance notes:
 * - Results are cached for the whole app session (keyed by name+artist), including
 *   empty results, so a song with no coverage is never re-hit.
 * - Identical in-flight requests are coalesced into a single network round.
 * - [SongInfo.sources] records what each source returned, surfaced in the DJ debug
 *   panel so "the intro has no background" is diagnosable from the UI.
 */
object SongInfoEnricher {

    private const val TAG = "SongInfoEnricher"
    private const val FETCH_TIMEOUT_MS = 8_000L
    private const val MAX_TEXT_LEN = 500

    // Source labels shown in the debug panel — product names, no translation needed.
    const val SRC_ITUNES = "iTunes"
    const val SRC_LASTFM = "Last.fm"
    const val SRC_WIKI_SONG = "Wikipedia·歌曲"
    const val SRC_WIKI_ARTIST = "Wikipedia·歌手"
    const val SRC_NETEASE = "网易云·歌手"

    /** What one source contributed for one song; rendered in the DJ debug panel. */
    data class SourceStatus(val source: String, val ok: Boolean, val detail: String)

    data class SongInfo(
        val genre: String = "",
        val releaseYear: String = "",
        val albumTitle: String = "",
        val trackWiki: String = "",
        val artistBio: String = "",
        val tags: List<String> = emptyList(),
        /** Creation background / behind-the-scenes facts about this song. */
        val trackStory: String = "",
        /** Career story about the artist. */
        val artistStory: String = "",
        val sources: List<SourceStatus> = emptyList()
    ) {
        val isEmpty: Boolean
            get() = genre.isBlank() && releaseYear.isBlank() && albumTitle.isBlank() &&
                trackWiki.isBlank() && artistBio.isBlank() && tags.isEmpty() &&
                trackStory.isBlank() && artistStory.isBlank()

        /** True when we hold at least one narrative fact the DJ can turn into a story. */
        val hasStory: Boolean
            get() = trackStory.isNotBlank() || trackWiki.isNotBlank() ||
                artistStory.isNotBlank() || artistBio.isNotBlank()
    }

    private data class ITunesFacts(val genre: String = "", val year: String = "", val album: String = "") {
        val isEmpty: Boolean get() = genre.isBlank() && year.isBlank() && album.isBlank()
    }

    private data class LastFmFacts(
        val trackWiki: String = "",
        val artistBio: String = "",
        val tags: List<String> = emptyList()
    ) {
        val isEmpty: Boolean get() = trackWiki.isBlank() && artistBio.isBlank() && tags.isEmpty()
    }

    // Standalone scope so prefetches survive screen recomposition; bounded by timeouts.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val cache = ConcurrentHashMap<String, SongInfo>()
    private val inflight = ConcurrentHashMap<String, Deferred<SongInfo>>()

    /** Fire-and-forget prefetch — safe to call repeatedly for the same song. */
    fun prefetch(song: Song) {
        val key = cacheKey(song)
        if (cache.containsKey(key)) return
        getOrCreateFetch(song, key)
    }

    /**
     * Facts for [song], starting the fetch if needed and awaiting it.
     * Returns empty [SongInfo] on failure — never throws except cancellation.
     */
    suspend fun getInfo(song: Song): SongInfo {
        val key = cacheKey(song)
        cache[key]?.let { return it }
        val deferred = getOrCreateFetch(song, key)
        return try {
            deferred.await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "getInfo await failed for ${song.name}: ${e.message}")
            SongInfo(sources = listOf(
                SourceStatus("cache", false, e.message ?: e.javaClass.simpleName)))
        }
    }

    /** Drop cached facts — used by the DJ screen's "refresh" action. */
    fun invalidate(song: Song) {
        cache.remove(cacheKey(song))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun getOrCreateFetch(song: Song, key: String): Deferred<SongInfo> {
        inflight[key]?.let { return it }
        val deferred = scope.async(start = CoroutineStart.LAZY) { fetchInfo(song) }
        val existing = inflight.putIfAbsent(key, deferred)
        if (existing != null) {
            deferred.cancel()
            return existing
        }
        deferred.start()
        deferred.invokeOnCompletion {
            inflight.remove(key, deferred)
            // Cache even empty results (negative cache) to avoid re-hitting the network.
            // getCompleted() is safe here: the deferred has just completed, and a
            // cancelled one is filtered out — a failed fetch yields empty SongInfo.
            runCatching { if (!deferred.isCancelled) cache[key] = deferred.getCompleted() }
        }
        return deferred
    }

    private suspend fun fetchInfo(song: Song): SongInfo = coroutineScope {
        val statuses = CopyOnWriteArrayList<SourceStatus>()
        val cjk = containsCjk(song.name) || containsCjk(song.artist)

        val iTunesDef = async { guarded(SRC_ITUNES, statuses, ITunesFacts()) { fetchITunesFacts(song) } }
        val lastFmDef = async { guarded(SRC_LASTFM, statuses, LastFmFacts()) { fetchLastFmFacts(song) } }
        // "artist + title" reads better than the reverse: disambiguates cover versions.
        val storyDef = async {
            guarded(SRC_WIKI_SONG, statuses, "") {
                fetchWikipediaStory("${song.artist} ${song.name}", cjk, song.name)
            }
        }
        val artistDef = async {
            guarded(SRC_WIKI_ARTIST, statuses, "") { fetchWikipediaStory(song.artist, cjk, song.artist) }
        }
        // Runs unconditionally alongside Wikipedia rather than only as a fallback:
        // on mainland networks Wikipedia never answers, and waiting to find that out
        // before starting this request would double the latency.
        val neteaseDef = async {
            guarded(SRC_NETEASE, statuses, "") { fetchNeteaseArtistStory(song) }
        }

        val it = iTunesDef.await()
        val lf = lastFmDef.await()
        val trackStory = storyDef.await()
        val wikiArtistStory = artistDef.await()
        val neteaseStory = neteaseDef.await()

        // Prefer the Wikipedia article — it is the fuller and better-sourced of the
        // two — but keep the NetEase bio, which on mainland networks is usually the
        // only narrative text we managed to retrieve at all.
        val artistStory = wikiArtistStory.ifBlank { neteaseStory }

        // "Reached but found nothing" is a distinct, diagnosable outcome from "crashed".
        rewriteEmpty(statuses, SRC_ITUNES, it.isEmpty, S.srcNoMatch)
        rewriteEmpty(statuses, SRC_LASTFM, lf.isEmpty, S.srcNoMatch)
        rewriteEmpty(statuses, SRC_WIKI_SONG, trackStory.isBlank(), S.srcNoMatch)
        rewriteEmpty(statuses, SRC_WIKI_ARTIST, wikiArtistStory.isBlank(), S.srcNoMatch)
        rewriteEmpty(statuses, SRC_NETEASE, neteaseStory.isBlank(), S.srcNoMatch)

        SongInfo(
            genre = it.genre,
            releaseYear = it.year,
            albumTitle = song.album.ifBlank { it.album },
            trackWiki = lf.trackWiki,
            artistBio = lf.artistBio,
            tags = lf.tags,
            trackStory = trackStory,
            artistStory = artistStory,
            sources = statuses.sortedBy { it.source }
        )
    }

    private fun rewriteEmpty(
        statuses: MutableList<SourceStatus>,
        source: String,
        empty: Boolean,
        detail: String
    ) {
        if (!empty) return
        val idx = statuses.indexOfFirst { it.source == source && it.ok }
        if (idx >= 0) statuses[idx] = statuses[idx].copy(ok = false, detail = detail)
    }

    /**
     * Run [block] with a timeout, recording how the source behaved.
     * Timeout is caught before [CancellationException] — [kotlinx.coroutines
     * .TimeoutCancellationException] extends it, and a genuine cancel from the caller
     * must still propagate.
     */
    private suspend fun <T> guarded(
        source: String,
        statuses: MutableList<SourceStatus>,
        fallback: T,
        block: suspend () -> T
    ): T {
        val start = System.currentTimeMillis()
        return try {
            val value = withTimeout(FETCH_TIMEOUT_MS) { block() }
            statuses += SourceStatus(source, true, "${System.currentTimeMillis() - start}ms")
            value
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            statuses += SourceStatus(source, false, "${S.srcTimeout} ${FETCH_TIMEOUT_MS}ms")
            fallback
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            statuses += SourceStatus(source, false, e.message ?: e.javaClass.simpleName)
            fallback
        }
    }

    // ─── iTunes: free metadata, no API key ───

    private suspend fun fetchITunesFacts(song: Song): ITunesFacts {
        if (song.name.isBlank()) return ITunesFacts()
        return try {
            // CJK titles have better coverage under the CN storefront; EN under US.
            val cjk = containsCjk(song.name) || containsCjk(song.artist)
            val json = MusicRepository.iTunesApi.search(
                term = "${song.artist} ${song.name}".trim(), limit = 5,
                country = if (cjk) "cn" else "us"
            )
            val results = json.getAsJsonArray("results") ?: return ITunesFacts()
            val match = bestMatch(results, song) ?: return ITunesFacts()
            ITunesFacts(
                genre = match.get("primaryGenreName")?.asString.orEmpty(),
                year = match.get("releaseDate")?.asString?.take(4).orEmpty(),
                album = match.get("collectionName")?.asString.orEmpty()
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "iTunes facts failed for ${song.name}: ${e.message}")
            ITunesFacts()
        }
    }

    /** Prefer a result whose trackName matches the query; fall back to first song entry. */
    private fun bestMatch(results: com.google.gson.JsonArray, song: Song): JsonObject? {
        val wanted = normalize(song.name)
        var fallback: JsonObject? = null
        for (el in results) {
            val obj = el.asJsonObject
            if (obj.get("kind")?.asString != "song") continue
            if (fallback == null) fallback = obj
            val trackName = normalize(obj.get("trackName")?.asString.orEmpty())
            if (wanted.isNotBlank() && trackName.isNotBlank() &&
                (trackName == wanted || trackName.contains(wanted) || wanted.contains(trackName))
            ) return obj
        }
        return fallback
    }

    private fun normalize(s: String) = s.replace(" ", "").replace("'", "").lowercase()

    // ─── Last.fm: wiki + bio + tags (requires API key) ───

    private suspend fun fetchLastFmFacts(song: Song): LastFmFacts {
        val key = MusicRepository.lastFmApiKey
        if (key.isBlank()) return LastFmFacts().also {
            Log.d(TAG, "Last.fm skipped: no API key configured")
        }
        return try {
            coroutineScope {
                val trackDef = async {
                    runCatching { MusicRepository.lastFmApi.getTrackInfo(key, song.artist, song.name) }
                        .onFailure { Log.w(TAG, "Last.fm trackInfo failed: ${it.message}") }.getOrNull()
                }
                val artistDef = async {
                    runCatching { MusicRepository.lastFmApi.getArtistInfo(key, song.artist) }
                        .onFailure { Log.w(TAG, "Last.fm artistInfo failed: ${it.message}") }.getOrNull()
                }
                val track = trackDef.await()?.getAsJsonObject("track")
                val artist = artistDef.await()?.getAsJsonObject("artist")
                LastFmFacts(
                    trackWiki = track?.getAsJsonObject("wiki")?.get("summary")?.asString
                        ?.let(::cleanProse).orEmpty(),
                    artistBio = artist?.getAsJsonObject("bio")?.get("summary")?.asString
                        ?.let(::cleanProse).orEmpty(),
                    tags = track?.getAsJsonObject("toptags")?.getAsJsonArray("tag")
                        ?.mapNotNull { it.asJsonObject.get("name")?.asString }
                        ?.filter { it.isNotBlank() }?.take(3).orEmpty()
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Last.fm facts failed for ${song.name}: ${e.message}")
            LastFmFacts()
        }
    }

    // ─── Wikipedia: keyless narrative background (创作背景 / 歌手故事) ───

    /**
     * Intro paragraph of the best-matching Wikipedia page for [query].
     *
     * Tries the language edition matching the song first, then the other one — the
     * Chinese edition is unreachable on some networks, and a song can simply have
     * better coverage in the other language.
     *
     * @param wanted the token the winning page title should contain (song or artist
     *               name), so a cover version or namesake doesn't win by accident.
     */
    private suspend fun fetchWikipediaStory(query: String, cjk: Boolean, wanted: String): String {
        if (query.isBlank()) return ""
        wikiSearch(query, cjk, wanted)?.let { return it }
        return wikiSearch(query, !cjk, wanted) ?: ""
    }

    private suspend fun wikiSearch(query: String, cjk: Boolean, wanted: String): String? {
        return try {
            val json = MusicRepository.wikipediaApi(cjk).searchExtract(search = query)
            val pages = json.getAsJsonObject("query")?.getAsJsonArray("pages")
                ?: return null
            val key = normalize(wanted)
            var fallback: String? = null
            for (el in pages) {
                val obj = el.asJsonObject
                // A missing extract means a disambiguation page or a stub.
                if (obj.has("missing")) continue
                val title = obj.get("title")?.asString ?: continue
                val extract = obj.get("extract")?.asString?.let(::cleanProse).orEmpty()
                if (extract.isBlank()) continue
                if (fallback == null) fallback = extract
                if (key.isNotBlank() && normalize(title).contains(key)) return extract
            }
            fallback
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Wikipedia lookup failed for \"$query\": ${e.message}")
            null
        }
    }

    // ─── NetEase: artist bio, reachable where Wikipedia is not ───

    /**
     * The artist's biography from NetEase Cloud Music — two round trips (resolve the
     * artist id, then fetch the bio), both inside the caller's timeout.
     *
     * Only an exact-ish name match is accepted: a namesake's biography would be worse
     * than silence, because the DJ would state it as fact.
     */
    private suspend fun fetchNeteaseArtistStory(song: Song): String {
        if (song.artist.isBlank()) return ""
        return try {
            val search = MusicRepository.neteaseApi.searchArtist(song.artist)
            val artists = search.getAsJsonObject("result")?.getAsJsonArray("artists")
            val wanted = normalize(song.artist)
            val id = artists?.firstNotNullOfOrNull { el ->
                val obj = el.asJsonObject
                val name = obj.get("name")?.asString.orEmpty()
                val n = normalize(name)
                if (n.isNotBlank() && (n == wanted || n.contains(wanted))) obj.get("id")?.asLong
                else null
            } ?: return ""

            val desc = MusicRepository.neteaseApi.artistDesc(id)
            // introduction[] is the long-form bio; briefDesc is a one-liner.
            val intro = desc.getAsJsonArray("introduction")
                ?.mapNotNull { it.asJsonObject.get("txt")?.asString }
                ?.joinToString(" ")
                ?.takeIf { it.isNotBlank() }
            val raw = intro ?: desc.get("briefDesc")?.asString.orEmpty()
            if (raw.isBlank()) "" else cleanProse(raw)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "NetEase artist lookup failed for ${song.artist}: ${e.message}")
            ""
        }
    }

    /**
     * Strip HTML/markup and the boilerplate Wikipedia prefixes on prose, then keep
     * only as much as a DJ would plausibly say out loud.
     */
    private fun cleanProse(raw: String): String {
        var t = raw
            .replace(Regex("<a[^>]*>.*?</a>", RegexOption.DOT_MATCHES_ALL), "")
            .replace(Regex("<[^>]*>"), "")
            .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'")
            .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace(Regex("「?\\s*（?(英语|中文|日语|韩语|原名)[^）]*）\\s*」?"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (t.length > MAX_TEXT_LEN) t = t.take(MAX_TEXT_LEN).trimEnd() + "…"
        return firstSentences(t, 3)
    }

    /** Keep the first [n] sentences so TTS doesn't ramble past the intro slot. */
    private fun firstSentences(text: String, n: Int): String {
        if (n <= 0) return text
        var count = 0
        val out = StringBuilder()
        for (ch in text) {
            out.append(ch)
            if (ch == '。' || ch == '！' || ch == '？' || ch == '.' || ch == '!' || ch == '?') {
                count++
                if (count >= n) break
            }
        }
        return out.toString()
    }

    private fun containsCjk(s: String) = s.any { it.code in 0x4E00..0x9FFF }

    private fun cacheKey(song: Song) =
        "${song.name.trim().lowercase()}|${song.artist.trim().lowercase()}"
}
