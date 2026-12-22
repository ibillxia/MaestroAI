package com.maestro.ai.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.maestro.ai.data.model.ArtistTagCacheEntry
import com.maestro.ai.data.model.MusicPortrait
import com.maestro.ai.data.model.PlayHistoryEntry
import com.maestro.ai.data.model.Playlist
import com.maestro.ai.data.model.Song
import com.maestro.ai.data.model.WeeklyReport

/**
 * Centralized SharedPreferences manager for persisting app settings and data.
 * Uses Gson for serializing complex objects (Song lists, etc.)
 */
object PrefsManager {

    private const val TAG = "PrefsManager"
    private const val PREF_NAME = "maestro_ai_prefs"

    // Settings keys
    private const val KEY_MODEL_DIR = "custom_model_dir"
    private const val KEY_LASTFM_API_KEY = "lastfm_api_key"
    private const val KEY_LANGUAGE = "app_language"

    // Data keys
    private const val KEY_PLAY_HISTORY = "play_history"
    private const val KEY_CURRENT_PLAYLIST = "current_playlist"
    private const val KEY_RECENT_PLAYLISTS = "recent_playlists"
    private const val KEY_DJ_QUEUE = "dj_queue"
    private const val KEY_RECOMMEND_PLAYLISTS = "recommend_playlists_cache"
    private const val KEY_RECOMMEND_SONGS = "recommend_songs_cache"
    private const val KEY_LOCAL_SONGS = "local_songs_cache"
    private const val KEY_LOCAL_SCAN_TIME = "local_scan_timestamp"

    // New v2 keys (Task 3 — portrait + weekly report)
    private const val KEY_PLAY_HISTORY_V2     = "play_history_v2"
    private const val KEY_MUSIC_PORTRAIT      = "music_portrait"
    private const val KEY_ARTIST_TAG_CACHE    = "artist_tag_cache"
    private const val KEY_WEEKLY_REPORT_CACHE = "weekly_report_cache"
    private const val KEY_HISTORY_MIGRATED_V2 = "history_migrated_v2"

    private const val MAX_HISTORY = 5000
    private const val MAX_RECENT_PLAYLISTS = 3

    private var _prefs: SharedPreferences? = null
    private val prefs: SharedPreferences
        get() = _prefs ?: throw IllegalStateException("PrefsManager not initialized.")

    private val gson = Gson()

    fun init(context: Context) {
        if (_prefs == null) {
            _prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            migrateLegacyHistoryIfNeeded()
            migrateLastFmKeyToEncryptedStorage(context)
            // Play history now lives in Room; the JSON copy is
            // deleted only after a successful one-time migration.
            SettingsStore.init(
                context = context,
                legacy = {
                    AppSettings(
                        modelDir = prefs.getString(KEY_MODEL_DIR, "") ?: "",
                        language = prefs.getString(KEY_LANGUAGE, "zh") ?: "zh"
                    )
                },
                onMigrated = {
                    prefs.edit().remove(KEY_MODEL_DIR).remove(KEY_LANGUAGE).apply()
                }
            )
            HistoryStore.init(
                context = context,
                legacyEntries = { loadPlayHistoryV2Json() },
                onMigrated = {
                    prefs.edit().remove(KEY_PLAY_HISTORY_V2).apply()
                }
            )
        }
    }

    /**
     * One-way migration of the Last.fm API key from plaintext
     * SharedPreferences into EncryptedSharedPreferences. The
     * plaintext copy is removed only after the encrypted write
     * is confirmed; if encrypted storage is unavailable the
     * plaintext key stays in place (see SecurePrefs).
     */
    private fun migrateLastFmKeyToEncryptedStorage(context: Context) {
        SecurePrefs.init(context.applicationContext)
        val plainKey = prefs.getString(KEY_LASTFM_API_KEY, "") ?: ""
        if (plainKey.isBlank()) return
        if (SecurePrefs.migrateFromPlaintext(plainKey)) {
            prefs.edit().remove(KEY_LASTFM_API_KEY).apply()
            Log.i(TAG, "Migrated Last.fm API key to encrypted storage")
        }
    }

    private fun migrateLegacyHistoryIfNeeded() {
        val p = prefs
        if (p.getBoolean(KEY_HISTORY_MIGRATED_V2, false)) return
        try {
            val legacy = loadSongList(KEY_PLAY_HISTORY)
            val editor = p.edit()
            if (legacy.isNotEmpty()) {
                val migrated = HistoryMigration.migrate(legacy)
                editor.putString(KEY_PLAY_HISTORY_V2, gson.toJson(migrated))
            }
            editor
                .putBoolean(KEY_HISTORY_MIGRATED_V2, true)
                .remove(KEY_PLAY_HISTORY)
                .apply()
            Log.i(TAG, "Migrated ${legacy.size} legacy history entries to v2")
        } catch (e: Exception) {
            Log.w(TAG, "History v2 migration failed", e)
        }
    }

    // ═══════════════════════════════════════
    // Settings
    // ═══════════════════════════════════════

