package dev.zophop.data

import dev.zophop.domain.model.AppJson
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToLong

object ChatMessageType {
    const val TEXT = "TEXT"
    const val PHOTO = "PHOTO"
    const val FILE = "FILE"
    const val AUDIO = "AUDIO"
    const val VIDEO = "VIDEO"
    const val CONTACT = "CONTACT"
    const val LOCATION = "LOCATION"
    const val CALL = "CALL"
    const val MINI_APP_CARD = "MINI_APP_CARD"
}

object ChatRichLimits {
    const val MAX_ATTACHMENT_BYTES = Long.MAX_VALUE // Streaming paths are bounded by available disk space
    const val MAX_IN_MEMORY_ATTACHMENT_BYTES = 16 * 1024 * 1024 // 16 MiB cap for ByteArray-only helpers
    const val MAX_ZMEDIA1_BLOB_BYTES = 60L * 1024L * 1024L * 1024L // 60 GiB safety cap under AES-GCM's ~64 GiB single-IV limit
    const val BLOB_CHUNK_SIZE_BYTES = 2L * 1024L * 1024L // 2 MiB chunk size for Blob Server uploads
    const val MIN_FREE_DISK_MARGIN_BYTES = 64L * 1024L * 1024L // 64 MiB safety margin for storage preflight checks
    const val MAX_INLINE_TRANSFER_BYTES = 1_572_864 // 1.5 MiB inline Base64 limit for direct P2P wire packets
    const val WEBRTC_BLOCK_SIZE_BYTES = 262_144 // 256 KiB storage & integrity block size for WebRTC transfers
    const val WEBRTC_FRAME_SIZE_BYTES = 16_384 // 16 KiB SCTP wire frame size for WebRTC DataChannel
    const val MAX_AUDIO_ATTACHMENT_BYTES = 720_000 // ~703 KB keeps Base64 + JSON within 1 MiB WSS relay frames
    const val MAX_AUDIO_DURATION_MS = 10L * 60L * 1000L
    const val MAX_AUDIO_WAVEFORM_SAMPLES = 64
    const val MAX_THUMBNAIL_BYTES = 24 * 1024
    const val MAX_CAPTION_LENGTH = 4096
    const val MAX_FILENAME_LENGTH = 180
    const val MAX_REPLY_PREVIEW_LENGTH = 140
    const val MAX_LATITUDE = 90.0
    const val MAX_LONGITUDE = 180.0
    const val WIRE_PREFIX = "zophop-chat:v1:"
    const val WIRE_KIND_REACTION = "REACTION"
    const val WIRE_KIND_DELETE = "DELETE"
    const val WIRE_KIND_EDIT = "EDIT"
    const val WIRE_KIND_MINI_APP_ENVELOPE = "MINI_APP_ENVELOPE"
    const val REACTION_TOPIC = "chat_reaction"
    const val DELETE_TOPIC = "chat_delete"
    const val EDIT_TOPIC = "chat_edit"
    const val MINI_APP_ENVELOPE_TOPIC = "mini_app_envelope"
    const val DELETE_EVENT_ID_PREFIX = "del_"
    const val EDIT_EVENT_ID_PREFIX = "edit_"
    const val LOCAL_SELF_REACTOR_ID = "__self__"
}

@Serializable
data class ChatContactField(
    val label: String = "",
    val value: String = "",
)

@Serializable
data class ChatRichPayload(
    val mediaId: String = "",
    val fileName: String = "",
    val mimeType: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val sizeBytes: Long = 0L,
    val sha256: String = "",
    val blobId: String = "",
    val blobEncryptionKey: String = "",
    // Typical states: COMPLETED, FAILED, CANCELLED, SUCCESS, UPLOADING, DOWNLOADING, IN_PROGRESS, PREPARING, PAUSED
    // WebRTC Direct P2P specific states: NEGOTIATING, CONNECTING, TRANSFERRING
    val transferStatus: String = "COMPLETED",
    val transferId: String = "",
    val transferMode: String = "",
    val bytesTransferred: Long = 0L,
    val transferPort: Int = 0,
    val transferToken: String = "",
    val completedChunks: Int = 0,
    val totalChunks: Int = 0,
    val chunkSize: Int = 524_288,
    val thumbnailBase64: String = "",
    val displayName: String = "",
    val phones: List<ChatContactField> = emptyList(),
    val emails: List<ChatContactField> = emptyList(),
    val organization: String = "",
    val vcard: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val label: String = "",
    val address: String = "",
    val pageCount: Int = 0,
    val albumId: String = "",
    val albumIndex: Int = 0,
    val albumTotal: Int = 0,
    val callId: String = "",
    val callMediaType: String = "",
    val callOutcome: String = "",
    val callDurationSeconds: Long = 0L,
    val durationMs: Long = 0L,
    val waveformSamples: List<Int> = emptyList(),
    val liveSessionId: String = "",
    val liveMode: String = "",
    val liveExpiresAtMs: Long = 0L,
    val liveStoppedAtMs: Long = 0L,
    val isLiveActive: Boolean = false,
    val isApproximate: Boolean = false,
    val bearingDegrees: Float = -1f,
    val speedMps: Float = -1f,
    val locationUpdatedAtMs: Long = 0L,
    val miniAppId: String = "",
    val miniAppCardType: String = "",
    val miniAppPayloadJson: String = "",
)

