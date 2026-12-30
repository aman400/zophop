package dev.zophop.ui.chats

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.graphics.pdf.PdfRenderer
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.Environment
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.storage.StorageManager
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.LruCache
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import dev.zophop.data.ChatContactField
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.ChatRichPayload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.milliseconds

class ChatPdfViewerSession(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    private val tempFile: File,
) : AutoCloseable {
    private val lock = Any()
    private var closed = false
    val pageCount: Int = renderer.pageCount

    fun renderPage(
        pageIndex: Int,
        targetWidthPx: Int = 1080,
    ): Bitmap? =
        synchronized(lock) {
            if (closed || pageIndex < 0 || pageIndex >= pageCount) {
                null
            } else {
                runCatching {
                    renderer.openPage(pageIndex).use { page ->
                        ChatAttachmentHelper.renderPdfPageToBitmap(page, targetWidthPx)
                    }
                }.getOrNull()
            }
        }

    override fun close() {
        synchronized(lock) {
            if (!closed) {
                closed = true
                runCatching { renderer.close() }
                runCatching { pfd.close() }
                runCatching { tempFile.delete() }
            }
        }
    }
}

object ChatAttachmentHelper {
    private const val MAX_PHOTO_DIMENSION_PX = 1440
    private const val THUMBNAIL_MAX_DIMENSION_PX = 360
    private const val PDF_THUMBNAIL_MAX_WIDTH_PX = 420
    private const val THUMBNAIL_JPEG_QUALITY = 72
    private const val THUMBNAIL_FALLBACK_JPEG_QUALITY = 55
    private const val LOCATION_FIX_TIMEOUT_MS = 6_000L
    private const val GEOCODE_TIMEOUT_MS = 2_000L
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    private val PHOTO_QUALITIES = intArrayOf(84, 72, 60, 48, 36)

    private val EXTENSION_MIME_FALLBACKS =
        mapOf(
            "apk" to APK_MIME_TYPE,
            "mp3" to "audio/mpeg",
            "m4a" to "audio/mp4",
            "aac" to "audio/aac",
            "ogg" to "audio/ogg",
            "oga" to "audio/ogg",
            "opus" to "audio/opus",
            "wav" to "audio/wav",
            "flac" to "audio/flac",
            "amr" to "audio/amr",
            "mid" to "audio/midi",
            "midi" to "audio/midi",
            "wma" to "audio/x-ms-wma",
            "mp4" to "video/mp4",
            "m4v" to "video/mp4",
            "mkv" to "video/x-matroska",
            "webm" to "video/webm",
            "mov" to "video/quicktime",
            "3gp" to "video/3gpp",
            "avi" to "video/x-msvideo",
            "jpg" to "image/jpeg",
            "jpeg" to "image/jpeg",
            "png" to "image/png",
            "webp" to "image/webp",
            "gif" to "image/gif",
            "svg" to "image/svg+xml",
            "heic" to "image/heic",
            "heif" to "image/heif",
            "pdf" to "application/pdf",
            "txt" to "text/plain",
            "log" to "text/plain",
            "md" to "text/markdown",
            "csv" to "text/csv",
            "json" to "application/json",
            "xml" to "text/xml",
            "yaml" to "text/plain",
            "yml" to "text/plain",
            "vcf" to "text/x-vcard",
            "zip" to "application/zip",
            "rar" to "application/vnd.rar",
            "7z" to "application/x-7z-compressed",
            "tar" to "application/x-tar",
            "gz" to "application/gzip",
            "doc" to "application/msword",
            "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "xls" to "application/vnd.ms-excel",
            "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "ppt" to "application/vnd.ms-powerpoint",
            "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        )

    private val AUDIO_EXTENSIONS =
        setOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac", "amr", "mid", "midi", "wma")

    private val VIDEO_EXTENSIONS =
        setOf("mp4", "m4v", "mkv", "webm", "mov", "3gp", "avi")

    private val IMAGE_EXTENSIONS =
        setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp")

    fun isPdfAttachment(payload: ChatRichPayload): Boolean =
        isPdfMimeOrName(payload.mimeType, payload.fileName)

    fun isSvgAttachment(
        mimeType: String,
        fileName: String = "",
    ): Boolean =
        mimeType.equals("image/svg+xml", ignoreCase = true) ||
            fileName.endsWith(".svg", ignoreCase = true)

    fun isApkAttachment(payload: ChatRichPayload): Boolean =
        payload.mimeType.equals(APK_MIME_TYPE, ignoreCase = true) ||
            payload.fileName.endsWith(".apk", ignoreCase = true)

    fun isAudioAttachment(payload: ChatRichPayload): Boolean {
        val effective = resolveEffectiveMimeType(payload.fileName, payload.mimeType)
        val ext = payload.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return effective.startsWith("audio/", ignoreCase = true) || ext in AUDIO_EXTENSIONS
    }

    fun isVideoAttachment(payload: ChatRichPayload): Boolean {
        val effective = resolveEffectiveMimeType(payload.fileName, payload.mimeType)
        val ext = payload.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return effective.startsWith("video/", ignoreCase = true) || ext in VIDEO_EXTENSIONS
    }

    fun isImageAttachment(payload: ChatRichPayload): Boolean {
        val effective = resolveEffectiveMimeType(payload.fileName, payload.mimeType)
        val ext = payload.fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return effective.startsWith("image/", ignoreCase = true) || ext in IMAGE_EXTENSIONS
    }

    private fun isPdfMimeOrName(
        mimeType: String,
        fileName: String,
    ): Boolean =
        mimeType.equals("application/pdf", ignoreCase = true) ||
            fileName.endsWith(".pdf", ignoreCase = true)

    suspend fun prepareMultiplePhotosFromUris(
        context: Context,
        uris: List<Uri>,
        preserveOriginalQuality: Boolean = false,
        onPhotoPrepared: ((index: Int, total: Int, result: AttachmentPrepResult<PreparedMediaAttachment>) -> Unit)? = null,
    ): MultiplePhotosPrepResult =
        coroutineScope {
            if (uris.isEmpty()) {
                return@coroutineScope MultiplePhotosPrepResult(emptyList(), 0, "", false)
            }
            val total = uris.size
            val semaphore = Semaphore(permits = 3)
            val results =
                uris.mapIndexed { index, uri ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val res = preparePhotoFromUri(context, uri, preserveOriginalQuality)
                            onPhotoPrepared?.invoke(index, total, res)
                            res
                        }
                    }
                }.awaitAll()

