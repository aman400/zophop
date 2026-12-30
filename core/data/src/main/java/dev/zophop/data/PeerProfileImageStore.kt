package dev.zophop.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt

object PeerProfileImageStore {
    const val SELF_PROFILE_ID = "__self__"
    const val MAX_AVATAR_BYTES = 140_000
    const val MAX_COVER_BYTES = 280_000
    const val MAX_REMOTE_AVATAR_BYTES = 512 * 1024
    const val MAX_REMOTE_COVER_BYTES = 768 * 1024
    const val AVATAR_TARGET_SIZE_PX = 512
    const val COVER_TARGET_WIDTH_PX = 1280
    const val COVER_TARGET_HEIGHT_PX = 720
    const val COVER_ASPECT_RATIO = 16f / 9f
    private const val CACHE_SIZE_KB = 8 * 1024
    private const val BYTES_PER_PIXEL = 4

    private val bitmapCache =
        object : LruCache<String, Bitmap>(CACHE_SIZE_KB) {
            override fun sizeOf(
                key: String,
                value: Bitmap,
            ): Int = ((value.width.toLong() * value.height.toLong() * BYTES_PER_PIXEL) / 1024L).toInt().coerceAtLeast(1)
        }

    private val resolvedPathCache = LruCache<String, String>(256)

    fun saveSelfImage(
        context: Context,
        sourceUri: Uri,
        isCover: Boolean,
        normalizedCropRect: RectF? = null,
    ): String {
        val maxDimPx = if (isCover) COVER_TARGET_WIDTH_PX else AVATAR_TARGET_SIZE_PX
        val maxBytes = if (isCover) MAX_COVER_BYTES else MAX_AVATAR_BYTES
        val compressed =
            compressUriToJpeg(
                context = context,
                sourceUri = sourceUri,
                maxDimPx = maxDimPx,
                maxBytes = maxBytes,
                isCover = isCover,
                normalizedCropRect = normalizedCropRect,
            ) ?: return ""
        return savePeerImageBytes(context, SELF_PROFILE_ID, compressed, isCover)
    }

    fun savePeerImage(
        context: Context,
        peerId: String,
        sourceUri: Uri,
        isCover: Boolean,
        normalizedCropRect: RectF? = null,
    ): String {
        val maxDimPx = if (isCover) COVER_TARGET_WIDTH_PX else AVATAR_TARGET_SIZE_PX
        val maxBytes = if (isCover) MAX_COVER_BYTES else MAX_AVATAR_BYTES
        val compressed =
            compressUriToJpeg(
                context = context,
                sourceUri = sourceUri,
                maxDimPx = maxDimPx,
                maxBytes = maxBytes,
                isCover = isCover,
                normalizedCropRect = normalizedCropRect,
            ) ?: return ""
        return savePeerImageBytes(context, peerId, compressed, isCover)
    }

    fun savePeerImageBytes(
        context: Context,
        peerId: String,
        imageBytes: ByteArray,
        isCover: Boolean,
    ): String {
        if (imageBytes.isEmpty()) return ""
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return ""

        val cleanPeerId = sanitizePeerKey(peerId)
        val dir = File(context.filesDir, "peer_profiles").apply { mkdirs() }
        val typeLabel = if (isCover) "cover" else "avatar"
        val filename = "${cleanPeerId}_${typeLabel}_${System.currentTimeMillis()}.jpg"
        val file = File(dir, filename)

        deleteMatchingPeerFiles(dir, cleanPeerId, typeLabel)
        runCatching {
            file.outputStream().use { output ->
                output.write(imageBytes)
            }
        }
        synchronized(resolvedPathCache) {
            resolvedPathCache.evictAll()
        }
        return if (file.exists() && file.length() > 0) file.absolutePath else ""
    }