@Serializable
data class ChatReplyQuote(
    val messageId: String = "",
    val sender: String = "",
    val preview: String = "",
    val messageType: String = ChatMessageType.TEXT,
)

@Serializable
data class ChatWirePacket(
    val v: Int = 1,
    val kind: String = ChatMessageType.TEXT,
    val text: String = "",
    val replyTo: ChatReplyQuote? = null,
    val payload: ChatRichPayload? = null,
    val inlineDataBase64: String = "",
    val reactionTargetMessageId: String = "",
    val reactionEmoji: String = "",
    val reactionRemoved: Boolean = false,
    val reactionUpdatedAt: Long = 0L,
    val deleteTargetMessageId: String = "",
    val deletedAt: Long = 0L,
    val editTargetMessageId: String = "",
    val editedAt: Long = 0L,
    val miniAppId: String = "",
    val miniAppEnvelopeJson: String = "",
)

sealed interface DecodedChatWire {
    data class Message(
        val messageType: String,
        val body: String,
        val payload: ChatRichPayload?,
        val replyTo: ChatReplyQuote?,
        val mediaBytes: ByteArray?,
    ) : DecodedChatWire

    data class Reaction(
        val targetMessageId: String,
        val emoji: String,
        val removed: Boolean,
        val updatedAt: Long,
    ) : DecodedChatWire

    data class Delete(
        val targetMessageId: String,
        val deletedAt: Long,
    ) : DecodedChatWire

    data class Edit(
        val targetMessageId: String,
        val newBody: String,
        val editedAt: Long,
    ) : DecodedChatWire

    data class MiniAppEnvelope(
        val appId: String,
        val payloadJson: String,
    ) : DecodedChatWire

    data class Invalid(
        val reason: String,
    ) : DecodedChatWire
}

object ChatRichContentCodec {
    private const val PAYLOAD_CACHE_CAPACITY = 256
    private const val MAX_CACHED_PAYLOAD_JSON_CHARS = 4_096
    private val payloadCacheLock = platformCreateSynchronizedLock()
    private val parsedPayloadCache = LinkedHashMap<String, ChatRichPayload>(PAYLOAD_CACHE_CAPACITY)

    fun parsePayload(payloadJson: String): ChatRichPayload? {
        if (payloadJson.isBlank()) return null
        val canCache = payloadJson.length <= MAX_CACHED_PAYLOAD_JSON_CHARS
        val cached =
            if (canCache) {
                platformSynchronized(payloadCacheLock) {
                    parsedPayloadCache.remove(payloadJson)?.also {
                        parsedPayloadCache[payloadJson] = it
                    }
                }
            } else {
                null
            }
        return cached
            ?: runCatching { AppJson.decodeFromString<ChatRichPayload>(payloadJson) }
                .getOrNull()
                ?.also { parsed ->
                    if (canCache) {
                        platformSynchronized(payloadCacheLock) {
                            parsedPayloadCache.remove(payloadJson)
                            parsedPayloadCache[payloadJson] = parsed
                            if (parsedPayloadCache.size > PAYLOAD_CACHE_CAPACITY) {
                                val oldestKey = parsedPayloadCache.keys.firstOrNull()
                                if (oldestKey != null) parsedPayloadCache.remove(oldestKey)
                            }
                        }
                    }
                }
    }

    fun encodePayload(payload: ChatRichPayload?): String {
        if (payload == null) return ""
        return AppJson.encodeToString(payload)
    }

    fun encodeOutgoingMessageWireBody(
        message: ChatMessageEntity,
        mediaBytes: ByteArray? = null,
    ): String {
        val hasReply = message.replyToMessageId.isNotBlank()
        val type = message.messageType.ifBlank { ChatMessageType.TEXT }.uppercase()
        if (type == ChatMessageType.TEXT && !hasReply && message.payloadJson.isBlank()) {
            return message.body
        }
        val payload = parsePayload(message.payloadJson)
        val inlineBase64 =
            if (mediaBytes != null && mediaBytes.isNotEmpty()) {
                require(mediaBytes.size <= ChatRichLimits.MAX_INLINE_TRANSFER_BYTES) {
                    "Attachment exceeds ${ChatRichLimits.MAX_INLINE_TRANSFER_BYTES} bytes limit"
                }
                base64Encode(mediaBytes)
            } else {
                ""
            }
        val replyQuote =
            if (hasReply) {
                ChatReplyQuote(
                    messageId = message.replyToMessageId,
                    sender = message.replyToSender.take(80),
                    preview = message.replyToPreview.take(ChatRichLimits.MAX_REPLY_PREVIEW_LENGTH),
                    messageType = message.replyToType.ifBlank { ChatMessageType.TEXT },
                )
            } else {
                null
            }
        val packet =
            ChatWirePacket(
                v = 1,
                kind = type,
                text = message.body.take(ChatRichLimits.MAX_CAPTION_LENGTH),
                replyTo = replyQuote,
                payload = payload,
                inlineDataBase64 = inlineBase64,
            )
        return ChatRichLimits.WIRE_PREFIX + AppJson.encodeToString(packet)
    }

