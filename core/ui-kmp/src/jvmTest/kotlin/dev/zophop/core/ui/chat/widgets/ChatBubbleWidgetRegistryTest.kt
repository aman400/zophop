package dev.zophop.core.ui.chat.widgets

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichPayload
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ChatBubbleWidgetRegistryTest {
    private data class FakeWidget(
        override val message: ChatMessageEntity,
        val tag: String,
        override val requiredCapability: ChatWidgetCapability? = null,
    ) : ChatBubbleWidget {
        @Composable
        override fun Content(
            style: ChatBubbleStyle,
            inlineFooter: (@Composable () -> Unit)?,
            modifier: Modifier,
        ) = Unit
    }

    @Test
    fun `registry resolves factories in priority order and falls back`() {
        val registry =
            ChatBubbleWidgetRegistry(
                factories =
                    listOf(
                        ChatBubbleWidgetFactory { msg, _ ->
                            if (msg.isDeleted) FakeWidget(msg, "deleted") else null
                        },
                        ChatBubbleWidgetFactory { msg, payload ->
                            if (payload != null && msg.messageType == ChatMessageType.PHOTO) {
                                FakeWidget(msg, "photo", ChatWidgetCapability.MEDIA_SYNC)
                            } else {
                                null
                            }
                        },
                    ),
                fallbackFactory = ChatBubbleWidgetFactory { msg, _ -> FakeWidget(msg, "text") },
            )

        val deletedMsg =
            ChatMessageEntity(
                id = "1",
                chatId = "c",
                chatTitle = "T",
                sender = "S",
                body = "ignored",
                messageType = ChatMessageType.PHOTO,
                isDeleted = true,
            )
        assertEquals("deleted", (registry.resolve(deletedMsg, ChatRichPayload()) as FakeWidget).tag)

        val photoMsg =
            ChatMessageEntity(
                id = "2",
                chatId = "c",
                chatTitle = "T",
                sender = "S",
                body = "pic",
                messageType = ChatMessageType.PHOTO,
            )
        val photoWidget = registry.resolve(photoMsg, ChatRichPayload(fileName = "a.jpg")) as FakeWidget
        assertEquals("photo", photoWidget.tag)
        assertEquals(ChatWidgetCapability.MEDIA_SYNC, photoWidget.requiredCapability)

        val textMsg = ChatMessageEntity(id = "3", chatId = "c", chatTitle = "T", sender = "S", body = "hi")
        assertEquals("text", (registry.resolve(textMsg, null) as FakeWidget).tag)
    }

    @Test
    fun `capabilities gate media and location independently`() {
        val caps = ChatCapabilities(canSyncMedia = false, canViewLocation = true)
        assertTrue(caps.isAllowed(null))
        assertFalse(caps.isAllowed(ChatWidgetCapability.MEDIA_SYNC))
        assertTrue(caps.isAllowed(ChatWidgetCapability.LOCATION_VIEW))
    }

    @Test
    fun `spec registry maps gallery categories and searchable text`() {
        val photoMsg =
            ChatMessageEntity(
                id = "p1",
                chatId = "c",
                chatTitle = "T",
                sender = "S",
                body = "Sunset",
                messageType = ChatMessageType.PHOTO,
                payloadJson = ChatRichContentCodec.encodePayload(ChatRichPayload(fileName = "sunset.jpg")),
            )
        val spec = ChatWidgetSpecRegistry.specFor(photoMsg)
        assertEquals(ChatGalleryCategory.PHOTO, spec.galleryCategory)
        val searchable = spec.searchableText(photoMsg, parseChatPayloadCached(photoMsg.payloadJson))
        assertTrue(searchable.contains("Sunset"))
        assertTrue(searchable.contains("sunset.jpg"))

        val deletedMsg = photoMsg.copy(isDeleted = true, direction = ChatDirection.OUTGOING)
        val deletedSpec = ChatWidgetSpecRegistry.specFor(deletedMsg)
        assertEquals("", deletedSpec.searchableText(deletedMsg, null))
        assertNotNull(deletedSpec.formatPreview(deletedMsg, null))
    }
}