            val prepared = mutableListOf<PreparedMediaAttachment>()
            var skipped = 0
            var firstError = ""
            var hasPermErr = false
            for (res in results) {
                when (res) {
                    is AttachmentPrepResult.Success -> prepared += res.value
                    is AttachmentPrepResult.Failure -> {
                        skipped++
                        if (res.isPermissionError) hasPermErr = true
                        if (firstError.isBlank()) firstError = res.reason
                    }
                }
            }
            MultiplePhotosPrepResult(
                attachments = prepared,
                skippedCount = skipped,
                firstErrorReason = firstError,
                hasPermissionError = hasPermErr,
            )
        }

    suspend fun preparePhotoFromUri(
        context: Context,
        uri: Uri,
        preserveOriginalQuality: Boolean = false,
        preserveAnimatedOrTransparent: Boolean = false,
    ): AttachmentPrepResult<PreparedMediaAttachment> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                    return@withContext AttachmentPrepResult.Failure("Unable to decode selected image")
                }

                val resolvedMime = resolveImageMimeType(resolver, uri, bounds.outMimeType)
                val shouldPreserveEncoded = shouldPreserveEncodedImage(resolvedMime, preserveAnimatedOrTransparent)

                if (shouldPreserveEncoded) {
                    val inlineBytes =
                        resolver.openInputStream(uri)?.use { input -> readSmallAttachmentBytes(input) }
                    if (inlineBytes != null && inlineBytes.isNotEmpty()) {
                        return@withContext preparePreservedInlineImage(
                            context = context,
                            uri = uri,
                            rawBytes = inlineBytes,
                            mimeType = resolvedMime,
                            width = bounds.outWidth,
                            height = bounds.outHeight,
                        )
                    }
                    return@withContext prepareOriginalPhotoFromUri(
                        context = context,
                        uri = uri,
                        width = bounds.outWidth,
                        height = bounds.outHeight,
                        resolvedMime = resolvedMime,
                    )
                }

                if (preserveOriginalQuality) {
                    return@withContext prepareOriginalPhotoFromUri(
                        context = context,
                        uri = uri,
                        width = bounds.outWidth,
                        height = bounds.outHeight,
                        resolvedMime = resolvedMime,
                    )
                }

                prepareCompressedPhotoFromUri(context, uri, bounds)
            }.getOrElse { err ->
                val isPermErr = err is SecurityException
                AttachmentPrepResult.Failure(
                    reason =
                        if (isPermErr) {
                            "Permission denied while reading selected photo"
                        } else {
                            err.message ?: "Failed to prepare photo"
                        },
                    isPermissionError = isPermErr,
                )
            }
        }

    private fun resolveImageMimeType(
        resolver: android.content.ContentResolver,
        uri: Uri,
        decodedMime: String?,
    ): String =
        resolver
            .getType(uri)
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotBlank() && it != "*/*" && it != "image/*" }
            ?: decodedMime?.trim()?.lowercase(Locale.ROOT).orEmpty()

    private fun shouldPreserveEncodedImage(
        mimeType: String,
        preserveAnimatedOrTransparent: Boolean,
    ): Boolean = mimeType == "image/gif" || mimeType == "image/webp" || (preserveAnimatedOrTransparent && mimeType == "image/png")

    private fun prepareCompressedPhotoFromUri(
        context: Context,
        uri: Uri,
        bounds: BitmapFactory.Options,
    ): AttachmentPrepResult<PreparedMediaAttachment> {
        val resolver = context.contentResolver
        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val rawBitmap =
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
        val result: AttachmentPrepResult<PreparedMediaAttachment> =
            if (rawBitmap == null) {
                AttachmentPrepResult.Failure("Unable to read selected image")
            } else {
                val orientation =
                    resolver.openInputStream(uri)?.use { stream ->
                        runCatching {
                            ExifInterface(stream).getAttributeInt(
                                ExifInterface.TAG_ORIENTATION,
                                ExifInterface.ORIENTATION_NORMAL,
                            )
                        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
                    } ?: ExifInterface.ORIENTATION_NORMAL

                val oriented = applyExifOrientation(rawBitmap, orientation)
                if (oriented !== rawBitmap) rawBitmap.recycle()

                val scaled = scaleDownBitmap(oriented, MAX_PHOTO_DIMENSION_PX)
                if (scaled !== oriented) oriented.recycle()

                val compressedBytes = compressWithinLimit(scaled)
                val width = scaled.width
                val height = scaled.height
                val thumbBase64 = encodeThumbnailBase64(scaled)
                scaled.recycle()

                if (compressedBytes == null) {
                    AttachmentPrepResult.Failure("Photo is too large even after compression (max 1.5 MB)")
                } else {
                    val originalName = queryDisplayName(context, uri)
                    val baseName =
                        ChatRichContentCodec
                            .sanitizeFileName(originalName.ifBlank { "photo_${System.currentTimeMillis()}.jpg" })
                            .substringBeforeLast('.')
                            .ifBlank { "photo" } + ".jpg"
                    val mediaId = UUID.randomUUID().toString()
                    val sha256 = ChatRichContentCodec.sha256Hex(compressedBytes)
                    val payload =
                        ChatRichPayload(
                            mediaId = mediaId,
                            fileName = baseName,
                            mimeType = "image/jpeg",
                            width = width,
                            height = height,
                            sizeBytes = compressedBytes.size.toLong(),
                            sha256 = sha256,
                            thumbnailBase64 = thumbBase64,
                        )
                    ChatMediaBitmapCache.warmFromBytes(mediaId, compressedBytes, ChatMediaBitmapCache.BUBBLE_MAX_DIM_PX)
                    ChatMediaBitmapCache.warmFromBytes(mediaId, compressedBytes, ChatMediaBitmapCache.THUMB_MAX_DIM_PX)
                    AttachmentPrepResult.Success(PreparedMediaAttachment(payload, compressedBytes))
                }
            }
        return result
    }

    private fun preparePreservedInlineImage(
        context: Context,
        uri: Uri,
        rawBytes: ByteArray,
        mimeType: String,
        width: Int,
        height: Int,
    ): AttachmentPrepResult<PreparedMediaAttachment> {
        val ext = extensionForImageMime(mimeType)
        val thumbSampleSize = calculateInSampleSize(width, height, THUMBNAIL_MAX_DIMENSION_PX)
        val thumbOpts = BitmapFactory.Options().apply { inSampleSize = thumbSampleSize }
        val thumbBitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, thumbOpts)
        val thumbBase64 = thumbBitmap?.let { encodeThumbnailBase64(it) }.orEmpty()
        thumbBitmap?.recycle()

        val originalName = queryDisplayName(context, uri)
        val defaultName =
            if (mimeType == "image/gif") {
                "gif_${System.currentTimeMillis()}.gif"
            } else {
                "sticker_${System.currentTimeMillis()}.$ext"
            }
        val baseName =
            ChatRichContentCodec
                .sanitizeFileName(originalName.ifBlank { defaultName })
                .substringBeforeLast('.')
                .ifBlank { defaultName.substringBeforeLast('.') } + ".$ext"
        val mediaId = UUID.randomUUID().toString()
        val sha256 = ChatRichContentCodec.sha256Hex(rawBytes)
        val payload =
            ChatRichPayload(
                mediaId = mediaId,
                fileName = baseName,
                mimeType = mimeType,
                width = width,
                height = height,
                sizeBytes = rawBytes.size.toLong(),
                sha256 = sha256,
                thumbnailBase64 = thumbBase64,
            )
        ChatMediaBitmapCache.warmFromBytes(mediaId, rawBytes, ChatMediaBitmapCache.BUBBLE_MAX_DIM_PX)
        ChatMediaBitmapCache.warmFromBytes(mediaId, rawBytes, ChatMediaBitmapCache.THUMB_MAX_DIM_PX)
        if (mimeType == "image/gif" || mimeType == "image/webp") {
            ChatMediaBitmapCache.warmAnimatedBytes(mediaId, rawBytes)
        }
        return AttachmentPrepResult.Success(PreparedMediaAttachment(payload, rawBytes))
    }

    private fun prepareOriginalPhotoFromUri(
        context: Context,
        uri: Uri,
        width: Int,
        height: Int,
        resolvedMime: String = "",
    ): AttachmentPrepResult<PreparedMediaAttachment> {
        val resolver = context.contentResolver
        val mediaId = UUID.randomUUID().toString()
        val saveResult =
            resolver.openInputStream(uri)?.use { input ->
                ChatMediaStore.saveEncryptedMediaFromStream(context, mediaId, input)
            }

        return when {
            saveResult == null -> AttachmentPrepResult.Failure("Unable to read original photo")
            saveResult.sizeExceeded -> AttachmentPrepResult.Failure("Image exceeds size limit")
            !saveResult.success -> AttachmentPrepResult.Failure("Original photo is empty or could not be saved")
            else -> {
                val thumbSampleSize = calculateInSampleSize(width, height, THUMBNAIL_MAX_DIMENSION_PX)
                val thumbOpts = BitmapFactory.Options().apply { inSampleSize = thumbSampleSize }
                val thumbBitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, thumbOpts) }
                val thumbBase64 = thumbBitmap?.let { encodeThumbnailBase64(it) }.orEmpty()
                thumbBitmap?.recycle()

                val effectiveMime =
                    resolvedMime.ifBlank {
                        resolver.getType(uri)?.trim()?.takeIf { it.isNotBlank() } ?: "image/jpeg"
                    }
                val ext = extensionForImageMime(effectiveMime)
                val originalName = queryDisplayName(context, uri)
                val baseName =
                    ChatRichContentCodec
                        .sanitizeFileName(originalName.ifBlank { "photo_hd_${System.currentTimeMillis()}.$ext" })
                        .substringBeforeLast('.')
                        .ifBlank { "photo_hd" } + ".$ext"
                val payload =
                    ChatRichPayload(
                        mediaId = mediaId,
                        fileName = baseName,
                        mimeType = effectiveMime,
                        width = width,
                        height = height,
                        sizeBytes = saveResult.sizeBytes,
                        sha256 = saveResult.sha256,
                        thumbnailBase64 = thumbBase64,
                    )
                AttachmentPrepResult.Success(
                    PreparedMediaAttachment(
                        payload = payload,
                        mediaBytes = ByteArray(0),
                        isStoredInMediaStore = true,
                    ),
                )
            }
        }
    }

    private fun extensionForImageMime(mimeType: String): String =
        when (mimeType.lowercase(Locale.ROOT)) {
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            "image/png" -> "png"
            else -> "jpg"
        }

    suspend fun prepareFileFromUri(
        context: Context,
        uri: Uri,
        onMetadataReady: ((fileName: String, totalBytes: Long) -> Unit)? = null,
        onProgress: ((copiedBytes: Long, totalBytes: Long) -> Unit)? = null,
    ): AttachmentPrepResult<PreparedMediaAttachment> =
        withContext(Dispatchers.IO) {
            val ctx = currentCoroutineContext()
            var savedMediaId: String? = null
            runCatching {
                ctx.ensureActive()
                val resolver = context.contentResolver
                val (displayName, reportedSize) = queryDisplayNameAndSize(context, uri)
                if (!ensureStorageSpaceAvailable(context, reportedSize)) {
                    return@withContext AttachmentPrepResult.Failure(
                        "Not enough free storage space for this file (${ChatRichContentFormatter.formatByteSize(reportedSize)})",
                    )
                }

                val safeName = ChatRichContentCodec.sanitizeFileName(displayName.ifBlank { "file.bin" })
                onMetadataReady?.invoke(safeName, reportedSize)
                ctx.ensureActive()
                val mimeType =
                    resolver.getType(uri)?.trim()?.takeIf { it.isNotBlank() }
                        ?: guessMimeTypeFromFileName(safeName)
                val mediaId = UUID.randomUUID().toString()

                if (reportedSize in 1L..ChatRichLimits.MAX_INLINE_TRANSFER_BYTES.toLong()) {
                    val bytes =
                        resolver.openInputStream(uri)?.use { input ->
                            readSmallAttachmentBytes(
                                input = input,
                                expectedBytes = reportedSize,
                                onProgress = onProgress,
                                isCancelled = { !ctx.isActive },
                            )
                        } ?: return@withContext AttachmentPrepResult.Failure("Unable to read selected file")
                    if (!ctx.isActive) {
                        throw CancellationException("File preparation cancelled")
                    }
                    if (bytes.isEmpty()) {
                        return@withContext AttachmentPrepResult.Failure("Selected file is empty")
                    }
                    onProgress?.invoke(bytes.size.toLong(), bytes.size.toLong())
                    ctx.ensureActive()
                    val pdfMeta =
                        if (isPdfMimeOrName(mimeType, safeName)) {
                            extractPdfPreviewFromBytes(context, bytes)
                        } else {
                            PdfAttachmentMetadata()
                        }
                    ctx.ensureActive()
                    val payload =
                        ChatRichPayload(
                            mediaId = mediaId,
                            fileName = safeName,
                            mimeType = mimeType,
                            width = pdfMeta.width,
                            height = pdfMeta.height,
                            sizeBytes = bytes.size.toLong(),
                            sha256 = ChatRichContentCodec.sha256Hex(bytes),
                            thumbnailBase64 = pdfMeta.thumbnailBase64,
                            pageCount = pdfMeta.pageCount,
                        )
                    return@withContext AttachmentPrepResult.Success(PreparedMediaAttachment(payload, bytes))
                }

                val saveResult =
                    resolver.openInputStream(uri)?.use { input ->
                        ChatMediaStore.saveEncryptedMediaFromStream(
                            context = context,
                            mediaId = mediaId,
                            inputStream = input,
                            expectedBytes = reportedSize,
                            onProgress = onProgress,
                            isCancelled = { !ctx.isActive },
                        )
                    } ?: return@withContext AttachmentPrepResult.Failure("Unable to read selected file")
                if (saveResult.cancelled || !ctx.isActive) {
                    ChatMediaStore.deleteMedia(context, mediaId)
                    throw CancellationException("File preparation cancelled")
                }
                if (saveResult.insufficientStorage) {
                    return@withContext AttachmentPrepResult.Failure("Not enough free storage space to save file")
                }
                if (saveResult.sizeExceeded) {
                    return@withContext AttachmentPrepResult.Failure("File exceeds size limit")
                }
                if (!saveResult.success) {
                    return@withContext AttachmentPrepResult.Failure("Selected file is empty or unreadable")
                }
                savedMediaId = mediaId

                val pdfMeta =
                    if (isPdfMimeOrName(mimeType, safeName) && isLikelyLocalUri(uri)) {
                        extractPdfPreviewFromUri(context, uri)
                    } else {
                        PdfAttachmentMetadata()
                    }
                ctx.ensureActive()
                val payload =
                    ChatRichPayload(
                        mediaId = mediaId,
                        fileName = safeName,
                        mimeType = mimeType,
                        width = pdfMeta.width,
                        height = pdfMeta.height,
                        sizeBytes = saveResult.sizeBytes,
                        sha256 = saveResult.sha256,
                        thumbnailBase64 = pdfMeta.thumbnailBase64,
                        pageCount = pdfMeta.pageCount,
                    )
                AttachmentPrepResult.Success(
                    PreparedMediaAttachment(
                        payload = payload,
                        mediaBytes = ByteArray(0),
                        isStoredInMediaStore = true,
                    ),
                )
            }.getOrElse { err ->
                if (err is CancellationException) {
                    savedMediaId?.let { ChatMediaStore.deleteMedia(context, it) }
                    throw err
                }
                val isPermErr = err is SecurityException
                AttachmentPrepResult.Failure(
                    reason =
                        if (isPermErr) {
                            "Permission denied while reading selected file"
                        } else {
                            err.message ?: "Failed to read file"
                        },
                    isPermissionError = isPermErr,
                )
            }
        }

    private fun readSmallAttachmentBytes(
        input: java.io.InputStream,
        expectedBytes: Long = 0L,
        onProgress: ((copiedBytes: Long, totalBytes: Long) -> Unit)? = null,
        isCancelled: (() -> Boolean)? = null,
    ): ByteArray? {
        val maxBytes = ChatRichLimits.MAX_INLINE_TRANSFER_BYTES.toLong()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        var lastEmitNs = 0L
        var aborted = isCancelled?.invoke() == true
        var read = if (aborted) -1 else input.read(buf)
        while (!aborted && read >= 0) {
            total += read
            if (total > maxBytes) {
                aborted = true
            } else {
                out.write(buf, 0, read)
                val now = System.nanoTime()
                if (onProgress != null && (lastEmitNs == 0L || (now - lastEmitNs) >= 60_000_000L)) {
                    lastEmitNs = now
                    onProgress(total, expectedBytes)
                }
                aborted = isCancelled?.invoke() == true
                if (!aborted) read = input.read(buf)
            }
        }
        return if (aborted) null else out.toByteArray()
    }

    private fun ensureStorageSpaceAvailable(
        context: Context,
        requiredBytes: Long,
    ): Boolean {
        if (requiredBytes <= 0L) return true
        val neededBytes = requiredBytes + ChatRichLimits.MIN_FREE_DISK_MARGIN_BYTES
        val usableBytes = context.filesDir.usableSpace
        val hasEnoughUsable = usableBytes == 0L || usableBytes >= neededBytes
        if (hasEnoughUsable) return true
        val allocated =
            runCatching {
                val storageManager = context.getSystemService(StorageManager::class.java) ?: return@runCatching false
                val volumeUuid = storageManager.getUuidForPath(context.filesDir)
                val allocatableBytes = storageManager.getAllocatableBytes(volumeUuid)
                if (allocatableBytes >= neededBytes) {
                    storageManager.allocateBytes(volumeUuid, neededBytes)
                    true
                } else {
                    false
                }
            }.getOrDefault(false)
        return allocated
    }

    private fun isLikelyLocalUri(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
        val authority = uri.authority?.lowercase(Locale.ROOT).orEmpty()
        return when (scheme) {
            "file", "android.resource" -> true
            "content" ->
                authority == "media" ||
                    authority == "com.android.externalstorage.documents" ||
                    authority == "com.android.providers.downloads.documents" ||
                    authority == "com.android.providers.media.documents"
            else -> false
        }
    }

    suspend fun prepareVideoFromUri(
        context: Context,
        uri: Uri,
        onMetadataReady: ((fileName: String, totalBytes: Long) -> Unit)? = null,
        onProgress: ((copiedBytes: Long, totalBytes: Long) -> Unit)? = null,
    ): AttachmentPrepResult<PreparedMediaAttachment> =
        withContext(Dispatchers.IO) {
            val ctx = currentCoroutineContext()
            var savedMediaId: String? = null
            runCatching {
                ctx.ensureActive()
                val resolver = context.contentResolver
                val (displayName, reportedSize) = queryDisplayNameAndSize(context, uri)
                if (!ensureStorageSpaceAvailable(context, reportedSize)) {
                    return@withContext AttachmentPrepResult.Failure(
                        "Not enough free storage space for this video (${ChatRichContentFormatter.formatByteSize(reportedSize)})",
                    )
                }

                val safeName =
                    ChatRichContentCodec.sanitizeFileName(
                        displayName.ifBlank { "video_${System.currentTimeMillis()}.mp4" },
                    )
                onMetadataReady?.invoke(safeName, reportedSize)
                ctx.ensureActive()
                val mimeType =
                    resolver.getType(uri)?.trim()?.takeIf { it.isNotBlank() } ?: "video/mp4"
                val mediaId = UUID.randomUUID().toString()

                val saveResult =
                    resolver.openInputStream(uri)?.use { input ->
                        ChatMediaStore.saveEncryptedMediaFromStream(
                            context = context,
                            mediaId = mediaId,
                            inputStream = input,
                            expectedBytes = reportedSize,
                            onProgress = onProgress,
                            isCancelled = { !ctx.isActive },
                        )
                    } ?: return@withContext AttachmentPrepResult.Failure("Unable to read selected video")
                if (saveResult.cancelled || !ctx.isActive) {
                    ChatMediaStore.deleteMedia(context, mediaId)
                    throw CancellationException("Video preparation cancelled")
                }
                if (saveResult.insufficientStorage) {
                    return@withContext AttachmentPrepResult.Failure("Not enough free storage space to save video")
                }
                if (saveResult.sizeExceeded) {
                    return@withContext AttachmentPrepResult.Failure("Video exceeds size limit")
                }
                if (!saveResult.success) {
                    return@withContext AttachmentPrepResult.Failure("Selected video is empty or unreadable")
                }
                savedMediaId = mediaId

                val videoMeta =
                    if (isLikelyLocalUri(uri)) {
                        extractVideoMetadata(context, uri)
                    } else {
                        VideoAttachmentMetadata()
                    }
                ctx.ensureActive()
                val payload =
                    ChatRichPayload(
                        mediaId = mediaId,
                        fileName = safeName,
                        mimeType = mimeType,
                        width = videoMeta.width,
                        height = videoMeta.height,
                        durationMs = videoMeta.durationMs,
                        sizeBytes = saveResult.sizeBytes,
                        sha256 = saveResult.sha256,
                        thumbnailBase64 = videoMeta.thumbnailBase64,
                    )
                AttachmentPrepResult.Success(
                    PreparedMediaAttachment(
                        payload = payload,
                        mediaBytes = ByteArray(0),
                        isStoredInMediaStore = true,
                    ),
                )
            }.getOrElse { err ->
                if (err is CancellationException) {
                    savedMediaId?.let { ChatMediaStore.deleteMedia(context, it) }
                    throw err
                }
                val isPermErr = err is SecurityException
                AttachmentPrepResult.Failure(
                    reason =
                        if (isPermErr) {
                            "Permission denied while reading selected video"
                        } else {
                            err.message ?: "Failed to read video"
                        },
                    isPermissionError = isPermErr,
                )
            }
        }

    private inline fun <T> withTempPdfRenderer(
        context: Context,
        prefix: String,
        bytes: ByteArray,
        block: (PdfRenderer) -> T?,
    ): T? {
        if (bytes.isEmpty()) return null
        val tempFile = File(context.cacheDir, "$prefix${UUID.randomUUID()}.pdf")
        return try {
            tempFile.writeBytes(bytes)
            ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use(block)
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    private data class VideoAttachmentMetadata(
        val durationMs: Long = 0L,
        val width: Int = 0,
        val height: Int = 0,
        val thumbnailBase64: String = "",
    )

    private fun extractVideoMetadata(
        context: Context,
        uri: Uri,
    ): VideoAttachmentMetadata =
        runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val durationMs =
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull()
                        ?.coerceAtLeast(0L)
                        ?: 0L
                val frame =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        retriever.getScaledFrameAtTime(
                            0L,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            THUMBNAIL_MAX_DIMENSION_PX,
                            THUMBNAIL_MAX_DIMENSION_PX,
                        ) ?: retriever.getFrameAtTime()
                    } else {
                        retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            ?: retriever.getFrameAtTime()
                    }
                if (frame != null) {
                    val thumbB64 = encodeThumbnailBase64(frame)
                    val w = frame.width
                    val h = frame.height
                    frame.recycle()
                    VideoAttachmentMetadata(
                        durationMs = durationMs,
                        width = w,
                        height = h,
                        thumbnailBase64 = thumbB64,
                    )
                } else {
                    VideoAttachmentMetadata(durationMs = durationMs)
                }
            } finally {
                runCatching { retriever.release() }
            }
        }.getOrDefault(VideoAttachmentMetadata())

    private fun extractPdfPreviewFromUri(
        context: Context,
        uri: Uri,
    ): PdfAttachmentMetadata =
        runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                PdfRenderer(pfd).use(::extractPdfMetadata)
            }
        }.getOrNull() ?: PdfAttachmentMetadata()

    private fun extractPdfMetadata(renderer: PdfRenderer): PdfAttachmentMetadata? {
        val totalPages = renderer.pageCount
        if (totalPages <= 0) return null
        return renderer.openPage(0).use { page ->
            val bitmap = renderPdfPageToBitmap(page, PDF_THUMBNAIL_MAX_WIDTH_PX)
            val thumbB64 = encodeThumbnailBase64(bitmap)
            val w = bitmap.width
            val h = bitmap.height
            bitmap.recycle()
            PdfAttachmentMetadata(
                pageCount = totalPages,
                thumbnailBase64 = thumbB64,
                width = w,
                height = h,
            )
        }
    }

    fun extractPdfPreviewFromBytes(
        context: Context,
        bytes: ByteArray,
    ): PdfAttachmentMetadata =
        withTempPdfRenderer(context, "pdf_thumb_", bytes, ::extractPdfMetadata)
            ?: PdfAttachmentMetadata()

    private val pdfRenderMutex = Mutex()

    suspend fun renderPdfFirstPageBitmap(
        context: Context,
        mediaId: String,
        targetWidthPx: Int = PDF_THUMBNAIL_MAX_WIDTH_PX,
    ): Bitmap? {
        if (mediaId.isBlank()) return null
        return withContext(Dispatchers.IO) {
            pdfRenderMutex.withLock {
                val tempFile = File(context.cacheDir, "pdf_page_${UUID.randomUUID()}.pdf")
                try {
                    if (!ChatMediaStore.decryptToFile(context, mediaId, tempFile)) {
                        return@withLock null
                    }
                    ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                        PdfRenderer(pfd).use { renderer ->
                            if (renderer.pageCount <= 0) {
                                null
                            } else {
                                renderer.openPage(0).use { page ->
                                    renderPdfPageToBitmap(page, targetWidthPx)
                                }
                            }
                        }
                    }
                } catch (_: Throwable) {
                    null
                } finally {
                    runCatching { tempFile.delete() }
                }
            }
        }
    }

    fun openPdfViewerSession(
        context: Context,
        mediaId: String,
    ): ChatPdfViewerSession? {
        val tempFile = File(context.cacheDir, "pdf_view_${UUID.randomUUID()}.pdf")
        return try {
            if (!ChatMediaStore.decryptToFile(context, mediaId, tempFile)) {
                runCatching { tempFile.delete() }
                return null
            }
            val pfd = ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer =
                runCatching { PdfRenderer(pfd) }
                    .onFailure { runCatching { pfd.close() } }
                    .getOrThrow()
            ChatPdfViewerSession(pfd = pfd, renderer = renderer, tempFile = tempFile)
        } catch (_: Throwable) {
            runCatching { tempFile.delete() }
            null
        }
    }

    fun renderPdfPageFromBytes(
        context: Context,
        bytes: ByteArray,
        pageIndex: Int,
        targetWidthPx: Int = 1080,
    ): Pair<Bitmap, Int>? {
        if (bytes.isEmpty() || pageIndex < 0) return null
        return withTempPdfRenderer(context, "pdf_page_", bytes) { renderer ->
            val count = renderer.pageCount
            if (pageIndex >= count) {
                null
            } else {
                renderer.openPage(pageIndex).use { page ->
                    renderPdfPageToBitmap(page, targetWidthPx) to count
                }
            }
        }
    }

    fun renderPdfPageToBitmap(
        page: PdfRenderer.Page,
        targetWidthPx: Int,
    ): Bitmap {
        val safePageW = page.width.coerceAtLeast(1)
        val safePageH = page.height.coerceAtLeast(1)
        val width = targetWidthPx.coerceIn(120, 1600)
        val height = ((safePageH.toFloat() / safePageW.toFloat()) * width).toInt().coerceIn(120, 2400)
        val bitmap = createBitmap(width, height)
        Canvas(bitmap).drawColor(Color.WHITE)
        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
        return bitmap
    }

    fun extractPickedContactResult(
        context: Context,
        contactUri: Uri,
    ): AttachmentPrepResult<ChatRichPayload> =
        runCatching {
            val resolver = context.contentResolver
            var displayName = ""
            val phones = mutableListOf<ChatContactField>()
            val emails = mutableListOf<ChatContactField>()

            resolver.query(contactUri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    displayName = extractCursorString(cursor, ContactsContract.Contacts.DISPLAY_NAME)
                    extractDirectPhoneField(context, cursor)?.let(phones::add)
                    val email = extractCursorString(cursor, ContactsContract.CommonDataKinds.Email.ADDRESS)
                    if (email.isNotBlank()) {
                        emails += ChatContactField(label = "Email", value = email)
                    }
                }
            }

            var org = ""
            if (phones.isEmpty() &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
                PackageManager.PERMISSION_GRANTED
            ) {
                val enriched = enrichContactFromDirectory(context, contactUri, displayName, phones, emails)
                displayName = enriched.first
                org = enriched.second
            }

            if (displayName.isBlank() && phones.isEmpty() && emails.isEmpty()) {
                AttachmentPrepResult.Failure("Unable to read selected contact")
            } else {
                AttachmentPrepResult.Success(
                    ChatRichPayload(
                        displayName = displayName.ifBlank { phones.firstOrNull()?.value ?: "Contact" },
                        phones = phones,
                        emails = emails,
                        organization = org,
                    ),
                )
            }
        }.getOrElse { err ->
            val isPermErr = err is SecurityException
            AttachmentPrepResult.Failure(
                reason =
                    if (isPermErr) {
                        "Contacts permission denied while reading selected contact"
                    } else {
                        err.message ?: "Unable to read selected contact"
                    },
                isPermissionError = isPermErr,
            )
        }

    private fun extractCursorString(
        cursor: android.database.Cursor,
        columnName: String,
    ): String {
        val idx = cursor.getColumnIndex(columnName)
        return if (idx >= 0) cursor.getString(idx).orEmpty().trim() else ""
    }

    private fun extractDirectPhoneField(
        context: Context,
        cursor: android.database.Cursor,
    ): ChatContactField? {
        val number = extractCursorString(cursor, ContactsContract.CommonDataKinds.Phone.NUMBER)
        if (number.isBlank()) return null
        val typeIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE)
        val labelIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.LABEL)
        val label =
            if (typeIdx >= 0) {
                val type = cursor.getInt(typeIdx)
                val custom = if (labelIdx >= 0) cursor.getString(labelIdx) else null
                ContactsContract.CommonDataKinds.Phone
                    .getTypeLabel(context.resources, type, custom)
                    .toString()
            } else {
                "Mobile"
            }
        return ChatContactField(label = label, value = number)
    }

    private fun enrichContactFromDirectory(
        context: Context,
        contactUri: Uri,
        initialDisplayName: String,
        phones: MutableList<ChatContactField>,
        emails: MutableList<ChatContactField>,
    ): Pair<String, String> {
        val resolver = context.contentResolver
        var displayName = initialDisplayName
        val contactId =
            resolver.query(
                contactUri,
                arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    if (displayName.isBlank()) displayName = c.getString(1).orEmpty().trim()
                    c.getString(0).orEmpty()
                } else {
                    ""
                }
            }.orEmpty()
        if (contactId.isBlank()) return displayName to ""

        resolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.TYPE,
                ContactsContract.CommonDataKinds.Phone.LABEL,
            ),
            "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
            arrayOf(contactId),
            null,
        )?.use { pc ->
            while (pc.moveToNext()) {
                val num = pc.getString(0).orEmpty().trim()
                if (num.isNotBlank() && phones.none { it.value == num }) {
                    val label =
                        ContactsContract.CommonDataKinds.Phone
                            .getTypeLabel(context.resources, pc.getInt(1), pc.getString(2))
                            .toString()
                    phones += ChatContactField(label = label, value = num)
                }
            }
        }
        resolver.query(
            ContactsContract.CommonDataKinds.Email.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Email.ADDRESS),
            "${ContactsContract.CommonDataKinds.Email.CONTACT_ID} = ?",
            arrayOf(contactId),
            null,
        )?.use { ec ->
            while (ec.moveToNext()) {
                val addr = ec.getString(0).orEmpty().trim()
                if (addr.isNotBlank() && emails.none { it.value == addr }) {
                    emails += ChatContactField(label = "Email", value = addr)
                }
            }
        }
        val org =
            resolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Organization.COMPANY),
                "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                arrayOf(contactId, ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE),
                null,
            )?.use { oc ->
                if (oc.moveToFirst()) oc.getString(0).orEmpty().trim() else ""
            }.orEmpty()
        return displayName to org
    }

    fun hasLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun acquireCurrentLocation(context: Context): AttachmentPrepResult<ChatRichPayload> =
        withContext(Dispatchers.IO) {
            if (!hasLocationPermission(context)) {
                return@withContext AttachmentPrepResult.Failure("Location permission is required")
            }
            val lm =
                context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                    ?: return@withContext AttachmentPrepResult.Failure("LocationManager unavailable")

            val providers =
                buildList {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        lm.isProviderEnabled(LocationManager.FUSED_PROVIDER)
                    ) {
                        add(LocationManager.FUSED_PROVIDER)
                    }
                    if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                        add(LocationManager.GPS_PROVIDER)
                    }
                    if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                        add(LocationManager.NETWORK_PROVIDER)
                    }
                }

            var bestFix: Location? = null
            if (providers.isNotEmpty()) {
                bestFix =
                    withTimeoutOrNull(LOCATION_FIX_TIMEOUT_MS.milliseconds) {
                        requestFreshLocation(lm, providers.first())
                    }
            }
            if (bestFix == null) {
                bestFix =
                    listOf(
                        LocationManager.GPS_PROVIDER,
                        LocationManager.NETWORK_PROVIDER,
                        LocationManager.PASSIVE_PROVIDER,
                    ).firstNotNullOfOrNull { provider ->
                        runCatching { lm.getLastKnownLocation(provider) }.getOrNull()
                    }
            }
            val fix =
                bestFix
                    ?: return@withContext AttachmentPrepResult.Failure(
                        "Unable to acquire location fix. Check GPS / Location services or enter coordinates manually.",
                    )

            val addressLine = reverseGeocodeAddress(context, fix.latitude, fix.longitude)
            AttachmentPrepResult.Success(
                ChatRichPayload(
                    latitude = fix.latitude,
                    longitude = fix.longitude,
                    accuracyMeters = if (fix.hasAccuracy()) fix.accuracy else 0f,
                    label = addressLine.substringBefore(',').trim().ifBlank { "Shared Location" },
                    address = addressLine,
                ),
            )
        }

    @SuppressLint("MissingPermission")
    private suspend fun requestFreshLocation(
        lm: LocationManager,
        provider: String,
    ): Location? =
        suspendCancellableCoroutine { cont ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val signal = CancellationSignal()
                val executor = Executors.newSingleThreadExecutor()
                cont.invokeOnCancellation {
                    signal.cancel()
                    executor.shutdown()
                }
                runCatching {
                    lm.getCurrentLocation(provider, signal, executor) { loc ->
                        executor.shutdown()
                        if (cont.isActive) cont.resume(loc)
                    }
                }.onFailure {
                    executor.shutdown()
                    if (cont.isActive) cont.resume(null)
                }
            } else {
                val listener =
                    object : LocationListener {
                        override fun onLocationChanged(location: Location) {
                            lm.removeUpdates(this)
                            if (cont.isActive) cont.resume(location)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onStatusChanged(
                            provider: String?,
                            status: Int,
                            extras: android.os.Bundle?,
                        ) {}

                        override fun onProviderEnabled(provider: String) {}

                        override fun onProviderDisabled(provider: String) {}
                    }
                cont.invokeOnCancellation { runCatching { lm.removeUpdates(listener) } }
                runCatching {
                    @Suppress("DEPRECATION")
                    lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }

    private suspend fun reverseGeocodeAddress(
        context: Context,
        lat: Double,
        lng: Double,
    ): String =
        withTimeoutOrNull(GEOCODE_TIMEOUT_MS.milliseconds) {
            runCatching {
                @Suppress("DEPRECATION")
                val addresses = Geocoder(context, Locale.getDefault()).getFromLocation(lat, lng, 1)
                addresses?.firstOrNull()?.getAddressLine(0).orEmpty().trim()
            }.getOrDefault("")
        }.orEmpty()

    fun createCameraOutputUri(
        context: Context,
        isVideo: Boolean = false,
    ): Pair<Uri, File>? =
        runCatching {
            val dir = File(context.cacheDir, "chat_share/camera").apply { if (!exists()) mkdirs() }
            val ext = if (isVideo) "mp4" else "jpg"
            val file = File(dir, "capture_${System.currentTimeMillis()}.$ext")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            uri to file
        }.getOrNull()

    fun resolveEffectiveMimeType(
        fileName: String,
        mimeType: String,
    ): String {
        if (fileName.endsWith(".apk", ignoreCase = true)) {
            return APK_MIME_TYPE
        }
        val cleanMime = mimeType.trim()
        val hasExplicitMime =
            cleanMime.isNotBlank() &&
                !cleanMime.equals("application/octet-stream", ignoreCase = true) &&
                cleanMime != "*/*"
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val extMime =
            if (ext.isNotBlank()) {
                EXTENSION_MIME_FALLBACKS[ext]
                    ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            } else {
                null
            }
        return when {
            hasExplicitMime -> cleanMime
            !extMime.isNullOrBlank() -> extMime
            cleanMime.isNotBlank() -> cleanMime
            else -> "*/*"
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean =
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(true)

    fun openUnknownAppInstallSettings(context: Context) {
        val intent =
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, "Unable to open Install Unknown Apps settings", Toast.LENGTH_SHORT).show()
        }
    }

    fun openExportedFileWithSystemViewer(
        context: Context,
        exported: File,
        fileName: String,
        mimeType: String,
    ) {
        val uri =
            runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", exported)
            }.getOrNull()
        if (uri == null) {
            Toast.makeText(context, "Unable to open file provider URI", Toast.LENGTH_SHORT).show()
            return
        }
        val displayName = fileName.ifBlank { exported.name }.ifBlank { "Attachment" }
        val effectiveMime = resolveEffectiveMimeType(displayName, mimeType)

        if (effectiveMime.equals(APK_MIME_TYPE, ignoreCase = true)) {
            openApkInstaller(context, uri, displayName)
            return
        }

        val viewIntent = buildViewIntent(uri, effectiveMime)
        val specificHandlers = queryViewHandlers(context, viewIntent)
        val targetIntent =
            if (specificHandlers.isEmpty() && effectiveMime != "*/*") {
                val wildcardIntent = buildViewIntent(uri, "*/*")
                if (queryViewHandlers(context, wildcardIntent).isNotEmpty()) {
                    wildcardIntent
                } else {
                    viewIntent
                }
            } else {
                viewIntent
            }

        val chooser =
            Intent.createChooser(targetIntent, "Open $displayName ($effectiveMime)").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        runCatching { context.startActivity(chooser) }.onFailure {
            runCatching { context.startActivity(targetIntent) }.onFailure {
                Toast.makeText(
                    context,
                    "No app installed to open $displayName ($effectiveMime)",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    private fun buildViewIntent(
        uri: Uri,
        mimeType: String,
    ): Intent =
        Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    private fun queryViewHandlers(
        context: Context,
        intent: Intent,
    ) = runCatching {
        context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
    }.getOrDefault(emptyList())

    @Suppress("DEPRECATION")
    private fun openApkInstaller(
        context: Context,
        uri: Uri,
        displayName: String,
    ) {
        val viewApkIntent = buildViewIntent(uri, APK_MIME_TYPE)
        if (runCatching { context.startActivity(viewApkIntent) }.isSuccess) {
            return
        }
        val legacyInstallIntent =
            Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                data = uri
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        if (runCatching { context.startActivity(legacyInstallIntent) }.isSuccess) {
            return
        }
        if (!canRequestPackageInstalls(context)) {
            Toast.makeText(
                context,
                "Allow installing unknown apps for ZopHop, then tap Install APK again",
                Toast.LENGTH_LONG,
            ).show()
            openUnknownAppInstallSettings(context)
        } else {
            Toast.makeText(context, "Unable to launch package installer for $displayName", Toast.LENGTH_SHORT).show()
        }
    }

    fun openFileWithSystemViewer(
        context: Context,
        mediaId: String,
        fileName: String,
        mimeType: String,
    ) {
        val exported = ChatMediaStore.exportDecryptedToShareCache(context, mediaId, fileName)
        if (exported == null) {
            Toast.makeText(context, "Attachment unavailable on device", Toast.LENGTH_SHORT).show()
            return
        }
        openExportedFileWithSystemViewer(context, exported, fileName, mimeType)
    }

    fun shareMediaFile(
        context: Context,
        mediaId: String,
        fileName: String,
        mimeType: String,
    ) {
        val exported = ChatMediaStore.exportDecryptedToShareCache(context, mediaId, fileName)
        if (exported == null) {
            Toast.makeText(context, "Attachment unavailable on device", Toast.LENGTH_SHORT).show()
            return
        }
        shareExportedFile(context, exported, fileName, mimeType)
    }

    fun shareExportedFile(
        context: Context,
        exported: File,
        fileName: String,
        mimeType: String,
    ) {
        val uri =
            runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", exported)
            }.getOrNull() ?: return
        val displayName = fileName.ifBlank { exported.name }.ifBlank { "Attachment" }
        val effectiveMime = resolveEffectiveMimeType(displayName, mimeType)
        val shareIntent =
            Intent(Intent.ACTION_SEND).apply {
                type = effectiveMime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        val chooser =
            Intent.createChooser(shareIntent, "Share $displayName").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        runCatching { context.startActivity(chooser) }
    }

    suspend fun saveMediaToDownloadsResult(
        context: Context,
        mediaId: String,
        fileName: String,
        mimeType: String,
    ): SaveMediaResult =
        withContext(Dispatchers.IO) {
            if (!ChatMediaStore.hasMedia(context, mediaId)) {
                return@withContext SaveMediaResult.Failed("Media file is unavailable")
            }
            val safeName = ChatRichContentCodec.sanitizeFileName(fileName)
            val resolvedMime = mimeType.ifBlank { guessMimeTypeFromFileName(safeName) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveMediaToDownloadsQPlus(context, mediaId, safeName, resolvedMime)
            } else {
                saveMediaToDownloadsLegacy(context, mediaId, safeName)
            }
        }

    private fun saveMediaToDownloadsQPlus(
        context: Context,
        mediaId: String,
        safeName: String,
        resolvedMime: String,
    ): SaveMediaResult =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            SaveMediaResult.Failed("Unsupported SDK")
        } else {
            runCatching {
                val values =
                    ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                        put(MediaStore.Downloads.MIME_TYPE, resolvedMime)
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/ZopHop")
                        put(MediaStore.Downloads.IS_PENDING, 1)
                    }
                val resolver = context.contentResolver
                val destUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (destUri == null) {
                    SaveMediaResult.Failed("Unable to create Downloads entry")
                } else {
                    runCatching {
                        val decrypted =
                            resolver.openOutputStream(destUri)?.use { out ->
                                ChatMediaStore.decryptToStream(context, mediaId, out)
                            } == true
                        if (!decrypted) {
                            runCatching { resolver.delete(destUri, null, null) }
                            SaveMediaResult.Failed("Media file is unavailable")
                        } else {
                            values.clear()
                            values.put(MediaStore.Downloads.IS_PENDING, 0)
                            resolver.update(destUri, values, null, null)
                            SaveMediaResult.Saved
                        }
                    }.getOrElse { err ->
                        runCatching { resolver.delete(destUri, null, null) }
                        if (err is SecurityException) {
                            SaveMediaResult.PermissionDenied("Storage permission is required to save to Downloads")
                        } else {
                            SaveMediaResult.Failed(err.message ?: "Unable to save file")
                        }
                    }
                }
            }.getOrElse { err ->
                if (err is SecurityException) {
                    SaveMediaResult.PermissionDenied("Storage permission is required to save to Downloads")
                } else {
                    SaveMediaResult.Failed(err.message ?: "Unable to save file")
                }
            }
        }

    private fun saveMediaToDownloadsLegacy(
        context: Context,
        mediaId: String,
        safeName: String,
    ): SaveMediaResult {
        val hasWritePerm =
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        if (!hasWritePerm) {
            return SaveMediaResult.PermissionDenied(
                "Storage permission is required to save files to Downloads",
            )
        }
        @Suppress("DEPRECATION")
        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val targetDir = File(downloadsDir, "ZopHop").apply { if (!exists()) mkdirs() }
        val destFile = File(targetDir, safeName)
        return runCatching {
            if (ChatMediaStore.decryptToFile(context, mediaId, destFile)) {
                SaveMediaResult.Saved
            } else {
                SaveMediaResult.Failed("Media file is unavailable")
            }
        }.getOrElse { err ->
            if (err is SecurityException) {
                SaveMediaResult.PermissionDenied("Storage permission is required to save to Downloads")
            } else {
                SaveMediaResult.Failed(err.message ?: "Unable to save file")
            }
        }
    }

    fun openLocationInMaps(
        context: Context,
        payload: ChatRichPayload,
    ) {
        val label = payload.label.ifBlank { payload.address }.ifBlank { "Shared Location" }
        val geoUri =
            "geo:${payload.latitude},${payload.longitude}?q=${payload.latitude},${payload.longitude}(${Uri.encode(label)})"
                .toUri()
        val geoIntent = Intent(Intent.ACTION_VIEW, geoUri).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        val opened = runCatching { context.startActivity(geoIntent) }.isSuccess
        if (!opened) {
            val osmUrl =
                "https://www.openstreetmap.org/?mlat=${payload.latitude}&mlon=${payload.longitude}#map=16/${payload.latitude}/${payload.longitude}"
                    .toUri()
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, osmUrl).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) })
            }.onFailure {
                Toast.makeText(context, "No maps app installed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun saveContactToPhone(
        context: Context,
        payload: ChatRichPayload,
    ) {
        val intent =
            Intent(ContactsContract.Intents.Insert.ACTION).apply {
                type = ContactsContract.RawContacts.CONTENT_TYPE
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (payload.displayName.isNotBlank()) {
                    putExtra(ContactsContract.Intents.Insert.NAME, payload.displayName)
                }
                if (payload.organization.isNotBlank()) {
                    putExtra(ContactsContract.Intents.Insert.COMPANY, payload.organization)
                }
                payload.phones.getOrNull(0)?.let { p ->
                    putExtra(ContactsContract.Intents.Insert.PHONE, p.value)
                    if (p.label.isNotBlank()) {
                        putExtra(ContactsContract.Intents.Insert.PHONE_TYPE, p.label)
                    }
                }
                payload.phones.getOrNull(1)?.let { p ->
                    putExtra(ContactsContract.Intents.Insert.SECONDARY_PHONE, p.value)
                }
                payload.emails.getOrNull(0)?.let { e ->
                    putExtra(ContactsContract.Intents.Insert.EMAIL, e.value)
                }
                payload.emails.getOrNull(1)?.let { e ->
                    putExtra(ContactsContract.Intents.Insert.SECONDARY_EMAIL, e.value)
                }
            }
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, "No contacts app available", Toast.LENGTH_SHORT).show()
        }
    }

    private fun calculateInSampleSize(
        width: Int,
        height: Int,
        maxDimensionPx: Int = MAX_PHOTO_DIMENSION_PX,
    ): Int {
        var sample = 1
        var w = width
        var h = height
        while (w > maxDimensionPx * 2 || h > maxDimensionPx * 2) {
            sample *= 2
            w /= 2
            h /= 2
        }
        return sample.coerceAtLeast(1)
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
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun scaleDownBitmap(
        bitmap: Bitmap,
        maxDimension: Int,
    ): Bitmap {
        val maxSide = maxOf(bitmap.width, bitmap.height)
        if (maxSide <= maxDimension) return bitmap
        val ratio = maxDimension.toFloat() / maxSide.toFloat()
        val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return bitmap.scale(targetW, targetH)
    }

    private fun compressWithinLimit(bitmap: Bitmap): ByteArray? {
        for (quality in PHOTO_QUALITIES) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            val bytes = out.toByteArray()
            if (bytes.size <= ChatRichLimits.MAX_IN_MEMORY_ATTACHMENT_BYTES) return bytes
        }
        return null
    }

    private fun encodeThumbnailBase64(bitmap: Bitmap): String {
        val thumb = scaleDownBitmap(bitmap, THUMBNAIL_MAX_DIMENSION_PX)
        try {
            for (quality in intArrayOf(THUMBNAIL_JPEG_QUALITY, THUMBNAIL_FALLBACK_JPEG_QUALITY)) {
                val out = ByteArrayOutputStream()
                thumb.compress(Bitmap.CompressFormat.JPEG, quality, out)
                val bytes = out.toByteArray()
                if (bytes.size <= ChatRichLimits.MAX_THUMBNAIL_BYTES) {
                    return Base64.getEncoder().encodeToString(bytes)
                }
            }
            return ""
        } finally {
            if (thumb !== bitmap) thumb.recycle()
        }
    }

    private fun queryDisplayName(
        context: Context,
        uri: Uri,
    ): String = queryDisplayNameAndSize(context, uri).first

    private fun queryDisplayNameAndSize(
        context: Context,
        uri: Uri,
    ): Pair<String, Long> {
        var name = ""
        var size = -1L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) name = cursor.getString(nameIdx).orEmpty()
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
        }
        if (name.isBlank()) {
            name = uri.lastPathSegment.orEmpty().substringAfterLast('/')
        }
        return name to size
    }

    private fun guessMimeTypeFromFileName(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return EXTENSION_MIME_FALLBACKS[ext]
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }
}