    fun encodeReactionWireBody(
        targetMessageId: String,
        emoji: String,
        removed: Boolean,
        updatedAt: Long,
    ): String {
        val packet =
            ChatWirePacket(
                v = 1,
                kind = ChatRichLimits.WIRE_KIND_REACTION,
                reactionTargetMessageId = targetMessageId.trim(),
                reactionEmoji = emoji.trim(),
                reactionRemoved = removed,
                reactionUpdatedAt = updatedAt,
            )
        return ChatRichLimits.WIRE_PREFIX + AppJson.encodeToString(packet)
    }

    fun encodeDeleteWireBody(
        targetMessageId: String,
        deletedAt: Long,
    ): String {
        val packet =
            ChatWirePacket(
                v = 1,
                kind = ChatRichLimits.WIRE_KIND_DELETE,
                deleteTargetMessageId = targetMessageId.trim(),
                deletedAt = deletedAt,
            )
        return ChatRichLimits.WIRE_PREFIX + AppJson.encodeToString(packet)
    }

    fun encodeEditWireBody(
        targetMessageId: String,
        newBody: String,
        editedAt: Long,
    ): String {
        val packet =
            ChatWirePacket(
                v = 1,
                kind = ChatRichLimits.WIRE_KIND_EDIT,
                text = newBody.take(ChatRichLimits.MAX_CAPTION_LENGTH),
                editTargetMessageId = targetMessageId.trim(),
                editedAt = editedAt,
            )
        return ChatRichLimits.WIRE_PREFIX + AppJson.encodeToString(packet)
    }

    fun encodeMiniAppEnvelopeWireBody(
        appId: String,
        payloadJson: String,
    ): String {
        val packet =
            ChatWirePacket(
                v = 1,
                kind = ChatRichLimits.WIRE_KIND_MINI_APP_ENVELOPE,
                miniAppId = appId.trim(),
                miniAppEnvelopeJson = payloadJson,
            )
        return ChatRichLimits.WIRE_PREFIX + AppJson.encodeToString(packet)
    }

    fun decodeWireBody(rawBody: String): DecodedChatWire {
        val decoded: DecodedChatWire =
            if (!rawBody.startsWith(ChatRichLimits.WIRE_PREFIX)) {
                DecodedChatWire.Message(
                    messageType = ChatMessageType.TEXT,
                    body = rawBody,
                    payload = null,
                    replyTo = null,
                    mediaBytes = null,
                )
            } else {
                val jsonStr = rawBody.removePrefix(ChatRichLimits.WIRE_PREFIX)
                val packet = runCatching { AppJson.decodeFromString<ChatWirePacket>(jsonStr) }.getOrNull()
                if (packet == null) {
                    DecodedChatWire.Invalid("Malformed rich chat wire packet")
                } else {
                    val kind = packet.kind.trim().uppercase()
                    when (kind) {
                        ChatRichLimits.WIRE_KIND_REACTION -> decodeReactionPacket(packet)
                        ChatRichLimits.WIRE_KIND_DELETE -> decodeDeletePacket(packet)
                        ChatRichLimits.WIRE_KIND_EDIT -> decodeEditPacket(packet)
                        ChatRichLimits.WIRE_KIND_MINI_APP_ENVELOPE -> decodeMiniAppEnvelopePacket(packet)
                        else -> decodeMessagePacket(kind, packet)
                    }
                }
            }
        return decoded
    }

    private fun decodeMiniAppEnvelopePacket(packet: ChatWirePacket): DecodedChatWire {
        val appId = packet.miniAppId.trim()
        val payloadJson = packet.miniAppEnvelopeJson
        if (appId.isBlank() || payloadJson.isBlank()) {
            return DecodedChatWire.Invalid("MiniAppEnvelope missing appId or payloadJson")
        }
        return DecodedChatWire.MiniAppEnvelope(
            appId = appId,
            payloadJson = payloadJson,
        )
    }

    private fun decodeDeletePacket(packet: ChatWirePacket): DecodedChatWire {
        val targetId = packet.deleteTargetMessageId.trim()
        if (targetId.isBlank()) {
            return DecodedChatWire.Invalid("Delete missing targetMessageId")
        }
        return DecodedChatWire.Delete(
            targetMessageId = targetId,
            deletedAt = packet.deletedAt,
        )
    }

