package io.github.est716.authenticator.totp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OtpUriTest {
    private val label = "otpauth://totp/Example%3Atest%2B1%40example.org"
    private val uri = "$label?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"

    @Test
    fun decodesLabelAndAppliesDefaults() {
        val entry = OtpUri.parse(uri)
        assertEquals("Example", entry.issuer)
        assertEquals("test+1@example.org", entry.account)
        val snapshot = entry.totp.snapshot(59)
        assertEquals("287082", snapshot.code)
        assertEquals(60L, snapshot.validUntil)
    }

    @Test
    fun honorsExplicitParameters() {
        val entry = OtpUri.parse("$uri&issuer=Example&algorithm=SHA256&digits=8&period=60")
        val snapshot = entry.totp.snapshot(60)
        assertEquals("32247374", snapshot.code)
        assertEquals(120L, snapshot.validUntil)
    }

    @Test
    fun queryIssuerAndSecretLifetime() {
        val entry = OtpUri.parse("otpauth://totp/a+b?issuer=Example&secret=my======")
        assertEquals("a+b", entry.account)
        assertEquals("Example", entry.issuer)
        entry.close()
        assertThrows(IllegalStateException::class.java) { entry.totp.snapshot(0) }
    }

    @Test
    fun malformedUriDoesNotLeakInput() {
        val error = assertThrows(IllegalArgumentException::class.java) { OtpUri.parse("$uri%ZZ") }
        assertEquals("Invalid OTP URI", error.message)
        assertEquals(null, error.cause)
    }

    @Test
    fun rejectsMalformedOrAmbiguousInput() {
        for (invalid in listOf(
            uri.replace("otpauth", "https"),
            uri.replace("totp/", "hotp/"),
            "$label?issuer=Example",
            "$label?secret=!",
            "$uri&issuer=Other",
            "$uri&secret=MY",
            "$uri&digits=6&digits=8",
            "$uri&algorithm=MD5",
            "$uri&digits=7",
            "$uri&period=15",
            "$uri&period=abc",
            "$uri#fragment",
            "$uri&counter=1",
            "$uri&%73ecret=MY",
            "otpauth://totp/account?secret=MY",
        )) {
            assertThrows(IllegalArgumentException::class.java) { OtpUri.parse(invalid) }
        }
    }
}