object ChatMediaBitmapCache {
    const val THUMB_MAX_DIM_PX = 512
    const val BUBBLE_MAX_DIM_PX = 960
    const val VIEWER_MAX_DIM_PX = 2048
    private const val CACHE_SIZE_KB = 32 * 1024
    private const val BYTES_PER_PIXEL = 4

    private val nonAnimatedMediaIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val undecodableBitmapKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private val cache =
        object : LruCache<String, ImageBitmap>(CACHE_SIZE_KB) {
            override fun sizeOf(
                key: String,
                value: ImageBitmap,
            ): Int = ((value.width.toLong() * value.height.toLong() * BYTES_PER_PIXEL) / 1024L).toInt().coerceAtLeast(1)
        }

    private val animatedBytesCache =
        object : LruCache<String, ByteArray>(8 * 1024) {
            override fun sizeOf(
                key: String,
                value: ByteArray,
            ): Int = (value.size / 1024).coerceAtLeast(1)
        }

    fun warmAnimatedBytes(
        mediaId: String,
        bytes: ByteArray,
    ) {
        if (mediaId.isBlank() || bytes.isEmpty()) return
        if (bytes.size > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES) return
        synchronized(animatedBytesCache) {
            animatedBytesCache.put(mediaId, bytes)
        }
    }