    // Settings live in DataStore (SettingsStore) with an
    // in-memory cache; SharedPreferences is only the fallback
    // if DataStore cannot be opened.
    var modelDir: String
        get() = SettingsStore.current { legacySettings() }.modelDir
        set(value) {
            if (!SettingsStore.setModelDir(value)) {
                prefs.edit().putString(KEY_MODEL_DIR, value).apply()
            }
        }

    // Stored encrypted when SecurePrefs is available; falls back to
    // the legacy plaintext key until the one-way migration runs.
    var lastFmApiKey: String
        get() = if (SecurePrefs.available) SecurePrefs.lastFmApiKey
            else prefs.getString(KEY_LASTFM_API_KEY, "") ?: ""
        set(value) {
            if (SecurePrefs.available) SecurePrefs.lastFmApiKey = value
            else prefs.edit().putString(KEY_LASTFM_API_KEY, value).apply()
        }

    var language: String
        get() = SettingsStore.current { legacySettings() }.language
        set(value) {
            if (!SettingsStore.setLanguage(value)) {
                prefs.edit().putString(KEY_LANGUAGE, value).apply()
            }
        }

    private fun legacySettings(): AppSettings = AppSettings(
        modelDir = prefs.getString(KEY_MODEL_DIR, "") ?: "",
        language = prefs.getString(KEY_LANGUAGE, "zh") ?: "zh"
    )

    val isEnglish: Boolean get() = language == "en"

    // ═══════════════════════════════════════
    // Play History (max 5000 songs) — legacy, kept for MusicPlayerManager (Task 4)
    // ═══════════════════════════════════════

    fun loadPlayHistory(): List<Song> = loadSongList(KEY_PLAY_HISTORY)

    fun savePlayHistory(history: List<Song>) {
        saveSongList(KEY_PLAY_HISTORY, history.take(MAX_HISTORY))
    }

    // ═══════════════════════════════════════
    // Play History V2 (with timestamps)
    // ═══════════════════════════════════════

    fun loadPlayHistoryV2(): List<PlayHistoryEntry> =
        HistoryStore.load { loadPlayHistoryV2Json() }

    private fun loadPlayHistoryV2Json(): List<PlayHistoryEntry> {
        return try {
            val json = prefs.getString(KEY_PLAY_HISTORY_V2, null) ?: return emptyList()
            val type = object : TypeToken<List<PlayHistoryEntry>>() {}.type
            gson.fromJson(json, type) ?: emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load play_history_v2: ${e.message}")
            emptyList()
        }
    }

    @Synchronized
    fun savePlayHistoryV2(history: List<PlayHistoryEntry>) {
        if (HistoryStore.replaceAll(history)) return
        savePlayHistoryV2Json(history)
    }

    /**
     * Record one play: single Room row insert (dedup + trim)
     * instead of rewriting the whole history JSON. Falls back
     * to the JSON snapshot only if Room is unavailable.
     */
    fun appendPlayHistory(entry: PlayHistoryEntry, snapshot: List<PlayHistoryEntry>) {
        if (HistoryStore.append(entry)) return
        savePlayHistoryV2Json(snapshot)
    }

    private fun savePlayHistoryV2Json(history: List<PlayHistoryEntry>) {
        try {
            val capped = history.take(MAX_HISTORY)
            val json = gson.toJson(capped)
            prefs.edit().putString(KEY_PLAY_HISTORY_V2, json).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save play_history_v2: ${e.message}")
        }
    }

    // ═══════════════════════════════════════
    // Current Playlist
    // ═══════════════════════════════════════

    fun loadCurrentPlaylist(): List<Song> = loadSongList(KEY_CURRENT_PLAYLIST)

    fun saveCurrentPlaylist(playlist: List<Song>) {
        saveSongList(KEY_CURRENT_PLAYLIST, playlist)
    }

    // ═══════════════════════════════════════
    // Recent Playlists (max 3)
    // ═══════════════════════════════════════

    fun loadRecentPlaylists(): List<List<Song>> {
        return try {
            val json = prefs.getString(KEY_RECENT_PLAYLISTS, null) ?: return emptyList()
            val type = object : TypeToken<List<List<Song>>>() {}.type
            gson.fromJson(json, type) ?: emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load recent playlists: ${e.message}")
            emptyList()
        }
    }

    fun saveRecentPlaylists(playlists: List<List<Song>>) {
        try {
            val json = gson.toJson(playlists.take(MAX_RECENT_PLAYLISTS))
            prefs.edit().putString(KEY_RECENT_PLAYLISTS, json).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save recent playlists: ${e.message}")
        }
    }

    /** Push current playlist into recent history (dedup by first song) */
    fun pushToRecentPlaylists(playlist: List<Song>) {
        if (playlist.isEmpty()) return
        val current = loadRecentPlaylists().toMutableList()
        // Remove duplicate (same first song)
        val firstId = playlist.firstOrNull()?.id
        current.removeAll { it.firstOrNull()?.id == firstId }
        current.add(0, playlist)
        saveRecentPlaylists(current.take(MAX_RECENT_PLAYLISTS))
    }

