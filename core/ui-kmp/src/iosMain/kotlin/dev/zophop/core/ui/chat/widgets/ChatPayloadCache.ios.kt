package dev.zophop.core.ui.chat.widgets

import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichPayload

private const val MAX_PARSED_PAYLOAD_CACHE = 256

private val parsedPayloadCache = LinkedHashMap<String, ChatRichPayload?>()

actual fun parseChatPayloadCached(payloadJson: String): ChatRichPayload? {
    if (payloadJson.isBlank()) return null
    parsedPayloadCache[payloadJson]?.let { return it }
    val parsed = ChatRichContentCodec.parsePayload(payloadJson)
    if (parsed != null) {
        if (parsedPayloadCache.size >= MAX_PARSED_PAYLOAD_CACHE) {
            parsedPayloadCache.keys.firstOrNull()?.let { parsedPayloadCache.remove(it) }
        }
        parsedPayloadCache[payloadJson] = parsed
    }
    return parsed
}
