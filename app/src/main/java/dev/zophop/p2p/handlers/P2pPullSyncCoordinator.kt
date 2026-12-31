package dev.zophop.p2p.handlers

import android.content.Context
import dev.zophop.data.AppSettings
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.CredentialRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.p2p.P2pClient
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pCrypto
import dev.zophop.plugin.p2p.P2pEnvelope
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pNetworkUtils
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pProfileSyncPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap

internal data class PullControlBatch(
    val reactions: List<ChatReactionEntity> = emptyList(),
    val deletes: List<ChatMessageEntity> = emptyList(),
    val edits: List<ChatMessageEntity> = emptyList(),
) {
    val totalCount: Int
        get() = reactions.size + deletes.size + edits.size
}

/**
 * Coordinates pull-based P2P message synchronization, envelope construction, and pull acknowledgements.
 */
internal class P2pPullSyncCoordinator(
    private val appContext: Context,
    private val credentialRepository: CredentialRepository,
    private val settingsRepository: SettingsRepository,
    private val chatRepositoryProvider: () -> ChatRepository?,
    private val p2pClient: P2pClient,
    private val nowMs: () -> Long,
    private val resolveTrustedMdnsEndpoints: (P2pPeerConfig) -> List<String>,
    private val resolveEffectiveRequireVpn: (P2pPeerConfig) -> Boolean,
    private val isDeliveryPolicySatisfied: suspend (peer: P2pPeerConfig, settings: AppSettings, preconditionIdsJson: String, isVpnTransport: Boolean) -> Boolean,
    private val isVpnAllowedForControlSync: (peer: P2pPeerConfig, settings: AppSettings, isVpnTransport: Boolean) -> Boolean,
    private val buildProfileSyncPayload: suspend (P2pIdentity) -> P2pProfileSyncPayload,
    private val onInboundMessage: suspend (P2pInboundMessage) -> Int,
) {
    private val inFlightPullPeers = ConcurrentHashMap.newKeySet<String>()

    suspend fun pullAndProcessPendingMessages(
        peer: P2pPeerConfig,
        forceProfileSync: Boolean = false,
    ): Int =
        withContext(Dispatchers.IO) {
            if (peer.peerId.isBlank() || !inFlightPullPeers.add(peer.peerId)) return@withContext 0
            try {
                val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                val extras = resolveTrustedMdnsEndpoints(peer)
                val requireVpn = resolveEffectiveRequireVpn(peer)
                var totalPulled = 0
                var page = 0
                var hasMore = true
                while (page < MAX_PULL_PAGES && hasMore) {
                    page++
                    val pullRes =
                        p2pClient.pullPendingMessages(
                            peer = peer,
                            localIdentity = localIdentity,
                            limit = DEFAULT_PULL_LIMIT,
                            extraEndpoints = extras,
                            requireVpn = requireVpn,
                            includeProfile = forceProfileSync && page == 1,
                        )
                    val body = pullRes.getOrNull()
                    if (body == null || body.envelopes.isEmpty()) {
                        hasMore = false
                    } else {
                        val ackedIds = mutableListOf<String>()
                        for (envelope in body.envelopes) {
                            if (processPulledEnvelope(envelope, peer, localIdentity)) {
                                ackedIds += envelope.messageId
                                totalPulled++
                            }
                        }
                        if (ackedIds.isNotEmpty()) {
                            p2pClient.ackPulledMessages(
                                peer = peer,
                                localIdentity = localIdentity,
                                messageIds = ackedIds,
                                extraEndpoints = extras,
                                requireVpn = requireVpn,
                            )
                        }
                        hasMore = body.hasMore
                    }
                }
                totalPulled
            } finally {
                inFlightPullPeers.remove(peer.peerId)
            }
        }

    suspend fun processPulledEnvelope(
        envelope: P2pEnvelope,
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
    ): Boolean {
        val targetMatches =
            envelope.targetPeerId.isBlank() ||
                envelope.targetPeerId.equals(localIdentity.peerId, ignoreCase = true)
        val validMetadata =
            envelope.senderPeerId.equals(peer.peerId, ignoreCase = true) &&
                targetMatches &&
                envelope.messageId.isNotBlank() &&
                envelope.isEncrypted &&
                verifyPulledEnvelopeSignature(envelope, peer)
        val plaintext =
            if (validMetadata) {
                P2pCrypto.decryptE2eePayload(
                    encrypted = envelope.encryptedBody,
                    primarySecret = peer.sharedSecret,
                    previousSecret = peer.previousSharedSecret,
                )
            } else {
                null
            } ?: return false

        val allowLoopback = p2pClient.isLoopbackEndpointsAllowed()
        val validVpn =
            envelope.senderVpnEndpoint.trim().trimEnd('/').takeIf {
                P2pNetworkUtils.isValidPeerEndpointUrl(it, allowLoopback)
            }.orEmpty()
        val validLan =
            envelope.senderLanEndpoint.trim().trimEnd('/').takeIf {
                P2pNetworkUtils.isValidPeerEndpointUrl(it, allowLoopback)
            }.orEmpty()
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
                topic = envelope.topic.ifBlank { P2pConstants.DIRECT_CHAT_TOPIC },
                body = plaintext,
                timestamp = sanitizeInboundTimestamp(envelope.timestamp),
                keyVersion = envelope.keyVersion,
                credentialId = peer.credentialId,
                viaWebSocket = false,
            )
        onInboundMessage(inbound)
        return true
    }

    suspend fun countDeliverablePendingForPeer(
        peerId: String,
        isVpnTransport: Boolean,
    ): Int {
        val repo = chatRepositoryProvider()
        val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId)
        return if (peer == null || peer.sharedSecret.isBlank()) {
            0
        } else {
            val canControlSync = canDeliverControlSyncForPeer(peer, isVpnTransport)
            val pendingProfileCount =
                if (canControlSync && localIdentity.profileUpdatedAt > peer.syncedLocalProfileUpdatedAt) 1 else 0
            if (repo == null) {
                pendingProfileCount
            } else {
                val deliverableMsgs = filterDeliverableQueuedMessagesForPeer(peer, isVpnTransport).size
                val reactionCount = repo.getPendingOutgoingReactionsForPeer(peerId).size
                val deleteCount = repo.getPendingDeleteMessagesForPeer(peerId).size
                val editCount = repo.getPendingEditMessagesForPeer(peerId).size
                val deliverableReactions = if (reactionCount > 0 && canControlSync) reactionCount else 0
                val deliverableDeletes = if (deleteCount > 0 && canControlSync) deleteCount else 0
                val deliverableEdits = if (editCount > 0 && canControlSync) editCount else 0
                deliverableMsgs + deliverableReactions + deliverableDeletes + deliverableEdits + pendingProfileCount
            }
        }
    }

    suspend fun buildPullEnvelopesForPeer(
        peerId: String,
        limit: Int,
        isVpnTransport: Boolean = false,
    ): List<P2pEnvelope> {
        val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return emptyList()
        if (peer.sharedSecret.isBlank()) return emptyList()
        val safeLimit = limit.coerceIn(1, 100)
        val queued = filterDeliverableQueuedMessagesForPeer(peer, isVpnTransport).take(safeLimit)
        val repo = chatRepositoryProvider()
        val canControlSync = canDeliverControlSyncForPeer(peer, isVpnTransport)
        val controlLimit = (safeLimit - queued.size).coerceAtLeast(0)
        val batch = loadPullControlBatch(repo, peerId, controlLimit, canControlSync)
        val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        val totalItems = queued.size + batch.totalCount
        val needsProfileSync =
            canControlSync &&
                localIdentity.profileUpdatedAt > peer.syncedLocalProfileUpdatedAt &&
                totalItems < safeLimit
        if (totalItems == 0 && !needsProfileSync) {
            return emptyList()
        }
        val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(localIdentity.listenPort)
        return buildList {
            addAll(P2pEnvelopeFactory.createQueuedMessageEnvelopes(appContext, queued, peer, localIdentity, localEndpoints, nowMs))
            addAll(P2pEnvelopeFactory.createReactionEnvelopes(batch.reactions, peer, localIdentity, localEndpoints, nowMs))
            addAll(P2pEnvelopeFactory.createDeleteEnvelopes(batch.deletes, peer, localIdentity, localEndpoints, nowMs))
            addAll(P2pEnvelopeFactory.createEditEnvelopes(batch.edits, peer, localIdentity, localEndpoints, nowMs))
            if (needsProfileSync) {
                add(
                    P2pEnvelopeFactory.createProfileSyncEnvelope(
                        peer = peer,
                        localIdentity = localIdentity,
                        localEndpoints = localEndpoints,
                        profilePayload = buildProfileSyncPayload(localIdentity),
                    ),
                )
            }
        }
    }

    suspend fun buildForcedProfileEnvelopeForPeer(
        peerId: String,
        isVpnTransport: Boolean,
    ): P2pEnvelope? {
        val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return null
        if (peer.sharedSecret.isBlank()) return null
        if (!canDeliverControlSyncForPeer(peer, isVpnTransport)) return null
        val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(localIdentity.listenPort)
        val ts = localIdentity.profileUpdatedAt.takeIf { it > 0L } ?: nowMs()
        val payload =
            buildProfileSyncPayload(localIdentity).let {
                if (it.profileUpdatedAt > 0L) it else it.copy(profileUpdatedAt = ts)
            }
        return P2pClient.createSignedEncryptedEnvelope(
            peer = peer,
            localIdentity = localIdentity,
            messageId = "${P2pConstants.PROFILE_EVENT_ID_PREFIX}$ts",
            topic = P2pConstants.PROFILE_SYNC_TOPIC,
            body = AppJson.encodeToString(payload),
            messageTimestampMs = ts,
            localVpnEndpoint = localEndpoints.vpnEndpoint,
            localLanEndpoint = localEndpoints.lanEndpoint,
        )
    }

    suspend fun handlePullAckFromPeer(
        peerId: String,
        messageIds: List<String>,
    ): Int {
        val repo = chatRepositoryProvider()
        val deliveredCount = repo?.markPeerMessagesDelivered(peerId, messageIds) ?: 0
        val syncedReactions = repo?.markReactionsSyncedByEventIds(peerId, messageIds) ?: 0
        val deleteTargetIds =
            messageIds
                .filter { it.startsWith(ChatRichLimits.DELETE_EVENT_ID_PREFIX) }
                .map { it.removePrefix(ChatRichLimits.DELETE_EVENT_ID_PREFIX) }
        val syncedDeletes =
            if (deleteTargetIds.isNotEmpty()) {
                repo?.markDeletesSynced(deleteTargetIds) ?: 0
            } else {
                0
            }
        val editTargetIds =
            messageIds
                .filter { it.startsWith(ChatRichLimits.EDIT_EVENT_ID_PREFIX) }
                .map { it.removePrefix(ChatRichLimits.EDIT_EVENT_ID_PREFIX).substringBeforeLast('_') }
                .filter { it.isNotBlank() }
        val syncedEdits =
            if (editTargetIds.isNotEmpty()) {
                repo?.markEditsSynced(editTargetIds) ?: 0
            } else {
                0
            }
        val profileAckCount =
            messageIds
                .filter { it.startsWith(P2pConstants.PROFILE_EVENT_ID_PREFIX) }
                .mapNotNull { it.removePrefix(P2pConstants.PROFILE_EVENT_ID_PREFIX).toLongOrNull() }
                .maxOrNull()
                ?.let { ts ->
                    P2pIdentityStore.markPeerLocalProfileSynced(credentialRepository, peerId, ts)
                    1
                } ?: 0
        return deliveredCount + syncedReactions + syncedDeletes + syncedEdits + profileAckCount
    }

    private fun verifyPulledEnvelopeSignature(
        envelope: P2pEnvelope,
        peer: P2pPeerConfig,
    ): Boolean {
        if (envelope.signature.isBlank() || envelope.nonce.isBlank()) return false
        val unsignedBytes = AppJson.encodeToString(envelope.copy(signature = "")).toByteArray(StandardCharsets.UTF_8)
        val canonical =
            P2pCrypto.buildCanonicalSignaturePayload(
                method = "POST",
                path = P2pConstants.PATH_PULL,
                peerId = envelope.senderPeerId,
                timestamp = envelope.timestamp,
                nonce = envelope.nonce,
                keyVersion = envelope.keyVersion,
                bodyBytes = unsignedBytes,
            )
        return P2pCrypto.verifyHmacWithRotation(
            signature = envelope.signature,
            canonicalPayload = canonical,
            primarySecret = peer.sharedSecret,
            previousSecret = peer.previousSharedSecret,
        )
    }

    private fun sanitizeInboundTimestamp(rawTimestamp: Long): Long {
        val current = nowMs()
        return when {
            rawTimestamp <= 0L -> current
            rawTimestamp > current + MAX_FUTURE_TIMESTAMP_SKEW_MS -> current + MAX_FUTURE_TIMESTAMP_SKEW_MS
            else -> rawTimestamp
        }
    }

    private fun canDeliverControlSyncForPeer(
        peer: P2pPeerConfig,
        isVpnTransport: Boolean,
    ): Boolean = isVpnAllowedForControlSync(peer, settingsRepository.getSettings(), isVpnTransport)

    private suspend fun loadPullControlBatch(
        repo: ChatRepository?,
        peerId: String,
        limit: Int,
        canControlSync: Boolean,
    ): PullControlBatch {
        if (repo == null || limit <= 0 || !canControlSync) {
            return PullControlBatch()
        }
        val reactions = repo.getPendingOutgoingReactionsForPeer(peerId).take(limit)
        val remainingAfterReactions = (limit - reactions.size).coerceAtLeast(0)
        val deletes =
            if (remainingAfterReactions > 0) {
                repo.getPendingDeleteMessagesForPeer(peerId).take(remainingAfterReactions)
            } else {
                emptyList()
            }
        val remainingAfterDeletes = (remainingAfterReactions - deletes.size).coerceAtLeast(0)
        val edits =
            if (remainingAfterDeletes > 0) {
                repo.getPendingEditMessagesForPeer(peerId).take(remainingAfterDeletes)
            } else {
                emptyList()
            }
        return PullControlBatch(reactions = reactions, deletes = deletes, edits = edits)
    }

    private suspend fun filterDeliverableQueuedMessagesForPeer(
        peer: P2pPeerConfig,
        isVpnTransport: Boolean,
    ): List<ChatMessageEntity> {
        val repo = chatRepositoryProvider() ?: return emptyList()
        val queued = repo.getQueuedOutgoingMessagesForPeer(peer.peerId)
        if (queued.isEmpty()) return emptyList()
        val settings = settingsRepository.getSettings()
        val policyCache = HashMap<String, Boolean>()
        return queued.filter { msg ->
            val payloadObj = ChatRichContentCodec.parsePayload(msg.payloadJson)
            val requiresStreamTransfer =
                payloadObj != null &&
                    payloadObj.sizeBytes > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES &&
                    payloadObj.blobId.isBlank()
            if (requiresStreamTransfer) {
                false
            } else {
                val cacheKey = "${peer.peerId}:${msg.preconditionIdsJson}:$isVpnTransport"
                policyCache.getOrPut(cacheKey) {
                    isDeliveryPolicySatisfied(peer, settings, msg.preconditionIdsJson, isVpnTransport)
                }
            }
        }
    }

    companion object {
        private const val DEFAULT_PULL_LIMIT = 50
        private const val MAX_PULL_PAGES = 10
        private const val MAX_FUTURE_TIMESTAMP_SKEW_MS = 5 * 60_000L
    }
}
