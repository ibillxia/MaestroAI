package com.maestro.ai.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * App database. Currently only play history lives here (moved
 * from SharedPreferences JSON in the P1 Room batch); settings
 * and caches remain in PrefsManager for now.
 */
@Database(
    entities = [PlayHistoryEntity::class],
    version = 1,
    exportSchema = false
)
abstract class MaestroDatabase : RoomDatabase() {
    abstract fun playHistoryDao(): PlayHistoryDao
}