    fun isAnimatedCandidate(payload: ChatRichPayload): Boolean {
        val mime = payload.mimeType.lowercase(Locale.ROOT)
        return mime == "image/gif" ||
            mime == "image/webp" ||
            payload.fileName.endsWith(".gif", ignoreCase = true) ||
            payload.fileName.endsWith(".webp", ignoreCase = true)
    }

    fun loadAnimatedDrawable(
        context: Context,
        payload: ChatRichPayload,
    ): Drawable? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        if (payload.mediaId.isBlank() || !isAnimatedCandidate(payload)) return null
        if (nonAnimatedMediaIds.contains(payload.mediaId)) return null

        val cachedBytes = synchronized(animatedBytesCache) { animatedBytesCache.get(payload.mediaId) }
        val inlineBytes =
            cachedBytes
                ?: if (payload.sizeBytes in 1L..ChatRichLimits.MAX_INLINE_TRANSFER_BYTES.toLong()) {
                    ChatMediaStore.readDecryptedMedia(context, payload.mediaId)?.also {
                        warmAnimatedBytes(payload.mediaId, it)
                    }
                } else {
                    null
                }
        if (inlineBytes != null) {
            val decoded =
                runCatching {
                    val source = ImageDecoder.createSource(ByteBuffer.wrap(inlineBytes))
                    ImageDecoder.decodeDrawable(source)
                }.getOrNull()
            return if (decoded is AnimatedImageDrawable) {
                decoded
            } else {
                nonAnimatedMediaIds.add(payload.mediaId)
                null
            }
        }

