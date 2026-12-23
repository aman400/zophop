package dev.zophop.feature.chat.transfer

import android.content.Context
import dev.zophop.plugin.api.PlatformContext
import java.io.File

private fun chatMediaStoreClass(): Class<*> = Class.forName("dev.zophop.data.ChatMediaStore")

private fun chatMediaStoreInstance(): Any = chatMediaStoreClass().getField("INSTANCE").get(null)

internal actual fun resolveTransferMediaFile(
    context: PlatformContext,
    mediaId: String,
): File? =
    runCatching {
        val method = chatMediaStoreClass().getMethod("getMediaFile", Context::class.java, String::class.java)
        method.invoke(chatMediaStoreInstance(), context, mediaId) as? File
    }.getOrNull()

@Suppress("UNCHECKED_CAST")
internal actual fun resolveTransferPartFiles(
    context: PlatformContext,
    mediaId: String,
): Pair<File, File>? =
    runCatching {
        val method = chatMediaStoreClass().getMethod("getPartFiles", Context::class.java, String::class.java)
        method.invoke(chatMediaStoreInstance(), context, mediaId) as? Pair<File, File>
    }.getOrNull()

internal actual fun commitTransferPartFile(
    partFile: File,
    stateFile: File,
    targetEncryptedFile: File,
): Boolean =
    runCatching {
        val method =
            chatMediaStoreClass().getMethod(
                "commitPartFile",
                File::class.java,
                File::class.java,
                File::class.java,
            )
        method.invoke(chatMediaStoreInstance(), partFile, stateFile, targetEncryptedFile) as? Boolean
    }.getOrNull() ?: false
