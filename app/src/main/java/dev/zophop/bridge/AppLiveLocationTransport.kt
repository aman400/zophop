package dev.zophop.bridge

import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.CredentialRepository
import dev.zophop.data.LiveLocationMode
import dev.zophop.domain.model.AppJson
import dev.zophop.feature.location.engine.LiveLocationTransport
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pLiveLocationControlPayload
import dev.zophop.plugin.p2p.P2pLiveLocationUpdatePayload
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AppLiveLocationTransport
    @Inject
    constructor(
        private val credentialRepository: CredentialRepository,
        private val chatRepository: ChatRepository,
        private val p2pServiceManager: P2pServiceManager,
    ) : LiveLocationTransport {
        override suspend fun sendLiveLocationUpdate(
            peerId: String,
            payload: P2pLiveLocationUpdatePayload,
        ): Boolean {
            val peer = P2pIdentityStore.getAllPeers(credentialRepository).firstOrNull { it.peerId == peerId }
                ?: return false
            val json = AppJson.encodeToString(payload)
            return p2pServiceManager.sendDirectChatMessage(
                peer = peer,
                body = json,
                topic = P2pConstants.LIVE_LOCATION_UPDATE_TOPIC,
                requireVpn = false,
                timeoutSecondsOverride = 4L,
            ).isSuccess
        }

        override suspend fun sendLiveLocationControl(
            peerId: String,
            topic: String,
            payload: P2pLiveLocationControlPayload,
        ): Boolean {
            val peer = P2pIdentityStore.getAllPeers(credentialRepository).firstOrNull { it.peerId == peerId }
                ?: return false
            val json = AppJson.encodeToString(payload)
            return p2pServiceManager.sendDirectChatMessage(
                peer = peer,
                body = json,
                topic = topic,
                requireVpn = false,
                timeoutSecondsOverride = 5L,
            ).isSuccess
        }

        override suspend fun createAndSendLiveLocationAnchorMessage(
            peerId: String,
            chatId: String,
            sessionId: String,
            mode: String,
            expiresAtMs: Long,
            isApproximate: Boolean,
            latitude: Double,
            longitude: Double,
            accuracyMeters: Float,
        ): String {
            val peer = P2pIdentityStore.getAllPeers(credentialRepository).firstOrNull { it.peerId == peerId }
            val nowMs = System.currentTimeMillis()
            val messageId = UUID.randomUUID().toString()
            val label =
                if (mode == LiveLocationMode.ALWAYS) {
                    "Always-On Live Location"
                } else {
                    "Live Location"
                }
            val payload =
                ChatRichPayload(
                    latitude = latitude,
                    longitude = longitude,
                    accuracyMeters = accuracyMeters,
                    label = label,
                    liveSessionId = sessionId,
                    liveMode = mode,
                    liveExpiresAtMs = expiresAtMs,
                    isLiveActive = true,
                    isApproximate = isApproximate,
                    locationUpdatedAtMs = nowMs,
                )
            val payloadJson = ChatRichContentCodec.encodePayload(payload)
            val entity =
                ChatMessageEntity(
                    id = messageId,
                    chatId = chatId,
                    chatTitle = peer?.deviceName?.ifBlank { peerId } ?: peerId,
                    sender = "You",
                    body = label,
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.PENDING,
                    timestamp = nowMs,
                    targetPeerId = peerId,
                    messageType = ChatMessageType.LOCATION,
                    payloadJson = payloadJson,
                    isRead = true,
                )
            chatRepository.saveMessage(entity)
            p2pServiceManager.enqueueAndSyncOutgoingMessage(entity)
            return messageId
        }
    }
