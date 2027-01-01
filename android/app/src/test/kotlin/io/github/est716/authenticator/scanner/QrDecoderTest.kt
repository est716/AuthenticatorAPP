package io.github.est716.authenticator.scanner

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import io.github.est716.authenticator.account.AccountService
import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class QrDecoderTest {
    @Test
    fun decodesPaddedLuminancePlaneAndParsesAccount() {
        val text = "otpauth://totp/Example:demo?secret=MZXW6YTB"
        val qr = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 256, 256)
        val bytes = ByteBuffer.allocate(1 + 255 * 268 + 256)
        repeat(256) { y ->
            repeat(256) { x ->
                bytes.put(1 + y * 268 + x, (if (qr[x, y]) 0 else -1).toByte())
            }
        }
        bytes.position(1)
        val decoded = requireNotNull(QrDecoder.decode(bytes, 256, 256, 268))
        assertEquals(1, bytes.position())
        AccountService.fromUri(decoded).use {
            assertEquals("Example", it.issuer)
            assertEquals("demo", it.accountName)
        }
    }

    @Test
    fun blankAndTruncatedPlanes() {
        val bytes = ByteBuffer.allocate(10000)
        assertNull(QrDecoder.decode(bytes, 100, 100, 100))
        assertThrows(IllegalArgumentException::class.java) { QrDecoder.decode(bytes, 100, 100, 102) }
    }
}
