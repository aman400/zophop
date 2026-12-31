package dev.zophop.p2p.handlers

import android.content.Context
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichLimits
import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.p2p.LocalNetworkEndpoints
import dev.zophop.plugin.p2p.P2pClient
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pEnvelope
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pProfileSyncPayload

/**
 * Pure factory for building signed/encrypted outbound [P2pEnvelope] batches.
 */
internal object P2pEnvelopeFactory {
    fun createQueuedMessageEnvelopes(
        appContext: Context,
        queued: List<ChatMessageEntity>,
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        localEndpoints: LocalNetworkEndpoints,
        nowMs: () -> Long,
    ): List<P2pEnvelope> =
        queued.mapNotNull { msg ->
            val wireBody = encodeWirePayloadForMessage(appContext, msg) ?: return@mapNotNull null
            P2pClient.createSignedEncryptedEnvelope(
                peer = peer,
                localIdentity = localIdentity,
                messageId = msg.id,
                topic = msg.topic.ifBlank { P2pConstants.DIRECT_CHAT_TOPIC },
                body = wireBody,
                messageTimestampMs = msg.timestamp.takeIf { it > 0L } ?: nowMs(),
                localVpnEndpoint = localEndpoints.vpnEndpoint,
                localLanEndpoint = localEndpoints.lanEndpoint,
            )
        }

    fun createReactionEnvelopes(
        pendingReactions: List<ChatReactionEntity>,
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        localEndpoints: LocalNetworkEndpoints,
        nowMs: () -> Long,
    ): List<P2pEnvelope> =
        pendingReactions.mapNotNull { reaction ->
            val eventId = reaction.lastEventId.trim()
            if (eventId.isBlank()) return@mapNotNull null
            val wireBody =
                ChatRichContentCodec.encodeReactionWireBody(
                    targetMessageId = reaction.messageId,
                    emoji = reaction.emoji,
                    removed = reaction.isRemoved,
                    updatedAt = reaction.updatedAt,
                )
            P2pClient.createSignedEncryptedEnvelope(
                peer = peer,
                localIdentity = localIdentity,
                messageId = eventId,
                topic = ChatRichLimits.REACTION_TOPIC,
                body = wireBody,
                messageTimestampMs = reaction.updatedAt.takeIf { it > 0L } ?: nowMs(),
                localVpnEndpoint = localEndpoints.vpnEndpoint,
                localLanEndpoint = localEndpoints.lanEndpoint,
            )
        }

    fun createDeleteEnvelopes(
        pendingDeletes: List<ChatMessageEntity>,
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        localEndpoints: LocalNetworkEndpoints,
        nowMs: () -> Long,
    ): List<P2pEnvelope> =
        pendingDeletes.map { deletedMsg ->
            val wireBody =
                ChatRichContentCodec.encodeDeleteWireBody(
                    targetMessageId = deletedMsg.id,
                    deletedAt = deletedMsg.deletedAt,
                )
            P2pClient.createSignedEncryptedEnvelope(
                peer = peer,
                localIdentity = localIdentity,
                messageId = "${ChatRichLimits.DELETE_EVENT_ID_PREFIX}${deletedMsg.id}",
                topic = ChatRichLimits.DELETE_TOPIC,
                body = wireBody,
                messageTimestampMs = deletedMsg.deletedAt.takeIf { it > 0L } ?: nowMs(),
                localVpnEndpoint = localEndpoints.vpnEndpoint,
                localLanEndpoint = localEndpoints.lanEndpoint,
            )
        }

    fun createEditEnvelopes(
        pendingEdits: List<ChatMessageEntity>,
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        localEndpoints: LocalNetworkEndpoints,
        nowMs: () -> Long,
    ): List<P2pEnvelope> =
        pendingEdits.map { editedMsg ->
            val wireBody =
                ChatRichContentCodec.encodeEditWireBody(
                    targetMessageId = editedMsg.id,
                    newBody = editedMsg.body,
                    editedAt = editedMsg.editedAt,
                )
            P2pClient.createSignedEncryptedEnvelope(
                peer = peer,
                localIdentity = localIdentity,
                messageId = "${ChatRichLimits.EDIT_EVENT_ID_PREFIX}${editedMsg.id}_${editedMsg.editedAt}",
                topic = ChatRichLimits.EDIT_TOPIC,
                body = wireBody,
                messageTimestampMs = editedMsg.editedAt.takeIf { it > 0L } ?: nowMs(),
                localVpnEndpoint = localEndpoints.vpnEndpoint,
                localLanEndpoint = localEndpoints.lanEndpoint,
            )
        }

    fun createProfileSyncEnvelope(
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        localEndpoints: LocalNetworkEndpoints,
        profilePayload: P2pProfileSyncPayload,
    ): P2pEnvelope =
        P2pClient.createSignedEncryptedEnvelope(
            peer = peer,
            localIdentity = localIdentity,
            messageId = "${P2pConstants.PROFILE_EVENT_ID_PREFIX}${localIdentity.profileUpdatedAt}",
            topic = P2pConstants.PROFILE_SYNC_TOPIC,
            body = AppJson.encodeToString(profilePayload),
            messageTimestampMs = localIdentity.profileUpdatedAt,
            localVpnEndpoint = localEndpoints.vpnEndpoint,
            localLanEndpoint = localEndpoints.lanEndpoint,
        )

    fun encodeWirePayloadForMessage(
        appContext: Context,
        message: ChatMessageEntity,
    ): String? {
        val type = message.messageType.ifBlank { ChatMessageType.TEXT }
        val needsMedia =
            type == ChatMessageType.PHOTO ||
                type == ChatMessageType.FILE ||
                type == ChatMessageType.AUDIO ||
                type == ChatMessageType.VIDEO
        val payloadObj = if (needsMedia) ChatRichContentCodec.parsePayload(message.payloadJson) else null
        val hasBlobId = payloadObj != null && payloadObj.blobId.isNotBlank()
        val canReadLocalMedia = needsMedia && payloadObj != null && !hasBlobId

        val declaredTooLarge =
            canReadLocalMedia && payloadObj.sizeBytes > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES
        val storedFileSize =
            if (canReadLocalMedia && !declaredTooLarge && payloadObj.mediaId.isNotBlank()) {
                ChatMediaStore.getMediaFile(appContext, payloadObj.mediaId)?.length() ?: 0L
            } else {
                0L
            }
        val fileTooLarge = storedFileSize > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES + 4096L
        if (declaredTooLarge || fileTooLarge) return null

        val mediaBytes =
            if (canReadLocalMedia && payloadObj.mediaId.isNotBlank()) {
                ChatMediaStore.readDecryptedMedia(appContext, payloadObj.mediaId)
            } else {
                null
            }
        val isMissingMedia = needsMedia && mediaBytes == null && !hasBlobId
        val isTooLargeForInline =
            needsMedia &&
                mediaBytes != null &&
                mediaBytes.size > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES

        return if (isMissingMedia || isTooLargeForInline) {
            null
        } else {
            runCatching {
                ChatRichContentCodec.encodeOutgoingMessageWireBody(message, if (hasBlobId) null else mediaBytes)
            }.getOrNull()
        }
    }
}
