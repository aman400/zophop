package dev.zophop.plugin.p2p

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

data class QrMatrixData(
    val width: Int,
    val height: Int,
    val argbPixels: IntArray,
)

object QrCodeCodec {
    private const val BLACK_ARGB = 0xFF000000.toInt()
    private const val WHITE_ARGB = 0xFFFFFFFF.toInt()

    fun encodeMatrix(
        content: String,
        sizePx: Int = 512,
    ): QrMatrixData? {
        if (content.isBlank() || sizePx <= 0) return null
        val hints =
            mapOf(
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                EncodeHintType.MARGIN to 1,
                EncodeHintType.CHARACTER_SET to "UTF-8",
            )
        val matrix =
            runCatching {
                QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            }.getOrNull() ?: return null

        val width = matrix.width
        val height = matrix.height
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val rowOffset = y * width
            for (x in 0 until width) {
                pixels[rowOffset + x] = if (matrix.get(x, y)) BLACK_ARGB else WHITE_ARGB
            }
        }
        return QrMatrixData(width = width, height = height, argbPixels = pixels)
    }

    fun decodeLuminance(
        luminance: ByteArray,
        width: Int,
        height: Int,
    ): String? {
        if (width <= 0 || height <= 0 || luminance.size < width * height) return null
        val source =
            PlanarYUVLuminanceSource(
                luminance,
                width,
                height,
                0,
                0,
                width,
                height,
                false,
            )
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        val reader =
            MultiFormatReader().apply {
                setHints(
                    mapOf(
                        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                        DecodeHintType.TRY_HARDER to true,
                    ),
                )
            }
        return try {
            reader.decodeWithState(bitmap).text
        } catch (_: NotFoundException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } finally {
            reader.reset()
        }
    }
}
