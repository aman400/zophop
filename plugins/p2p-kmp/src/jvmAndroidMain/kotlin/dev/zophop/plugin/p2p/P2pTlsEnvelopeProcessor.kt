package dev.zophop.plugin.p2p

import dev.zophop.data.CredentialRepository
import dev.zophop.domain.model.AppJson
import java.nio.charset.StandardCharsets

internal data class EnvelopeProcessResult(
    val triggeredCount: Int = 0,
    val error: String? = null,
)

internal class P2pTlsEnvelopeProcessor(
    private val credentialRepository: CredentialRepository,
    private val nonceCache: NonceReplayCache,
    private val messageIdCache: NonceReplayCache,
    private val messageHandler: P2pServerMessageHandler,
    private val sanitizeEndpoint: (String) -> String,
) {
    suspend fun processWebSocketTextFrame(
        text: String,
        identity: P2pIdentity,
    ): P2pMessageAck {
        val envelope =
            runCatching { AppJson.decodeFromString<P2pEnvelope>(text) }.getOrNull()
                ?: return P2pMessageAck(status = "error", messageId = "", receiverPeerId = identity.peerId)
        return processWebSocketEnvelope(envelope, identity, listOf(P2pConstants.PATH_WS))
    }

    suspend fun processWebSocketEnvelope(
        envelope: P2pEnvelope,
        identity: P2pIdentity,
        expectedCanonicalPaths: List<String>,
    ): P2pMessageAck {
        val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, envelope.senderPeerId)
        val isAuthorized =
            peer != null &&
                P2pCrypto.isTimestampFresh(envelope.timestamp) &&
                nonceCache.recordIfFresh(envelope.senderPeerId, envelope.nonce) &&
                expectedCanonicalPaths.any { path ->
                    verifyWebSocketEnvelopeSignature(envelope, peer, path)
                }

        return if (!isAuthorized) {
            P2pMessageAck(status = "unauthorized", messageId = envelope.messageId, receiverPeerId = identity.peerId)
        } else {
            val result = processVerifiedEnvelope(envelope, checkNotNull(peer), identity, viaWebSocket = true)
            if (result.error != null) {
                P2pMessageAck(status = "error", messageId = envelope.messageId, receiverPeerId = identity.peerId)
            } else {
                P2pMessageAck(
                    status = "ok",
                    messageId = envelope.messageId,
                    receiverPeerId = identity.peerId,
                    triggeredWorkflows = result.triggeredCount,
                    serverKeyVersion = identity.keyVersion,
                )
            }
        }
    }

    suspend fun processVerifiedEnvelope(
        envelope: P2pEnvelope,
        peer: P2pPeerConfig,
        identity: P2pIdentity,
        viaWebSocket: Boolean,
    ): EnvelopeProcessResult {
        val targetMismatch =
            envelope.targetPeerId.isNotBlank() &&
                !envelope.targetPeerId.equals(identity.peerId, ignoreCase = true)
        val requiresEncryption =
            envelope.topic.equals(P2pConstants.DIRECT_CHAT_TOPIC, ignoreCase = true) ||
                envelope.topic.equals(P2pConstants.CALL_SIGNAL_TOPIC, ignoreCase = true) ||
                envelope.topic.equals(P2pConstants.FILE_TRANSFER_SIGNAL_TOPIC, ignoreCase = true) ||
                envelope.topic.startsWith("zophop.chat.", ignoreCase = true)
        val plaintextRejected = requiresEncryption && !envelope.isEncrypted
        val plaintextBody =
            if (!targetMismatch && !plaintextRejected) {
                if (envelope.isEncrypted) {
                    P2pCrypto.decryptE2eePayload(
                        encrypted = envelope.encryptedBody,
                        primarySecret = peer.sharedSecret,
                        previousSecret = peer.previousSharedSecret,
                    )
                } else {
                    envelope.body
                }
            } else {
                null
            }

        return when {
            targetMismatch -> EnvelopeProcessResult(error = "Target peerId mismatch")
            plaintextRejected -> EnvelopeProcessResult(error = "Encrypted payload required for chat topic")
            envelope.messageId.isBlank() -> EnvelopeProcessResult(error = "Missing messageId")
            plaintextBody == null -> EnvelopeProcessResult(error = "Failed to decrypt E2EE payload")
            !messageIdCache.recordIfFresh(peer.peerId, envelope.messageId) -> {
                maybeUpdateSenderEndpoints(envelope, peer)
                EnvelopeProcessResult(triggeredCount = 0)
            }
            else -> {
                maybeUpdateSenderEndpoints(envelope, peer)
                val validVpn = sanitizeEndpoint(envelope.senderVpnEndpoint)
                val validLan = sanitizeEndpoint(envelope.senderLanEndpoint)
                val senderPrimary = validVpn.ifBlank { validLan }
                val peerIp =
                    senderPrimary
                        .substringAfter("://", "")
                        .substringBefore(':')
                        .ifBlank { peer.primaryEndpoint.substringAfter("://", "").substringBefore(':') }
                val vpnIface =
                    when {
                        validVpn.isNotBlank() -> "vpn"
                        validLan.isNotBlank() -> "lan"
                        else -> ""
                    }
                val inbound =
                    P2pInboundMessage(
                        messageId = envelope.messageId,
                        peerId = peer.peerId,
                        peerName = envelope.senderDeviceName.ifBlank { peer.deviceName.ifBlank { peer.name } },
                        peerIp = peerIp,
                        vpnInterface = vpnIface,
                        topic = envelope.topic.ifBlank { "message" },
                        body = plaintextBody,
                        timestamp = envelope.timestamp,
                        keyVersion = envelope.keyVersion,
                        credentialId = peer.credentialId,
                        viaWebSocket = viaWebSocket,
                    )
                EnvelopeProcessResult(triggeredCount = messageHandler.onMessageReceived(inbound))
            }
        }
    }

    private fun verifyWebSocketEnvelopeSignature(
        envelope: P2pEnvelope,
        peer: P2pPeerConfig,
        canonicalPath: String = P2pConstants.PATH_WS,
    ): Boolean {
        val unsignedBytes = AppJson.encodeToString(envelope.copy(signature = "")).toByteArray(StandardCharsets.UTF_8)
        val canonical =
            P2pCrypto.buildCanonicalSignaturePayload(
                method = "POST",
                path = canonicalPath,
                peerId = envelope.senderPeerId,
                timestamp = envelope.timestamp,
                nonce = envelope.nonce,
                keyVersion = envelope.keyVersion,
                bodyBytes = unsignedBytes,
            )
        return P2pCrypto.verifyHmacWithRotation(envelope.signature, canonical, peer.sharedSecret, peer.previousSharedSecret)
    }

    private suspend fun maybeUpdateSenderEndpoints(
        envelope: P2pEnvelope,
        peer: P2pPeerConfig,
    ) {
        val incomingVpn = sanitizeEndpoint(envelope.senderVpnEndpoint)
        val incomingLan = sanitizeEndpoint(envelope.senderLanEndpoint)
        if (incomingVpn.isBlank() && incomingLan.isBlank() && envelope.senderDeviceName.isBlank()) return

        val (nextPrimary, nextFallback) =
            P2pIdentityStore.mergeEndpoints(
                existingPrimary = peer.primaryEndpoint,
                existingFallback = peer.fallbackEndpoint,
                incomingVpn = incomingVpn,
                incomingLan = incomingLan,
            )
        val currentPrimary = peer.primaryEndpoint.trim().trimEnd('/')
        val currentFallback = peer.fallbackEndpoint.trim().trimEnd('/')
        val nameChanged = envelope.senderDeviceName.isNotBlank() && envelope.senderDeviceName != peer.deviceName
        if (nextPrimary != currentPrimary || nextFallback != currentFallback || nameChanged) {
            P2pIdentityStore.updatePeerEndpoints(
                credentialRepository = credentialRepository,
                peerId = peer.peerId,
                primaryEndpoint = nextPrimary,
                fallbackEndpoint = nextFallback,
                deviceName = envelope.senderDeviceName,
            )
        }
    }
}
