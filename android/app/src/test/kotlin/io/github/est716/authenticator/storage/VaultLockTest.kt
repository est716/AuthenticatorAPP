package io.github.est716.authenticator.storage

import io.github.est716.authenticator.account.Account
import java.io.IOException
import java.security.KeyPairGenerator
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultLockTest {
    private val file = object : VaultFile {
        var data: ByteArray? = null
        var fail = false
        override fun read() = data?.copyOf()
        override fun replace(bytes: ByteArray) {
            if (fail) throw IOException()
            data = bytes.copyOf()
        }
    }
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    // JVM 僅驗證封裝流程，不模擬 Android 授權結果。
    private val rsa = object : WrappingKey {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        fun cipher() = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")
        override fun wrap(raw: ByteArray) = cipher().apply { init(Cipher.ENCRYPT_MODE, pair.public) }.doFinal(raw)
        override fun decryptor() = cipher().apply { init(Cipher.DECRYPT_MODE, pair.private) }
    }

    private fun reopen() = VaultLock(file, { key }, rsa)
    private val vault = reopen()
    private val legacy = AccountStore(file) { key }
    private fun add() = legacy.update { listOf(Account("Example", "Test", byteArrayOf(1))) }

    @Test
    fun migrateEditLockRestartUnlockAndDisable() {
        add()
        assertFalse(vault.enabled())
        val store = vault.store()
        vault.complete(vault.prepare(true), true, false)
        assertTrue(vault.enabled())
        assertTrue(vault.unlocked())
        assertThrows(Exception::class.java) { legacy.read() }
        store.update { it + Account("Added", "Test", byteArrayOf(2)) }
        vault.lock()
        assertFalse(vault.unlocked())
        assertThrows(IllegalStateException::class.java) { store.read() }
        assertThrows(IllegalStateException::class.java) { store.update { emptyList() } }
        val next = reopen()
        assertTrue(next.enabled())
        assertFalse(next.unlocked())
        next.complete(next.prepare(false), false, false)
        val rows = next.store().read()
        rows.forEach { it.close() }
        assertEquals(2, rows.size)
        next.complete(next.prepare(false), false, true)
        assertFalse(next.enabled())
        assertFalse(next.unlocked())
        val restored = legacy.read()
        restored.forEach { it.close() }
        assertEquals(2, restored.size)
    }

    @Test
    fun cancellationLockAndReplayRejectOldCipher() {
        val cancelled = vault.prepare(true)
        vault.cancel()
        assertThrows(IllegalStateException::class.java) { vault.complete(cancelled, true, false) }
        val fresh = vault.prepare(true)
        vault.complete(fresh, true, false)
        assertThrows(IllegalStateException::class.java) { vault.complete(fresh, true, false) }
        val disable = vault.prepare(false)
        vault.lock()
        assertThrows(IllegalStateException::class.java) { vault.complete(disable, false, true) }
        assertTrue(vault.enabled())
        assertFalse(vault.unlocked())
    }

    @Test
    fun failedMigrationPreservesPreviousFileAndSession() {
        add()
        val before = file.read()
        file.fail = true
        assertThrows(IOException::class.java) { vault.complete(vault.prepare(true), true, false) }
        assertArrayEquals(before, file.read())
        assertFalse(vault.unlocked())
        file.fail = false
        vault.complete(vault.prepare(true), true, false)
        val locked = file.read()
        file.fail = true
        assertThrows(IOException::class.java) { vault.complete(vault.prepare(false), false, true) }
        assertArrayEquals(locked, file.read())
        assertTrue(vault.unlocked())
    }

    @Test
    fun corruptEnvelopeOrPayloadCannotUnlockOrReset() {
        add()
        vault.complete(vault.prepare(true), true, false)
        vault.lock()
        val original = file.read()!!
        for (index in listOf(0, 4, 7, original.lastIndex)) {
            val corrupt = original.copyOf()
            corrupt[index] = (corrupt[index].toInt() xor 1).toByte()
            file.data = corrupt.copyOf()
            assertThrows(Exception::class.java) { vault.complete(vault.prepare(false), false, true) }
            assertFalse(vault.unlocked())
            assertArrayEquals(corrupt, file.read())
        }
    }
}
