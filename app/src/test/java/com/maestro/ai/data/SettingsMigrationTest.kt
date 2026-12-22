package com.maestro.ai.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsMigrationTest {

    @Test
    fun migratesOnlyWhenDataStoreHasNeitherKey() {
        assertTrue(SettingsMigration.shouldMigrate(hasModelDir = false, hasLanguage = false))
        assertFalse(SettingsMigration.shouldMigrate(hasModelDir = true, hasLanguage = false))
        assertFalse(SettingsMigration.shouldMigrate(hasModelDir = false, hasLanguage = true))
        assertFalse(SettingsMigration.shouldMigrate(hasModelDir = true, hasLanguage = true))
    }
}
