package dev.zophop.plugin.p2p

import java.io.InputStream
import java.io.OutputStream

data class ActivePairingValidationResult(
    val isValid: Boolean,
    val sharedSecret: String = "",
    val errorReason: String = "",
)

/**
 * Handles inbound P2P messages, delivery receipts, authentication notifications, and live-location checks.
 */
interface P2pServerMessageHandler {
    suspend fun onMessageReceived(message: P2pInboundMessage): Int

    suspend fun onReceiptReceived(
        senderPeerId: String,
        messageIds: List<String>,
        status: String,
    ): Int = 0

    fun onPeerAuthenticatedRequest(peerId: String) {}

    suspend fun hasActiveLiveLocationForPeer(peerId: String): Boolean = false
}

/**
 * Handles P2P pairing validation, peer persistence callbacks, profile image/payload exchange, and companion pairing.
 */
interface P2pServerPairingHandler {
    fun validatePairingToken(pairingToken: String): ActivePairingValidationResult =
        ActivePairingValidationResult(false, errorReason = "No active pairing session on this device")

    suspend fun onPeerPaired(peer: P2pPeerConfig) {}

    suspend fun onPairProfileImageSave(
        peerId: String,
        avatarBase64: String,
        coverBase64: String,
    ): Pair<String, String> = "" to ""

    suspend fun onBuildLocalPairProfile(identity: P2pIdentity): P2pProfileSyncPayload? = null

    suspend fun onCompanionPairRequest(
        req: P2pPairRequest,
        finalSharedSecret: String,
        normalizedPin: String,
        primaryEndpoint: String,
        fallbackEndpoint: String,
        pairingToken: String,
    ): P2pPairResponse? = null

    companion object {
        val NoOp: P2pServerPairingHandler = object : P2pServerPairingHandler {}
    }
}

/**
 * Handles peer pull-sync queries and acknowledgements.
 */
interface P2pServerPullSyncHandler {
    suspend fun onCountPendingForPeer(
        peerId: String,
        isVpnTransport: Boolean,
    ): Int = 0

    suspend fun onPullPendingForPeer(
        peerId: String,
        limit: Int,
        isVpnTransport: Boolean,
    ): List<P2pEnvelope> = emptyList()

    suspend fun onPullAckFromPeer(
        peerId: String,
        messageIds: List<String>,
    ): Int = 0

    suspend fun onPullProfileForPeer(
        peerId: String,
        isVpnTransport: Boolean,
    ): P2pEnvelope? = null

    companion object {
        val NoOp: P2pServerPullSyncHandler = object : P2pServerPullSyncHandler {}
    }
}

/**
 * Handles companion media upload/download streaming over P2P TLS.
 */
interface P2pServerCompanionMediaHandler {
    val isUploadSupported: Boolean get() = false
    val isDownloadSupported: Boolean get() = false

    suspend fun onMediaUpload(
        peerId: String,
        mediaId: String,
        fileName: String,
        input: InputStream,
    ): Boolean = false

    suspend fun checkMediaDownload(
        peerId: String,
        mediaId: String,
    ): Int = 200

    suspend fun onMediaDownload(
        peerId: String,
        mediaId: String,
        output: OutputStream,
    ): Boolean = false

    companion object {
        val Disabled: P2pServerCompanionMediaHandler = object : P2pServerCompanionMediaHandler {}
    }
}
