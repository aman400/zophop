package dev.zophop.ui.chats

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.zophop.data.ChatRichPayload
import dev.zophop.plugin.immich.ImmichConnectionConfig

/**
 * Self-contained widget contract for full-screen chat media/file viewers.
 */
@Stable
interface ChatMediaViewerWidget {
    @Composable
    fun Content(onDismiss: () -> Unit)
}

fun interface ChatMediaViewerFactory {
    fun create(
        payload: ChatRichPayload,
        caption: String,
    ): ChatMediaViewerWidget?
}

@Immutable
data class PhotoMediaViewerWidget(
    val items: List<Pair<ChatRichPayload, String>>,
    val initialIndex: Int = 0,
    val immichConfig: ImmichConnectionConfig? = null,
) : ChatMediaViewerWidget {
    @Composable
    override fun Content(onDismiss: () -> Unit) {
        ChatPhotoViewerDialog(
            photos = items,
            initialIndex = initialIndex,
            immichConfig = immichConfig,
            onDismiss = onDismiss,
        )
    }
}

@Immutable
data class PdfMediaViewerWidget(
    val payload: ChatRichPayload,
    val caption: String,
) : ChatMediaViewerWidget {
    @Composable
    override fun Content(onDismiss: () -> Unit) {
        ChatPdfViewerDialog(
            payload = payload,
            caption = caption,
            onDismiss = onDismiss,
        )
    }
}

@Immutable
data class UnsupportedFileMediaViewerWidget(
    val payload: ChatRichPayload,
    val caption: String,
) : ChatMediaViewerWidget {
    @Composable
    override fun Content(onDismiss: () -> Unit) {
        ChatUnsupportedFileViewerDialog(
            payload = payload,
            caption = caption,
            onDismiss = onDismiss,
        )
    }
}

object DefaultChatMediaViewerRegistry {
    private val factories: List<ChatMediaViewerFactory> =
        listOf(
            ChatMediaViewerFactory { payload, caption ->
                if (ChatAttachmentHelper.isImageAttachment(payload)) {
                    PhotoMediaViewerWidget(items = listOf(payload to caption))
                } else {
                    null
                }
            },
            ChatMediaViewerFactory { payload, caption ->
                if (ChatAttachmentHelper.isPdfAttachment(payload)) {
                    PdfMediaViewerWidget(payload = payload, caption = caption)
                } else {
                    null
                }
            },
        )

    fun resolve(
        payload: ChatRichPayload,
        caption: String,
    ): ChatMediaViewerWidget {
        for (factory in factories) {
            factory.create(payload, caption)?.let { return it }
        }
        return UnsupportedFileMediaViewerWidget(payload = payload, caption = caption)
    }
}