    private fun decodeEditPacket(packet: ChatWirePacket): DecodedChatWire {
        val targetId = packet.editTargetMessageId.trim()
        val newBody = packet.text.take(ChatRichLimits.MAX_CAPTION_LENGTH)
        if (targetId.isBlank() || newBody.isBlank()) {
            return DecodedChatWire.Invalid("Edit missing targetMessageId or text")
        }
        return DecodedChatWire.Edit(
            targetMessageId = targetId,
            newBody = newBody,
            editedAt = packet.editedAt,
        )
    }

    private fun decodeReactionPacket(packet: ChatWirePacket): DecodedChatWire {
        val targetId = packet.reactionTargetMessageId.trim()
        val emoji = packet.reactionEmoji.trim().take(32)
        if (targetId.isBlank() || (!packet.reactionRemoved && emoji.isBlank())) {
            return DecodedChatWire.Invalid("Reaction missing targetMessageId or emoji")
        }
        return DecodedChatWire.Reaction(
            targetMessageId = targetId,
            emoji = emoji,
            removed = packet.reactionRemoved,
            updatedAt = packet.reactionUpdatedAt,
        )
    }

    private fun decodeMessagePacket(
        kind: String,
        packet: ChatWirePacket,
    ): DecodedChatWire {
        val cleanReply =
            packet.replyTo
                ?.takeIf { it.messageId.isNotBlank() }
                ?.let { q ->
                    q.copy(
                        messageId = q.messageId.trim(),
                        sender = q.sender.trim().take(80),
                        preview = q.preview.trim().take(ChatRichLimits.MAX_REPLY_PREVIEW_LENGTH),
                        messageType = q.messageType.trim().uppercase().ifBlank { ChatMessageType.TEXT },
                    )
                }
        val cleanText = packet.text.take(ChatRichLimits.MAX_CAPTION_LENGTH)

        return when (kind) {
            ChatMessageType.TEXT ->
                DecodedChatWire.Message(
                    messageType = ChatMessageType.TEXT,
                    body = cleanText,
                    payload = null,
                    replyTo = cleanReply,
                    mediaBytes = null,
                )
            ChatMessageType.PHOTO, ChatMessageType.FILE, ChatMessageType.AUDIO, ChatMessageType.VIDEO ->
                decodeMediaPacket(kind, packet, cleanText, cleanReply)
            ChatMessageType.CONTACT -> decodeContactPacket(packet, cleanText, cleanReply)
            ChatMessageType.LOCATION -> decodeLocationPacket(packet, cleanText, cleanReply)
            ChatMessageType.MINI_APP_CARD -> decodeMiniAppCardPacket(packet, cleanText, cleanReply)
            else ->
                DecodedChatWire.Message(
                    messageType = ChatMessageType.TEXT,
                    body = cleanText.ifBlank { "Unsupported message type ($kind)" },
                    payload = null,
                    replyTo = cleanReply,
                    mediaBytes = null,
                )
        }
    }

    private fun decodeMiniAppCardPacket(
        packet: ChatWirePacket,
        cleanText: String,
        cleanReply: ChatReplyQuote?,
    ): DecodedChatWire {
        val rawPayload = packet.payload ?: return DecodedChatWire.Invalid("Missing mini app card metadata")
        val appId = rawPayload.miniAppId.trim()
        if (appId.isBlank()) {
            return DecodedChatWire.Invalid("Mini app card missing miniAppId")
        }
        val cleanPayload =
            ChatRichPayload(
                miniAppId = appId.take(128),
                miniAppCardType = rawPayload.miniAppCardType.trim().take(64),
                miniAppPayloadJson = rawPayload.miniAppPayloadJson,
            )
        return DecodedChatWire.Message(
            messageType = ChatMessageType.MINI_APP_CARD,
            body = cleanText,
            payload = cleanPayload,
            replyTo = cleanReply,
            mediaBytes = null,
        )
    }

