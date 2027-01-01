package io.github.est716.authenticator.totp

import java.io.Closeable
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder

internal class OtpUri private constructor(
    val issuer: String,
    val account: String,
    val totp: Totp,
) : Closeable {
    override fun close() = totp.close()

    companion object {
        private fun decode(raw: String): String {
            val value = URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
            require(value.none { it.isISOControl() || it == '\uFFFD' })
            return value
        }

        fun parse(input: String): OtpUri = try {
            parseUri(URI(input))
        } catch (_: URISyntaxException) {
            // 不保留可能包含完整 URI 的原始例外。
            throw IllegalArgumentException("Invalid OTP URI")
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid OTP URI")
        }

        private fun parseUri(uri: URI): OtpUri {
            require(uri.scheme == "otpauth" && uri.rawAuthority == "totp")
            require(uri.rawFragment == null)
            val path = uri.rawPath.removePrefix("/")
            require('/' !in path)
            val label = decode(path).split(':')
            require(label.size <= 2 && label.none { it.isBlank() })
            val prefix = if (label.size == 2) label.first().trim() else null
            val params = mutableMapOf<String, String>()
            for (field in requireNotNull(uri.rawQuery).split('&')) {
                require('=' in field)
                val name = decode(field.substringBefore('='))
                require(name in setOf("issuer", "secret", "algorithm", "digits", "period"))
                require(params.put(name, decode(field.substringAfter('='))) == null)
            }
            val issuer = requireNotNull(params["issuer"]?.trim() ?: prefix)
            require(issuer.isNotEmpty() && ':' !in issuer && (prefix == null || issuer == prefix))
            val algorithm = Algorithm.valueOf(params["algorithm"]?.uppercase() ?: "SHA1")
            val digits = when (params["digits"]) {
                null, "6" -> 6
                "8" -> 8
                else -> throw IllegalArgumentException()
            }
            val period = when (params["period"]) {
                null, "30" -> 30
                "60" -> 60
                else -> throw IllegalArgumentException()
            }
            val secret = Base32.decode(requireNotNull(params["secret"]))
            return try {
                OtpUri(issuer, label.last().trim(), Totp(secret, algorithm, digits, period))
            } finally {
                secret.fill(0)
            }
        }
    }
}
