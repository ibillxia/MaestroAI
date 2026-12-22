package com.maestro.ai.data

import com.maestro.ai.data.model.PlayHistoryEntry
import com.maestro.ai.data.model.Song

/**
 * Pure form of the legacy → v2 play-history migration.
 *
 * The legacy `play_history` key stored timestamp-less [Song]s.
 * Migrated entries get [PlayHistoryEntry.LEGACY_TIMESTAMP] (0) so
 * time-window aggregations (e.g. the weekly report) can exclude
 * them via [PlayHistoryEntry.isLegacy].
 *
 * This is the one-line mapping previously inlined in
 * `PrefsManager.migrateLegacyHistoryIfNeeded()`; it is extracted
 * here so the migration rule is unit-tested. Wiring it into
 * `PrefsManager` (replacing the inline `map`) is a follow-up in
 * the Room / DataStore migration — the rule itself must not
 * change when the storage backend does.
 */
object HistoryMigration {

    fun migrate(legacy: List<Song>): List<PlayHistoryEntry> =
        legacy.map { PlayHistoryEntry(it, PlayHistoryEntry.LEGACY_TIMESTAMP) }
}
