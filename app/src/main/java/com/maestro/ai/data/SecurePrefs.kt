package com.maestro.ai.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Encrypted storage for secrets (currently only the Last.fm API key).
 *
 * The key used to be stored in plaintext in the main
 * SharedPreferences file (`maestro_ai_prefs`). It is now stored
 * in a separate EncryptedSharedPreferences file backed by the
 * Android Keystore (AES256-SIV for keys, AES256-GCM for values).
 *
 * Migration is one-way and loss-free: on first launch after
 * this change, [PrefsManager.init] copies the plaintext key into
 * the encrypted file and only then deletes the plaintext copy.
 * If encrypted storage cannot be created (e.g. Keystore failure
 * on an old / broken device), [available] is false and callers
 * fall back to the previous plaintext behaviour instead of
 * losing the key.
 *
 * EncryptedSharedPreferences needs Android, so it cannot be
 * covered by a plain JVM unit test. The migration *rule* is
 * pure and tested in `SecureKeyMigrationTest`.
 */
object SecurePrefs {

    private const val TAG = "SecurePrefs"
    private const val FILE_NAME = "maestro_ai_secure"
    private const val KEY_LASTFM_API_KEY = "lastfm_api_key"

    private var prefs: SharedPreferences? = null

    /** True once encrypted storage was created successfully. */
    var available: Boolean = false
        private set

    fun init(context: Context) {
        if (available) return
        try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            prefs = EncryptedSharedPreferences.create(
                context,
                FILE_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
            available = true
        } catch (e: Exception) {
            Log.w(TAG, "Encrypted storage unavailable, falling back to plaintext key", e)
            prefs = null
            available = false
        }
    }

    var lastFmApiKey: String
        get() = prefs?.getString(KEY_LASTFM_API_KEY, "") ?: ""
        set(value) {
            prefs?.edit()?.putString(KEY_LASTFM_API_KEY, value)?.apply()
        }

    /**
     * Copy [plainKey] into encrypted storage. Returns true only
     * when the key is now stored encrypted — callers must not
     * delete the plaintext copy otherwise.
     */
    fun migrateFromPlaintext(plainKey: String): Boolean {
        if (!available) return false
        if (!SecureKeyMigration.shouldMigrate(plainKey, lastFmApiKey)) return false
        lastFmApiKey = plainKey
        return lastFmApiKey == plainKey
    }
}

/** Pure migration rule, extracted for unit testing. */
object SecureKeyMigration {

    /**
     * Migrate only when there is a plaintext key to move and the
     * encrypted store does not already hold a (possibly newer) key.
     */
    fun shouldMigrate(plainKey: String, encryptedKey: String): Boolean =
        encryptedKey.isBlank() && plainKey.isNotBlank()
}
