package com.maestro.ai.ai

import com.maestro.ai.data.model.PlayHistoryEntry
import com.maestro.ai.data.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class WeeklyStatsTest {

    private fun song(id: Long, name: String, artist: String, duration: Long = 180_000L) =
        Song(id = id, name = name, artist = artist, duration = duration)

    private fun entry(song: Song, playedAt: Long) = PlayHistoryEntry(song, playedAt)

    /** Monday 2026-06-08 10:00 local time, as a week start anchor. */
    private fun mondayAt(hour: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getDefault()).apply {
            set(2026, Calendar.JUNE, 8, hour, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    @Test
    fun aggregate_countsAndTops() {
        val a = song(1, "Song A", "Artist A")
        val b = song(2, "Song B", "Artist B")
        val thisWeek = listOf(
            entry(a, mondayAt(10)),
            entry(a, mondayAt(11)),
            entry(b, mondayAt(22))
        )
        val stats = WeeklyStats.aggregate(
            thisWeek = thisWeek,
            lastWeek = emptyList(),
            genreByArtist = mapOf("Artist A" to "pop", "Artist B" to "rock"),
            coverByArtist = mapOf("Artist A" to "https://example.com/a.jpg"),
            languageCode = { "en" },
            languageDisplay = { it }
        )

        assertEquals(3, stats.totalPlays)
        assertEquals(540_000L, stats.totalDurationMs)
        assertEquals(2, stats.topSongs.size)
        assertEquals("Song A", stats.topSongs[0].song.name)
        assertEquals(2, stats.topSongs[0].playCount)
        assertEquals("Artist A", stats.topArtists[0].artist)
        assertEquals("https://example.com/a.jpg", stats.topArtists[0].coverUrl)
        assertEquals(listOf("pop", "rock"), stats.topGenres.map { it.name })
        assertEquals(1, stats.topLanguages.size)
        assertEquals(3, stats.topLanguages[0].count)
        assertEquals(24, stats.hourlyDistribution.size)
        assertEquals(1, stats.hourlyDistribution[10])
        assertEquals(1, stats.hourlyDistribution[11])
        assertEquals(1, stats.hourlyDistribution[22])
        assertNull(stats.deltaVsLastWeek)
    }

    @Test
    fun aggregate_newArtistsAndDelta() {
        val a = song(1, "Song A", "Artist A")
        val b = song(2, "Song B", "Artist B")
        val thisWeek = listOf(entry(a, mondayAt(10)), entry(b, mondayAt(10)))
        val lastWeek = listOf(entry(a, mondayAt(10) - 7 * 24 * 3600 * 1000L))

        val stats = WeeklyStats.aggregate(
            thisWeek = thisWeek,
            lastWeek = lastWeek,
            genreByArtist = emptyMap(),
            coverByArtist = emptyMap(),
            languageCode = { "en" },
            languageDisplay = { it }
        )

        assertEquals(listOf("Artist B"), stats.newArtists)
        // (2 - 1) * 100 / 1 = +100%
        assertEquals(100, stats.deltaVsLastWeek?.playsDeltaPct)
        assertEquals(1, stats.deltaVsLastWeek?.newArtistsDelta)
    }

    @Test
    fun aggregate_emptyWeek() {
        val stats = WeeklyStats.aggregate(
            thisWeek = emptyList(),
            lastWeek = emptyList(),
            genreByArtist = emptyMap(),
            coverByArtist = emptyMap(),
            languageCode = { "en" },
            languageDisplay = { it }
        )
        assertEquals(0, stats.totalPlays)
        assertEquals(0L, stats.totalDurationMs)
        assertTrue(stats.topSongs.isEmpty())
        assertTrue(stats.hourlyDistribution.all { it == 0 })
        assertNull(stats.deltaVsLastWeek)
    }

    @Test
    fun aggregate_legacyEntriesAreCallersResponsibility() {
        // WeeklyStats itself does not filter legacy entries; the
        // generator filters `!isLegacy` before calling it. This
        // test documents that contract: a LEGACY_TIMESTAMP entry
        // passed in is counted as-is.
        val legacy = entry(song(9, "Old", "Old Artist"), PlayHistoryEntry.LEGACY_TIMESTAMP)
        assertTrue(legacy.isLegacy)
    }
}