        val tempFile = File(context.cacheDir, "anim_dec_${UUID.randomUUID()}.img")
        return try {
            if (!ChatMediaStore.decryptToFile(context, payload.mediaId, tempFile)) {
                null
            } else {
                val decoded =
                    runCatching {
                        val source = ImageDecoder.createSource(tempFile)
                        ImageDecoder.decodeDrawable(source)
                    }.getOrNull()
                if (decoded is AnimatedImageDrawable) {
                    decoded
                } else {
                    nonAnimatedMediaIds.add(payload.mediaId)
                    null
                }
            }
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    fun getCached(
        mediaId: String,
        maxDimensionPx: Int,
    ): ImageBitmap? {
        if (mediaId.isBlank()) return null
        val cacheKey = "$mediaId@$maxDimensionPx"
        return synchronized(cache) { cache.get(cacheKey) }
    }

    fun isKnownUndecodable(
        mediaId: String,
        maxDimensionPx: Int,
    ): Boolean = mediaId.isNotBlank() && undecodableBitmapKeys.contains("$mediaId@$maxDimensionPx")

    fun cacheBitmap(
        mediaId: String,
        maxDimensionPx: Int,
        bitmap: ImageBitmap,
    ) {
        if (mediaId.isBlank()) return
        val cacheKey = "$mediaId@$maxDimensionPx"
        undecodableBitmapKeys.remove(cacheKey)
        synchronized(cache) {
            cache.put(cacheKey, bitmap)
        }
    }

    fun warmFromBytes(
        mediaId: String,
        bytes: ByteArray,
        maxDimensionPx: Int,
    ): ImageBitmap? {
        if (mediaId.isBlank() || bytes.isEmpty()) return null
        return getCached(mediaId, maxDimensionPx)
            ?: decodeSampledBitmap(bytes, maxDimensionPx)?.also { decoded ->
                cacheBitmap(mediaId, maxDimensionPx, decoded)
            }
    }

    fun loadPayloadBitmap(
        context: Context,
        payload: ChatRichPayload,
        maxDimensionPx: Int,
    ): ImageBitmap? =
        getCached(payload.mediaId, maxDimensionPx)
            ?: if (isKnownUndecodable(payload.mediaId, maxDimensionPx)) {
                null
            } else {
                val isSvg = ChatAttachmentHelper.isSvgAttachment(payload.mimeType, payload.fileName)
                val isImagePayload =
                    !isSvg && (payload.mimeType.isBlank() || payload.mimeType.startsWith("image/", ignoreCase = true))
                val isVideoPayload = ChatAttachmentHelper.isVideoAttachment(payload)
                val storeBitmap =
                    when {
                        payload.mediaId.isBlank() -> null
                        isImagePayload -> decodeImageFromStore(context, payload, maxDimensionPx)
                        isVideoPayload -> decodeVideoThumbnailFromStore(context, payload, maxDimensionPx)
                        else -> null
                    }?.also { cacheBitmap(payload.mediaId, maxDimensionPx, it) }
                val resolved =
                    storeBitmap ?: payload.thumbnailBase64
                        .takeIf { it.isNotBlank() }
                        ?.let { decodeThumbnailBase64(it, maxDimensionPx) }
                val isTransferSettled =
                    payload.transferStatus.isBlank() ||
                        payload.transferStatus.equals("COMPLETED", ignoreCase = true)
                if (resolved == null && payload.mediaId.isNotBlank() && isTransferSettled) {
                    undecodableBitmapKeys.add("${payload.mediaId}@$maxDimensionPx")
                }
                resolved
            }

    private fun decodeThumbnailBase64(
        base64: String,
        maxDimensionPx: Int,
    ): ImageBitmap? {
        val thumbBytes = runCatching { Base64.getDecoder().decode(base64) }.getOrNull() ?: return null
        return decodeSampledBitmap(thumbBytes, maxDimensionPx)
    }

    private fun decodeVideoThumbnailFromStore(
        context: Context,
        payload: ChatRichPayload,
        maxDimensionPx: Int,
    ): ImageBitmap? {
        val streamSource = ZMedia2MediaDataSource.open(context, payload.mediaId)
        return if (streamSource != null) {
            try {
                extractFrameWithRetriever(maxDimensionPx) { retriever ->
                    retriever.setDataSource(streamSource)
                }
            } finally {
                runCatching { streamSource.close() }
            }
        } else {
            decodeLegacyVideoThumbnailFromStore(context, payload.mediaId, maxDimensionPx)
        }
    }

    private fun decodeLegacyVideoThumbnailFromStore(
        context: Context,
        mediaId: String,
        maxDimensionPx: Int,
    ): ImageBitmap? {
        val mediaFile = ChatMediaStore.getMediaFile(context, mediaId)
        val canDecode = mediaFile != null && mediaFile.exists() && mediaFile.length() <= 64L * 1024L * 1024L
        if (!canDecode) return null
        val tempFile = File(context.cacheDir, "vid_thumb_${UUID.randomUUID()}.mp4")
        return try {
            if (ChatMediaStore.decryptToFile(context, mediaId, tempFile)) {
                extractFrameWithRetriever(maxDimensionPx) { retriever ->
                    retriever.setDataSource(tempFile.absolutePath)
                }
            } else {
                null
            }
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    private inline fun extractFrameWithRetriever(
        maxDimensionPx: Int,
        configureSource: (MediaMetadataRetriever) -> Unit,
    ): ImageBitmap? =
        runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                configureSource(retriever)
                val frame =
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        retriever.getScaledFrameAtTime(
                            0L,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            maxDimensionPx,
                            maxDimensionPx,
                        ) ?: retriever.getFrameAtTime()
                    } else {
                        retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            ?: retriever.getFrameAtTime()
                    }
                frame?.asImageBitmap()
            } finally {
                runCatching { retriever.release() }
            }
        }.getOrNull()

