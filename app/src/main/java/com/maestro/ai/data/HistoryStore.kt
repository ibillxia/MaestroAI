package com.maestro.ai.data

import android.content.Context
import android.util.Log
import androidx.room.Room
import com.maestro.ai.data.db.MaestroDatabase
import com.maestro.ai.data.db.PlayHistoryDao
import com.maestro.ai.data.db.toEntity
import com.maestro.ai.data.db.toEntry
import com.maestro.ai.data.model.PlayHistoryEntry
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * Room-backed play history (P1 Room batch), replacing the
 * SharedPreferences whole-list JSON rewrite on every play.
 *
 * The rest of the app reads history synchronously
 * (MusicPlayerManager init, RecentPlays/Profile composition,
 * WeeklyReportGenerator), so this store keeps an in-memory
 * cache with the same newest-first list shape and does all
 * database work on a single background thread:
 *
 * - [init] opens the DB, one-time migrates the legacy JSON
 *   list (oldest-first insert, so rowId DESC == newest-first),
 *   and only then asks the caller to delete the JSON copy.
 * - [load] returns the cache; the very first load waits for
 *   init (no worse than the old 5,000-entry JSON parse on the
 *   main thread) and falls back to the JSON list if the DB
 *   cannot be opened.
 * - [append] inserts one row (plus dedup + trim) instead of
 *   serialising up to 5,000 entries per play.
 *
 * If Room fails to open, [state] becomes FAILED and callers
 * keep using the legacy JSON path; no history is lost.
 */
object HistoryStore {

    private const val TAG = "HistoryStore"
    const val MAX_HISTORY = 5000

    enum class State { NOT_STARTED, LOADING, READY, FAILED }

    @Volatile
    var state: State = State.NOT_STARTED
        private set

    private val executor = Executors.newSingleThreadExecutor()
    private val lock = Any()

    @Volatile
    private var dao: PlayHistoryDao? = null

    @Volatile
    private var cache: List<PlayHistoryEntry>? = null

    @Volatile
    private var initFuture: Future<*>? = null

    fun init(
        context: Context,
        legacyEntries: () -> List<PlayHistoryEntry>,
        onMigrated: () -> Unit
    ) {
        synchronized(lock) {
            if (state != State.NOT_STARTED) return
            state = State.LOADING
        }
        val appContext = context.applicationContext
        initFuture = executor.submit {
            try {
                val db = Room.databaseBuilder(
                    appContext,
                    MaestroDatabase::class.java,
                    "maestro.db"
                ).build()
                val d = db.playHistoryDao()
                if (d.count() == 0) {
                    val legacy = legacyEntries()
                    if (legacy.isNotEmpty()) {
                        // Newest-first list -> insert oldest first.
                        d.insertAll(legacy.reversed().map { it.toEntity() })
                        d.trimTo(MAX_HISTORY)
                        onMigrated()
                        Log.i(TAG, "Migrated ${legacy.size} history entries to Room")
                    }
                }
                dao = d
                cache = d.getAll(MAX_HISTORY).map { it.toEntry() }
                state = State.READY
            } catch (e: Exception) {
                Log.w(TAG, "Room history unavailable, keeping JSON fallback", e)
                state = State.FAILED
            }
        }
    }

    fun load(fallback: () -> List<PlayHistoryEntry>): List<PlayHistoryEntry> {
        cache?.let { return it }
        try {
            initFuture?.get(3, TimeUnit.SECONDS)
        } catch (e: Exception) {
            Log.w(TAG, "Waiting for history init failed: ${e.message}")
        }
        return cache ?: fallback()
    }

    /**
     * Record one play. Returns false only when Room is known to
     * be unavailable, in which case the caller must persist via
     * the legacy JSON path.
     */
    fun append(entry: PlayHistoryEntry): Boolean {
        if (state == State.FAILED || state == State.NOT_STARTED) return false
        synchronized(lock) {
            cache?.let { current ->
                cache = (listOf(entry) + current.filter { it.song.id != entry.song.id })
                    .take(MAX_HISTORY)
            }
        }
        executor.execute {
            val d = dao ?: return@execute
            try {
                d.deleteBySongId(entry.song.id)
                d.insert(entry.toEntity())
                d.trimTo(MAX_HISTORY)
                if (cache == null) {
                    cache = d.getAll(MAX_HISTORY).map { it.toEntry() }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to append history entry", e)
            }
        }
        return true
    }

    /** Replace the whole history (legacy savePlayHistoryV2 path). */
    fun replaceAll(history: List<PlayHistoryEntry>): Boolean {
        if (state == State.FAILED || state == State.NOT_STARTED) return false
        val capped = history.take(MAX_HISTORY)
        synchronized(lock) { cache = capped }
        executor.execute {
            val d = dao ?: return@execute
            try {
                d.clear()
                d.insertAll(capped.reversed().map { it.toEntity() })
            } catch (e: Exception) {
                Log.w(TAG, "Failed to replace history", e)
            }
        }
        return true
    }
}
