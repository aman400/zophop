package dev.zophop.desktop

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.key
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.Collections
import java.util.Locale
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageOutputStream
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.tan
import org.jetbrains.skia.Image as SkiaImage

private const val MAX_BITMAP_CACHE = 96
private const val MAX_FULL_BITMAP_CACHE = 12
private const val MAX_THUMBNAIL_DIM_PX = 320

internal object DesktopMediaHelper {
    private val bitmapCache: MutableMap<String, ImageBitmap> =
        Collections.synchronizedMap(
            object : LinkedHashMap<String, ImageBitmap>(MAX_BITMAP_CACHE, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
                    size > MAX_BITMAP_CACHE
            },
        )
    private val fullBitmapCache: MutableMap<String, ImageBitmap> =
        Collections.synchronizedMap(
            object : LinkedHashMap<String, ImageBitmap>(MAX_FULL_BITMAP_CACHE, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
                    size > MAX_FULL_BITMAP_CACHE
            },
        )
    private val undecodableMediaKeys: MutableSet<String> =
        java.util.concurrent.ConcurrentHashMap.newKeySet()

    fun isImageFile(file: File): Boolean {
        val ext = file.extension.lowercase(Locale.ROOT)
        return ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
    }

    fun isVideoFile(file: File): Boolean {
        val ext = file.extension.lowercase(Locale.ROOT)
        return ext in setOf("mp4", "mov", "mkv", "avi", "webm")
    }

    fun guessMimeType(fileName: String): String =
        when (fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "pdf" -> "application/pdf"
            "mp4" -> "video/mp4"
            "mov" -> "video/quicktime"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            "txt" -> "text/plain"
            "zip" -> "application/zip"
            else -> "application/octet-stream"
        }

    fun buildPhotoPayload(
        file: File,
        mediaId: String,
    ): ChatRichPayload {
        val img = runCatching { ImageIO.read(file) }.getOrNull()
        val skiaDims =
            if (img == null) {
                runCatching {
                    val bytes = file.readBytes()
                    SkiaImage.makeFromEncoded(bytes).use { sk -> sk.width to sk.height }
                }.getOrNull()
            } else {
                null
            }
        val width = img?.width ?: skiaDims?.first ?: 0
        val height = img?.height ?: skiaDims?.second ?: 0
        val thumbBase64 = img?.let { encodeThumbnailBase64(it) }.orEmpty()
        return ChatRichPayload(
            mediaId = mediaId,
            fileName = file.name,
            mimeType = guessMimeType(file.name),
            width = width,
            height = height,
            sizeBytes = file.length(),
            thumbnailBase64 = thumbBase64,
            transferStatus = ChatTransferState.COMPLETED,
        )
    }

    /**
     * Stages a photo into [targetFile] with WhatsApp-like standard compression (max 1440px JPEG
     * targeting inline transfer limits for instant multi-photo uploads). Animated GIFs/WebPs or
     * [preserveOriginal] == true are copied untouched.
     */
    fun stageAndBuildPhotoPayload(
        sourceFile: File,
        targetFile: File,
        mediaId: String,
        preserveOriginal: Boolean,
    ): ChatRichPayload {
        val ext = sourceFile.extension.lowercase(Locale.ROOT)
        val shouldKeepRaw = preserveOriginal || ext == "gif" || ext == "webp"
        if (!shouldKeepRaw) {
            val compressed = runCatching { compressToJpegFile(sourceFile, targetFile, maxDimPx = 1440) }.getOrNull()
            if (compressed != null) {
                val (w, h, thumb) = compressed
                val outName =
                    sourceFile.name.substringBeforeLast('.').ifBlank { "photo" } + ".jpg"
                return ChatRichPayload(
                    mediaId = mediaId,
                    fileName = outName,
                    mimeType = "image/jpeg",
                    width = w,
                    height = h,
                    sizeBytes = targetFile.length(),
                    thumbnailBase64 = thumb,
                    transferStatus = ChatTransferState.UPLOADING,
                )
            }
        }
        sourceFile.copyTo(targetFile, overwrite = true)
        return buildPhotoPayload(targetFile, mediaId).copy(
            fileName = sourceFile.name,
            transferStatus = ChatTransferState.UPLOADING,
        )
    }

