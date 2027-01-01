package io.github.est716.authenticator.storage

import io.github.est716.authenticator.account.Account
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountStoreTest {
    private class MemoryFile : VaultFile {
        var bytes: ByteArray? = null
        var full = false

        override fun read() = bytes?.copyOf()

        override fun replace(bytes: ByteArray) {
            if (full) throw IOException()
            this.bytes = bytes
        }
    }

    private val file = MemoryFile()
    private val generator = KeyGenerator.getInstance("AES").apply { init(256) }
    private val key = generator.generateKey()
    private val store = AccountStore(file) { key }
    private fun fixture() = Account("Example", "test", byteArrayOf(1, 2, 3))

    @Test
    fun emptyStoreIsLazyAndUpdatesCloseAccounts() {
        assertTrue(AccountStore(file) { error("Unexpected lookup") }.read().isEmpty())
        val account = fixture()
        store.update { listOf(account) }
        assertThrows(IllegalStateException::class.java) { account.snapshot(0) }
        val original = file.bytes!!
        store.update { it }
        assertFalse(original.contentEquals(file.bytes))
        store.read().single().use { assertEquals(account.id, it.id) }
    }

    @Test
    fun corruptHeaderNoncePayloadOrTagBlocksUpdate() {
        store.update { listOf(fixture()) }
        val original = file.bytes!!
        for (i in listOf(0, 4, 5, 6, 7, 19, original.lastIndex)) {
            file.bytes = original.copyOf().apply { this[i] = (this[i].toInt() xor 1).toByte() }
            val before = file.read()
            assertThrows(Exception::class.java) {
                store.update { throw AssertionError() }
            }
            assertArrayEquals(before, file.bytes)
        }
    }

    @Test
    fun failurePreservesLastCommit() {
        store.update { listOf(fixture()) }
        val before = file.read()
        assertThrows(IllegalArgumentException::class.java) { store.update { it + fixture() } }
        assertThrows(IllegalStateException::class.java) {
            store.update { current -> store.update { it }; current }
        }
        file.full = true
        assertThrows(IOException::class.java) { store.update { emptyList() } }
        assertArrayEquals(before, file.bytes)
        store.read().single().close()
    }

    @Test
    fun concurrentWritersAcrossInstancesPreserveAllChanges() {
        val workers = Executors.newFixedThreadPool(4)
        try {
            val writes = (1..10).map { index ->
                workers.submit {
                    AccountStore(file) { key }.update {
                        it + Account("Example", "user$index", byteArrayOf(index.toByte()))
                    }
                }
            }
            writes.forEach { it.get(10, TimeUnit.SECONDS) }
            val accounts = store.read()
            try {
                assertEquals((1..10).map { "user$it" }.toSet(), accounts.map { it.accountName }.toSet())
            } finally {
                accounts.forEach { it.close() }
            }
        } finally {
            workers.shutdownNow()
        }
    }

    @Test
    fun authenticatedButMalformedRecordsBlockWrites() {
        file.bytes = VaultCipher.seal(key, byteArrayOf(1))
        val before = file.read()
        assertThrows(IllegalArgumentException::class.java) {
            store.update { throw AssertionError() }
        }
        assertArrayEquals(before, file.bytes)
    }

    @Test
    fun wrongKeyNeverCreatesReplacement() {
        store.update { listOf(fixture()) }
        val before = file.read()
        val other = AccountStore(file) { create ->
            assertFalse(create)
            generator.generateKey()
        }
        assertThrows(Exception::class.java) { other.update { throw AssertionError() } }
        assertArrayEquals(before, file.bytes)
    }
}
