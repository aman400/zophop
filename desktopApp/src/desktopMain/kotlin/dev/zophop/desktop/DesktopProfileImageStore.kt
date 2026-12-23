package dev.zophop.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Collections
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.math.roundToInt

data class NormalizedCropRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

object DesktopProfileImageStore {
    const val SELF_PROFILE_ID = "__self__"
    const val MAX_AVATAR_BYTES = 140_000
    const val MAX_COVER_BYTES = 280_000
    const val MAX_REMOTE_AVATAR_BYTES = 512 * 1024
    const val MAX_REMOTE_COVER_BYTES = 768 * 1024
    const val AVATAR_TARGET_SIZE_PX = 512
    const val COVER_TARGET_WIDTH_PX = 1280
    const val COVER_TARGET_HEIGHT_PX = 720
    const val COVER_ASPECT_RATIO = 16f / 9f
    private const val MAX_CACHE_ENTRIES = 64

    private val _imageVersion = MutableStateFlow(0L)
    val imageVersion: StateFlow<Long> = _imageVersion.asStateFlow()

    private val bitmapCache: MutableMap<String, ImageBitmap> =
        Collections.synchronizedMap(
            object : LinkedHashMap<String, ImageBitmap>(MAX_CACHE_ENTRIES, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean =
                    size > MAX_CACHE_ENTRIES
            },
        )

    private fun safeKey(peerId: String): String =
        peerId.trim().ifBlank { SELF_PROFILE_ID }.replace(Regex("[^a-zA-Z0-9._-]"), "_")

    private fun targetFile(
        profileDir: File,
        peerId: String,
        isCover: Boolean,
    ): File {
        profileDir.mkdirs()
        val suffix = if (isCover) "cover" else "avatar"
        return File(profileDir, "${safeKey(peerId)}_$suffix.jpg")
    }

    fun saveSelfImage(
        profileDir: File,
        sourceFile: File,
        isCover: Boolean,
        cropRect: NormalizedCropRect? = null,
    ): String {
        val src = runCatching { ImageIO.read(sourceFile) }.getOrNull() ?: return ""
        val cropped = applyCrop(src, cropRect, isCover)
        val targetW = if (isCover) COVER_TARGET_WIDTH_PX else AVATAR_TARGET_SIZE_PX
        val targetH = if (isCover) COVER_TARGET_HEIGHT_PX else AVATAR_TARGET_SIZE_PX
        val maxBytes = if (isCover) MAX_COVER_BYTES else MAX_AVATAR_BYTES
        val resized = scaleToFitOrFill(cropped, targetW, targetH)
        val jpegBytes = compressJpegWithinBudget(resized, maxBytes) ?: return ""
        return savePeerImageBytes(profileDir, SELF_PROFILE_ID, jpegBytes, isCover)
    }

    fun resolvePeerImagePath(
        profileDir: File,
        peerId: String,
        isCover: Boolean,
    ): String {
        val file = targetFile(profileDir, peerId, isCover)
        return if (file.exists() && file.isFile && file.length() > 0L) file.absolutePath else ""
    }

    fun savePeerImageBytes(
        profileDir: File,
        peerId: String,
        imageBytes: ByteArray,
        isCover: Boolean,
    ): String =
        runCatching {
            val outFile = targetFile(profileDir, peerId, isCover)
            outFile.writeBytes(imageBytes)
            invalidatePath(outFile.absolutePath)
            _imageVersion.value = _imageVersion.value + 1L
            outFile.absolutePath
        }.getOrDefault("")

    fun clearPeerImages(
        profileDir: File,
        peerId: String,
        isCover: Boolean,
    ) {
        val file = targetFile(profileDir, peerId, isCover)
        invalidatePath(file.absolutePath)
        val deleted = runCatching { if (file.exists()) file.delete() else false }.getOrDefault(false)
        if (deleted) {
            _imageVersion.value = _imageVersion.value + 1L
        }
    }

    fun readProfileImageBytes(
        path: String,
        maxBytes: Int,
    ): ByteArray? {
        if (path.isBlank()) return null
        return runCatching {
            val file = File(path)
            if (!file.exists() || !file.isFile || file.length() > maxBytes) return null
            file.readBytes()
        }.getOrNull()
    }

