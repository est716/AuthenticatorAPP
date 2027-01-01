package io.github.est716.authenticator.storage

import android.app.KeyguardManager
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.est716.authenticator.account.AccountCodec
import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

internal interface WrappingKey {
    fun wrap(raw: ByteArray): ByteArray
    fun decryptor(): Cipher
}

private class DeviceWrappingKey(private val context: Context, private val alias: String) : WrappingKey {
    private fun keys() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun cipher() = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding")
    private val params = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)

    override fun wrap(raw: ByteArray): ByteArray {
        check(context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true)
        val store = keys()
        val publicKey = if (store.containsAlias(alias)) {
            checkNotNull(store.getCertificate(alias)).publicKey
        } else {
            val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(2048)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
                .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA1)
                .setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(
                    0, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
                )
                .build()
            KeyPairGenerator.getInstance("RSA", "AndroidKeyStore").apply {
                initialize(spec)
            }.generateKeyPair().public
        }
        val unrestricted = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(publicKey.encoded))
        return cipher().apply { init(Cipher.ENCRYPT_MODE, unrestricted, params) }.doFinal(raw)
    }

    override fun decryptor(): Cipher = cipher().apply {
        init(Cipher.DECRYPT_MODE, checkNotNull(keys().getKey(alias, null)), params)
    }
}

internal class VaultLock(
    private val file: VaultFile,
    private val device: (Boolean) -> SecretKey,
    private val rsa: WrappingKey,
) {
    constructor(context: Context, name: String = "accounts") : this(
        AndroidVaultFile(File(context.noBackupFilesDir, name.also { require(it.matches(Regex("[a-zA-Z0-9]{1,64}"))) })),
        DeviceKey("authenticator.$name.v1")::load,
        DeviceWrappingKey(context, "authenticator.$name.rsa1"),
    )

    private class Pending(val cipher: Cipher, val enable: Boolean, val header: ByteArray)
    private val state = Any()
    private var generation = 0L
    private var pending: Pending? = null
    private var session: ByteArray? = null
    private val prefix = byteArrayOf(0x4c, 0x4f, 0x43, 0x4b, 1)
    private val headerSize = prefix.size + 256

    private fun header(blob: ByteArray?): ByteArray? {
        if (blob == null) return null
        require(blob.size <= VaultCipher.MAX_BYTES)
        if (blob.copyOf(prefix.size).contentEquals(prefix)) {
            require(blob.size >= headerSize + 36)
            return blob.copyOf(headerSize)
        }
        require(blob.size >= 36 && blob.copyOf(7).contentEquals(byteArrayOf(65, 85, 84, 72, 1, 1, 1)))
        return null
    }

    private fun activeKey() = synchronized(state) { SecretKeySpec(checkNotNull(session), "AES") }
    private val access = object : VaultAccess {
        override fun open(blob: ByteArray): ByteArray {
            val aad = header(blob) ?: return VaultCipher.open(device(false), blob)
            return VaultCipher.open(activeKey(), blob.copyOfRange(headerSize, blob.size), aad)
        }

        override fun seal(previous: ByteArray?, plaintext: ByteArray): ByteArray {
            val aad = header(previous) ?: return VaultCipher.seal(device(previous == null), plaintext)
            return aad + VaultCipher.seal(activeKey(), plaintext, aad)
        }
    }
    private val accounts = AccountStore(file, access)
    fun store() = accounts
    fun enabled() = synchronized(AccountStore.lock) { header(file.read()) != null }
    fun unlocked() = synchronized(state) { session != null }

    fun cancel() = synchronized(state) {
        generation += 1
        pending = null
    }

    fun lock() = synchronized(state) {
        cancel()
        session?.fill(0)
        session = null
    }

    fun prepare(enable: Boolean): Cipher = synchronized(AccountStore.lock) {
        val token = synchronized(state) { cancel(); generation }
        val current = header(file.read())
        check(enable == (current == null))
        val aad = current ?: run {
            val raw = ByteArray(32)
            try {
                SecureRandom().nextBytes(raw)
                prefix + rsa.wrap(raw).also { check(it.size == 256) }
            } finally {
                raw.fill(0)
            }
        }
        val cipher = rsa.decryptor()
        synchronized(state) {
            check(token == generation)
            pending = Pending(cipher, enable, aad)
        }
        cipher
    }

    // 只有經系統授權的原始 Cipher 能拆封。切換模式前驗證原檔及帳號格式。
    fun complete(cipher: Cipher, enable: Boolean, disable: Boolean) = synchronized(AccountStore.lock) {
        check(!AccountStore.updating && !(enable && disable))
        val (request, token) = synchronized(state) {
            val request = checkNotNull(pending)
            check(request.cipher === cipher && request.enable == enable)
            pending = null
            request to generation
        }
        val aad = request.header
        val blob = file.read()
        val current = header(blob)
        check(if (enable) current == null else aad.contentEquals(current))
        val raw = cipher.doFinal(aad, prefix.size, 256)
        try {
            check(raw.size == 32)
            val key = SecretKeySpec(raw, "AES")
            val plain = when {
                blob == null -> AccountCodec.encode(emptyList())
                enable -> VaultCipher.open(device(false), blob)
                else -> VaultCipher.open(key, blob.copyOfRange(headerSize, blob.size), aad)
            }
            try {
                AccountCodec.decode(plain).forEach { it.close() }
                val replacement = when {
                    enable -> aad + VaultCipher.seal(key, plain, aad)
                    disable -> VaultCipher.seal(device(true), plain)
                    else -> null
                }
                synchronized(state) { check(token == generation) }
                if (replacement != null) file.replace(replacement)
                synchronized(state) {
                    check(token == generation)
                    session?.fill(0)
                    session = if (disable) null else raw.copyOf()
                }
            } finally {
                plain.fill(0)
            }
        } finally {
            raw.fill(0)
        }
    }
}
