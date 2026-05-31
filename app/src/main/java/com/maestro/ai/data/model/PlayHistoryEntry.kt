package com.maestro.ai.data.model

/**
 * Persisted play history entry. `playedAt = 0L` indicates an entry migrated
 * from the legacy timestamp-less `play_history` and should be excluded from
 * time-window aggregations (e.g. weekly report).
 */
data class PlayHistoryEntry(
    val song: Song,
    val playedAt: Long
)
