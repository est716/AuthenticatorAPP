package io.github.est716.authenticator.storage

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class DeviceKey(private val alias: String) {
    fun load(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(alias, null)
        if (existing is SecretKey) return existing
        check(create && !store.containsAlias(alias)) { "Storage key unavailable" }

        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }.generateKey()
    }
}

internal object VaultCipher {
    private const val MODE = "AES/GCM/NoPadding"
    private const val IV_SIZE = 12
    private const val TAG_SIZE = 16
    // AUTH、帳號格式版本、加密格式版本、金鑰版本
    private val prefix = byteArrayOf(0x41, 0x55, 0x54, 0x48, 1, 1, 1)
    private val headerSize = prefix.size + IV_SIZE
    const val MAX_BYTES = 32 * 1024

    fun seal(key: SecretKey, plaintext: ByteArray, envelope: ByteArray = byteArrayOf()): ByteArray {
        require(plaintext.size <= MAX_BYTES - envelope.size - headerSize - TAG_SIZE)
        val cipher = Cipher.getInstance(MODE)
        // Android Keystore 在加密初始化時產生新的隨機 IV。
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        check(iv.size == IV_SIZE)
        val header = prefix + iv
        if (envelope.isNotEmpty()) cipher.updateAAD(envelope)
        cipher.updateAAD(header)
        return header + cipher.doFinal(plaintext)
    }

    fun open(key: SecretKey, blob: ByteArray, envelope: ByteArray = byteArrayOf()): ByteArray {
        require(blob.size in (headerSize + TAG_SIZE)..MAX_BYTES)
        require(blob.copyOf(prefix.size).contentEquals(prefix))
        val iv = blob.copyOfRange(prefix.size, headerSize)
        val cipher = Cipher.getInstance(MODE)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_SIZE * 8, iv))
        if (envelope.isNotEmpty()) cipher.updateAAD(envelope)
        cipher.updateAAD(blob, 0, headerSize)
        return cipher.doFinal(blob, headerSize, blob.size - headerSize)
    }
}
