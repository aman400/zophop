package dev.zophop.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.LruCache
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File

object PeerProfileImageStore {
    const val SELF_PROFILE_ID = "__self__"
    const val MAX_AVATAR_BYTES = 140_000
    const val MAX_COVER_BYTES = 280_000
    const val MAX_REMOTE_AVATAR_BYTES = 512 * 1024
    const val MAX_REMOTE_COVER_BYTES = 768 * 1024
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
    ): String {
        val maxDimPx = if (isCover) 1280 else 512
        val maxBytes = if (isCover) MAX_COVER_BYTES else MAX_AVATAR_BYTES
        val compressed = compressUriToJpeg(context, sourceUri, maxDimPx, maxBytes) ?: return ""
        return savePeerImageBytes(context, SELF_PROFILE_ID, compressed, isCover)
    }

    fun savePeerImage(
        context: Context,
        peerId: String,
        sourceUri: Uri,
        isCover: Boolean,
    ): String {
        val maxDimPx = if (isCover) 1280 else 512
        val maxBytes = if (isCover) MAX_COVER_BYTES else MAX_AVATAR_BYTES
        val compressed = compressUriToJpeg(context, sourceUri, maxDimPx, maxBytes) ?: return ""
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

    private fun compressUriToJpeg(
        context: Context,
        sourceUri: Uri,
        maxDimPx: Int,
        maxBytes: Int,
    ): ByteArray? =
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
            val scaled = scaleDownIfNeeded(oriented, maxDimPx)
            if (scaled !== oriented) oriented.recycle()
            try {
                compressBitmapToJpeg(scaled, maxBytes)
            } finally {
                scaled.recycle()
            }
        }.getOrNull()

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

    private fun scaleDownIfNeeded(
        bitmap: Bitmap,
        maxDimPx: Int,
    ): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val longest = maxOf(w, h)
        if (longest <= maxDimPx) return bitmap
        val ratio = maxDimPx.toFloat() / longest.toFloat()
        val targetW = (w * ratio).toInt().coerceAtLeast(1)
        val targetH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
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
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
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
