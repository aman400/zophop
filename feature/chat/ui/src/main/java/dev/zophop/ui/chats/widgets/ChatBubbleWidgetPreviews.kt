package dev.zophop.ui.chats.widgets

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import dev.zophop.core.ui.chat.widgets.ChatBubbleStyle
import dev.zophop.core.ui.chat.widgets.ChatBubbleWidget
import dev.zophop.data.ChatContactField
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichPayload

private val previewStyle =
    ChatBubbleStyle(
        bubbleColor = Color(0xFFD9FDD3),
        textColor = Color(0xFF111B21),
        metaColor = Color(0xFF667781),
        linkColor = Color(0xFF027EB5),
        accentColor = Color(0xFF00A884),
        isOutgoing = true,
        isDark = false,
    )

@Composable
private fun PreviewWidgetContainer(widget: ChatBubbleWidget) {
    MaterialTheme {
        Surface(color = previewStyle.bubbleColor) {
            CompositionLocalProvider(
                LocalChatEntityHost provides ChatEntityHost(enableContextualActions = false),
            ) {
                widget.Content(style = previewStyle, inlineFooter = null)
            }
        }
    }
}

@Preview(name = "Text Widget")
@Composable
private fun TextBubbleWidgetPreview() {
    PreviewWidgetContainer(
        TextBubbleWidget(
            message =
                ChatMessageEntity(
                    id = "prev-text",
                    chatId = "chat-1",
                    chatTitle = "Alex",
                    sender = "You",
                    body = "Hey! The widget refactor is live.",
                    direction = ChatDirection.OUTGOING,
                ),
        ),
    )
}

@Preview(name = "Checklist Widget")
@Composable
private fun MarkdownChecklistBubbleWidgetPreview() {
    PreviewWidgetContainer(
        MarkdownChecklistBubbleWidget(
            message =
                ChatMessageEntity(
                    id = "prev-check",
                    chatId = "chat-1",
                    chatTitle = "Alex",
                    sender = "You",
                    body = "- [x] Base widget interface\n- [ ] Photo album widget\n- [ ] Unit tests",
                    direction = ChatDirection.OUTGOING,
                ),
        ),
    )
}

@Preview(name = "Deleted Widget")
@Composable
private fun DeletedBubbleWidgetPreview() {
    PreviewWidgetContainer(
        DeletedBubbleWidget(
            message =
                ChatMessageEntity(
                    id = "prev-del",
                    chatId = "chat-1",
                    chatTitle = "Alex",
                    sender = "You",
                    body = "",
                    direction = ChatDirection.OUTGOING,
                    isDeleted = true,
                ),
        ),
    )
}

@Preview(name = "Contact Widget")
@Composable
private fun ContactBubbleWidgetPreview() {
    PreviewWidgetContainer(
        ContactBubbleWidget(
            message =
                ChatMessageEntity(
                    id = "prev-contact",
                    chatId = "chat-1",
                    chatTitle = "Alex",
                    sender = "Alex",
                    body = "",
                    direction = ChatDirection.INCOMING,
                    messageType = ChatMessageType.CONTACT,
                ),
            payload =
                ChatRichPayload(
                    displayName = "Alex Mercer",
                    organization = "ZopHop",
                    phones = listOf(ChatContactField(label = "Mobile", value = "+1 555 0100")),
                ),
        ),
    )
}