    private fun decodeMediaPacket(
        kind: String,
        packet: ChatWirePacket,
        cleanText: String,
        cleanReply: ChatReplyQuote?,
    ): DecodedChatWire {
        val rawPayload = packet.payload
        val mediaResult = decodeInlineMediaBytes(packet.inlineDataBase64, rawPayload?.sha256.orEmpty())
        return when {
            rawPayload == null -> DecodedChatWire.Invalid("Missing $kind metadata")
            mediaResult.errorReason != null -> DecodedChatWire.Invalid(mediaResult.errorReason)
            else -> {
                val mediaBytes = mediaResult.bytes
                val thumbBase64 =
                    rawPayload.thumbnailBase64.takeIf { thumb ->
                        thumb.isNotBlank() && ((thumb.length * 3) / 4) <= ChatRichLimits.MAX_THUMBNAIL_BYTES
                    }.orEmpty()
                val fallbackName =
                    when (kind) {
                        ChatMessageType.PHOTO -> "photo.jpg"
                        ChatMessageType.VIDEO -> "video.mp4"
                        ChatMessageType.AUDIO -> "voice.m4a"
                        else -> "file.bin"
                    }
                val fallbackMime =
                    when (kind) {
                        ChatMessageType.PHOTO -> "image/jpeg"
                        ChatMessageType.VIDEO -> "video/mp4"
                        ChatMessageType.AUDIO -> "audio/mp4"
                        else -> "application/octet-stream"
                    }
                val cleanPayload =
                    rawPayload.copy(
                        mediaId = sanitizeMediaId(rawPayload.mediaId),
                        fileName = sanitizeFileName(rawPayload.fileName.ifBlank { fallbackName }),
                        mimeType = rawPayload.mimeType.trim().take(120).ifBlank { fallbackMime },
                        blobId = rawPayload.blobId.trim().take(128),
                        blobEncryptionKey = rawPayload.blobEncryptionKey.trim().take(128),
                        transferStatus = rawPayload.transferStatus.trim().take(32).ifBlank { "COMPLETED" },
                        transferId = rawPayload.transferId.trim().take(64),
                        transferMode = rawPayload.transferMode.trim().take(32),
                        bytesTransferred = rawPayload.bytesTransferred.coerceAtLeast(0L),
                        completedChunks = rawPayload.completedChunks.coerceAtLeast(0),
                        totalChunks = rawPayload.totalChunks.coerceAtLeast(0),
                        chunkSize = rawPayload.chunkSize.coerceIn(1024, 1_048_576),
                        width = rawPayload.width.coerceIn(0, 16_384),
                        height = rawPayload.height.coerceIn(0, 16_384),
                        sizeBytes = mediaBytes?.size?.toLong() ?: rawPayload.sizeBytes.coerceAtLeast(0L),
                        sha256 = mediaBytes?.let(::sha256Hex) ?: rawPayload.sha256.trim().take(64),
                        thumbnailBase64 = thumbBase64,
                        pageCount = rawPayload.pageCount.coerceIn(0, 10_000),
                        albumId = rawPayload.albumId.trim().take(64),
                        albumIndex = rawPayload.albumIndex.coerceIn(0, 100),
                        albumTotal = rawPayload.albumTotal.coerceIn(0, 100),
                        durationMs = rawPayload.durationMs.coerceIn(0L, ChatRichLimits.MAX_AUDIO_DURATION_MS),
                        waveformSamples =
                            rawPayload.waveformSamples
                                .take(ChatRichLimits.MAX_AUDIO_WAVEFORM_SAMPLES)
                                .map { it.coerceIn(0, 100) },
                    )
                DecodedChatWire.Message(
                    messageType = kind,
                    body = cleanText,
                    payload = cleanPayload,
                    replyTo = cleanReply,
                    mediaBytes = mediaBytes,
                )
            }
        }
    }

    private data class MediaDecodeResult(
        val bytes: ByteArray? = null,
        val errorReason: String? = null,
    )

    private fun decodeInlineMediaBytes(
        inlineDataBase64: String,
        expectedSha256: String,
    ): MediaDecodeResult {
        if (inlineDataBase64.isBlank()) return MediaDecodeResult()
        val estimatedBytes = (inlineDataBase64.length * 3L) / 4L
        val decoded =
            if (estimatedBytes > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES + 64L) {
                null
            } else {
                runCatching { base64Decode(inlineDataBase64) }.getOrNull()
            }
        val error =
            when {
                estimatedBytes > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES + 64L ->
                    "Attachment exceeds ${ChatRichLimits.MAX_INLINE_TRANSFER_BYTES} bytes limit"
                decoded == null -> "Malformed attachment Base64"
                decoded.size > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES ->
                    "Attachment exceeds ${ChatRichLimits.MAX_INLINE_TRANSFER_BYTES} bytes limit"
                expectedSha256.isNotBlank() && !sha256Hex(decoded).equals(expectedSha256.trim(), ignoreCase = true) ->
                    "Attachment SHA-256 verification failed"
                else -> null
            }
        return if (error != null) MediaDecodeResult(errorReason = error) else MediaDecodeResult(bytes = decoded)
    }

    private fun decodeContactPacket(
        packet: ChatWirePacket,
        cleanText: String,
        cleanReply: ChatReplyQuote?,
    ): DecodedChatWire {
        val rawPayload = packet.payload ?: return DecodedChatWire.Invalid("Missing contact metadata")
        val cleanName = rawPayload.displayName.trim().take(120)
        val cleanPhones =
            rawPayload.phones
                .mapNotNull { field ->
                    val v = field.value.trim().take(48)
                    if (v.isBlank()) null else ChatContactField(field.label.trim().take(32), v)
                }.take(10)
        val cleanEmails =
            rawPayload.emails
                .mapNotNull { field ->
                    val v = field.value.trim().take(120)
                    if (v.isBlank()) null else ChatContactField(field.label.trim().take(32), v)
                }.take(10)
        if (cleanName.isBlank() && cleanPhones.isEmpty() && cleanEmails.isEmpty()) {
            return DecodedChatWire.Invalid("Empty contact payload")
        }
        val cleanPayload =
            ChatRichPayload(
                displayName = cleanName.ifBlank { cleanPhones.firstOrNull()?.value ?: cleanEmails.firstOrNull()?.value ?: "Contact" },
                phones = cleanPhones,
                emails = cleanEmails,
                organization = rawPayload.organization.trim().take(120),
                vcard = rawPayload.vcard.take(8192),
            )
        return DecodedChatWire.Message(
            messageType = ChatMessageType.CONTACT,
            body = cleanText,
            payload = cleanPayload,
            replyTo = cleanReply,
            mediaBytes = null,
        )
    }