    fun clearPeerImages(
        context: Context,
        peerId: String,
        isCover: Boolean,
    ) {
        val dir = File(context.filesDir, "peer_profiles")
        if (!dir.exists()) return
        val cleanPeerId = sanitizePeerKey(peerId)
        val typeLabel = if (isCover) "cover" else "avatar"
        deleteMatchingPeerFiles(dir, cleanPeerId, typeLabel)
        synchronized(resolvedPathCache) {
            resolvedPathCache.evictAll()
        }
    }

    fun readProfileImageBytes(
        path: String,
        maxBytes: Int,
    ): ByteArray? {
        val file = path.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() && it.isFile && it.length() > 0L }
        return when {
            file == null -> null
            file.length() <= maxBytes -> runCatching { file.readBytes() }.getOrNull()
            else -> {
                val bitmap =
                    runCatching {
                        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(file.absolutePath, opts)
                        val sampleSize = calculateInSampleSize(opts.outWidth, opts.outHeight, 1024)
                        BitmapFactory.decodeFile(
                            file.absolutePath,
                            BitmapFactory.Options().apply { inSampleSize = sampleSize },
                        )
                    }.getOrNull()
                if (bitmap == null) {
                    null
                } else {
                    try {
                        compressBitmapToJpeg(bitmap, maxBytes)
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        }
    }

    fun deletePeerImage(
        path: String,
    ) {
        if (path.isBlank()) return
        val file = File(path)
        if (file.exists()) {
            runCatching { file.delete() }
        }
        evictCacheForPath(path)
        synchronized(resolvedPathCache) {
            resolvedPathCache.evictAll()
        }
    }

    private fun sanitizePeerKey(peerId: String): String =
        peerId.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "_")

    private fun deleteMatchingPeerFiles(
        dir: File,
        cleanPeerId: String,
        typeLabel: String,
    ) {
        dir.listFiles { _, name -> name.startsWith("${cleanPeerId}_${typeLabel}_") }?.forEach { oldFile ->
            evictCacheForPath(oldFile.absolutePath)
            runCatching { oldFile.delete() }
        }
    }

    fun loadOrientedBitmapForCrop(
        context: Context,
        sourceUri: Uri,
        maxDimPx: Int = 1600,
    ): Bitmap? =
        runCatching {
            val orientation =
                context.contentResolver.openInputStream(sourceUri)?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL,
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(sourceUri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimPx)
            val decoded =
                context.contentResolver.openInputStream(sourceUri)?.use { stream ->
                    BitmapFactory.decodeStream(
                        stream,
                        null,
                        BitmapFactory.Options().apply { inSampleSize = sampleSize },
                    )
                } ?: return@runCatching null

            val oriented = applyExifOrientation(decoded, orientation)
            if (oriented !== decoded) decoded.recycle()
            oriented
        }.getOrNull()

    private fun compressUriToJpeg(
        context: Context,
        sourceUri: Uri,
        maxDimPx: Int,
        maxBytes: Int,
        isCover: Boolean,
        normalizedCropRect: RectF? = null,
    ): ByteArray? =
        runCatching {
            // Decode at higher resolution before cropping so zoomed-in crops stay crisp.
            val decodeMaxDim = maxOf(maxDimPx * 2, 1600)
            val oriented = loadOrientedBitmapForCrop(context, sourceUri, maxDimPx = decodeMaxDim) ?: return@runCatching null
            val cropped = cropAndScaleToCanonicalAspect(oriented, isCover = isCover, normalizedCropRect = normalizedCropRect)
            if (cropped !== oriented) oriented.recycle()
            try {
                compressBitmapToJpeg(cropped, maxBytes)
            } finally {
                cropped.recycle()
            }
        }.getOrNull()

    fun cropAndScaleToCanonicalAspect(
        source: Bitmap,
        isCover: Boolean,
        normalizedCropRect: RectF? = null,
    ): Bitmap {
        val srcW = source.width.coerceAtLeast(1)
        val srcH = source.height.coerceAtLeast(1)
        val targetAspect = if (isCover) COVER_ASPECT_RATIO else 1f

        val cropRect =
            if (normalizedCropRect != null) {
                val left = normalizedCropRect.left.coerceIn(0f, 1f)
                val top = normalizedCropRect.top.coerceIn(0f, 1f)
                val right = normalizedCropRect.right.coerceIn(left, 1f)
                val bottom = normalizedCropRect.bottom.coerceIn(top, 1f)
                val rawX = (left * srcW).roundToInt().coerceIn(0, (srcW - 1).coerceAtLeast(0))
                val rawY = (top * srcH).roundToInt().coerceIn(0, (srcH - 1).coerceAtLeast(0))
                val rawW = ((right - left) * srcW).roundToInt().coerceIn(1, srcW - rawX)
                val rawH = ((bottom - top) * srcH).roundToInt().coerceIn(1, srcH - rawY)
                enforceAspectBounds(rawX, rawY, rawW, rawH, targetAspect)
            } else {
                centerCropBounds(srcW, srcH, targetAspect)
            }

        val cropped =
            if (cropRect == Rect(0, 0, srcW, srcH)) {
                source
            } else {
                Bitmap.createBitmap(
                    source,
                    cropRect.left,
                    cropRect.top,
                    cropRect.width(),
                    cropRect.height(),
                )
            }

        val maxW = if (isCover) COVER_TARGET_WIDTH_PX else AVATAR_TARGET_SIZE_PX
        val maxH = if (isCover) COVER_TARGET_HEIGHT_PX else AVATAR_TARGET_SIZE_PX
        if (cropped.width <= maxW && cropped.height <= maxH) {
            return cropped
        }
        val scale = minOf(maxW.toFloat() / cropped.width.toFloat(), maxH.toFloat() / cropped.height.toFloat())
        val outW = (cropped.width * scale).roundToInt().coerceAtLeast(1)
        val outH = (cropped.height * scale).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(cropped, outW, outH, true)
        if (cropped !== source && scaled !== cropped) {
            cropped.recycle()
        }
        return scaled
    }

    private fun centerCropBounds(
        srcW: Int,
        srcH: Int,
        targetAspect: Float,
    ): Rect {
        val currentAspect = srcW.toFloat() / srcH.toFloat()
        return if (currentAspect > targetAspect) {
            val w = (srcH * targetAspect).roundToInt().coerceIn(1, srcW)
            val x = ((srcW - w) / 2).coerceAtLeast(0)
            Rect(x, 0, x + w, srcH)
        } else {
            val h = (srcW / targetAspect).roundToInt().coerceIn(1, srcH)
            val y = ((srcH - h) / 2).coerceAtLeast(0)
            Rect(0, y, srcW, y + h)
        }
    }

    private fun enforceAspectBounds(
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        targetAspect: Float,
    ): Rect {
        val currentAspect = w.toFloat() / h.toFloat()
        return if (kotlin.math.abs(currentAspect - targetAspect) <= 0.01f) {
            Rect(x, y, x + w, y + h)
        } else if (currentAspect > targetAspect) {
            val adjustedW = (h * targetAspect).roundToInt().coerceIn(1, w)
            val adjustedX = x + ((w - adjustedW) / 2).coerceAtLeast(0)
            Rect(adjustedX, y, adjustedX + adjustedW, y + h)
        } else {
            val adjustedH = (w / targetAspect).roundToInt().coerceIn(1, h)
            val adjustedY = y + ((h - adjustedH) / 2).coerceAtLeast(0)
            Rect(x, adjustedY, x + w, adjustedY + adjustedH)
        }
    }

    private fun compressBitmapToJpeg(
        bitmap: Bitmap,
        maxBytes: Int,
    ): ByteArray? {
        var quality = 85
        while (quality >= 40) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            val bytes = out.toByteArray()
            if (bytes.size <= maxBytes || quality <= 45) {
                return if (bytes.size <= maxBytes) bytes else null
            }
            quality -= 13
        }
        return null
    }

