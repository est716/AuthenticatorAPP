package io.github.est716.authenticator.scanner

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.nio.ByteBuffer

internal object QrDecoder {
    // CameraX 的 Y 平面像素步距固定為 1，列尾可能有對齊填充。
    fun decode(buffer: ByteBuffer, width: Int, height: Int, stride: Int): String? {
        val input = buffer.duplicate()
        val offset = input.position()
        require(width in 1..stride && height > 0)
        require((height - 1L) * stride + width <= input.remaining())
        val pixels = ByteArray(width * height)
        return try {
            repeat(height) { row ->
                input.position(offset + row * stride)
                input.get(pixels, row * width, width)
            }
            val source = PlanarYUVLuminanceSource(pixels, width, height, 0, 0, width, height, false)
            val image = BinaryBitmap(HybridBinarizer(source))
            val reader = QRCodeReader()
            val result = try {
                reader.decode(image, mapOf(DecodeHintType.TRY_HARDER to true))
            } catch (_: ReaderException) {
                // 密集且正對鏡頭的 QR 碼可能無法定位校正圖案。
                reader.decode(image, mapOf(DecodeHintType.PURE_BARCODE to true))
            }
            result.rawBytes?.fill(0)
            result.text
        } catch (_: ReaderException) {
            null
        } finally {
            pixels.fill(0)
        }
    }
}
