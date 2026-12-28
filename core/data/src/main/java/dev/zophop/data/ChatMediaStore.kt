package dev.zophop.data

import android.content.Context
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Locale

data class StreamMediaSaveResult(
    val success: Boolean,
    val sizeBytes: Long = 0L,
    val sha256: String = "",
    val sizeExceeded: Boolean = false,
    val insufficientStorage: Boolean = false,
    val cancelled: Boolean = false,
)

object ChatMediaStore {
    private const val MEDIA_DIR_NAME = "chat_media"
    private const val SHARE_CACHE_DIR_NAME = "chat_share"
    private const val PROGRESS_EMIT_INTERVAL_NS = 60_000_000L

    private class SizeExceededException : RuntimeException()

    private class MediaSaveCancelledException : RuntimeException()

    private class CountingDigestInputStream(
        delegate: InputStream,
        private val maxBytes: Long,
        private val expectedBytes: Long = 0L,
        private val onProgress: ((copiedBytes: Long, totalBytes: Long) -> Unit)? = null,
        private val isCancelled: (() -> Boolean)? = null,
    ) : FilterInputStream(delegate) {
        val digest: MessageDigest = MessageDigest.getInstance("SHA-256")
        var totalBytes: Long = 0L
            private set
        var exceededLimit: Boolean = false
            private set
        private var lastProgressEmitNs: Long = 0L

        private fun checkCancelled() {
            if (isCancelled?.invoke() == true) {
                throw MediaSaveCancelledException()
            }
        }

        private fun emitProgressIfDue(force: Boolean = false) {
            val cb = onProgress ?: return
            val now = System.nanoTime()
            if (force || lastProgressEmitNs == 0L || (now - lastProgressEmitNs) >= PROGRESS_EMIT_INTERVAL_NS) {
                lastProgressEmitNs = now
                cb(totalBytes, expectedBytes)
            }
        }

        override fun read(): Int {
            checkCancelled()
            val b = super.read()
            if (b != -1) {
                totalBytes += 1L
                if (totalBytes > maxBytes) {
                    exceededLimit = true
                    throw SizeExceededException()
                }
                digest.update(b.toByte())
                emitProgressIfDue()
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            checkCancelled()
            val count = super.read(b, off, len)
            if (count > 0) {
                totalBytes += count
                if (totalBytes > maxBytes) {
                    exceededLimit = true
                    throw SizeExceededException()
                }
                digest.update(b, off, count)
                emitProgressIfDue()
            }
            return count
        }

        fun emitFinalProgress() {
            emitProgressIfDue(force = true)
        }
    }

    private fun mediaDir(context: Context): File =
        File(context.applicationContext.filesDir, MEDIA_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }

    private fun shareCacheDir(context: Context): File =
        File(context.applicationContext.cacheDir, SHARE_CACHE_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }

    private fun encryptedFileFor(
        context: Context,
        mediaId: String,
    ): File? {
        val safeId = mediaId.trim()
        val hasOnlyAllowedChars = safeId.all { it.isLetterOrDigit() || it == '-' || it == '_' }
        val valid = safeId.isNotBlank() && safeId.length <= 64 && hasOnlyAllowedChars
        return if (valid) File(mediaDir(context), "$safeId.enc") else null
    }

    fun getMediaFile(
        context: Context,
        mediaId: String,
    ): File? = encryptedFileFor(context, mediaId)

    fun getPartFiles(
        context: Context,
        mediaId: String,
    ): Pair<File, File>? {
        val target = encryptedFileFor(context, mediaId) ?: return null
        val part = File(target.parentFile, "${target.name}.part")
        val state = File(target.parentFile, "${mediaId.trim()}.part.state")
        return part to state
    }

    fun commitPartFile(
        partFile: File,
        stateFile: File,
        targetFile: File,
    ): Boolean {
        if (!partFile.exists() || !partFile.isFile) return false
        replaceTargetAtomically(partFile, targetFile)
        stateFile.delete()
        File(stateFile.parentFile, "${stateFile.name}.tmp").delete()
        return true
    }

    fun saveEncryptedMedia(
        context: Context,
        mediaId: String,
        plainBytes: ByteArray,
    ): Boolean {
        if (plainBytes.isEmpty() || plainBytes.size > ChatRichLimits.MAX_IN_MEMORY_ATTACHMENT_BYTES) return false
        return saveEncryptedMediaFromStream(
            context = context,
            mediaId = mediaId,
            inputStream = plainBytes.inputStream(),
            maxBytes = ChatRichLimits.MAX_ATTACHMENT_BYTES,
        ).success
    }

    fun saveEncryptedMediaFromStream(
        context: Context,
        mediaId: String,
        inputStream: InputStream,
        maxBytes: Long = ChatRichLimits.MAX_ATTACHMENT_BYTES,
        expectedBytes: Long = 0L,
        onProgress: ((copiedBytes: Long, totalBytes: Long) -> Unit)? = null,
        isCancelled: (() -> Boolean)? = null,
    ): StreamMediaSaveResult {
        val target = encryptedFileFor(context, mediaId) ?: return StreamMediaSaveResult(success = false)
        if (isCancelled?.invoke() == true) {
            return StreamMediaSaveResult(success = false, cancelled = true)
        }
        val usable = target.parentFile?.usableSpace ?: 0L
        val requiredFree =
            if (expectedBytes > 0L && expectedBytes <= Long.MAX_VALUE - ChatRichLimits.MIN_FREE_DISK_MARGIN_BYTES) {
                expectedBytes + ChatRichLimits.MIN_FREE_DISK_MARGIN_BYTES
            } else {
                ChatRichLimits.MIN_FREE_DISK_MARGIN_BYTES
            }
        if (usable in 1L until requiredFree) {
            return StreamMediaSaveResult(success = false, insufficientStorage = true)
        }
        val temp = File(target.parentFile, "${target.name}.tmp")
        val counting =
            CountingDigestInputStream(
                delegate = inputStream,
                maxBytes = maxBytes,
                expectedBytes = expectedBytes,
                onProgress = onProgress,
                isCancelled = isCancelled,
            )
        return runCatching {
            val blockSize = DatabaseEncryption.ZMEDIA2_DEFAULT_BLOCK_SIZE
            val buf = ByteArray(blockSize)
            val firstLen = readUpTo(counting, buf, 0, blockSize)
            val encrypted =
                when {
                    firstLen <= 0 -> false
                    firstLen < blockSize -> {
                        temp.outputStream().use { outStream ->
                            DatabaseEncryption.encryptStream(ByteArrayInputStream(buf, 0, firstLen), outStream)
                        }
                    }
                    else -> {
                        val peekByte = counting.read()
                        if (peekByte == -1) {
                            temp.outputStream().use { outStream ->
                                DatabaseEncryption.encryptStream(ByteArrayInputStream(buf, 0, firstLen), outStream)
                            }
                        } else {
                            writeZMedia2Stream(temp, counting, buf, firstLen, peekByte, blockSize)
                        }
                    }
                }
            if (isCancelled?.invoke() == true) {
                throw MediaSaveCancelledException()
            }
            if (!encrypted || counting.totalBytes <= 0L || counting.exceededLimit) {
                temp.delete()
                StreamMediaSaveResult(
                    success = false,
                    sizeExceeded = counting.exceededLimit,
                )
            } else {
                counting.emitFinalProgress()
                replaceTargetAtomically(temp, target)
                val shaHex = counting.digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
                StreamMediaSaveResult(
                    success = true,
                    sizeBytes = counting.totalBytes,
                    sha256 = shaHex,
                )
            }
        }.getOrElse { err ->
            temp.delete()
            if (err is MediaSaveCancelledException) {
                StreamMediaSaveResult(success = false, cancelled = true)
            } else {
                StreamMediaSaveResult(
                    success = false,
                    sizeExceeded = counting.exceededLimit || err is SizeExceededException,
                )
            }
        }
    }

    private fun readUpTo(
        input: InputStream,
        buf: ByteArray,
        startOffset: Int,
        maxLen: Int,
    ): Int {
        var filled = 0
        while (filled < maxLen) {
            val r = input.read(buf, startOffset + filled, maxLen - filled)
            if (r == -1) break
            filled += r
        }
        return filled
    }

    private fun writeZMedia2Stream(
        temp: File,
        counting: CountingDigestInputStream,
        buf: ByteArray,
        firstLen: Int,
        peekByte: Int,
        blockSize: Int,
    ): Boolean {
        val fileNonce = DatabaseEncryption.generateZMedia2FileNonce()
        RandomAccessFile(temp, "rw").use { raf ->
            raf.write(DatabaseEncryption.buildZMedia2Header(blockSize, 0L, fileNonce))
            raf.write(DatabaseEncryption.encryptZMedia2Block(buf, 0, firstLen, 0, fileNonce))

            var blockIndex = 1
            buf[0] = peekByte.toByte()
            var currentLen = 1 + readUpTo(counting, buf, 1, blockSize - 1)
            while (currentLen > 0) {
                raf.write(DatabaseEncryption.encryptZMedia2Block(buf, 0, currentLen, blockIndex, fileNonce))
                blockIndex++
                if (currentLen < blockSize) break
                currentLen = readUpTo(counting, buf, 0, blockSize)
            }
            raf.seek(12L)
            raf.writeLong(counting.totalBytes)
        }
        return true
    }

    fun exportEncryptedForTransfer(
        context: Context,
        mediaId: String,
        outFile: File,
        transferKey: ByteArray,
    ): Boolean {
        val source = encryptedFileFor(context, mediaId)
        val validSource = source != null && source.exists() && source.isFile
        return if (!validSource) {
            false
        } else {
            runCatching {
                outFile.parentFile?.let { parent ->
                    if (!parent.exists()) parent.mkdirs()
                }
                source.inputStream().use { inStream ->
                    outFile.outputStream().use { outStream ->
                        DatabaseEncryption.reencryptLocalToTransferStream(inStream, outStream, transferKey)
                    }
                }
            }.getOrDefault(false)
        }
    }

    fun importEncryptedFromTransfer(
        context: Context,
        mediaId: String,
        transferFile: File,
        transferKey: ByteArray,
        expectedSha256: String = "",
    ): Boolean {
        val target = encryptedFileFor(context, mediaId)
        if (target == null || !transferFile.exists() || !transferFile.isFile) return false

        val temp = File(target.parentFile, "${target.name}.tmp")
        return runCatching {
            val actualSha =
                transferFile.inputStream().use { inStream ->
                    temp.outputStream().use { outStream ->
                        DatabaseEncryption.reencryptTransferToLocalStream(inStream, outStream, transferKey)
                    }
                }
            val shaMatches =
                expectedSha256.isBlank() ||
                    actualSha?.equals(expectedSha256.trim(), ignoreCase = true) == true
            if (actualSha != null && shaMatches) {
                replaceTargetAtomically(temp, target)
                true
            } else {
                temp.delete()
                false
            }
        }.getOrElse {
            temp.delete()
            false
        }
    }

    private fun replaceTargetAtomically(
        temp: File,
        target: File,
    ) {
        try {
            java.nio.file.Files.move(
                temp.toPath(),
                target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            java.nio.file.Files.move(
                temp.toPath(),
                target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: Exception) {
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        }
    }

    fun readEncryptedMedia(
        context: Context,
        mediaId: String,
    ): ByteArray? {
        val target = encryptedFileFor(context, mediaId) ?: return null
        if (!target.exists() || !target.isFile) return null
        return runCatching { target.readBytes() }.getOrNull()
    }

    fun readDecryptedMedia(
        context: Context,
        mediaId: String,
    ): ByteArray? {
        val target = encryptedFileFor(context, mediaId) ?: return null
        if (!target.exists() || !target.isFile) return null
        val out = java.io.ByteArrayOutputStream()
        return runCatching {
            target.inputStream().use { inStream ->
                val success = DatabaseEncryption.decryptStream(inStream, out)
                if (success) out.toByteArray() else null
            }
        }.getOrNull()
    }

    fun decryptToStream(
        context: Context,
        mediaId: String,
        outputStream: java.io.OutputStream,
    ): Boolean {
        val target = encryptedFileFor(context, mediaId) ?: return false
        if (!target.exists() || !target.isFile) return false
        return runCatching {
            target.inputStream().use { inStream ->
                DatabaseEncryption.decryptStream(inStream, outputStream)
            }
        }.getOrDefault(false)
    }

    fun decryptToFile(
        context: Context,
        mediaId: String,
        outFile: File,
    ): Boolean {
        val target = encryptedFileFor(context, mediaId) ?: return false
        if (!target.exists() || !target.isFile) return false
        return runCatching {
            outFile.parentFile?.let { parent ->
                if (!parent.exists()) parent.mkdirs()
            }
            target.inputStream().use { inStream ->
                outFile.outputStream().use { outStream ->
                    DatabaseEncryption.decryptStream(inStream, outStream)
                }
            }.also { ok ->
                if (!ok) outFile.delete()
            }
        }.getOrElse {
            outFile.delete()
            false
        }
    }

    fun hasMedia(
        context: Context,
        mediaId: String,
    ): Boolean = encryptedFileFor(context, mediaId)?.exists() == true

    fun deletePartFiles(
        context: Context,
        mediaId: String,
    ) {
        if (mediaId.isBlank()) return
        getPartFiles(context, mediaId)?.let { parts ->
            val partFile = parts.first
            val stateFile = parts.second
            partFile.delete()
            File(partFile.parentFile, "${partFile.name}.tmp").delete()
            stateFile.delete()
            File(stateFile.parentFile, "${stateFile.name}.tmp").delete()
        }
    }

    fun deleteMedia(
        context: Context,
        mediaId: String,
    ) {
        if (mediaId.isBlank()) return
        encryptedFileFor(context, mediaId)?.delete()
        deletePartFiles(context, mediaId)
        val safeMediaDir = ChatRichContentCodec.sanitizeMediaId(mediaId)
        if (safeMediaDir.isNotBlank()) {
            runCatching { File(shareCacheDir(context), safeMediaDir).deleteRecursively() }
        }
    }

    private const val KEPT_MEDIA_PREFS = "zophop_kept_media_prefs"
    private const val KEY_KEPT_MEDIA_IDS = "kept_media_ids"

    @Volatile
    private var lastShareCacheCleanupMs = 0L

    private fun keptMediaPrefs(context: Context) =
        runCatching {
            context.applicationContext.getSharedPreferences(KEPT_MEDIA_PREFS, Context.MODE_PRIVATE)
        }.getOrNull()

    fun markMediaKept(
        context: Context,
        mediaId: String,
    ) {
        val clean = ChatRichContentCodec.sanitizeMediaId(mediaId)
        if (clean.isBlank()) return
        val prefs = keptMediaPrefs(context) ?: return
        val updated = prefs.getStringSet(KEY_KEPT_MEDIA_IDS, emptySet()).orEmpty().toMutableSet()
        if (updated.add(clean)) {
            prefs.edit().putStringSet(KEY_KEPT_MEDIA_IDS, updated).apply()
        }
    }

    fun unmarkMediaKept(
        context: Context,
        mediaId: String,
    ) {
        val clean = ChatRichContentCodec.sanitizeMediaId(mediaId)
        if (clean.isBlank()) return
        val prefs = keptMediaPrefs(context) ?: return
        val existing = prefs.getStringSet(KEY_KEPT_MEDIA_IDS, emptySet()).orEmpty()
        if (clean in existing) {
            prefs.edit().putStringSet(KEY_KEPT_MEDIA_IDS, existing - clean).apply()
        }
    }

    fun getKeptMediaIds(context: Context): Set<String> =
        keptMediaPrefs(context)
            ?.getStringSet(KEY_KEPT_MEDIA_IDS, emptySet())
            .orEmpty()

    fun cleanupStaleShareCache(
        context: Context,
        maxAgeMs: Long = SHARE_CACHE_MAX_AGE_MS,
        nowMs: Long = System.currentTimeMillis(),
        throttle: Boolean = false,
    ) {
        if (throttle && nowMs - lastShareCacheCleanupMs < 30_000L) {
            return
        }
        lastShareCacheCleanupMs = nowMs
        runCatching {
            val root = File(context.applicationContext.cacheDir, SHARE_CACHE_DIR_NAME)
            if (!root.exists()) return
            val cutoff = nowMs - maxAgeMs.coerceAtLeast(0L)
            purgeStaleEntries(root, cutoff, isRoot = true)
        }
    }

    private fun purgeStaleEntries(
        dir: File,
        cutoffMs: Long,
        isRoot: Boolean,
    ) {
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                purgeStaleEntries(child, cutoffMs, isRoot = false)
                if (child.listFiles()?.isEmpty() == true) {
                    child.delete()
                }
            } else if (child.lastModified() < cutoffMs) {
                child.delete()
            }
        }
        if (!isRoot && dir.listFiles()?.isEmpty() == true) {
            dir.delete()
        }
    }

    fun clearAllMedia(context: Context) {
        runCatching { mediaDir(context).deleteRecursively() }
        runCatching { shareCacheDir(context).deleteRecursively() }
    }

    data class MediaStorageStats(
        val mediaFileCount: Int = 0,
        val mediaBytes: Long = 0L,
        val partialFileCount: Int = 0,
        val partialBytes: Long = 0L,
        val shareCacheBytes: Long = 0L,
        val backupsCacheBytes: Long = 0L,
        val immichCacheBytes: Long = 0L,
        val appUpdatesCacheBytes: Long = 0L,
    ) {
        val totalCacheBytes: Long get() = shareCacheBytes + backupsCacheBytes + immichCacheBytes + appUpdatesCacheBytes
        val totalUsedBytes: Long get() = mediaBytes + partialBytes + totalCacheBytes
    }

    fun getStorageStats(context: Context): MediaStorageStats {
        val appCtx = context.applicationContext
        val mDir = File(appCtx.filesDir, MEDIA_DIR_NAME)
        var mediaCount = 0
        var mediaBytes = 0L
        var partCount = 0
        var partBytes = 0L
        mDir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val name = file.name.lowercase(Locale.ROOT)
            when {
                name.endsWith(".enc") -> {
                    mediaCount++
                    mediaBytes += file.length()
                }
                name.endsWith(".part") || name.endsWith(".state") || name.endsWith(".tmp") -> {
                    partCount++
                    partBytes += file.length()
                }
            }
        }
        return MediaStorageStats(
            mediaFileCount = mediaCount,
            mediaBytes = mediaBytes,
            partialFileCount = partCount,
            partialBytes = partBytes,
            shareCacheBytes = directorySizeBytes(File(appCtx.cacheDir, SHARE_CACHE_DIR_NAME)),
            backupsCacheBytes = directorySizeBytes(File(appCtx.cacheDir, "backups")),
            immichCacheBytes = directorySizeBytes(File(appCtx.cacheDir, "immich_stage")),
            appUpdatesCacheBytes = directorySizeBytes(File(appCtx.cacheDir, "app_updates")),
        )
    }

