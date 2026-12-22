package com.maestro.ai.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface PlayHistoryDao {

    @Query("SELECT * FROM play_history ORDER BY rowId DESC LIMIT :limit")
    fun getAll(limit: Int): List<PlayHistoryEntity>

    @Query("SELECT COUNT(*) FROM play_history")
    fun count(): Int

    @Insert
    fun insert(entry: PlayHistoryEntity)

    @Insert
    fun insertAll(entries: List<PlayHistoryEntity>)

    /** History keeps one row per song (visit-recency dedup). */
    @Query("DELETE FROM play_history WHERE songId = :songId")
    fun deleteBySongId(songId: Long)

    @Query(
        "DELETE FROM play_history WHERE rowId NOT IN " +
            "(SELECT rowId FROM play_history ORDER BY rowId DESC LIMIT :keep)"
    )
    fun trimTo(keep: Int)

    @Query("DELETE FROM play_history")
    fun clear()
}
