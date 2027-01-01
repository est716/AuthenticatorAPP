package io.github.est716.authenticator.entry

import io.github.est716.authenticator.totp.Algorithm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualEntryTest {
    @Test
    fun groupedBase32AndAdvancedSettings() {
        manualAccount("  Example ", " Test ", "mzxw 6ytb", Algorithm.SHA512, 8, 60).use {
            assertEquals("Example", it.issuer)
            assertEquals("Test", it.accountName)
            assertEquals(Algorithm.SHA512, it.algorithm)
            assertEquals(8, it.digits)
            assertEquals(60, it.period)
            it.withSecret { key -> assertTrue(key.contentEquals("fooba".toByteArray())) }
        }
    }

    @Test
    fun requiredFieldsAndValidKey() {
        for ((issuer, user, key) in listOf(
            Triple(" ", "User", "MY"),
            Triple("Example", "", "MY"),
            Triple("Example", "User", " "),
            Triple("Example", "User", "MY!"),
            Triple("Example", "User", "A".repeat(2050)),
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                manualAccount(issuer, user, key, Algorithm.SHA1, 6, 30).close()
            }
        }
    }
}
