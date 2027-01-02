package io.github.est716.authenticator.storage

import android.content.Context
import android.util.AtomicFile
import io.github.est716.authenticator.account.Account
import io.github.est716.authenticator.account.AccountCodec
import java.io.File
import java.io.IOException
import javax.crypto.SecretKey

internal interface VaultFile {
    fun read(): ByteArray?
    fun replace(bytes: ByteArray)
}

internal class AndroidVaultFile(private val path: File) : VaultFile {
    private val file = AtomicFile(path)

    override fun read(): ByteArray? {
        if (!path.exists()) {
            // 進行中的首次寫入不能視為全新資料庫。
            val names = path.parentFile?.list() ?: throw IOException()
            check(names.none { it == path.name || it == "${path.name}.new" || it == "${path.name}.bak" })
            return null
        }
        return file.openRead().use { input ->
            val length = input.channel.size()
            require(length in 1L..VaultCipher.MAX_BYTES.toLong())
            ByteArray(length.toInt()).also {
                java.io.DataInputStream(input).readFully(it)
                check(input.read() == -1)
            }
        }
    }

    override fun replace(bytes: ByteArray) {
        val output = file.startWrite()
        try {
            output.write(bytes)
            output.fd.sync()
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
        // AtomicFile 在部分系統只記錄重新命名失敗，需確認實際落盤內容。
        if (!bytes.contentEquals(read())) throw IOException("Commit failed")
    }
}

internal class AccountStore(
    private val file: VaultFile,
    private val access: VaultAccess,
) {
    constructor(file: VaultFile, key: (Boolean) -> SecretKey) : this(file, object : VaultAccess {
        override fun open(blob: ByteArray) = VaultCipher.open(key(false), blob)
        override fun seal(previous: ByteArray?, plaintext: ByteArray) =
            VaultCipher.seal(key(previous == null), plaintext)
    })

    companion object {
        internal val lock = Any()
        internal var updating = false
            private set

        fun android(context: Context, name: String = "accounts"): AccountStore {
            require(name.matches(Regex("[a-zA-Z0-9]{1,64}")))
            return AccountStore(
                AndroidVaultFile(File(context.noBackupFilesDir, name)),
                DeviceKey("authenticator.$name.v1")::load,
            )
        }
    }

    private fun decode(blob: ByteArray): List<Account> {
        val plaintext = access.open(blob)
        return try {
            AccountCodec.decode(plaintext)
        } finally {
            plaintext.fill(0)
        }
    }

    // 讀取端負責關閉傳回的帳號。
    fun read(): List<Account> = synchronized(lock) {
        val blob = file.read() ?: return@synchronized emptyList()
        decode(blob)
    }

    // 同程序跨實例序列化，更新後關閉舊帳號及回呼傳入的新帳號。
    fun update(beforeCommit: () -> Unit = {}, change: (List<Account>) -> List<Account>) = synchronized(lock) {
        check(!updating)
        updating = true
        try {
            val blob = file.read()
            val current = if (blob == null) emptyList() else decode(blob)
            try {
                val next = change(current.toList())
                try {
                    val plaintext = AccountCodec.encode(next)
                    val sealed = try {
                        access.seal(blob, plaintext)
                    } finally {
                        plaintext.fill(0)
                    }
                    beforeCommit()
                    file.replace(sealed)
                } finally {
                    next.forEach { it.close() }
                }
            } finally {
                current.forEach { it.close() }
            }
        } finally {
            updating = false
        }
    }
}


internal interface VaultAccess {
    fun open(blob: ByteArray): ByteArray
    fun seal(previous: ByteArray?, plaintext: ByteArray): ByteArray
}
