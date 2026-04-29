package com.maestro.ai.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.maestro.ai.data.model.Playlist
import com.maestro.ai.data.model.Song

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

    private const val MAX_HISTORY = 1000
    private const val MAX_RECENT_PLAYLISTS = 3

    private var _prefs: SharedPreferences? = null
    private val prefs: SharedPreferences
        get() = _prefs ?: throw IllegalStateException("PrefsManager not initialized.")

    private val gson = Gson()

    fun init(context: Context) {
        if (_prefs == null) {
            _prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        }
    }

    // ═══════════════════════════════════════
    // Settings
    // ═══════════════════════════════════════

    var modelDir: String
        get() = prefs.getString(KEY_MODEL_DIR, "") ?: ""
        set(value) { prefs.edit().putString(KEY_MODEL_DIR, value).apply() }

    var lastFmApiKey: String
        get() = prefs.getString(KEY_LASTFM_API_KEY, "") ?: ""
        set(value) { prefs.edit().putString(KEY_LASTFM_API_KEY, value).apply() }

    var language: String
        get() = prefs.getString(KEY_LANGUAGE, "zh") ?: "zh"
        set(value) { prefs.edit().putString(KEY_LANGUAGE, value).apply() }

    val isEnglish: Boolean get() = language == "en"

    // ═══════════════════════════════════════
    // Play History (max 1000 songs)
    // ═══════════════════════════════════════

    fun loadPlayHistory(): List<Song> = loadSongList(KEY_PLAY_HISTORY)

    fun savePlayHistory(history: List<Song>) {
        saveSongList(KEY_PLAY_HISTORY, history.take(MAX_HISTORY))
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