    private fun decodeLocationPacket(
        packet: ChatWirePacket,
        cleanText: String,
        cleanReply: ChatReplyQuote?,
    ): DecodedChatWire {
        val rawPayload = packet.payload ?: return DecodedChatWire.Invalid("Missing location metadata")
        val lat = rawPayload.latitude
        val lng = rawPayload.longitude
        if (!isValidCoordinates(lat, lng)) {
            return DecodedChatWire.Invalid("Location coordinates out of bounds")
        }
        val cleanPayload =
            ChatRichPayload(
                latitude = lat,
                longitude = lng,
                accuracyMeters = rawPayload.accuracyMeters.takeIf { it.isFinite() && it >= 0f } ?: 0f,
                label = rawPayload.label.trim().take(120),
                address = rawPayload.address.trim().take(240),
                liveSessionId = rawPayload.liveSessionId.trim().take(120),
                liveMode = rawPayload.liveMode.trim().take(24),
                liveExpiresAtMs = rawPayload.liveExpiresAtMs.coerceAtLeast(0L),
                liveStoppedAtMs = rawPayload.liveStoppedAtMs.coerceAtLeast(0L),
                isLiveActive = rawPayload.isLiveActive,
                isApproximate = rawPayload.isApproximate,
                bearingDegrees = rawPayload.bearingDegrees.takeIf { it.isFinite() } ?: -1f,
                speedMps = rawPayload.speedMps.takeIf { it.isFinite() } ?: -1f,
                locationUpdatedAtMs = rawPayload.locationUpdatedAtMs.coerceAtLeast(0L),
            )
        return DecodedChatWire.Message(
            messageType = ChatMessageType.LOCATION,
            body = cleanText,
            payload = cleanPayload,
            replyTo = cleanReply,
            mediaBytes = null,
        )
    }

    private fun isValidCoordinates(
        lat: Double,
        lng: Double,
    ): Boolean {
        val finite = lat.isFinite() && lng.isFinite()
        val latValid = lat in -ChatRichLimits.MAX_LATITUDE..ChatRichLimits.MAX_LATITUDE
        val lngValid = lng in -ChatRichLimits.MAX_LONGITUDE..ChatRichLimits.MAX_LONGITUDE
        return finite && latValid && lngValid
    }

    private fun isAllowedFileNameChar(ch: Char): Boolean {
        val isPrintable = ch.code >= 32
        val isSeparator = ch == '/' || ch == '\\'
        return isPrintable && !isSeparator && ch != '\u0000'
    }

    fun sanitizeFileName(raw: String): String {
        val base = raw.replace('\\', '/').substringAfterLast('/').trim()
        val stripped =
            buildString {
                for (ch in base) {
                    if (isAllowedFileNameChar(ch)) {
                        append(ch)
                    }
                }
            }.trim().trimStart('.')
        return stripped.take(ChatRichLimits.MAX_FILENAME_LENGTH).ifBlank { "attachment.bin" }
    }

    fun sanitizeMediaId(raw: String): String {
        val filtered = raw.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(64)
        return filtered.ifBlank { randomUuid() }
    }

    fun sha256Hex(bytes: ByteArray): String = dev.zophop.data.sha256Hex(bytes)
}

object ChatRichContentFormatter {
    private fun pad2(value: Long): String = value.toString().padStart(2, '0')

    private fun formatFixed(
        value: Double,
        decimals: Int,
    ): String {
        val factor = 10.0.pow(decimals)
        val scaled = (value * factor).roundToLong()
        val sign = if (scaled < 0) "-" else ""
        val absScaled = abs(scaled)
        val whole = absScaled / factor.toLong()
        val frac = (absScaled % factor.toLong()).toString().padStart(decimals, '0')
        return "$sign$whole.$frac"
    }

    fun formatDeletedLabel(isOutgoing: Boolean): String =
        if (isOutgoing) "You deleted this message" else "This message was deleted"

    fun formatDeletedPreview(isOutgoing: Boolean): String =
        "🚫 ${formatDeletedLabel(isOutgoing)}"

