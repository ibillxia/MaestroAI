package com.maestro.ai.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.maestro.ai.data.model.PlayHistoryEntry
import com.maestro.ai.data.model.Song

/**
 * Room row for one play-history entry (P1 Room batch).
 *
 * Ordering: history is newest-first in the UI. Rows are inserted
 * oldest-first during migration and one-by-one afterwards, so
 * `ORDER BY rowId DESC` reproduces newest-first order exactly,
 * including legacy entries whose playedAt is 0.
 */
@Entity(tableName = "play_history")
data class PlayHistoryEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val songId: Long,
    val name: String,
    val artist: String,
    val album: String,
    val coverUrl: String,
    val duration: Long,
    val url: String?,
    val playedAt: Long
)

fun PlayHistoryEntry.toEntity(): PlayHistoryEntity = PlayHistoryEntity(
    songId = song.id,
    name = song.name,
    artist = song.artist,
    album = song.album,
    coverUrl = song.coverUrl,
    duration = song.duration,
    url = song.url,
    playedAt = playedAt
)

fun PlayHistoryEntity.toEntry(): PlayHistoryEntry = PlayHistoryEntry(
    song = Song(
        id = songId,
        name = name,
        artist = artist,
        album = album,
        coverUrl = coverUrl,
        duration = duration,
        url = url
    ),
    playedAt = playedAt
)
