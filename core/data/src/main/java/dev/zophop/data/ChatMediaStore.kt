package dev.zophop.data

import android.content.Context
import java.io.File

object ChatMediaStore {
    private const val MEDIA_DIR_NAME = "chat_media"
    private const val SHARE_CACHE_DIR_NAME = "chat_share"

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

    fun saveEncryptedMedia(
        context: Context,
        mediaId: String,
        plainBytes: ByteArray,
    ): Boolean {
        if (plainBytes.isEmpty() || plainBytes.size > ChatRichLimits.MAX_ATTACHMENT_BYTES) return false
        val target = encryptedFileFor(context, mediaId) ?: return false
        val temp = File(target.parentFile, "${target.name}.tmp")
        return runCatching {
            temp.outputStream().use { outStream ->
                val success = DatabaseEncryption.encryptStream(plainBytes.inputStream(), outStream)
                if (!success) return false
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.outputStream().use { outStream ->
                    DatabaseEncryption.encryptStream(plainBytes.inputStream(), outStream)
                }
                temp.delete()
            }
            true
        }.getOrElse {
            temp.delete()
            false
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

    fun hasMedia(
        context: Context,
        mediaId: String,
    ): Boolean = encryptedFileFor(context, mediaId)?.exists() == true

    fun deleteMedia(
        context: Context,
        mediaId: String,
    ) {
        if (mediaId.isBlank()) return
        encryptedFileFor(context, mediaId)?.delete()
        val safeMediaDir = ChatRichContentCodec.sanitizeMediaId(mediaId)
        if (safeMediaDir.isNotBlank()) {
            runCatching { File(shareCacheDir(context), safeMediaDir).deleteRecursively() }
        }
    }

    fun cleanupStaleShareCache(
        context: Context,
        maxAgeMs: Long = SHARE_CACHE_MAX_AGE_MS,
        nowMs: Long = System.currentTimeMillis(),
    ) {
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

    fun exportDecryptedToShareCache(
        context: Context,
        mediaId: String,
        fileName: String,
    ): File? {
        cleanupStaleShareCache(context)
        val target = encryptedFileFor(context, mediaId) ?: return null
        if (!target.exists() || !target.isFile) return null
        val safeName = ChatRichContentCodec.sanitizeFileName(fileName)
        val outDir = File(shareCacheDir(context), ChatRichContentCodec.sanitizeMediaId(mediaId)).apply {
            if (!exists()) mkdirs()
        }
        val outFile = File(outDir, safeName)
        return runCatching {
            target.inputStream().use { inStream ->
                outFile.outputStream().use { outStream ->
                    val success = DatabaseEncryption.decryptStream(inStream, outStream)
                    if (!success) {
                        outFile.delete()
                        null
                    } else {
                        outFile
                    }
                }
            }
        }.getOrNull()
    }

    private const val SHARE_CACHE_MAX_AGE_MS = 10L * 60L * 1000L
}