    fun listDownloadedUpdateApks(context: Context): List<File> {
        val updatesDir = File(context.applicationContext.cacheDir, "app_updates")
        if (!updatesDir.exists() || !updatesDir.isDirectory) return emptyList()
        return updatesDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".apk", ignoreCase = true) }
            .orEmpty()
    }

    fun listStoredMediaFiles(context: Context): Map<String, Long> {
        val mDir = File(context.applicationContext.filesDir, MEDIA_DIR_NAME)
        val result = LinkedHashMap<String, Long>()
        mDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".enc", ignoreCase = true)) {
                val id = file.name.removeSuffix(".enc").removeSuffix(".ENC")
                if (id.isNotBlank()) result[id] = file.length()
            }
        }
        return result
    }

    fun cleanupPartialTransfers(
        context: Context,
        minAgeMs: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<Int, Long> {
        val mDir = File(context.applicationContext.filesDir, MEDIA_DIR_NAME)
        val cutoff = nowMs - minAgeMs.coerceAtLeast(0L)
        var count = 0
        var bytesFreed = 0L
        mDir.listFiles()?.forEach { file ->
            val name = file.name.lowercase(Locale.ROOT)
            val isPartial = name.endsWith(".part") || name.endsWith(".state") || name.endsWith(".tmp")
            val oldEnough = minAgeMs <= 0L || file.lastModified() < cutoff
            if (file.isFile && isPartial && oldEnough) {
                val len = file.length()
                if (file.delete()) {
                    count++
                    bytesFreed += len
                }
            }
        }
        return count to bytesFreed
    }

    fun cleanupOrphanMedia(
        context: Context,
        referencedMediaIds: Set<String>,
        minAgeMs: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<Int, Long> {
        val mDir = File(context.applicationContext.filesDir, MEDIA_DIR_NAME)
        val normalizedRefs =
            (referencedMediaIds + getKeptMediaIds(context))
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .toSet()
        val cutoffMs = if (minAgeMs > 0L) nowMs - minAgeMs else Long.MAX_VALUE
        var count = 0
        var bytesFreed = 0L
        val candidateFiles =
            mDir.listFiles().orEmpty().filter { file ->
                file.isFile &&
                    file.name.endsWith(".enc", ignoreCase = true) &&
                    (minAgeMs <= 0L || file.lastModified() < cutoffMs)
            }
        for (file in candidateFiles) {
            val mediaId = file.name.removeSuffix(".enc").removeSuffix(".ENC")
            if (mediaId.isBlank() || mediaId in normalizedRefs) continue
            val len = file.length()
            if (file.delete()) {
                count++
                bytesFreed += len
                deletePartFiles(context, mediaId)
            }
        }
        return count to bytesFreed
    }

    fun cleanupAllCaches(
        context: Context,
        minUpdateApkAgeMs: Long = 24L * 60L * 60L * 1000L,
        nowMs: Long = System.currentTimeMillis(),
    ): Long {
        val appCtx = context.applicationContext
        val targets =
            listOf(
                File(appCtx.cacheDir, SHARE_CACHE_DIR_NAME),
                File(appCtx.cacheDir, "backups"),
                File(appCtx.cacheDir, "immich_stage"),
            )
        var bytesFreed = 0L
        for (dir in targets) {
            if (dir.exists()) {
                bytesFreed += directorySizeBytes(dir)
                runCatching { dir.deleteRecursively() }
            }
        }
        bytesFreed += cleanupUpdateApks(File(appCtx.cacheDir, "app_updates"), minUpdateApkAgeMs, nowMs)
        return bytesFreed
    }

    private fun cleanupUpdateApks(
        updatesDir: File,
        minUpdateApkAgeMs: Long,
        nowMs: Long,
    ): Long {
        if (!updatesDir.exists() || !updatesDir.isDirectory) return 0L
        val cutoff = nowMs - minUpdateApkAgeMs.coerceAtLeast(0L)
        var bytesFreed = 0L
        updatesDir.listFiles().orEmpty().forEach { entry ->
            if (entry.isFile && (minUpdateApkAgeMs <= 0L || entry.lastModified() in 1 until cutoff)) {
                val len = entry.length()
                if (runCatching { entry.delete() }.getOrDefault(false)) {
                    bytesFreed += len
                }
            }
        }
        return bytesFreed
    }

    private fun directorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        return dir.listFiles()?.sumOf { directorySizeBytes(it) } ?: 0L
    }

    fun exportDecryptedToShareCache(
        context: Context,
        mediaId: String,
        fileName: String,
    ): File? =
        exportDecryptedToShareCacheWithProgress(
            context = context,
            mediaId = mediaId,
            fileName = fileName,
            onProgress = { _, _ -> },
        )

    fun exportDecryptedToShareCacheWithProgress(
        context: Context,
        mediaId: String,
        fileName: String,
        isCancelled: () -> Boolean = { false },
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit,
    ): File? {
        cleanupStaleShareCache(context, throttle = true)
        val target = if (isCancelled()) null else encryptedFileFor(context, mediaId)
        if (target == null || !target.exists() || !target.isFile) return null
        val totalBytes = target.length().coerceAtLeast(0L)
        val safeName = ChatRichContentCodec.sanitizeFileName(fileName)
        val outDir = File(shareCacheDir(context), ChatRichContentCodec.sanitizeMediaId(mediaId)).apply {
            if (!exists()) mkdirs()
        }
        val outFile = File(outDir, safeName)
        return runCatching {
            onProgress(0L, totalBytes)
            target.inputStream().use { rawIn ->
                val countingIn =
                    object : java.io.FilterInputStream(rawIn) {
                        private var readSoFar = 0L
                        private var lastReported = 0L

                        override fun read(): Int {
                            if (isCancelled() || Thread.currentThread().isInterrupted) {
                                throw java.io.InterruptedIOException("Export cancelled")
                            }
                            val b = super.read()
                            if (b >= 0) {
                                readSoFar++
                                reportIfNeeded()
                            }
                            return b
                        }

                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            if (isCancelled() || Thread.currentThread().isInterrupted) {
                                throw java.io.InterruptedIOException("Export cancelled")
                            }
                            val n = super.read(b, off, len)
                            if (n > 0) {
                                readSoFar += n
                                reportIfNeeded()
                            }
                            return n
                        }

                        private fun reportIfNeeded() {
                            if (readSoFar - lastReported >= 65_536L || (totalBytes > 0L && readSoFar >= totalBytes)) {
                                lastReported = readSoFar
                                onProgress(readSoFar, totalBytes)
                            }
                        }
                    }
                outFile.outputStream().use { outStream ->
                    if (!isCancelled() && DatabaseEncryption.decryptStream(countingIn, outStream) && !isCancelled()) {
                        onProgress(totalBytes, totalBytes)
                        outFile
                    } else {
                        outFile.delete()
                        null
                    }
                }
            }
        }.onFailure {
            outFile.delete()
        }.getOrNull()
    }

    private const val SHARE_CACHE_MAX_AGE_MS = 10L * 60L * 1000L
}