    // ═══════════════════════════════════════
    // DJ Queue
    // ═══════════════════════════════════════

    fun loadDjQueue(): List<Song> = loadSongList(KEY_DJ_QUEUE)

    fun saveDjQueue(queue: List<Song>) {
        saveSongList(KEY_DJ_QUEUE, queue)
    }

    // ═══════════════════════════════════════
    // Recommend Cache
    // ═══════════════════════════════════════

    fun loadRecommendPlaylists(): List<Playlist> {
        return try {
            val json = prefs.getString(KEY_RECOMMEND_PLAYLISTS, null) ?: return emptyList()
            val type = object : TypeToken<List<Playlist>>() {}.type
            gson.fromJson(json, type) ?: emptyList()
        } catch (e: Exception) { emptyList() }
    }

    fun saveRecommendPlaylists(playlists: List<Playlist>) {
        try {
            prefs.edit().putString(KEY_RECOMMEND_PLAYLISTS, gson.toJson(playlists)).apply()
        } catch (_: Exception) {}
    }

    fun loadRecommendSongs(): List<Song> = loadSongList(KEY_RECOMMEND_SONGS)

    fun saveRecommendSongs(songs: List<Song>) {
        saveSongList(KEY_RECOMMEND_SONGS, songs)
    }

    // ═══════════════════════════════════════
    // Local Songs Cache
    // ═══════════════════════════════════════

    fun loadLocalSongs(): List<Song> = loadSongList(KEY_LOCAL_SONGS)

    fun saveLocalSongs(songs: List<Song>) {
        saveSongList(KEY_LOCAL_SONGS, songs)
    }

    fun loadLocalScanTime(): Long = prefs.getLong(KEY_LOCAL_SCAN_TIME, 0L)

    fun saveLocalScanTime(time: Long) {
        prefs.edit().putLong(KEY_LOCAL_SCAN_TIME, time).apply()
    }

    // ═══════════════════════════════════════
    // Music Portrait
    // ═══════════════════════════════════════

    fun loadMusicPortrait(): MusicPortrait? {
        return try {
            val json = prefs.getString(KEY_MUSIC_PORTRAIT, null) ?: return null
            gson.fromJson(json, MusicPortrait::class.java)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load music_portrait: ${e.message}")
            null
        }
    }

    fun saveMusicPortrait(portrait: MusicPortrait?) {
        try {
            if (portrait == null) {
                prefs.edit().remove(KEY_MUSIC_PORTRAIT).apply()
            } else {
                prefs.edit().putString(KEY_MUSIC_PORTRAIT, gson.toJson(portrait)).apply()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save music_portrait: ${e.message}")
        }
    }

    // ═══════════════════════════════════════
    // Artist Tag Cache
    // ═══════════════════════════════════════

    fun loadArtistTagCache(): Map<String, ArtistTagCacheEntry> {
        return try {
            val json = prefs.getString(KEY_ARTIST_TAG_CACHE, null) ?: return emptyMap()
            val type = object : TypeToken<Map<String, ArtistTagCacheEntry>>() {}.type
            gson.fromJson<Map<String, ArtistTagCacheEntry>>(json, type) ?: emptyMap()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load artist_tag_cache: ${e.message}")
            emptyMap()
        }
    }

    fun saveArtistTagCache(cache: Map<String, ArtistTagCacheEntry>) {
        try {
            prefs.edit().putString(KEY_ARTIST_TAG_CACHE, gson.toJson(cache)).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save artist_tag_cache: ${e.message}")
        }
    }

    // ═══════════════════════════════════════
    // Weekly Report Cache
    // ═══════════════════════════════════════

    fun loadWeeklyReports(): Map<Long, WeeklyReport> {
        return try {
            val json = prefs.getString(KEY_WEEKLY_REPORT_CACHE, null) ?: return emptyMap()
            val type = object : TypeToken<Map<Long, WeeklyReport>>() {}.type
            gson.fromJson<Map<Long, WeeklyReport>>(json, type) ?: emptyMap()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load weekly_report_cache: ${e.message}")
            emptyMap()
        }
    }

    @Synchronized
    fun saveWeeklyReport(report: WeeklyReport) {
        try {
            val updated = loadWeeklyReports().toMutableMap()
            updated[report.weekStart] = report
            prefs.edit().putString(KEY_WEEKLY_REPORT_CACHE, gson.toJson(updated)).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save weekly_report: ${e.message}")
        }
    }

    // ═══════════════════════════════════════
    // Generic helpers
    // ═══════════════════════════════════════

    private fun saveSongList(key: String, list: List<Song>) {
        try {
            val json = gson.toJson(list)
            prefs.edit().putString(key, json).apply()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to save $key: ${e.message}")
        }
    }

    private fun loadSongList(key: String): List<Song> {
        return try {
            val json = prefs.getString(key, null) ?: return emptyList()
            val type = object : TypeToken<List<Song>>() {}.type
            gson.fromJson(json, type) ?: emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load $key: ${e.message}")
            emptyList()
        }
    }
}
