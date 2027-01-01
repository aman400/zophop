package dev.zophop.desktop.widgets

import dev.zophop.core.ui.chat.widgets.ChatBubbleWidget
import dev.zophop.core.ui.chat.widgets.ChatBubbleWidgetFactory
import dev.zophop.core.ui.chat.widgets.ChatBubbleWidgetRegistry
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichPayload
import dev.zophop.desktop.isDesktopWorkflowMessage
import java.util.Locale

object DesktopWidgetRegistry {
    val default: ChatBubbleWidgetRegistry =
        ChatBubbleWidgetRegistry(
            factories =
                listOf(
                    ChatBubbleWidgetFactory { msg, _ ->
                        if (msg.isDeleted) DesktopDeletedBubbleWidget(msg) else null
                    },
                    ChatBubbleWidgetFactory { msg, payload ->
                        if (payload == null || msg.messageType.equals(ChatMessageType.TEXT, ignoreCase = true)) {
                            null
                        } else {
                            resolveRichWidget(msg, payload)
                        }
                    },
                    ChatBubbleWidgetFactory { msg, _ ->
                        if (isDesktopWorkflowMessage(msg)) DesktopWorkflowBubbleWidget(msg) else null
                    },
                ),
            fallbackFactory = ChatBubbleWidgetFactory { msg, _ -> DesktopTextBubbleWidget(msg) },
        )

    private fun resolveRichWidget(
        message: ChatMessageEntity,
        payload: ChatRichPayload,
    ): ChatBubbleWidget? =
        when (message.messageType.uppercase(Locale.ROOT)) {
            ChatMessageType.PHOTO -> DesktopPhotoBubbleWidget(message, payload)
            ChatMessageType.VIDEO -> DesktopVideoBubbleWidget(message, payload)
            ChatMessageType.FILE -> DesktopFileBubbleWidget(message, payload)
            ChatMessageType.AUDIO -> DesktopAudioBubbleWidget(message, payload)
            ChatMessageType.CONTACT -> DesktopContactBubbleWidget(message, payload)
            ChatMessageType.LOCATION -> DesktopLocationBubbleWidget(message, payload)
            ChatMessageType.CALL -> DesktopCallBubbleWidget(message, payload)
            ChatMessageType.MINI_APP_CARD -> DesktopMiniAppCardBubbleWidget(message, payload)
            else -> null
        }
}

private class DesktopMiniAppCardBubbleWidget(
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
