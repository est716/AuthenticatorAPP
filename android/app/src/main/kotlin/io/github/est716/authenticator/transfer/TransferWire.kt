package io.github.est716.authenticator.transfer

import org.bouncycastle.crypto.AsymmetricCipherKeyPair
import org.bouncycastle.crypto.hpke.HPKE
import java.security.SecureRandom

// 固定長度標頭。接收端一次性公鑰和隨機識別碼一併納入 HPKE info。
internal object TransferWire {
    private val requestPrefix = byteArrayOf(1, 1, 1)
    private val responsePrefix = byteArrayOf(1, 2, 1)
    private val domain = "io.github.est716.authenticator/transfer/v1".toByteArray()
    private val random = SecureRandom()

    fun hpke() = HPKE(
        HPKE.mode_base, HPKE.kem_X25519_SHA256,
        HPKE.kdf_HKDF_SHA256, HPKE.aead_AES_GCM256,
    )

    fun request(keys: AsymmetricCipherKeyPair): ByteArray =
        requestPrefix + ByteArray(16).also(random::nextBytes) + hpke().serializePublicKey(keys.public)

    fun validate(request: ByteArray) {
        require(request.size == 51 && request.copyOf(3).contentEquals(requestPrefix))
    }

    private fun header(request: ByteArray) = responsePrefix + request.copyOfRange(3, 19)

    fun seal(request: ByteArray, payload: ByteArray): ByteArray {
        validate(request)
        val suite = hpke()
        val key = suite.deserializePublicKey(request.copyOfRange(19, 51))
        val sender = suite.setupBaseS(key, domain + request)
        val aad = header(request) + sender.encapsulation
        return aad + sender.seal(aad, payload)
    }

    fun open(request: ByteArray, keys: AsymmetricCipherKeyPair, response: ByteArray): ByteArray {
        require(response.size in 68..1667 && response.copyOf(19).contentEquals(header(request)))
        val recipient = hpke().setupBaseR(response.copyOfRange(19, 51), keys, domain + request)
        return recipient.open(response.copyOf(51), response.copyOfRange(51, response.size))
    }
}
