package com.maestro.ai.data.model

/**
 * Persisted play history entry. `playedAt == LEGACY_TIMESTAMP` indicates an entry
 * migrated from the legacy timestamp-less `play_history` and should be excluded
 * from time-window aggregations (e.g. weekly report).
 */
data class PlayHistoryEntry(
    val song: Song,
    val playedAt: Long
) {
    val isLegacy: Boolean get() = playedAt == LEGACY_TIMESTAMP

    companion object {
        const val LEGACY_TIMESTAMP: Long = 0L
    }
}
