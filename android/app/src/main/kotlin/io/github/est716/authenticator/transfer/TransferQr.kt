package io.github.est716.authenticator.transfer

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.security.MessageDigest
import java.util.Base64

internal class TransferTooLarge : Exception()

internal object TransferQr {
    private const val PREFIX = "authqr:"
    private const val LIMIT = 2331 // QR 40-M，byte mode
    private val encoder = Base64.getUrlEncoder().withoutPadding()

    fun matrix(text: String): BitMatrix {
        if (text.length > LIMIT) throw TransferTooLarge()
        return try {
            QRCodeWriter().encode(
                text, BarcodeFormat.QR_CODE, 0, 0,
                mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 4),
            )
        } catch (_: WriterException) {
            throw TransferTooLarge()
        }
    }

    fun text(bytes: ByteArray): String {
        val value = PREFIX + encoder.encodeToString(bytes)
        if (value.length > LIMIT) throw TransferTooLarge()
        return value
    }

    fun bytes(text: String): ByteArray {
        require(text.length <= LIMIT && text.startsWith(PREFIX))
        val bytes = Base64.getUrlDecoder().decode(text.substring(PREFIX.length))
        require(text(bytes) == text)
        return bytes
    }

    fun compareCode(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).take(8)
            .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
            .uppercase().chunked(4).joinToString(" ")
}