    fun formatPreview(
        messageType: String,
        body: String,
        payloadJson: String,
    ): String {
        val normalizedType = messageType.trim().uppercase()
        val trimmedBody = ChatMarkdownParser.stripToPlainPreview(body.trim())
        val payload = ChatRichContentCodec.parsePayload(payloadJson)
        return when (normalizedType) {
            ChatMessageType.PHOTO ->
                if (trimmedBody.isNotBlank()) "📷 $trimmedBody" else "📷 Photo"
            ChatMessageType.VIDEO ->
                if (trimmedBody.isNotBlank()) "🎥 $trimmedBody" else "🎥 Video"
            ChatMessageType.FILE -> {
                val name = payload?.fileName?.ifBlank { null } ?: "File"
                if (trimmedBody.isNotBlank()) "📎 $name • $trimmedBody" else "📎 $name"
            }
            ChatMessageType.AUDIO -> {
                val durationLabel =
                    payload?.durationMs
                        ?.takeIf { it > 0L }
                        ?.let(::formatAudioDuration)
                val base =
                    if (durationLabel != null) {
                        "🎤 Voice message ($durationLabel)"
                    } else {
                        "🎤 Voice message"
                    }
                if (trimmedBody.isNotBlank()) "$base • $trimmedBody" else base
            }
            ChatMessageType.CONTACT -> {
                val name = payload?.displayName?.ifBlank { null } ?: "Contact"
                "👤 $name"
            }
            ChatMessageType.LOCATION -> {
                val place =
                    payload?.label?.ifBlank { null }
                        ?: payload?.address?.ifBlank { null }
                        ?: payload?.let {
                            "${formatFixed(it.latitude, 4)}, ${formatFixed(it.longitude, 4)}"
                        }
                        ?: "Location"
                "📍 $place"
            }
            ChatMessageType.CALL -> formatCallPreview(payload, trimmedBody)
            ChatMessageType.MINI_APP_CARD ->
                trimmedBody.ifBlank {
                    payload?.miniAppCardType?.takeIf { it.isNotBlank() }?.let { "🧩 $it" } ?: "🧩 Shared card"
                }
            else -> trimmedBody
        }
    }

    fun formatCallPreview(
        payload: ChatRichPayload?,
        fallbackBody: String = "",
    ): String {
        val isVideo = payload?.callMediaType?.equals("VIDEO", ignoreCase = true) == true
        val kindLabel = if (isVideo) "Video call" else "Voice call"
        val durationSec = payload?.callDurationSeconds ?: 0L
        val outcome = payload?.callOutcome?.uppercase().orEmpty()
        return when {
            outcome == "MISSED" -> "📞 Missed $kindLabel"
            outcome == "DECLINED" -> "📞 Declined $kindLabel"
            outcome == "BUSY" -> "📞 Busy $kindLabel"
            outcome == "CANCELED" -> "📞 Canceled $kindLabel"
            outcome == "FAILED" -> "📞 Unanswered $kindLabel"
            durationSec > 0L -> "📞 $kindLabel • ${formatCallDuration(durationSec)}"
            fallbackBody.isNotBlank() -> "📞 $fallbackBody"
            else -> "📞 $kindLabel"
        }
    }

    fun formatCallDuration(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val minutes = (safe % 3600L) / 60L
        val seconds = safe % 60L
        return when {
            hours > 0L -> "${hours}h ${pad2(minutes)}m ${pad2(seconds)}s"
            minutes > 0L -> "${minutes}m ${pad2(seconds)}s"
            else -> "${seconds}s"
        }
    }

    fun formatAudioDuration(durationMs: Long): String {
        val totalSeconds = (durationMs.coerceAtLeast(0L) + 500L) / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            "$hours:${pad2(minutes)}:${pad2(seconds)}"
        } else {
            "$minutes:${pad2(seconds)}"
        }
    }

    fun formatReplyPreview(message: ChatMessageEntity): String =
        formatPreview(message.messageType, message.body, message.payloadJson)
            .replace('\n', ' ')
            .trim()
            .take(ChatRichLimits.MAX_REPLY_PREVIEW_LENGTH)

    fun formatByteSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> "${formatFixed(safe / 1024.0, 1)} KB"
            else -> "${formatFixed(safe / (1024.0 * 1024.0), 2)} MB"
        }
    }

    fun formatCoordinates(
        latitude: Double,
        longitude: Double,
    ): String = "${formatFixed(latitude, 5)}, ${formatFixed(longitude, 5)}"

    fun extractSearchableFields(payloadJson: String): List<String> {
        val payload = ChatRichContentCodec.parsePayload(payloadJson) ?: return emptyList()
        return buildList {
            if (payload.fileName.isNotBlank()) add(payload.fileName)
            if (payload.displayName.isNotBlank()) add(payload.displayName)
            if (payload.organization.isNotBlank()) add(payload.organization)
            if (payload.label.isNotBlank()) add(payload.label)
            if (payload.address.isNotBlank()) add(payload.address)
            payload.phones.forEach { field ->
                if (field.value.isNotBlank()) add(field.value)
            }
            payload.emails.forEach { field ->
                if (field.value.isNotBlank()) add(field.value)
            }
        }
    }
}

