package io.github.est716.authenticator.account

import io.github.est716.authenticator.totp.Algorithm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class AccountCodecTest {
    private fun invalid(block: () -> Unit) {
        assertThrows(IllegalArgumentException::class.java) { block() }
    }

    @Test
    fun roundTripPreservesAllFieldsAndSnapshot() {
        val key = ByteArray(64) { it.toByte() }
        Account("服務", "範例", key, Algorithm.SHA512, 8, 60, 7, UUID(1, 2), 3, 4).use { source ->
            val bytes = AccountCodec.encode(listOf(source))
            AccountCodec.decode(bytes).single().use { copy ->
                bytes.fill(0)
                assertEquals(source.id, copy.id)
                assertEquals(source.issuer, copy.issuer)
                assertEquals(source.accountName, copy.accountName)
                assertEquals(source.createdAt, copy.createdAt)
                assertEquals(source.updatedAt, copy.updatedAt)
                assertEquals(source.sortOrder, copy.sortOrder)
                assertEquals(source.algorithm, copy.algorithm)
                assertEquals(source.digits, copy.digits)
                assertEquals(source.period, copy.period)
                assertTrue(copy.withSecret { key.contentEquals(it) })
                assertTrue(source.snapshot(59).code == copy.snapshot(59).code)
            }
        }
    }

    @Test
    fun temporaryKeysAreClearedEvenWhenCallbackThrows() {
        val input = byteArrayOf(1)
        val account = Account("A", "B", input)
        input.fill(0)
        lateinit var temp: ByteArray
        assertThrows(IllegalStateException::class.java) {
            account.withSecret {
                temp = it
                error("test")
            }
        }
        assertTrue(temp.all { it == 0.toByte() })
        assertTrue(account.withSecret { it.single().toInt() == 1 })
        account.close()
        account.close()
        assertThrows(IllegalStateException::class.java) { account.snapshot(0) }
    }

    @Test
    fun rejectInvalidFields() {
        val key = byteArrayOf(1)
        invalid { Account(" ", "B", key) }
        invalid { Account("A", "B\n", key) }
        invalid { Account("A", "例".repeat(342), key) }
        invalid { Account("A", "B", byteArrayOf()) }
        invalid { Account("A", "B", ByteArray(1025)) }
        invalid { Account("A", "B", key, digits = 7) }
        invalid { Account("A", "B", key, period = 0) }
        invalid { Account("A", "B", key, sortOrder = -1) }
        invalid { Account("A", "B", key, createdAt = 3, updatedAt = 2) }
    }

    @Test
    fun rejectTruncationTrailingDataBadLengthInvalidUtf8AndUnknownAlgorithm() {
        Account("A", "B", byteArrayOf(1)).use {
            val bytes = AccountCodec.encode(listOf(it))
            for (size in bytes.indices) invalid { AccountCodec.decode(bytes.copyOf(size)) }
            invalid { AccountCodec.decode(bytes + 0.toByte()) }
            for (offset in listOf(37, 40, 42, 46)) {
                invalid { AccountCodec.decode(bytes.copyOf().apply { this[offset] = -1 }) }
            }
            val duplicate = byteArrayOf(2) + bytes.drop(1) + bytes.drop(1)
            invalid { AccountCodec.decode(duplicate) }
        }
    }

    @Test
    fun rejectDuplicateIdNameOrCredential() {
        val key = byteArrayOf(1)
        Account("A", "B", key).use { source ->
            fun reject(other: Account) = other.use {
                invalid { AccountCodec.encode(listOf(source, it)) }
            }
            reject(Account("A", "C", byteArrayOf(2), id = source.id))
            reject(Account("A", "B", byteArrayOf(2)))
            reject(Account("X", "Y", key))
            Account("X", "Y", key, period = 60).use {
                AccountCodec.encode(listOf(source, it)).fill(0)
            }
        }
    }

    @Test
    fun emptyFullAndExcessCapacity() {
        assertTrue(AccountCodec.decode(AccountCodec.encode(emptyList())).isEmpty())
        val accounts = List(11) { index ->
            Account("X".repeat(1024), index.toString().padStart(1024, '0'), ByteArray(1024) { index.toByte() })
        }
        try {
            val bytes = AccountCodec.encode(accounts.take(10))
            assertEquals(AccountCodec.MAX_BYTES, bytes.size)
            val decoded = AccountCodec.decode(bytes)
            decoded.forEach { it.close() }
            assertEquals(10, decoded.size)
            invalid { AccountCodec.encode(accounts) }
            invalid { AccountCodec.decode(byteArrayOf(11)) }
            invalid { AccountCodec.decode(bytes + 0.toByte()) }
        } finally {
            accounts.forEach { it.close() }
        }
    }
}
