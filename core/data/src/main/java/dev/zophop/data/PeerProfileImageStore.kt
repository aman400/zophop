package dev.zophop.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import java.io.File

object PeerProfileImageStore {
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

    fun savePeerImage(
        context: Context,
        peerId: String,
        sourceUri: Uri,
        isCover: Boolean,
    ): String {
        val cleanPeerId = peerId.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "_")
        val dir = File(context.filesDir, "peer_profiles").apply { mkdirs() }
        val typeLabel = if (isCover) "cover" else "avatar"
        val filename = "${cleanPeerId}_${typeLabel}_${System.currentTimeMillis()}.jpg"
        val file = File(dir, filename)

        dir.listFiles { _, name -> name.startsWith("${cleanPeerId}_${typeLabel}_") }?.forEach { oldFile ->
            evictCacheForPath(oldFile.absolutePath)
            runCatching { oldFile.delete() }
        }

        runCatching {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                file.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        }
        synchronized(resolvedPathCache) {
            resolvedPathCache.evictAll()
        }
        return if (file.exists() && file.length() > 0) file.absolutePath else ""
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