    fun loadBitmap(path: String): ImageBitmap? {
        if (path.isBlank()) return null
        val file = File(path)
        if (!file.exists() || !file.isFile) return null
        val cacheKey = "${file.absolutePath}|${file.lastModified()}"
        bitmapCache[cacheKey]?.let { return it }
        return runCatching {
            ImageIO.read(file)?.toComposeImageBitmap()
        }.getOrNull()?.also { bmp ->
            bitmapCache[cacheKey] = bmp
        }
    }

    fun loadBufferedImage(path: File): BufferedImage? =
        runCatching {
            ImageIO.read(path)
        }.getOrNull()

    fun decodeImageBytes(bytes: ByteArray): ImageBitmap? =
        runCatching {
            ImageIO.read(ByteArrayInputStream(bytes))?.toComposeImageBitmap()
        }.getOrNull()

    private fun invalidatePath(absolutePath: String) {
        synchronized(bitmapCache) {
            val keysToRemove = bitmapCache.keys.filter { it.startsWith("$absolutePath|") }
            keysToRemove.forEach { bitmapCache.remove(it) }
        }
    }

    private fun applyCrop(
        src: BufferedImage,
        rect: NormalizedCropRect?,
        isCover: Boolean,
    ): BufferedImage {
        val w = src.width.coerceAtLeast(1)
        val h = src.height.coerceAtLeast(1)
        val sub =
            if (rect != null) {
                val x = (rect.left.coerceIn(0f, 1f) * w).roundToInt().coerceIn(0, w - 1)
                val y = (rect.top.coerceIn(0f, 1f) * h).roundToInt().coerceIn(0, h - 1)
                val cw = ((rect.right - rect.left).coerceIn(0.01f, 1f) * w).roundToInt().coerceIn(1, w - x)
                val ch = ((rect.bottom - rect.top).coerceIn(0.01f, 1f) * h).roundToInt().coerceIn(1, h - y)
                src.getSubimage(x, y, cw, ch)
            } else {
                val targetAspect = if (isCover) COVER_ASPECT_RATIO else 1f
                val srcAspect = w.toFloat() / h.toFloat()
                if (srcAspect > targetAspect) {
                    val cw = (h * targetAspect).roundToInt().coerceIn(1, w)
                    val x = (w - cw) / 2
                    src.getSubimage(x, 0, cw, h)
                } else {
                    val ch = (w / targetAspect).roundToInt().coerceIn(1, h)
                    val y = (h - ch) / 2
                    src.getSubimage(0, y, w, ch)
                }
            }
        val rgb = BufferedImage(sub.width, sub.height, BufferedImage.TYPE_INT_RGB)
        val g = rgb.createGraphics()
        g.drawImage(sub, 0, 0, null)
        g.dispose()
        return rgb
    }

    private fun scaleToFitOrFill(
        src: BufferedImage,
        maxW: Int,
        maxH: Int,
    ): BufferedImage {
        val scale = minOf(maxW.toFloat() / src.width.coerceAtLeast(1), maxH.toFloat() / src.height.coerceAtLeast(1)).coerceAtMost(1f)
        val tw = (src.width * scale).roundToInt().coerceAtLeast(1)
        val th = (src.height * scale).roundToInt().coerceAtLeast(1)
        if (tw == src.width && th == src.height && src.type == BufferedImage.TYPE_INT_RGB) return src
        val out = BufferedImage(tw, th, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.drawImage(src, 0, 0, tw, th, null)
        g.dispose()
        return out
    }

    private fun compressJpegWithinBudget(
        img: BufferedImage,
        maxBytes: Int,
    ): ByteArray? {
        val qualities = listOf(0.88f, 0.78f, 0.68f, 0.56f, 0.45f, 0.35f)
        for (quality in qualities) {
            val bytes = encodeJpeg(img, quality) ?: continue
            if (bytes.size <= maxBytes) return bytes
        }
        return encodeJpeg(img, 0.30f)
    }

    private fun encodeJpeg(
        img: BufferedImage,
        quality: Float,
    ): ByteArray? =
        runCatching {
            val writer = ImageIO.getImageWritersByFormatName("jpg").asSequence().firstOrNull() ?: return null
            val out = ByteArrayOutputStream()
            ImageIO.createImageOutputStream(out).use { ios ->
                writer.output = ios
                val param = writer.defaultWriteParam
                if (param.canWriteCompressed()) {
                    param.compressionMode = ImageWriteParam.MODE_EXPLICIT
                    param.compressionQuality = quality.coerceIn(0.1f, 1f)
                }
                writer.write(null, IIOImage(img, null, null), param)
                writer.dispose()
            }
            out.toByteArray()
        }.getOrNull()
}
