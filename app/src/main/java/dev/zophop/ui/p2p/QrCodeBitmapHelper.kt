package dev.zophop.ui.p2p

import android.graphics.Bitmap
import androidx.camera.core.ImageProxy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.zophop.plugin.p2p.QrCodeCodec

object QrCodeBitmapHelper {
    fun generateQrBitmap(
        content: String,
        sizePx: Int = 512,
    ): ImageBitmap? {
        val matrix = QrCodeCodec.encodeMatrix(content, sizePx) ?: return null
        val bitmap = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
        bitmap.setPixels(matrix.argbPixels, 0, matrix.width, 0, 0, matrix.width, matrix.height)
        return bitmap.asImageBitmap()
    }

    fun decodeImageProxy(imageProxy: ImageProxy): String? {
        val plane = imageProxy.planes.firstOrNull() ?: return null
        val width = imageProxy.width
        val height = imageProxy.height
        if (width <= 0 || height <= 0) return null
        val luminance = extractTightlyPackedYPlane(plane.buffer, plane.rowStride, plane.pixelStride, width, height)
        return QrCodeCodec.decodeLuminance(luminance, width, height)
    }

    fun extractTightlyPackedYPlane(
        buffer: java.nio.ByteBuffer,
        rowStride: Int,
        pixelStride: Int,
        width: Int,
        height: Int,
    ): ByteArray {
        val duplicate = buffer.duplicate()
        duplicate.rewind()
        val out = ByteArray(width * height)
        if (pixelStride == 1 && rowStride == width && duplicate.remaining() >= out.size) {
            duplicate.get(out)
            return out
        }
        val rowBuffer = ByteArray(rowStride)
        for (row in 0 until height) {
            val bytesToRead = minOf(rowStride, duplicate.remaining())
            if (bytesToRead <= 0) break
            duplicate.get(rowBuffer, 0, bytesToRead)
            copyStridedRow(rowBuffer, bytesToRead, out, row * width, width, pixelStride)
        }
        return out
    }

    private fun copyStridedRow(
        rowBuffer: ByteArray,
        bytesToRead: Int,
        out: ByteArray,
        rowOffset: Int,
        width: Int,
        pixelStride: Int,
    ) {
        if (pixelStride == 1) {
            System.arraycopy(rowBuffer, 0, out, rowOffset, minOf(width, bytesToRead))
        } else {
            for (col in 0 until width) {
                val srcIdx = col * pixelStride
                if (srcIdx < bytesToRead) {
                    out[rowOffset + col] = rowBuffer[srcIdx]
                }
            }
        }
    }
}
