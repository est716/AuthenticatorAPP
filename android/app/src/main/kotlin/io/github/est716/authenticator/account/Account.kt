package io.github.est716.authenticator.account

import io.github.est716.authenticator.totp.Algorithm
import io.github.est716.authenticator.totp.Snapshot
import io.github.est716.authenticator.totp.Totp
import java.io.Closeable
import java.util.UUID

internal const val MAX_ACCOUNTS = 10
internal const val MAX_FIELD_BYTES = 1024

internal class Account(
    val issuer: String,
    val accountName: String,
    secret: ByteArray,
    val algorithm: Algorithm = Algorithm.SHA1,
    val digits: Int = 6,
    val period: Int = 30,
    val sortOrder: Int = 0,
    val id: UUID = UUID.randomUUID(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
) : Closeable {
    init {
        for (label in listOf(issuer, accountName)) {
            require(label.length in 1..MAX_FIELD_BYTES && label.isNotBlank())
            require(label.none { it.isISOControl() || it == '\uFFFD' })
            require(label.toByteArray().size <= MAX_FIELD_BYTES && Charsets.UTF_8.newEncoder().canEncode(label))
        }
        require(secret.size in 1..MAX_FIELD_BYTES)
        require(digits == 6 || digits == 8)
        require(period == 30 || period == 60)
        require(sortOrder >= 0 && createdAt >= 0 && updatedAt >= createdAt)
    }

    private var key: ByteArray? = secret.copyOf()
    internal val secretSize = secret.size

    // 回呼僅能暫用副本，例外路徑也會清除。
    fun <T> withSecret(block: (ByteArray) -> T): T {
        val copy = synchronized(this) { checkNotNull(key).copyOf() }
        return try {
            block(copy)
        } finally {
            copy.fill(0)
        }
    }

    fun snapshot(epochSeconds: Long): Snapshot = withSecret {
        Totp(it, algorithm, digits, period).use { otp -> otp.snapshot(epochSeconds) }
    }

    @Synchronized
    override fun close() {
        key?.fill(0)
        key = null
    }
}
