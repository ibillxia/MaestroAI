package com.maestro.ai.data

import android.content.Context
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "maestro_settings"
)

/** User settings that lived in SharedPreferences before DataStore. */
data class AppSettings(
    val modelDir: String = "",
    val language: String = "zh"
)

/**
 * Pure migration rule, unit-tested: copy legacy SharedPreferences
 * values into DataStore only when DataStore has neither key yet
 * (first run after upgrade). Never overwrite DataStore values.
 */
object SettingsMigration {
    fun shouldMigrate(hasModelDir: Boolean, hasLanguage: Boolean): Boolean =
        !hasModelDir && !hasLanguage
}

/**
 * Preferences DataStore for app settings (P1 DataStore batch).
 *
 * Settings are read synchronously all over the UI and AI layer
 * (PrefsManager.language / isEnglish / modelDir), so — like
 * HistoryStore — this keeps an in-memory cache plus a
 * [StateFlow] for future reactive consumers, and does all
 * DataStore IO on a background scope:
 *
 * - [init] loads DataStore, one-time migrates the legacy
 *   SharedPreferences values (deleted only after the DataStore
 *   write succeeds), then keeps the cache updated via collect.
 * - [current] returns the cache; the first read waits briefly
 *   for init and falls back to the legacy values if DataStore
 *   cannot be opened.
 * - Writes update the cache immediately and persist async.
 *   They return false only when DataStore is known unavailable,
 *   in which case the caller writes the legacy prefs instead.
 *
 * The Last.fm API key is NOT here: it stays in
 * EncryptedSharedPreferences (SecurePrefs). Caches and playlists
 * remain in SharedPreferences for now.
 */
object SettingsStore {

    private const val TAG = "SettingsStore"

    private val KEY_MODEL_DIR = stringPreferencesKey("custom_model_dir")
    private val KEY_LANGUAGE = stringPreferencesKey("app_language")

    enum class State { NOT_STARTED, LOADING, READY, FAILED }

    @Volatile
    var state: State = State.NOT_STARTED
        private set

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    @Volatile
    private var dataStore: DataStore<Preferences>? = null

    private val _settings = MutableStateFlow<AppSettings?>(null)
    val settings: StateFlow<AppSettings?> = _settings.asStateFlow()

    fun init(
        context: Context,
        legacy: () -> AppSettings,
        onMigrated: () -> Unit
    ) {
        synchronized(this) {
            if (state != State.NOT_STARTED) return
            state = State.LOADING
        }
        val store = context.applicationContext.settingsDataStore
        dataStore = store
        scope.launch {
            try {
                val prefs = store.data.first()
                if (SettingsMigration.shouldMigrate(
                        hasModelDir = prefs.contains(KEY_MODEL_DIR),
                        hasLanguage = prefs.contains(KEY_LANGUAGE)
                    )
                ) {
                    val old = legacy()
                    store.edit { p ->
                        p[KEY_MODEL_DIR] = old.modelDir
                        p[KEY_LANGUAGE] = old.language
                    }
                    onMigrated()
                    Log.i(TAG, "Migrated settings from SharedPreferences to DataStore")
                }
                store.data.collect { p ->
                    _settings.value = AppSettings(
                        modelDir = p[KEY_MODEL_DIR] ?: "",
                        language = p[KEY_LANGUAGE] ?: "zh"
                    )
                    state = State.READY
                }
            } catch (e: Exception) {
                Log.w(TAG, "DataStore settings unavailable, keeping prefs fallback", e)
                state = State.FAILED
            }
        }
    }

    fun current(fallback: () -> AppSettings): AppSettings {
        _settings.value?.let { return it }
        if (state == State.LOADING) {
            // First read during startup: wait briefly, no worse
            // than the old synchronous SharedPreferences read.
            val loaded = runBlocking {
                withTimeoutOrNull(3_000L) {
                    settings.first { it != null }
                }
            }
            loaded?.let { return it }
        }
        return fallback()
    }

    fun setModelDir(value: String): Boolean = update { it.copy(modelDir = value) }

    fun setLanguage(value: String): Boolean = update { it.copy(language = value) }

    private fun update(transform: (AppSettings) -> AppSettings): Boolean {
        if (state == State.FAILED || state == State.NOT_STARTED) return false
        val store = dataStore ?: return false
        _settings.value = transform(_settings.value ?: AppSettings())
        val snapshot = _settings.value ?: return true
        scope.launch {
            try {
                store.edit { p ->
                    p[KEY_MODEL_DIR] = snapshot.modelDir
                    p[KEY_LANGUAGE] = snapshot.language
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to persist settings", e)
            }
        }
        return true
    }
}
