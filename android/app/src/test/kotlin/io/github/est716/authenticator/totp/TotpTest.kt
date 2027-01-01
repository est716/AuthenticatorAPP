package io.github.est716.authenticator.totp

import java.util.TimeZone
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TotpTest {
    // TOTP-01～03，RFC 6238 附錄 B 的公開測試資料，依序使用 20、32、64 位元組。
    private val fixture = "1234567890".repeat(7)
    private val secret = fixture.take(20).toByteArray()
    private val timestamps = listOf(59L, 1111111109L, 1111111111L, 1234567890L, 2000000000L, 20000000000L)

    private fun verifyVectors(algorithm: Algorithm, length: Int, expected: List<String>) {
        val totp = Totp(fixture.take(length).toByteArray(), algorithm, digits = 8)
        assertEquals(expected, timestamps.map { totp.snapshot(it).code })
    }

    @Test
    fun sha1Vectors() = verifyVectors(
        Algorithm.SHA1,
        20,
        listOf("94287082", "07081804", "14050471", "89005924", "69279037", "65353130"),
    )

    @Test
    fun sha256Vectors() = verifyVectors(
        Algorithm.SHA256,
        32,
        listOf("46119246", "68084774", "67062674", "91819424", "90698825", "77737706"),
    )

    @Test
    fun sha512Vectors() = verifyVectors(
        Algorithm.SHA512,
        64,
        listOf("90693936", "25091201", "99943326", "93441116", "38618901", "47863826"),
    )

    // TOTP-04～06
    @Test
    fun fixedWidthCodesPreserveLeadingZeros() {
        assertEquals("287082", Totp(secret).snapshot(59).code)
        assertEquals("081804", Totp(secret).snapshot(1111111109).code)
        assertEquals("07081804", Totp(secret, digits = 8).snapshot(1111111109).code)
    }

    // TOTP-07，RFC 4226 附錄 D 的計數器 0、1。
    @Test
    fun validityEndsAtExclusiveBoundary() {
        for (period in listOf(30, 60)) {
            val totp = Totp(secret, period = period)
            val boundary = period.toLong()
            assertEquals("755224", totp.snapshot(0).code)
            assertEquals("755224", totp.snapshot(boundary - 1).code)
            assertEquals(boundary, totp.snapshot(boundary - 1).validUntil)
            assertEquals("287082", totp.snapshot(boundary).code)
            assertEquals(2 * boundary, totp.snapshot(boundary).validUntil)
        }
    }

    // TOTP-08
    @Test
    fun unixTimeIsIndependentOfDeviceTimeZone() {
        val original = TimeZone.getDefault()
        try {
            for (zone in listOf("Asia/Taipei", "America/New_York")) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone))
                assertEquals("005924", Totp(secret).snapshot(1234567890).code)
            }
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun rfc4648PaddedAndUnpaddedBase32() {
        val vectors = listOf("MY======", "MZXQ====", "MZXW6===", "MZXW6YQ=", "MZXW6YTB", "MZXW6YTBOI======")
        vectors.forEachIndexed { index, encoded ->
            val expected = "foobar".take(index + 1).toByteArray()
            assertArrayEquals(expected, Base32.decode(encoded))
            assertArrayEquals(expected, Base32.decode(encoded.trimEnd('=')))
        }
    }

    // TOTP-09
    @Test
    fun invalidBase32IsRejected() {
        for (invalid in listOf("", "=", "A", "AAA", "AAAAAA", "M0", "M1", "MY!", "M=Y", "MY=", "MZ")) {
            assertThrows(IllegalArgumentException::class.java) { Base32.decode(invalid) }
        }
    }

    // TOTP-10
    @Test
    fun invalidParametersAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { Totp(byteArrayOf()) }
        assertThrows(IllegalArgumentException::class.java) { Totp(secret, digits = 7) }
        assertThrows(IllegalArgumentException::class.java) { Totp(secret, period = 15) }
        assertThrows(IllegalArgumentException::class.java) { Totp(secret, period = 0) }
    }
}