object ChatTransferState {
    const val PREPARING = "PREPARING"
    const val NEGOTIATING = "NEGOTIATING"
    const val CONNECTING = "CONNECTING"
    const val UPLOADING = "UPLOADING"
    const val DOWNLOADING = "DOWNLOADING"
    const val IN_PROGRESS = "IN_PROGRESS"
    const val TRANSFERRING = "TRANSFERRING"
    const val RECONNECTING = "RECONNECTING"
    const val PAUSED = "PAUSED"
    const val CANCELLED = "CANCELLED"
    const val CANCELED = "CANCELED"
    const val FAILED = "FAILED"
    const val COMPLETED = "COMPLETED"
    const val SUCCESS = "SUCCESS"

    val ACTIVE_STATUSES: Set<String> =
        setOf(
            PREPARING,
            NEGOTIATING,
            CONNECTING,
            UPLOADING,
            DOWNLOADING,
            IN_PROGRESS,
            TRANSFERRING,
            RECONNECTING,
        )

    val TERMINAL_FAILURE_STATUSES: Set<String> = setOf(FAILED, CANCELLED, CANCELED)
    val COMPLETED_STATUSES: Set<String> = setOf(COMPLETED, SUCCESS)
    val RESUMABLE_STATUSES: Set<String> = setOf(PAUSED, FAILED, CANCELLED, CANCELED)
    val MEDIA_FILE_MESSAGE_TYPES: Set<String> =
        setOf(
            ChatMessageType.PHOTO,
            ChatMessageType.VIDEO,
            ChatMessageType.FILE,
            ChatMessageType.AUDIO,
        )

    fun normalizeStatus(raw: String): String = raw.trim().uppercase()

    fun isActiveTransfer(payload: ChatRichPayload?): Boolean {
        if (payload == null) return false
        val status = normalizeStatus(payload.transferStatus)
        return when {
            status in ACTIVE_STATUSES -> true
            status == PAUSED || status in TERMINAL_FAILURE_STATUSES || status in COMPLETED_STATUSES -> false
            else -> payload.totalChunks > 0 && payload.completedChunks < payload.totalChunks
        }
    }

    fun isPaused(payload: ChatRichPayload?): Boolean =
        payload != null && normalizeStatus(payload.transferStatus) == PAUSED

    fun isCancelled(payload: ChatRichPayload?): Boolean {
        val status = payload?.transferStatus?.let(::normalizeStatus).orEmpty()
        return status == CANCELLED || status == CANCELED
    }

    fun isFailed(payload: ChatRichPayload?): Boolean =
        payload != null && normalizeStatus(payload.transferStatus) == FAILED

    fun isCancelledOrFailed(payload: ChatRichPayload?): Boolean =
        isCancelled(payload) || isFailed(payload)

    fun isPausableTransfer(
        payload: ChatRichPayload?,
        isOutgoing: Boolean,
    ): Boolean {
        if (!isActiveTransfer(payload) || payload == null) return false
        val mode = normalizeStatus(payload.transferMode)
        return when {
            mode == "BLOB_SERVER" -> isOutgoing
            mode == "P2P_WEBRTC" -> true
            payload.sizeBytes > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES && payload.blobId.isBlank() -> true
            else -> false
        }
    }

    fun isResumableTransfer(
        payload: ChatRichPayload?,
        isOutgoing: Boolean,
    ): Boolean {
        if (payload == null) return false
        val status = normalizeStatus(payload.transferStatus)
        if (status !in RESUMABLE_STATUSES) return false
        return isOutgoing ||
            payload.sizeBytes > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES ||
            payload.blobId.isNotBlank() ||
            normalizeStatus(payload.transferMode) in setOf("P2P_WEBRTC", "BLOB_SERVER")
    }

    fun isMediaTransferComplete(
        message: ChatMessageEntity,
        parsedPayload: ChatRichPayload? =
            if (message.payloadJson.isBlank()) null else ChatRichContentCodec.parsePayload(message.payloadJson),
    ): Boolean {
        val msgType = message.messageType.trim().uppercase()
        return when {
            message.isDeleted -> false
            msgType !in MEDIA_FILE_MESSAGE_TYPES -> true
            parsedPayload == null || parsedPayload.mediaId.isBlank() -> false
            else -> {
                val status = normalizeStatus(parsedPayload.transferStatus)
                val hasBadStatus =
                    status in ACTIVE_STATUSES ||
                        status == PAUSED ||
                        status in TERMINAL_FAILURE_STATUSES
                val hasIncompleteChunks =
                    status !in COMPLETED_STATUSES &&
                        parsedPayload.totalChunks > 0 &&
                        parsedPayload.completedChunks < parsedPayload.totalChunks
                val outgoingFailed =
                    message.direction == ChatDirection.OUTGOING &&
                        message.deliveryStatus == ChatDeliveryStatus.FAILED
                !hasBadStatus && !hasIncompleteChunks && !outgoingFailed
            }
        }
    }
}
