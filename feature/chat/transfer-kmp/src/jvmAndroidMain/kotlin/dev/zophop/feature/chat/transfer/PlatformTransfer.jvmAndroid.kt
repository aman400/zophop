package dev.zophop.feature.chat.transfer

import dev.zophop.plugin.api.PlatformContext
import java.io.File

internal expect fun resolveTransferMediaFile(
    context: PlatformContext,
    mediaId: String,
): File?

internal expect fun resolveTransferPartFiles(
    context: PlatformContext,
    mediaId: String,
): Pair<File, File>?

internal expect fun commitTransferPartFile(
    partFile: File,
    stateFile: File,
    targetEncryptedFile: File,
): Boolean
