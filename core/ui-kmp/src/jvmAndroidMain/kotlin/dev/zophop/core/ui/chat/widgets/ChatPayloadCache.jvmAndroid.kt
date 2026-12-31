package dev.zophop.core.ui.chat.widgets

import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichPayload
import java.util.Collections

private const val MAX_PARSED_PAYLOAD_CACHE = 256

private val parsedPayloadCache: MutableMap<String, ChatRichPayload?> =
    Collections.synchronizedMap(
        object : LinkedHashMap<String, ChatRichPayload?>(MAX_PARSED_PAYLOAD_CACHE, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ChatRichPayload?>?): Boolean =
                size > MAX_PARSED_PAYLOAD_CACHE
        },
    )

actual fun parseChatPayloadCached(payloadJson: String): ChatRichPayload? {
    if (payloadJson.isBlank()) return null
    parsedPayloadCache[payloadJson]?.let { return it }
    val parsed = ChatRichContentCodec.parsePayload(payloadJson)
    if (parsed != null) {
        parsedPayloadCache[payloadJson] = parsed
    }
    return parsed
}
