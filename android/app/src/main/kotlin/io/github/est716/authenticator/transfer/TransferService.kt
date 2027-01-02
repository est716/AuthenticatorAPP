package io.github.est716.authenticator.transfer

import io.github.est716.authenticator.account.Account
import io.github.est716.authenticator.account.MAX_ACCOUNTS
import io.github.est716.authenticator.storage.AccountStore
import java.io.Closeable
import java.security.MessageDigest

internal class Row(val issuer: String, val accountName: String, val duplicate: Boolean = false, val conflict: Boolean = false, val replace: Boolean = false)
internal class Outgoing(val qr: String, val confirmation: String)

private fun List<Account>.versions() = associate { it.id to it.updatedAt }

private fun Account.preview(existing: List<Account>): Row {
    var conflict = false
    var replace = false
    for (other in existing) {
        val sameName = issuer == other.issuer && accountName == other.accountName
        val sameKey = withSecret { a -> other.withSecret { b -> MessageDigest.isEqual(a, b) } }
        if (sameName) replace = true
        if (sameKey && algorithm == other.algorithm && digits == other.digits && period == other.period) {
            return Row(issuer, accountName, duplicate = true)
        }
        if (sameKey) conflict = true
    }
    return Row(issuer, accountName, conflict = conflict, replace = replace)
}

private fun List<Account>.selected(indices: List<Int>): List<Account> {
    require(indices.isNotEmpty() && indices.size <= size && indices.distinct().size == indices.size)
    return indices.sorted().map { get(it) }
}

private inline fun <T> AccountStore.inspect(block: (List<Account>) -> T): T {
    val accounts = read()
    return try {
        block(accounts.sortedBy { it.sortOrder })
    } finally {
        accounts.forEach { it.close() }
    }
}

internal class TransferService(
    private val store: AccountStore,
    private val now: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    private val allowed: () -> Boolean,
) {
    private fun guard(): () -> Unit {
        check(allowed())
        val start = now()
        return { check(allowed() && now() - start in 0L until 120_000L) }
    }

    fun receive() = Receiver(store, guard())

    fun sender(text: String): Sender {
        val checkLive = guard()
        val request = TransferQr.bytes(text)
        TransferWire.validate(request)
        return store.inspect { accounts ->
            checkLive()
            Sender(store, checkLive, request, accounts)
        }
    }
}

internal class Sender(
    private val store: AccountStore,
    private val checkLive: () -> Unit,
    private val request: ByteArray,
    accounts: List<Account>,
) : Closeable {
    val fingerprint = TransferQr.compareCode(request)
    val rows = accounts.map { Row(it.issuer, it.accountName) }
    private val versions = accounts.versions().entries.toList()
    private var closed = false

    fun send(indices: List<Int>): Outgoing {
        check(!closed)
        close()
        checkLive()
        val payload = store.inspect {
            check(it.versions().entries.toList() == versions)
            TransferPayload.encode(it.selected(indices))
        }
        val response = try {
            checkLive()
            TransferWire.seal(request, payload)
        } finally {
            payload.fill(0)
        }
        checkLive()
        return Outgoing(TransferQr.text(response), TransferQr.compareCode(response))
    }

    override fun close() { closed = true }
}

internal class Receiver(private val store: AccountStore, private val checkLive: () -> Unit) : Closeable {
    private var keys = TransferWire.hpke().generatePrivateKey()
    private val request = TransferWire.request(keys)
    val qr = TransferQr.text(request)
    val fingerprint = TransferQr.compareCode(request)

    fun open(text: String): Incoming {
        val pair = checkNotNull(keys)
        close()
        checkLive()
        val response = TransferQr.bytes(text)
        val payload = TransferWire.open(request, pair, response)
        val accounts = try {
            TransferPayload.decode(payload)
        } finally {
            payload.fill(0)
        }
        try {
            return store.inspect {
                checkLive()
                Incoming(store, checkLive, accounts, it, TransferQr.compareCode(response))
            }
        } catch (error: Exception) {
            accounts.forEach { it.close() }
            throw error
        }
    }

    override fun close() { keys = null }
}

internal class Incoming(
    private val store: AccountStore,
    private val checkLive: () -> Unit,
    private val accounts: List<Account>,
    existing: List<Account>,
    val confirmation: String,
) : Closeable {
    val rows = accounts.map { candidate -> candidate.preview(existing + accounts.filter { it !== candidate }) }
    val remaining = MAX_ACCOUNTS - existing.size
    private val versions = existing.versions()
    private var closed = false

    fun commit(indices: List<Int>) = use {
        check(!closed)
        checkLive()
        val chosen = accounts.selected(indices)
        store.update(beforeCommit = checkLive) { current ->
            checkLive()
            check(current.versions() == versions && chosen.count { !it.preview(current).replace } <= remaining)
            val next = current.toMutableList()
            val created = mutableListOf<Account>()
            var order = current.maxOfOrNull { it.sortOrder } ?: -1
            try {
                for (account in chosen) {
                    check(!account.preview(next).duplicate)
                    val index = next.indexOfFirst { it.issuer == account.issuer && it.accountName == account.accountName }
                    val old = next.getOrNull(index)
                    val copy = account.withSecret { key ->
                        if (old == null) {
                            order = Math.addExact(order, 1)
                            Account(account.issuer, account.accountName, key, account.algorithm, account.digits, account.period, order)
                        } else {
                            Account(account.issuer, account.accountName, key, account.algorithm, account.digits, account.period,
                                old.sortOrder, old.id, old.createdAt, maxOf(System.currentTimeMillis(), Math.addExact(old.updatedAt, 1L)))
                        }
                    }
                    created.add(copy)
                    if (old == null) next.add(copy) else next[index] = copy
                }
                checkLive()
                next
            } catch (error: Exception) {
                created.forEach { it.close() }
                throw error
            }
        }
    }

    override fun close() {
        closed = true
        accounts.forEach { it.close() }
    }
}
