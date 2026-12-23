package dev.zophop.feature.chat.transfer

import dev.zophop.plugin.api.PlatformContext
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

private fun sanitizeMediaId(mediaId: String): String =
    mediaId.replace(Regex("[^a-zA-Z0-9._-]"), "_")

private fun desktopMediaDir(): File =
    File(System.getProperty("user.home"), ".zophop/chat_media").apply { mkdirs() }

internal actual fun resolveTransferMediaFile(
    context: PlatformContext,
    mediaId: String,
): File? {
    val file = File(desktopMediaDir(), "${sanitizeMediaId(mediaId)}.enc")
    return file.takeIf { it.exists() && it.isFile }
}

internal actual fun resolveTransferPartFiles(
    context: PlatformContext,
    mediaId: String,
): Pair<File, File>? {
    val dir = desktopMediaDir()
    val safeId = sanitizeMediaId(mediaId)
    return File(dir, "$safeId.part") to File(dir, "$safeId.part.state")
}

internal actual fun commitTransferPartFile(
    partFile: File,
    stateFile: File,
    targetEncryptedFile: File,
): Boolean =
    runCatching {
        targetEncryptedFile.parentFile?.mkdirs()
        Files.move(
            partFile.toPath(),
            targetEncryptedFile.toPath(),
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.ATOMIC_MOVE,
        )
        stateFile.delete()
        true
    }.getOrDefault(false)