    private fun readSubsampledBufferedImage(
        file: File,
        maxDimPx: Int,
    ): BufferedImage? =
        runCatching {
            ImageIO.createImageInputStream(file)?.use { iis ->
                val readers = ImageIO.getImageReaders(iis)
                if (!readers.hasNext()) return@use null
                val reader = readers.next()
                try {
                    reader.input = iis
                    val w = reader.getWidth(0).coerceAtLeast(1)
                    val h = reader.getHeight(0).coerceAtLeast(1)
                    val maxSide = maxOf(w, h)
                    var step = 1
                    while (maxSide / step > maxDimPx * 2) {
                        step *= 2
                    }
                    val param = reader.defaultReadParam
                    if (step > 1) {
                        param.setSourceSubsampling(step, step, 0, 0)
                    }
                    reader.read(0, param)
                } finally {
                    reader.dispose()
                }
            }
        }.getOrNull()

    private fun compressToJpegFile(
        sourceFile: File,
        targetFile: File,
        maxDimPx: Int,
    ): Triple<Int, Int, String>? {
        val src = readSubsampledBufferedImage(sourceFile, maxDimPx) ?: return null
        val maxSide = maxOf(src.width, src.height).coerceAtLeast(1)
        val scale = if (maxSide > maxDimPx) maxDimPx.toFloat() / maxSide.toFloat() else 1f
        val tw = (src.width * scale).toInt().coerceAtLeast(1)
        val th = (src.height * scale).toInt().coerceAtLeast(1)
        val rgb = BufferedImage(tw, th, BufferedImage.TYPE_INT_RGB)
        val g = rgb.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.color = java.awt.Color.WHITE
            g.fillRect(0, 0, tw, th)
            g.drawImage(src, 0, 0, tw, th, null)
        } finally {
            g.dispose()
        }
        val writer = ImageIO.getImageWritersByFormatName("jpeg").asSequence().firstOrNull() ?: return null
        var bestBytes: ByteArray? = null
        try {
            for (quality in floatArrayOf(0.82f, 0.72f, 0.60f, 0.48f)) {
                val out = ByteArrayOutputStream()
                val param = writer.defaultWriteParam
                if (param.canWriteCompressed()) {
                    param.compressionMode = ImageWriteParam.MODE_EXPLICIT
                    param.compressionQuality = quality
                }
                MemoryCacheImageOutputStream(out).use { ios ->
                    writer.output = ios
                    writer.write(null, IIOImage(rgb, null, null), param)
                }
                val bytes = out.toByteArray()
                bestBytes = bytes
                if (bytes.size <= dev.zophop.data.ChatRichLimits.MAX_AUDIO_ATTACHMENT_BYTES) break
            }
        } finally {
            writer.dispose()
        }
        val finalBytes = bestBytes ?: return null
        targetFile.parentFile?.mkdirs()
        targetFile.writeBytes(finalBytes)
        return Triple(tw, th, encodeThumbnailBase64(rgb))
    }

    fun loadFilePreviewBitmap(
        file: File,
        maxDimPx: Int = 1280,
    ): ImageBitmap? {
        if (!file.exists() || !file.isFile) return null
        val key = "file_preview|${file.absolutePath}|${file.lastModified()}|$maxDimPx"
        bitmapCache[key]?.let { return it }
        val decoded = decodeDownsampledBitmap(file, maxDimPx) ?: return null
        bitmapCache[key] = decoded
        return decoded
    }

    private fun encodeThumbnailBase64(src: BufferedImage): String =
        runCatching {
            val scale = (MAX_THUMBNAIL_DIM_PX.toFloat() / maxOf(src.width, src.height).coerceAtLeast(1)).coerceAtMost(1f)
            val tw = (src.width * scale).toInt().coerceAtLeast(1)
            val th = (src.height * scale).toInt().coerceAtLeast(1)
            val thumb = BufferedImage(tw, th, BufferedImage.TYPE_INT_RGB)
            val g = thumb.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.drawImage(src, 0, 0, tw, th, null)
            g.dispose()
            val out = ByteArrayOutputStream()
            ImageIO.write(thumb, "jpg", out)
            Base64.getEncoder().encodeToString(out.toByteArray())
        }.getOrDefault("")

    private const val MAX_PREVIEW_DIM_PX = 640
    private const val MAX_FULL_VIEWER_DIM_PX = 2560

    fun getCachedPayloadBitmap(
        payload: ChatRichPayload,
        preferFull: Boolean = false,
    ): ImageBitmap? {
        if (payload.mediaId.isBlank()) return null
        val cache = if (preferFull) fullBitmapCache else bitmapCache
        return cache[payload.mediaId]
    }

    private fun decodeDownsampledBitmap(
        file: File,
        maxDimPx: Int,
    ): ImageBitmap? =
        runCatching {
            val src = readSubsampledBufferedImage(file, maxDimPx)
            if (src != null) {
                val maxSide = maxOf(src.width, src.height)
                if (maxSide <= maxDimPx) {
                    src.toComposeImageBitmap()
                } else {
                    val scale = maxDimPx.toFloat() / maxSide.toFloat()
                    val tw = (src.width * scale).toInt().coerceAtLeast(1)
                    val th = (src.height * scale).toInt().coerceAtLeast(1)
                    val scaled = BufferedImage(tw, th, if (src.colorModel.hasAlpha()) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB)
                    val g = scaled.createGraphics()
                    try {
                        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                        g.drawImage(src, 0, 0, tw, th, null)
                    } finally {
                        g.dispose()
                    }
                    scaled.toComposeImageBitmap()
                }
            } else {
                // Fallback to Skia for formats JDK ImageIO cannot decode (e.g., WebP, AVIF, CMYK/non-standard JPEGs).
                val bytes = file.readBytes()
                SkiaImage.makeFromEncoded(bytes).use { sk -> sk.toComposeImageBitmap() }
            }
        }.getOrNull()

    fun loadPayloadBitmap(
        container: DesktopAppContainer,
        payload: ChatRichPayload,
        preferFull: Boolean = false,
    ): ImageBitmap? {
        val cache = if (preferFull) fullBitmapCache else bitmapCache
        if (payload.mediaId.isNotBlank()) {
            cache[payload.mediaId]?.let { return it }
            val failKey = "${payload.mediaId}@$preferFull"
            if (undecodableMediaKeys.contains(failKey)) return null
        }
        val isSvg =
            payload.mimeType.equals("image/svg+xml", ignoreCase = true) ||
                payload.fileName.endsWith(".svg", ignoreCase = true)
        if (isSvg) {
            if (payload.mediaId.isNotBlank()) {
                undecodableMediaKeys.add("${payload.mediaId}@$preferFull")
            }
            return null
        }
        val fromThumb: () -> ImageBitmap? = {
            payload.thumbnailBase64.takeIf { it.isNotBlank() }?.let { b64 ->
                runCatching {
                    val bytes = Base64.getDecoder().decode(b64)
                    ImageIO.read(ByteArrayInputStream(bytes))?.toComposeImageBitmap()
                        ?: SkiaImage.makeFromEncoded(bytes).use { sk -> sk.toComposeImageBitmap() }
                }.getOrNull()
            }
        }
        val fromFile: () -> ImageBitmap? = {
            container.resolveMediaFile(payload.mediaId, payload.fileName)?.let { file ->
                if (preferFull) {
                    decodeDownsampledBitmap(file, MAX_FULL_VIEWER_DIM_PX)
                } else {
                    decodeDownsampledBitmap(file, MAX_PREVIEW_DIM_PX)
                }
            }
        }
        val resolved =
            if (preferFull) {
                fromFile() ?: fromThumb()
            } else {
                fromThumb() ?: fromFile()
            }
        if (payload.mediaId.isNotBlank()) {
            if (resolved != null) {
                cache[payload.mediaId] = resolved
            } else if (payload.transferStatus.isBlank() || payload.transferStatus.equals("COMPLETED", ignoreCase = true)) {
                undecodableMediaKeys.add("${payload.mediaId}@$preferFull")
            }
        }
        return resolved
    }

    fun loadMapTile(
        latitude: Double,
        longitude: Double,
        zoom: Int = 14,
    ): ImageBitmap? =
        runCatching {
            val n = 2.0.pow(zoom.toDouble())
            val x = ((longitude + 180.0) / 360.0 * n).toInt().coerceIn(0, n.toInt() - 1)
            val latRad = latitude * PI / 180.0
            val y = ((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n).toInt().coerceIn(0, n.toInt() - 1)
            val url = URI("https://tile.openstreetmap.org/$zoom/$x/$y.png").toURL()
            val conn =
                url.openConnection().apply {
                    connectTimeout = 4000
                    readTimeout = 4000
                    setRequestProperty("User-Agent", "ZopHopDesktop/1.0")
                }
            conn.getInputStream().use { stream ->
                ImageIO.read(stream)?.toComposeImageBitmap()
            }
        }.getOrNull()

    fun openExternalFile(
        container: DesktopAppContainer,
        payload: ChatRichPayload,
    ): Boolean =
        runCatching {
            val file = container.resolveMediaFile(payload.mediaId, payload.fileName) ?: return false
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(file)
                true
            } else {
                false
            }
        }.getOrDefault(false)

    fun openUrl(url: String): Boolean =
        runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI(url))
                true
            } else {
                false
            }
        }.getOrDefault(false)

    fun openLocationInMaps(payload: ChatRichPayload) {
        val label =
            if (payload.label.isNotBlank()) {
                URLEncoder.encode(payload.label, StandardCharsets.UTF_8)
            } else {
                ""
            }
        val url =
            if (label.isNotBlank()) {
                "https://www.openstreetmap.org/?mlat=${payload.latitude}&mlon=${payload.longitude}#map=16/${payload.latitude}/${payload.longitude}"
            } else {
                "https://www.google.com/maps?q=${payload.latitude},${payload.longitude}"
            }
        openUrl(url)
    }

    fun saveContactVcf(payload: ChatRichPayload): Boolean =
        runCatching {
            val name = payload.displayName.ifBlank { "contact" }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val dialog = FileDialog(null as Frame?, "Save Contact", FileDialog.SAVE)
            dialog.file = "$name.vcf"
            dialog.isVisible = true
            val file = dialog.file ?: return false
            val dir = dialog.directory ?: return false
            val content =
                payload.vcard.ifBlank {
                    buildString {
                        appendLine("BEGIN:VCARD")
                        appendLine("VERSION:3.0")
                        appendLine("FN:${payload.displayName.ifBlank { "Contact" }}")
                        if (payload.organization.isNotBlank()) appendLine("ORG:${payload.organization}")
                        payload.phones.forEach { appendLine("TEL:${it.value}") }
                        payload.emails.forEach { appendLine("EMAIL:${it.value}") }
                        appendLine("END:VCARD")
                    }
                }
            File(dir, file).writeText(content)
            true
        }.getOrDefault(false)

    fun saveMediaAs(
        container: DesktopAppContainer,
        payload: ChatRichPayload,
    ): Boolean =
        runCatching {
            val src = container.resolveMediaFile(payload.mediaId, payload.fileName) ?: return false
            val dialog = FileDialog(null as Frame?, "Save File As", FileDialog.SAVE)
            dialog.file = payload.fileName.ifBlank { src.name }
            dialog.isVisible = true
            val file = dialog.file ?: return false
            val dir = dialog.directory ?: return false
            src.copyTo(File(dir, file), overwrite = true)
            true
        }.getOrDefault(false)
}
