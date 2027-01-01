package io.github.est716.authenticator.entry

import io.github.est716.authenticator.account.Account
import io.github.est716.authenticator.account.MAX_FIELD_BYTES
import io.github.est716.authenticator.totp.Algorithm
import io.github.est716.authenticator.totp.Base32

internal fun manualAccount(
    issuer: String,
    name: String,
    encoded: String,
    algorithm: Algorithm,
    digits: Int,
    period: Int,
): Account {
    require(encoded.length <= 2 * MAX_FIELD_BYTES)
    val secret = Base32.decode(encoded.replace(" ", ""))
    return try {
        Account(issuer.trim(), name.trim(), secret, algorithm, digits, period)
    } finally {
        secret.fill(0)
    }
}
