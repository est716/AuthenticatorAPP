package io.github.est716.authenticator.transfer

import io.github.est716.authenticator.account.Account
import io.github.est716.authenticator.totp.Algorithm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferPayloadTest {
    // [[ "A", "B", h'01', 0, 6, 30 ]]
    private val fixture = byteArrayOf(-127, -122, 97, 65, 97, 66, 65, 1, 0, 6, 24, 30)

    private fun reject(data: ByteArray) {
        assertThrows(IllegalArgumentException::class.java) {
            TransferPayload.decode(data).forEach { it.close() }
        }
    }

    @Test
    fun canonicalEncodingDoesNotTransferLocalMetadata() {
        Account("A", "B", byteArrayOf(1), sortOrder = 7).use { original ->
            val bytes = TransferPayload.encode(listOf(original))
            try {
                assertTrue(bytes.contentEquals(fixture))
                TransferPayload.decode(bytes).single().use {
                    assertNotEquals(original.id, it.id)
                    assertEquals(0, it.sortOrder)
                    assertTrue(original.snapshot(59).code == it.snapshot(59).code)
                }
            } finally {
                bytes.fill(0)
            }
        }
    }

    @Test
    fun unicodeAndLengthBoundariesRoundTrip() {
        val accounts = listOf(23, 24, 255, 256).mapIndexed { index, size ->
            Account("測試", "a".repeat(size), ByteArray(size), Algorithm.SHA512, 8, 60, index)
        }
        try {
            val bytes = TransferPayload.encode(accounts)
            val copies = try {
                TransferPayload.decode(bytes)
            } finally {
                bytes.fill(0)
            }
            try {
                assertEquals(accounts.size, copies.size)
                copies.forEachIndexed { i, copy ->
                    assertEquals(i, copy.sortOrder)
                    assertEquals(accounts[i].issuer, copy.issuer)
                    assertEquals(accounts[i].accountName, copy.accountName)
                    assertEquals(Algorithm.SHA512, copy.algorithm)
                    assertEquals(8, copy.digits)
                    assertEquals(60, copy.period)
                    assertTrue(copy.snapshot(90).code == accounts[i].snapshot(90).code)
                }
            } finally {
                copies.forEach { it.close() }
            }
        } finally {
            accounts.forEach { it.close() }
        }
    }

    @Test
    fun rejectsMalformedUtf8UnknownFieldsAndNonCanonicalCbor() {
        for (size in fixture.indices) reject(fixture.copyOf(size))
        reject(fixture + byteArrayOf(0))
        for ((index, value) in listOf(
            0 to 0x80, 0 to 0x8b, 0 to 0x9f, 1 to 0x85, 2 to 0x41, 3 to 0xff,
            6 to 0x61, 8 to 3, 9 to 7, 11 to 29,
        )) {
            reject(fixture.copyOf().apply { this[index] = value.toByte() })
        }
        reject(byteArrayOf(0x98.toByte(), 1) + fixture.copyOfRange(1, fixture.size))
        reject(fixture.copyOf(2) + byteArrayOf(0x78, 1) + fixture.copyOfRange(3, fixture.size))
        reject(fixture.copyOf(10) + byteArrayOf(25, 0, 30))
        reject(fixture.copyOf(10) + byteArrayOf(26, 0, 0, 0, 30))
    }

    @Test
    fun disallowsDuplicatesAndExcessSize() {
        val record = fixture.copyOfRange(1, fixture.size)
        reject(byteArrayOf(0x82.toByte()) + record + record)
        reject(byteArrayOf(0x82.toByte()) + record + record.copyOf().apply { this[2] = 67 })
        assertThrows(IllegalArgumentException::class.java) { TransferPayload.encode(emptyList()) }
        assertThrows(TransferTooLarge::class.java) { TransferPayload.decode(ByteArray(1601)) }
        Account("A", "B".repeat(1024), ByteArray(1024)).use {
            assertThrows(TransferTooLarge::class.java) { TransferPayload.encode(listOf(it)) }
        }
    }
}
