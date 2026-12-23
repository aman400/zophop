package dev.zophop.ui.chats

import dev.zophop.data.ChatRichPayload

data class PreparedMediaAttachment(
    val payload: ChatRichPayload,
    val mediaBytes: ByteArray = ByteArray(0),
    val isStoredInMediaStore: Boolean = false,
) {
    override fun equals(other: Any?): Boolean =
        this === other ||
            (
                other is PreparedMediaAttachment &&
                    payload == other.payload &&
                    isStoredInMediaStore == other.isStoredInMediaStore &&
                    mediaBytes.contentEquals(other.mediaBytes)
            )

    override fun hashCode(): Int {
        var result = payload.hashCode()
        result = 31 * result + isStoredInMediaStore.hashCode()
        result = 31 * result + mediaBytes.contentHashCode()
        return result
    }
}

sealed interface AttachmentPrepResult<out T> {
    data class Success<T>(
        val value: T,
    ) : AttachmentPrepResult<T>

    data class Failure(
        val reason: String,
        val isPermissionError: Boolean = false,
    ) : AttachmentPrepResult<Nothing>
}

sealed interface SaveMediaResult {
    data object Saved : SaveMediaResult

    data class PermissionDenied(
        val reason: String,
    ) : SaveMediaResult

    data class Failed(
        val reason: String,
    ) : SaveMediaResult
}

data class PdfAttachmentMetadata(
    val pageCount: Int = 0,
    val thumbnailBase64: String = "",
    val width: Int = 0,
    val height: Int = 0,
)

data class MultiplePhotosPrepResult(
    val attachments: List<PreparedMediaAttachment>,
    val skippedCount: Int,
    val firstErrorReason: String = "",
    val hasPermissionError: Boolean = false,
)
