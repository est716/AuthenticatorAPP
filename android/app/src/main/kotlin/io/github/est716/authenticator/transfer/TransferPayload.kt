package io.github.est716.authenticator.transfer

import io.github.est716.authenticator.account.Account
import io.github.est716.authenticator.account.AccountCodec
import io.github.est716.authenticator.account.MAX_ACCOUNTS
import io.github.est716.authenticator.account.MAX_FIELD_BYTES
import io.github.est716.authenticator.totp.Algorithm
import java.nio.BufferOverflowException
import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException

/** 僅接受此協定的定長 CBOR 陣列，無標籤、巢狀自由欄位或不定長資料。 */
internal object TransferPayload {
    private const val LIMIT = 1600
    private const val UINT = 0x00
    private const val BYTES = 0x40
    private const val TEXT = 0x60
    private const val ARRAY = 0x80
    private val algorithms = listOf(Algorithm.SHA1, Algorithm.SHA256, Algorithm.SHA512)

    private fun ByteBuffer.header(type: Int, value: Int) {
        require(value in 0..65535)
        when {
            value < 24 -> put((type or value).toByte())
            value < 256 -> put((type or 24).toByte()).put(value.toByte())
            else -> put((type or 25).toByte()).putShort(value.toShort())
        }
    }

    private fun ByteBuffer.writeText(value: String) {
        val bytes = value.toByteArray()
        try {
            header(TEXT, bytes.size)
            put(bytes)
        } finally {
            bytes.fill(0)
        }
    }

    // 呼叫端加密後負責清除回傳的明文。
    fun encode(accounts: List<Account>): ByteArray {
        require(accounts.size in 1..MAX_ACCOUNTS)
        val buffer = ByteBuffer.allocate(LIMIT)
        try {
            buffer.header(ARRAY, accounts.size)
            for (account in accounts) {
                buffer.header(ARRAY, 6)
                buffer.writeText(account.issuer)
                buffer.writeText(account.accountName)
                account.withSecret {
                    buffer.header(BYTES, it.size)
                    buffer.put(it)
                }
                buffer.header(UINT, algorithms.indexOf(account.algorithm))
                buffer.header(UINT, account.digits)
                buffer.header(UINT, account.period)
            }
            AccountCodec.encode(accounts).fill(0)
            return buffer.array().copyOf(buffer.position())
        } catch (_: BufferOverflowException) {
            throw TransferTooLarge()
        } finally {
            buffer.array().fill(0)
        }
    }

    private fun ByteBuffer.readHeader(type: Int): Int {
        val first = get().toInt() and 255
        require((first and 0xe0) == type)
        return when (val value = first and 31) {
            in 0..23 -> value
            24 -> (get().toInt() and 255).also { require(it >= 24) }
            25 -> (short.toInt() and 65535).also { require(it >= 256) }
            else -> throw IllegalArgumentException()
        }
    }

    private fun ByteBuffer.readField(type: Int): ByteArray {
        val length = readHeader(type)
        require(length in 1..MAX_FIELD_BYTES && length <= remaining())
        return ByteArray(length).also { get(it) }
    }

    private fun ByteBuffer.readText(): String {
        val bytes = readField(TEXT)
        return try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } finally {
            bytes.fill(0)
        }
    }

    private fun ByteBuffer.readAccount(order: Int): Account {
        require(readHeader(ARRAY) == 6)
        val issuer = readText()
        val name = readText()
        val secret = readField(BYTES)
        return try {
            val algorithm = requireNotNull(algorithms.getOrNull(readHeader(UINT)))
            Account(issuer, name, secret, algorithm, readHeader(UINT), readHeader(UINT), order)
        } finally {
            secret.fill(0)
        }
    }

    fun decode(bytes: ByteArray): List<Account> {
        if (bytes.size > LIMIT) throw TransferTooLarge()
        val input = ByteBuffer.wrap(bytes)
        val accounts = mutableListOf<Account>()
        try {
            val count = input.readHeader(ARRAY)
            require(count in 1..MAX_ACCOUNTS)
            repeat(count) { accounts.add(input.readAccount(it)) }
            require(!input.hasRemaining())
            AccountCodec.encode(accounts).fill(0)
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