    private fun decodeImageFromStore(
        context: Context,
        payload: ChatRichPayload,
        maxDimensionPx: Int,
    ): ImageBitmap? {
        if (payload.sizeBytes in 1L..ChatRichLimits.MAX_INLINE_TRANSFER_BYTES.toLong()) {
            return ChatMediaStore.readDecryptedMedia(context, payload.mediaId)
                ?.let { decodeSampledBitmap(it, maxDimensionPx) }
        }
        val tempFile = File(context.cacheDir, "img_dec_${UUID.randomUUID()}.img")
        return try {
            if (!ChatMediaStore.decryptToFile(context, payload.mediaId, tempFile)) {
                null
            } else {
                decodeSampledBitmapFile(tempFile, maxDimensionPx)
            }
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    private fun decodeSampledBitmapFile(
        file: File,
        maxDimensionPx: Int,
    ): ImageBitmap? =
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val sampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeFile(file.absolutePath, decodeOpts)?.asImageBitmap()
        }.getOrNull()

    fun decodeSampledBitmap(
        bytes: ByteArray,
        maxDimensionPx: Int,
    ): ImageBitmap? =
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val sampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight, maxDimensionPx)
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)?.asImageBitmap()
        }.getOrNull()

    private fun computeSampleSize(
        outWidth: Int,
        outHeight: Int,
        maxDimensionPx: Int,
    ): Int =
        if (outWidth > 0 && outHeight > 0) {
            var s = 1
            var w = outWidth
            var h = outHeight
            while (w > maxDimensionPx || h > maxDimensionPx) {
                s *= 2
                w /= 2
                h /= 2
            }
            s
        } else {
            1
        }
}
