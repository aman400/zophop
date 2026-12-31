package dev.zophop.p2p.handlers

import dev.zophop.data.CompanionDeviceEntity
import dev.zophop.data.CompanionRepository
import dev.zophop.data.CredentialRepository
import dev.zophop.domain.model.AppJson
import dev.zophop.p2p.PendingCompanionApproval
import dev.zophop.plugin.p2p.CompanionCapability
import dev.zophop.plugin.p2p.CompanionEventPacket
import dev.zophop.plugin.p2p.CompanionEventType
import dev.zophop.plugin.p2p.CompanionPairConfirmPacket
import dev.zophop.plugin.p2p.CompanionSasHelper
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pNetworkUtils
import dev.zophop.plugin.p2p.P2pPairRequest
import dev.zophop.plugin.p2p.P2pPairResponse
import dev.zophop.plugin.p2p.P2pPeerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

@Suppress("LongParameterList")
internal class CompanionPairingHandler(
    private val companionRepository: CompanionRepository,
    private val credentialRepository: CredentialRepository,
    private val epochId: String,
    private val hubMutex: Mutex,
    private val pendingApproval: MutableStateFlow<PendingCompanionApproval?>,
    private val knownCompanionIds: MutableSet<String>,
    private val onlinePeerIds: MutableStateFlow<Set<String>>,
    private val activeProxiedCalls: ConcurrentHashMap<String, String>,
    private val buildConfigSyncPayload: suspend (List<String>) -> dev.zophop.plugin.p2p.CompanionConfigSyncPayload,
    private val sendToCompanion: suspend (desktopPeerId: String, topic: String, body: String) -> Unit,
) {
    suspend fun handleCompanionPairRequest(
        req: P2pPairRequest,
        finalSharedSecret: String,
        normalizedPin: String,
        pairingToken: String,
    ): P2pPairResponse {
        val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        val existing = companionRepository.getDeviceByPeerId(req.senderPeerId)
        val activeCount = companionRepository.countActiveDevices()
        val alreadyActive = existing != null && !existing.isRevoked
        val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(identity.listenPort)

        if (!alreadyActive && activeCount >= P2pConstants.MAX_ACTIVE_COMPANION_DEVICES) {
            return P2pPairResponse(
                status = "LIMIT_REACHED",
                peerId = identity.peerId,
                deviceName = identity.deviceName,
                pinSha256 = identity.pinSha256,
                vpnEndpoint = localEndpoints.vpnEndpoint,
                lanEndpoint = localEndpoints.lanEndpoint,
                keyVersion = identity.keyVersion,
                role = P2pConstants.PAIRING_ROLE_COMPANION,
            )
        }

        val sasCode =
            CompanionSasHelper.deriveSixDigitCode(
                primaryPeerId = identity.peerId,
                companionPeerId = req.senderPeerId,
                sharedSecret = finalSharedSecret,
                pairingToken = pairingToken,
            )
        pendingApproval.value =
            PendingCompanionApproval(
                desktopPeerId = req.senderPeerId,
                deviceName = req.senderDeviceName.ifBlank { "Desktop Device" },
                platform = req.platform.ifBlank { "UNKNOWN" },
                pinSha256 = normalizedPin,
                sharedSecret = finalSharedSecret,
                sasCode = sasCode,
                requestedAtMs = System.currentTimeMillis(),
            )

        return P2pPairResponse(
            status = "PENDING_APPROVAL",
            peerId = identity.peerId,
            deviceName = identity.deviceName,
            pinSha256 = identity.pinSha256,
            vpnEndpoint = localEndpoints.vpnEndpoint,
            lanEndpoint = localEndpoints.lanEndpoint,
            keyVersion = identity.keyVersion,
            sharedSecretRotated = req.proposedSharedSecret.isNotBlank(),
            username = identity.username,
            role = P2pConstants.PAIRING_ROLE_COMPANION,
            approvalRequired = true,
            sasCode = sasCode,
            capabilities = CompanionCapability.DEFAULT_CAPABILITIES.toList(),
        )
    }

    suspend fun approvePendingCompanion(
        capabilities: Set<String> = CompanionCapability.DEFAULT_CAPABILITIES,
    ): Result<CompanionDeviceEntity> =
        hubMutex.withLock {
            val pending =
                pendingApproval.value
                    ?: return@withLock Result.failure(IllegalStateException("No pending companion request"))
            val activeCount = companionRepository.countActiveDevices()
            val existing = companionRepository.getDeviceByPeerId(pending.desktopPeerId)
            if ((existing == null || existing.isRevoked) && activeCount >= P2pConstants.MAX_ACTIVE_COMPANION_DEVICES) {
                pendingApproval.value = null
                return@withLock Result.failure(
                    IllegalStateException("Maximum of ${P2pConstants.MAX_ACTIVE_COMPANION_DEVICES} linked desktops reached"),
                )
            }

            val now = System.currentTimeMillis()
            val entity =
                CompanionDeviceEntity(
                    desktopPeerId = pending.desktopPeerId,
                    deviceName = pending.deviceName,
                    platform = pending.platform,
                    pinSha256 = pending.pinSha256,
                    sharedSecret = pending.sharedSecret,
                    capabilitiesJson = AppJson.encodeToString(capabilities.toList()),
                    linkedAtMs = now,
                    lastSeenAtMs = now,
                    lastAckedSeq = companionRepository.getLatestSeq(),
                    isRevoked = false,
                    revokedAtMs = 0L,
                )
            companionRepository.upsertDevice(entity)
            knownCompanionIds.add(entity.desktopPeerId.lowercase())
            pendingApproval.value = null

            val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            val confirm =
                CompanionPairConfirmPacket(
                    primaryPeerId = identity.peerId,
                    companionPeerId = entity.desktopPeerId,
                    status = "APPROVED",
                    sasCode = pending.sasCode,
                    capabilities = capabilities.toList(),
                    epochId = epochId,
                )
            sendToCompanion(entity.desktopPeerId, P2pConstants.COMPANION_PAIR_CONFIRM_TOPIC, AppJson.encodeToString(confirm))
            Result.success(entity)
        }

    suspend fun linkScannedCompanion(
        peer: P2pPeerConfig,
        platform: String = "DESKTOP",
        capabilities: Set<String> = CompanionCapability.DEFAULT_CAPABILITIES,
    ): Result<CompanionDeviceEntity> =
        hubMutex.withLock {
            val activeCount = companionRepository.countActiveDevices()
            val existing = companionRepository.getDeviceByPeerId(peer.peerId)
            if ((existing == null || existing.isRevoked) && activeCount >= P2pConstants.MAX_ACTIVE_COMPANION_DEVICES) {
                return@withLock Result.failure(
                    IllegalStateException("Maximum of ${P2pConstants.MAX_ACTIVE_COMPANION_DEVICES} linked desktops reached"),
                )
            }

            val now = System.currentTimeMillis()
            val entity =
                CompanionDeviceEntity(
                    desktopPeerId = peer.peerId,
                    deviceName = peer.name.ifBlank { peer.deviceName }.ifBlank { "Desktop Device" },
                    platform = platform.ifBlank { existing?.platform.orEmpty() }.ifBlank { "DESKTOP" },
                    pinSha256 = peer.pinSha256,
                    sharedSecret = peer.sharedSecret,
                    capabilitiesJson = AppJson.encodeToString(capabilities.toList()),
                    linkedAtMs = now,
                    lastSeenAtMs = now,
                    lastAckedSeq = companionRepository.getLatestSeq(),
                    isRevoked = false,
                    revokedAtMs = 0L,
                )
            companionRepository.upsertDevice(entity)
            knownCompanionIds.add(entity.desktopPeerId.lowercase())

            val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            val confirm =
                CompanionPairConfirmPacket(
                    primaryPeerId = identity.peerId,
                    companionPeerId = entity.desktopPeerId,
                    status = "APPROVED",
                    capabilities = capabilities.toList(),
                    epochId = epochId,
                )
            sendToCompanion(entity.desktopPeerId, P2pConstants.COMPANION_PAIR_CONFIRM_TOPIC, AppJson.encodeToString(confirm))
            Result.success(entity)
        }

    suspend fun rejectPendingCompanion() {
        val pending = pendingApproval.value ?: return
        pendingApproval.value = null
        val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        val confirm =
            CompanionPairConfirmPacket(
                primaryPeerId = identity.peerId,
                companionPeerId = pending.desktopPeerId,
                status = "REJECTED",
                sasCode = pending.sasCode,
                reason = "Declined by user on phone",
            )
        sendToCompanion(pending.desktopPeerId, P2pConstants.COMPANION_PAIR_CONFIRM_TOPIC, AppJson.encodeToString(confirm))
        P2pIdentityStore.findPeerByPeerId(credentialRepository, pending.desktopPeerId)?.let { peer ->
            credentialRepository.deleteCredential(peer.credentialId)
        }
    }

    suspend fun revokeCompanionDevice(
        desktopPeerId: String,
        notifyDesktop: Boolean = true,
    ) {
        companionRepository.revokeDevice(desktopPeerId)
        knownCompanionIds.remove(desktopPeerId.lowercase())
        onlinePeerIds.value = onlinePeerIds.value - desktopPeerId
        activeProxiedCalls.entries.removeIf { it.value.equals(desktopPeerId, ignoreCase = true) }

        if (notifyDesktop) {
            val revokedEvent =
                CompanionEventPacket(
                    seq = 0L,
                    epochId = epochId,
                    eventType = CompanionEventType.COMPANION_REVOKED,
                    entityId = desktopPeerId,
                )
            sendToCompanion(desktopPeerId, P2pConstants.COMPANION_EVENT_TOPIC, AppJson.encodeToString(revokedEvent))
        }
    }

    suspend fun removeCompanionDevice(
        desktopPeerId: String,
        notifyDesktop: Boolean = true,
    ) {
        revokeCompanionDevice(desktopPeerId, notifyDesktop = notifyDesktop)
        companionRepository.deleteDevice(desktopPeerId)
        P2pIdentityStore.findPeerByPeerId(credentialRepository, desktopPeerId)?.let { peer ->
            credentialRepository.deleteCredential(peer.credentialId)
        }
    }

    suspend fun updateCompanionCapabilities(
        desktopPeerId: String,
        capabilities: Set<String>,
    ) = withContext(Dispatchers.IO) {
        val valid = capabilities.filter(CompanionCapability::isValid).distinct()
        companionRepository.updateCapabilities(desktopPeerId, AppJson.encodeToString(valid))
        val configPayload = buildConfigSyncPayload(valid)
        val event =
            CompanionEventPacket(
                seq = 0L,
                epochId = epochId,
                eventType = CompanionEventType.CONFIG_SYNC,
                payloadJson = AppJson.encodeToString(configPayload),
            )
        sendToCompanion(desktopPeerId, P2pConstants.COMPANION_EVENT_TOPIC, AppJson.encodeToString(event))
    }
}
