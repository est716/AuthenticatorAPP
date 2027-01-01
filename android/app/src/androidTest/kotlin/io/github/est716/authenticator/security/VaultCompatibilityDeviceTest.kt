package io.github.est716.authenticator.security

import android.app.KeyguardManager
import android.util.AtomicFile
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.est716.authenticator.account.Account
import io.github.est716.authenticator.storage.AccountStore
import io.github.est716.authenticator.storage.VaultLock
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultCompatibilityDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "test" + UUID.randomUUID().toString().replace("-", "")
    private val file = File(context.noBackupFilesDir, name)
    private val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }

    @After
    fun cleanUp() {
        secret.fill(0)
        AtomicFile(file).delete()
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        for (version in listOf("v1", "rsa1")) {
            val alias = "authenticator.$name.$version"
            if (keys.containsAlias(alias)) keys.deleteEntry(alias)
        }
    }

    private fun writeLegacyAccounts(): ByteArray {
        AccountStore.android(context, name).update { current ->
            assertTrue(current.isEmpty())
            listOf(Account("Service$name", "$name@example.invalid", secret))
        }
        return file.readBytes()
    }

    private fun verifyLegacyRead(original: ByteArray) {
        val vault = VaultLock(context, name)
        assertFalse(vault.enabled())
        vault.store().read().single().use { account ->
            assertTrue(account.issuer == "Service$name")
            assertTrue(account.accountName == "$name@example.invalid")
            account.withSecret { assertTrue(it.contentEquals(secret)) }
        }
        assertTrue(original.contentEquals(file.readBytes()))
    }

    @Test
    fun defaultModeOpensLegacyAccountsWithoutRewritingFile() {
        verifyLegacyRead(writeLegacyAccounts())
    }

    @Test
    fun rejectedProtectionChangeLeavesLegacyAccountsReadable() {
        assumeFalse(checkNotNull(context.getSystemService(KeyguardManager::class.java)).isDeviceSecure)
        val original = writeLegacyAccounts()
        val vault = VaultLock(context, name)
        try {
            vault.prepare(true)
            fail("Cannot enable protection without a device credential")
        } catch (_: IllegalStateException) {
            verifyLegacyRead(original)
        }
    }
}
