package io.github.est716.authenticator.totp

import java.io.Closeable
import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal enum class Algorithm { SHA1, SHA256, SHA512 }

// validUntil 為不含截止點的 Unix 秒數。
internal class Snapshot(val code: String, val validUntil: Long, val period: Int)

internal class Totp(
    secret: ByteArray,
    val algorithm: Algorithm = Algorithm.SHA1,
    val digits: Int = 6,
    val period: Int = 30,
) : Closeable {
    init {
        require(secret.isNotEmpty())
        require(digits == 6 || digits == 8)
        require(period == 30 || period == 60)
    }

    private var key: ByteArray? = secret.copyOf()

    @Synchronized
    fun snapshot(epochSeconds: Long): Snapshot {
        require(epochSeconds in 0..Long.MAX_VALUE - period)
        val counter = epochSeconds / period
        val name = "Hmac${algorithm.name}"
        val mac = Mac.getInstance(name)
        mac.init(SecretKeySpec(checkNotNull(key), name))
        val digest = mac.doFinal(ByteBuffer.allocate(8).putLong(counter).array())
        try {
            // RFC 4226 動態截斷，取大端序的 31 位非負整數。
            val offset = digest.last().toInt() and 15
            val value = ByteBuffer.wrap(digest).getInt(offset) and Int.MAX_VALUE
            val modulus = if (digits == 6) 1_000_000 else 100_000_000
            val code = (value % modulus).toString().padStart(digits, '0')
            return Snapshot(code, (counter + 1) * period, period)
        } finally {
            digest.fill(0)
        }
    }

    fun <T> withSecret(block: (ByteArray) -> T): T {
        val copy = synchronized(this) { checkNotNull(key).copyOf() }
        return try {
            block(copy)
        } finally {
            copy.fill(0)
        }
    }

    @Synchronized
    override fun close() {
        key?.fill(0)
        key = null
    }
}
