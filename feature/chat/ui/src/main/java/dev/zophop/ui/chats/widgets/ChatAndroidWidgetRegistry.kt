package dev.zophop.ui.chats.widgets

import dev.zophop.core.ui.chat.widgets.ChatBubbleWidget
import dev.zophop.core.ui.chat.widgets.ChatBubbleWidgetFactory
import dev.zophop.core.ui.chat.widgets.ChatBubbleWidgetRegistry
import dev.zophop.data.ChatMarkdownParser
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichPayload
import dev.zophop.ui.chats.ChatAttachmentHelper
import dev.zophop.ui.chats.isWorkflowMessage
import dev.zophop.ui.chats.resolveWorkflowSourceVisual
import java.util.Locale

/**
 * Default priority-ordered Android [ChatBubbleWidgetRegistry].
 *
 * Evaluation order:
 * 1. Deleted messages
 * 2. Workflow messages
 * 3. Rich media / utility payloads (Video, Photo, Audio, File, Contact, Location, Call)
 * 4. Markdown checklists
 * 5. Plain / rich-text fallback ([TextBubbleWidget])
 */
object ChatAndroidWidgetRegistry {
    val defaultFactories: List<ChatBubbleWidgetFactory> =
        listOf(
            ChatBubbleWidgetFactory { msg, _ ->
                if (msg.isDeleted) DeletedBubbleWidget(msg) else null
            },
            ChatBubbleWidgetFactory { msg, _ ->
                if (isWorkflowMessage(msg)) {
                    WorkflowBubbleWidget(
                        message = msg,
                        sourceVisual = resolveWorkflowSourceVisual(msg.sourceType),
                    )
                } else {
                    null
                }
            },
            ChatBubbleWidgetFactory { msg, payload ->
                if (payload == null || msg.messageType.equals(ChatMessageType.TEXT, ignoreCase = true)) {
                    null
                } else {
                    resolveRichWidget(msg, payload)
                }
            },
            ChatBubbleWidgetFactory { msg, _ ->
                if (ChatMarkdownParser.containsChecklist(msg.body)) {
                    MarkdownChecklistBubbleWidget(msg)
                } else {
                    null
                }
            },
        )

    val default: ChatBubbleWidgetRegistry =
        ChatBubbleWidgetRegistry(
            factories = defaultFactories,
            fallbackFactory = ChatBubbleWidgetFactory { msg, _ -> TextBubbleWidget(msg) },
        )

    private fun resolveRichWidget(
        message: ChatMessageEntity,
        payload: ChatRichPayload,
    ): ChatBubbleWidget? =
        when (message.messageType.uppercase(Locale.ROOT)) {
            ChatMessageType.PHOTO -> PhotoBubbleWidget(message, payload)
            ChatMessageType.VIDEO -> VideoBubbleWidget(message, payload)
            ChatMessageType.FILE ->
                if (ChatAttachmentHelper.isVideoAttachment(payload)) {
                    VideoBubbleWidget(message, payload)
                } else {
                    FileBubbleWidget(message, payload)
                }
            ChatMessageType.AUDIO -> AudioBubbleWidget(message, payload)
            ChatMessageType.CONTACT -> ContactBubbleWidget(message, payload)
            ChatMessageType.LOCATION -> LocationBubbleWidget(message, payload)
            ChatMessageType.CALL -> CallBubbleWidget(message, payload)
            ChatMessageType.MINI_APP_CARD -> MiniAppCardBubbleWidget(message, payload)
            else -> null
        }
}

private class MiniAppCardBubbleWidget(
    override val message: ChatMessageEntity,
    private val payload: ChatRichPayload,
) : ChatBubbleWidget {
    override val contentType: String = "mini_app_card:${payload.miniAppId}"

    @androidx.compose.runtime.Composable
    override fun Content(
        style: dev.zophop.core.ui.chat.widgets.ChatBubbleStyle,
        inlineFooter: (@androidx.compose.runtime.Composable () -> Unit)?,
        modifier: androidx.compose.ui.Modifier,
    ) {
        val renderer =
            dev.zophop.core.ui.miniapp.MiniAppUiRegistry.cardRendererFor(payload.miniAppId)
        androidx.compose.foundation.layout.Column(modifier = modifier) {
            if (renderer != null) {
                renderer.Content(
                    message = message,
                    payloadJson = payload.miniAppPayloadJson,
                    modifier = androidx.compose.ui.Modifier,
                )
            } else {
                androidx.compose.material3.Text(
                    text = message.body.ifBlank { "Shared card (${payload.miniAppId})" },
                    style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                )
            }
            inlineFooter?.invoke()
        }
    }
}