    private fun applyExifOrientation(
        bitmap: Bitmap,
        orientation: Int,
    ): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return bitmap
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }.getOrDefault(bitmap)
    }

    fun getCachedBitmapForPeer(
        pathOrUri: String = "",
        peerId: String = "",
        name: String = "",
        maxDimPx: Int = 512,
        isCover: Boolean = false,
    ): Bitmap? {
        val lookupKey = "$pathOrUri|$peerId|$name|$isCover"
        val cachedPath = synchronized(resolvedPathCache) { resolvedPathCache.get(lookupKey) }
        val candidatePath = cachedPath?.takeIf { it.isNotBlank() } ?: pathOrUri.takeIf { it.isNotBlank() }
        return if (candidatePath != null) {
            synchronized(bitmapCache) { bitmapCache.get("$candidatePath@$maxDimPx") }
        } else {
            null
        }
    }

    @Suppress("ReturnCount")
    fun resolvePeerImagePath(
        context: Context,
        pathOrUri: String = "",
        peerId: String = "",
        name: String = "",
        isCover: Boolean = false,
    ): String {
        val lookupKey = "$pathOrUri|$peerId|$name|$isCover"
        val cached = synchronized(resolvedPathCache) { resolvedPathCache.get(lookupKey) }
        if (cached != null) return cached

        val resolved = resolvePeerImagePathUncached(context, pathOrUri, peerId, name, isCover)
        synchronized(resolvedPathCache) {
            resolvedPathCache.put(lookupKey, resolved)
        }
        return resolved
    }

    @Suppress("ReturnCount")
    private fun resolvePeerImagePathUncached(
        context: Context,
        pathOrUri: String,
        peerId: String,
        name: String,
        isCover: Boolean,
    ): String {
        if (pathOrUri.isNotBlank()) {
            val file = File(pathOrUri)
            if (file.exists() && file.length() > 0) return file.absolutePath
        }
        val dir = File(context.filesDir, "peer_profiles")
        if (!dir.exists()) return ""
        val typeLabel = if (isCover) "cover" else "avatar"
        val candidates = listOfNotNull(peerId, name).filter { it.isNotBlank() }
        for (cand in candidates) {
            val cleanId = cand.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "_")
            val found = dir.listFiles { _, fileName -> fileName.startsWith("${cleanId}_${typeLabel}_") }?.firstOrNull()
            if (found != null && found.exists() && found.length() > 0) {
                return found.absolutePath
            }
        }
        return ""
    }

    fun loadBitmap(
        context: Context,
        pathOrUri: String,
        maxDimPx: Int = 512,
    ): Bitmap? {
        if (pathOrUri.isBlank()) return null
        val cacheKey = "$pathOrUri@$maxDimPx"
        val cached = synchronized(bitmapCache) { bitmapCache.get(cacheKey) }
        if (cached != null) return cached

        val bitmap =
            runCatching<Bitmap?> {
                val file = File(pathOrUri)
                if (file.exists() && file.length() > 0) {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, opts)
                    val sampleSize = calculateInSampleSize(opts.outWidth, opts.outHeight, maxDimPx)
                    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                    BitmapFactory.decodeFile(file.absolutePath, decodeOpts)
                } else {
                    val uri = Uri.parse(pathOrUri)
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream, null, bounds)
                    }
                    if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxDimPx)
                        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            BitmapFactory.decodeStream(stream, null, decodeOpts)
                        }
                    } else {
                        null
                    }
                }
            }.getOrNull()

        if (bitmap != null) {
            synchronized(bitmapCache) {
                bitmapCache.put(cacheKey, bitmap)
            }
        }
        return bitmap
    }

    private fun evictCacheForPath(path: String) {
        synchronized(bitmapCache) {
            val keysToEvict = bitmapCache.snapshot().keys.filter { it.startsWith(path) }
            keysToEvict.forEach { bitmapCache.remove(it) }
        }
    }

    private fun calculateInSampleSize(
        width: Int,
        height: Int,
        maxDimensionPx: Int,
    ): Int {
        var inSampleSize = 1
        if (height > maxDimensionPx || width > maxDimensionPx) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while (halfHeight / inSampleSize >= maxDimensionPx && halfWidth / inSampleSize >= maxDimensionPx) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }
}
