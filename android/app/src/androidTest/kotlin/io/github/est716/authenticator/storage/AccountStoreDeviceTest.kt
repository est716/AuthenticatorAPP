package io.github.est716.authenticator.storage

import android.security.keystore.KeyInfo
import android.util.AtomicFile
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.est716.authenticator.account.Account
import io.github.est716.authenticator.transfer.TransferService
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountStoreDeviceTest {
    @Test
    fun offlineTransferReencryptsWithIndependentDeviceKey() {
        writeFixture()
        val target = name + "new"
        val targetAlias = "authenticator.$target.v1"
        try {
            val destination = AccountStore.android(context, target)
            val receiver = TransferService(destination) { true }.receive()
            val sender = TransferService(openStore()) { true }.sender(receiver.qr)
            check(receiver.fingerprint == sender.fingerprint)
            val sent = sender.send(listOf(0))
            val incoming = receiver.open(sent.qr)
            check(sent.confirmation == incoming.confirmation)
            incoming.commit(listOf(0))
            check(keys.containsAlias(alias) && keys.containsAlias(targetAlias))
            openStore().read().single().use { source ->
                destination.read().single().use { copy ->
                    check(source.id != copy.id && source.snapshot(60).code == copy.snapshot(60).code)
                }
            }
        } finally {
            AtomicFile(File(context.noBackupFilesDir, target)).delete()
            if (keys.containsAlias(targetAlias)) keys.deleteEntry(targetAlias)
        }
    }

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "test" + UUID.randomUUID().toString().replace("-", "")
    private val alias = "authenticator.$name.v1"
    private val file = File(context.noBackupFilesDir, name)
    private val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val issuer = "TestService$name"
    private val accountName = "$name@example.invalid"
    private val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }

    private fun openStore() = AccountStore.android(context, name)

    @After
    fun cleanUp() {
        secret.fill(0)
        AtomicFile(file).delete()
        if (keys.containsAlias(alias)) keys.deleteEntry(alias)
    }

    private fun writeFixture() {
        openStore().update { accounts ->
            assertTrue(accounts.isEmpty())
            listOf(Account(issuer, accountName, secret))
        }
    }

    @Test
    fun encryptedAccountsSurviveReopeningAndUseNonExportableKey() {
        writeFixture()
        val key = keys.getKey(alias, null) as SecretKey
        assertNull(key.encoded)
        val factory = SecretKeyFactory.getInstance("AES", "AndroidKeyStore")
        val info = factory.getKeySpec(key, KeyInfo::class.java) as KeyInfo
        assertEquals(256, info.keySize)
        assertTrue("GCM" in info.blockModes)

        val original = file.readBytes()
        assertTrue(original.isNotEmpty())
        for (marker in listOf(issuer.toByteArray(), accountName.toByteArray(), secret)) {
            assertFalse((0..original.size - marker.size).any { offset ->
                marker.indices.all { original[offset + it] == marker[it] }
            })
        }
        openStore().read().single().use { account ->
            assertTrue(account.issuer == issuer)
            assertTrue(account.accountName == accountName)
            account.withSecret { assertTrue(it.contentEquals(secret)) }
        }
        openStore().update { it }
        assertFalse(original.contentEquals(file.readBytes()))
    }

    @Test
    fun interruptedAtomicWriteKeepsLastCommittedAccounts() {
        writeFixture()
        val original = file.readBytes()
        // 模擬尚未提交就中斷的寫入，僅留下不完整的密文。
        AtomicFile(file).startWrite().use { it.write(original, 0, original.size / 2) }
        openStore().read().single().use { account ->
            account.withSecret { assertTrue(it.contentEquals(secret)) }
        }
        assertTrue(original.contentEquals(file.readBytes()))
    }

    @Test
    fun tamperingBlocksReadAndUpdateWithoutResettingFile() {
        writeFixture()
        val modified = file.readBytes()
        modified[modified.lastIndex] = (modified.last().toInt() xor 1).toByte()
        file.writeBytes(modified)
        assertAccessBlocked(modified)
    }

    @Test
    fun missingKeyDoesNotTriggerReplacementOrEraseData() {
        writeFixture()
        val original = file.readBytes()
        keys.deleteEntry(alias)
        assertAccessBlocked(original)
        assertFalse(keys.containsAlias(alias))
    }

    private fun assertAccessBlocked(expected: ByteArray) {
        try {
            openStore().read().forEach { it.close() }
            fail("Invalid storage must reject reads")
        } catch (_: Exception) {
            assertTrue(expected.contentEquals(file.readBytes()))
        }
        try {
            openStore().update {
                throw AssertionError("Invalid storage must not invoke the update callback")
            }
            fail("Invalid storage must reject writes")
        } catch (_: Exception) {
            assertTrue(expected.contentEquals(file.readBytes()))
        }
    }
}
