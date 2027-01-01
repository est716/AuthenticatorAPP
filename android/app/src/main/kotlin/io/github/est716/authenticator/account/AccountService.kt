package io.github.est716.authenticator.account

import io.github.est716.authenticator.storage.AccountStore
import io.github.est716.authenticator.totp.OtpUri
import io.github.est716.authenticator.totp.Snapshot
import java.security.MessageDigest
import java.util.UUID

internal enum class Kind { ADD, REPLACE, CONFLICT, DUPLICATE, FULL }

internal class Decision(
    val kind: Kind,
    private val candidate: Account,
    private val versions: List<Pair<UUID, Long>>,
    val replaces: Boolean,
) {
    fun matches(other: Decision) = candidate === other.candidate && kind == other.kind &&
        versions == other.versions && replaces == other.replaces
}

internal class AccountService(private val store: AccountStore) {
    companion object {
        fun fromUri(input: String): Account = OtpUri.parse(input).use { uri ->
            val otp = uri.totp
            otp.withSecret {
                Account(uri.issuer, uri.account, it, otp.algorithm, otp.digits, otp.period)
            }
        }
    }

    private fun <T> read(block: (List<Account>) -> T): T {
        val accounts = store.read()
        return try {
            block(accounts)
        } finally {
            accounts.forEach { it.close() }
        }
    }

    fun list(): List<Map<String, Any>> = read { accounts ->
        val now = System.currentTimeMillis() / 1000
        accounts.sortedBy { it.sortOrder }.map {
            val otp = it.snapshot(now)
            mapOf(
                "id" to it.id.toString(),
                "issuer" to it.issuer,
                "accountName" to it.accountName,
                "createdAt" to it.createdAt,
                "period" to otp.period,
                "validUntil" to otp.validUntil,
                "code" to otp.code,
            )
        }
    }

    private fun List<Account>.findId(id: String) = single { it.id.toString() == id }

    fun code(id: String): Snapshot = read { it.findId(id).snapshot(System.currentTimeMillis() / 1000) }

    // 編輯與取代沿用原識別碼和建立時間，即使裝置時鐘回撥，更新版本仍遞增。
    private fun Account.revised(
        issuer: String = this.issuer,
        name: String = accountName,
        order: Int = sortOrder,
        source: Account = this,
    ) = source.withSecret {
        val changed = maxOf(System.currentTimeMillis(), Math.addExact(updatedAt, 1L))
        Account(issuer, name, it, source.algorithm, source.digits, source.period, order, id, createdAt, changed)
    }

    fun rename(id: String, issuer: String, accountName: String) = store.update { accounts ->
        val target = accounts.findId(id)
        accounts.map { if (it === target) it.revised(issuer.trim(), accountName.trim()) else it }
    }

    fun delete(id: String) = store.update { accounts -> accounts - accounts.findId(id) }

    fun reorder(ids: List<String>) = store.update { accounts ->
        require(ids.size == accounts.size && ids.distinct().size == ids.size)
        val ordered = ids.map { accounts.findId(it) }
        val result = mutableListOf<Account>()
        try {
            ordered.forEachIndexed { index, account -> result.add(account.revised(order = index)) }
            result
        } catch (error: Throwable) {
            result.forEach { it.close() }
            throw error
        }
    }

    private fun Account.sameName(other: Account) = issuer == other.issuer && accountName == other.accountName

    private fun decide(accounts: List<Account>, candidate: Account): Decision {
        val replaces = accounts.any { it.sameName(candidate) }
        val matching = candidate.withSecret { key ->
            accounts.filter { it.withSecret { existing -> MessageDigest.isEqual(key, existing) } }
        }
        val duplicate = matching.any {
            it.algorithm == candidate.algorithm && it.period == candidate.period && it.digits == candidate.digits
        }
        val kind = when {
            duplicate -> Kind.DUPLICATE
            !replaces && accounts.size >= MAX_ACCOUNTS -> Kind.FULL
            matching.isNotEmpty() -> Kind.CONFLICT
            replaces -> Kind.REPLACE
            else -> Kind.ADD
        }
        return Decision(kind, candidate, accounts.map { it.id to it.updatedAt }, replaces)
    }

    fun preview(candidate: Account): Decision = read { decide(it, candidate) }

    fun confirm(candidate: Account, decision: Decision) = store.update { accounts ->
        val fresh = decide(accounts, candidate)
        check(fresh.matches(decision) && fresh.kind != Kind.DUPLICATE && fresh.kind != Kind.FULL)
        if (fresh.replaces) {
            accounts.map { if (it.sameName(candidate)) it.revised(source = candidate) else it }
        } else {
            val order = Math.addExact(accounts.maxOfOrNull { it.sortOrder } ?: -1, 1)
            accounts + candidate.revised(order = order)
        }
    }
}
