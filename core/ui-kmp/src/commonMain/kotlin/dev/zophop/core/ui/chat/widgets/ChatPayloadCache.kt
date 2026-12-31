package dev.zophop.core.ui.chat.widgets

import dev.zophop.data.ChatRichPayload

/**
 * Parses and caches [ChatRichPayload] instances keyed by raw JSON string.
 */
expect fun parseChatPayloadCached(payloadJson: String): ChatRichPayload?
