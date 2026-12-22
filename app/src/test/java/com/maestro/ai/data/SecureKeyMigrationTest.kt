package com.maestro.ai.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecureKeyMigrationTest {

    @Test
    fun shouldMigrate_plainKeyPresentAndEncryptedEmpty() {
        assertTrue(SecureKeyMigration.shouldMigrate("abc123", ""))
    }

    @Test
    fun shouldMigrate_encryptedAlreadyHasKey() {
        // Never overwrite an encrypted key (it may be newer).
        assertFalse(SecureKeyMigration.shouldMigrate("abc123", "newer-key"))
    }

    @Test
    fun shouldMigrate_noPlainKey() {
        assertFalse(SecureKeyMigration.shouldMigrate("", ""))
        assertFalse(SecureKeyMigration.shouldMigrate("   ", ""))
    }
}
