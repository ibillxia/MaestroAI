package com.maestro.ai.data.db

import com.maestro.ai.data.model.PlayHistoryEntry
import com.maestro.ai.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayHistoryEntityTest {

    @Test
    fun roundTripPreservesAllFields() {
        val entry = PlayHistoryEntry(
            song = Song(
                id = 42L, name = "Song", artist = "Artist",
                album = "Album", coverUrl = "https://example.com/c.jpg",
                duration = 123_000L, url = "https://example.com/p.m4a"
            ),
            playedAt = 1_700_000_000_000L
        )
        assertEquals(entry, entry.toEntity().toEntry())
    }

    @Test
    fun roundTripPreservesNullUrlAndLegacyTimestamp() {
        val entry = PlayHistoryEntry(
            song = Song(id = 1L, name = "Old", artist = "Old Artist"),
            playedAt = PlayHistoryEntry.LEGACY_TIMESTAMP
        )
        val restored = entry.toEntity().toEntry()
        assertEquals(entry, restored)
        assertNull(restored.song.url)
    }
}
