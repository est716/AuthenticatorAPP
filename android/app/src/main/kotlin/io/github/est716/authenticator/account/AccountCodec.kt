package io.github.est716.authenticator.account

import io.github.est716.authenticator.totp.Algorithm
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.security.MessageDigest
import java.util.UUID

// 版本由加密檔頭指定。大端序，筆數 1 byte，變長欄位以 2 bytes 記錄長度。
internal object AccountCodec {
    private const val RECORD_OVERHEAD = 16 + 8 + 8 + 4 + 3 + 3 * 2
    const val MAX_BYTES = 1 + MAX_ACCOUNTS * (RECORD_OVERHEAD + 3 * MAX_FIELD_BYTES)

    // 固定磁碟代碼，不依賴 enum 的宣告順序。
    private val algorithms = listOf(Algorithm.SHA1, Algorithm.SHA256, Algorithm.SHA512)

    private fun validate(accounts: List<Account>) {
        require(accounts.size <= MAX_ACCOUNTS)
        for ((index, account) in accounts.withIndex()) {
            for (other in accounts.subList(0, index)) {
                require(account.id != other.id)
                require(account.issuer != other.issuer || account.accountName != other.accountName)
                if (account.algorithm == other.algorithm && account.digits == other.digits &&
                    account.period == other.period
                ) {
                    require(!account.withSecret { a -> other.withSecret { b -> MessageDigest.isEqual(a, b) } })
                }
            }
        }
    }

    private fun ByteBuffer.writeField(value: ByteArray) {
        putShort(value.size.toShort())
        put(value)
    }

    // 呼叫端加密後須清除傳回的明文。
    fun encode(accounts: List<Account>): ByteArray {
        validate(accounts)
        val size = 1 + accounts.sumOf {
            RECORD_OVERHEAD + it.issuer.toByteArray().size + it.accountName.toByteArray().size + it.secretSize
        }
        val buffer = ByteBuffer.allocate(size)
        try {
            buffer.put(accounts.size.toByte())
            for (account in accounts) {
                buffer.putLong(account.id.mostSignificantBits).putLong(account.id.leastSignificantBits)
                buffer.putLong(account.createdAt).putLong(account.updatedAt).putInt(account.sortOrder)
                buffer.put(algorithms.indexOf(account.algorithm).toByte())
                buffer.put(account.digits.toByte()).put(account.period.toByte())
                buffer.writeField(account.issuer.toByteArray())
                buffer.writeField(account.accountName.toByteArray())
                account.withSecret { buffer.writeField(it) }
            }
            return buffer.array()
        } catch (error: Throwable) {
            buffer.array().fill(0)
            throw error
        }
    }

    private fun ByteBuffer.readField(): ByteArray {
        val size = short.toInt()
        require(size in 1..MAX_FIELD_BYTES && size <= remaining())
        return ByteArray(size).also { get(it) }
    }

    private fun ByteBuffer.readLabel(): String =
        Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(readField())).toString()

    private fun ByteBuffer.readAccount(): Account {
        val id = UUID(long, long)
        val created = long
        val updated = long
        val order = int
        val algorithm = requireNotNull(algorithms.getOrNull(get().toInt()))
        val digits = get().toInt()
        val period = get().toInt()
        val issuer = readLabel()
        val name = readLabel()
        val secret = readField()
        return try {
            Account(issuer, name, secret, algorithm, digits, period, order, id, created, updated)
        } finally {
            secret.fill(0)
        }
    }

    fun decode(bytes: ByteArray): List<Account> {
        require(bytes.size in 1..MAX_BYTES)
        val buffer = ByteBuffer.wrap(bytes)
        val count = buffer.get().toInt()
        require(count in 0..MAX_ACCOUNTS)
        val accounts = ArrayList<Account>(count)
        try {
            repeat(count) { accounts.add(buffer.readAccount()) }
            require(!buffer.hasRemaining())
            validate(accounts)
            return accounts
        } catch (error: Throwable) {
            accounts.forEach { it.close() }
            if (error is BufferUnderflowException || error is CharacterCodingException) {
                throw IllegalArgumentException()
            }
            throw error
        }
    }
}
