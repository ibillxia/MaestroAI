package com.maestro.ai.data

import com.maestro.ai.data.model.PlayHistoryEntry
import com.maestro.ai.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryMigrationTest {

    @Test
    fun migrate_marksAllEntriesLegacy() {
        val legacy = listOf(
            Song(id = 1, name = "A", artist = "Artist A"),
            Song(id = 2, name = "B", artist = "Artist B")
        )
        val migrated = HistoryMigration.migrate(legacy)
        assertEquals(2, migrated.size)
        assertTrue(migrated.all { it.isLegacy })
        assertTrue(migrated.all { it.playedAt == PlayHistoryEntry.LEGACY_TIMESTAMP })
        assertEquals(listOf(1L, 2L), migrated.map { it.song.id })
    }

    @Test
    fun migrate_emptyInput() {
        assertEquals(emptyList<PlayHistoryEntry>(), HistoryMigration.migrate(emptyList()))
    }
}
