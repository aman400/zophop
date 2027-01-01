package dev.zophop.core.ui.chat.widgets

import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload

/**
 * Shared KMP metadata registry mapping message types to [ChatWidgetSpec] for
 * reply quotes, thread summaries, search indexing, and media gallery categorization.
 */
object ChatWidgetSpecRegistry {
    private val deletedSpec =
        ChatWidgetSpec(
            formatPreview = { msg, _ ->
                ChatRichContentFormatter.formatDeletedPreview(msg.direction == ChatDirection.OUTGOING)
            },
            searchableText = { _, _ -> "" },
        )

    private val photoSpec =
        ChatWidgetSpec(
            galleryCategory = ChatGalleryCategory.PHOTO,
            formatPreview = { msg, _ -> ChatRichContentFormatter.formatReplyPreview(msg) },
            searchableText = { msg, payload ->
                listOfNotNull(msg.body.takeIf { it.isNotBlank() }, payload?.fileName?.takeIf { it.isNotBlank() })
                    .joinToString(" ")
            },
        )

    private val videoSpec =
        ChatWidgetSpec(
            galleryCategory = ChatGalleryCategory.VIDEO,
            formatPreview = { msg, _ -> ChatRichContentFormatter.formatReplyPreview(msg) },
            searchableText = { msg, payload ->
                listOfNotNull(msg.body.takeIf { it.isNotBlank() }, payload?.fileName?.takeIf { it.isNotBlank() })
                    .joinToString(" ")
            },
        )

    private val fileSpec =
        ChatWidgetSpec(
            galleryCategory = ChatGalleryCategory.FILE,
            formatPreview = { msg, _ -> ChatRichContentFormatter.formatReplyPreview(msg) },
            searchableText = { msg, payload ->
                listOfNotNull(msg.body.takeIf { it.isNotBlank() }, payload?.fileName?.takeIf { it.isNotBlank() })
                    .joinToString(" ")
            },
        )

    private val audioSpec =
        ChatWidgetSpec(
            galleryCategory = ChatGalleryCategory.AUDIO,
            formatPreview = { msg, _ -> ChatRichContentFormatter.formatReplyPreview(msg) },
            searchableText = { msg, _ -> msg.body },
        )

    private val contactSpec =
        ChatWidgetSpec(
            formatPreview = { msg, _ -> ChatRichContentFormatter.formatReplyPreview(msg) },
            searchableText = { msg, payload ->
                listOfNotNull(
                    payload?.displayName?.takeIf { it.isNotBlank() },
                    payload?.organization?.takeIf { it.isNotBlank() },
                    msg.body.takeIf { it.isNotBlank() },
                ).joinToString(" ")
            },
        )

    private val locationSpec =
        ChatWidgetSpec(
            formatPreview = { msg, _ -> ChatRichContentFormatter.formatReplyPreview(msg) },
            searchableText = { msg, payload ->
                listOfNotNull(
                    payload?.label?.takeIf { it.isNotBlank() },
                    payload?.address?.takeIf { it.isNotBlank() },
                    msg.body.takeIf { it.isNotBlank() },
                ).joinToString(" ")
            },
        )

    private val callSpec =
        ChatWidgetSpec(
            formatPreview = { msg, _ -> ChatRichContentFormatter.formatReplyPreview(msg) },
            searchableText = { msg, _ -> msg.body },
        )

    private val miniAppCardSpec =
        ChatWidgetSpec(
            formatPreview = { msg, _ -> ChatRichContentFormatter.formatReplyPreview(msg) },
            searchableText = { msg, payload ->
                listOfNotNull(
                    msg.body.takeIf { it.isNotBlank() },
                    payload?.miniAppCardType?.takeIf { it.isNotBlank() },
                ).joinToString(" ")
            },
        )

    private val textSpec =
        ChatWidgetSpec(
            formatPreview = { msg, _ -> ChatRichContentFormatter.formatReplyPreview(msg) },
            searchableText = { msg, _ -> msg.body },
        )

    fun specFor(
        message: ChatMessageEntity,
        payload: ChatRichPayload? = parseChatPayloadCached(message.payloadJson),
    ): ChatWidgetSpec {
        if (message.isDeleted) return deletedSpec
        if (payload == null || message.messageType.equals(ChatMessageType.TEXT, ignoreCase = true)) {
            return textSpec
        }
        return when (message.messageType.uppercase()) {
            ChatMessageType.PHOTO -> photoSpec
            ChatMessageType.VIDEO -> videoSpec
            ChatMessageType.FILE -> fileSpec
            ChatMessageType.AUDIO -> audioSpec
            ChatMessageType.CONTACT -> contactSpec
            ChatMessageType.LOCATION -> locationSpec
            ChatMessageType.CALL -> callSpec
            ChatMessageType.MINI_APP_CARD -> miniAppCardSpec
            else -> textSpec
        }
    }
}
