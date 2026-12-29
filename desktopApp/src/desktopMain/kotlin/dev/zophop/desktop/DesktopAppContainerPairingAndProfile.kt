package dev.zophop.desktop

import dev.zophop.data.WorkflowExecutionLogEntity
import dev.zophop.domain.engine.WorkflowExecutionResult
import dev.zophop.domain.model.Workflow
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.p2p.ActivePairingValidationResult
import dev.zophop.plugin.p2p.CompanionCommandPacket
import dev.zophop.plugin.p2p.CompanionCommandType
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pCrypto
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pMessageSendRequest
import dev.zophop.plugin.p2p.P2pNetworkUtils
import dev.zophop.plugin.p2p.P2pPairingPayload
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pProfileSyncPayload
import kotlinx.coroutines.launch
import java.util.Base64
import java.util.UUID

suspend fun DesktopAppContainer.runWorkflowManually(workflow: Workflow): WorkflowExecutionResult {
    val result =
        workflowEngine.executeWorkflow(
            workflow = workflow,
            context =
                ExecutionContext(
                    mutableMapOf(
                        "body" to "Triggered from ZopHop Desktop",
                        "sender" to (mutableLocalIdentity.value?.deviceName ?: "Desktop"),
                    ),
                ),
            appContext = null,
        )
    val (status, logsText, errorReason) =
        when (result) {
            is WorkflowExecutionResult.Success ->
                Triple("SUCCESS", result.logs.joinToString("\n"), null)
            is WorkflowExecutionResult.PreconditionFailed ->
                Triple("PRECONDITION_FAILED", result.logs.joinToString("\n"), result.reason)
            is WorkflowExecutionResult.Failed ->
                Triple("FAILED", result.logs.joinToString("\n"), result.reason)
            is WorkflowExecutionResult.Ignored ->
                Triple("IGNORED", "", result.reason)
            is WorkflowExecutionResult.Cancelled ->
                Triple("CANCELLED", result.logs.joinToString("\n"), null)
        }
    workflowRepository.saveExecutionLog(
        WorkflowExecutionLogEntity(
            id = UUID.randomUUID().toString(),
            workflowId = workflow.id,
            status = status,
            timestamp = System.currentTimeMillis(),
            logs = logsText,
            errorReason = errorReason,
        ),
    )
    return result
}

internal fun DesktopAppContainer.validatePairingToken(token: String): ActivePairingValidationResult {
    val session = activePairingSession ?: return ActivePairingValidationResult(false, errorReason = "No active pairing session")
    if (System.currentTimeMillis() > session.expiresAtMs) {
        activePairingSession = null
        return ActivePairingValidationResult(false, errorReason = "Pairing session expired")
    }
    return if (token.isNotBlank() && token == session.token) {
        ActivePairingValidationResult(isValid = true, sharedSecret = session.sharedSecret)
    } else {
        ActivePairingValidationResult(false, errorReason = "Invalid pairing token")
    }
}

suspend fun DesktopAppContainer.createPairingSession(): DesktopAppContainer.PairingSession {
    val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
    mutableLocalIdentity.value = identity
    if (!p2pServer.isServerRunning()) {
        val settings = settingsRepository.getSettings()
        val port = p2pServer.start(identity, settings.p2pListenPort)
        mutableServerPort.value = port
    }
    val activePort = p2pServer.boundPort().takeIf { it > 0 } ?: identity.listenPort
    val endpoints = P2pNetworkUtils.detectLocalEndpoints(activePort)
    val token = P2pCrypto.generateNonce()
    val sharedSecret = P2pCrypto.generateSharedSecret()
    val qrUri =
        P2pPairingPayload(
            peerId = identity.peerId,
            deviceName = identity.deviceName,
            pinSha256 = identity.pinSha256,
            vpnEndpoint = endpoints.vpnEndpoint,
            lanEndpoint = endpoints.lanEndpoint,
            port = activePort,
            sharedSecret = sharedSecret,
            pairingToken = token,
            keyVersion = identity.keyVersion,
            username = identity.username,
        ).toQrUri()
    return DesktopAppContainer.PairingSession(
        token = token,
        sharedSecret = sharedSecret,
        expiresAtMs = System.currentTimeMillis() + 5 * 60_000L,
        qrUri = qrUri,
    ).also { activePairingSession = it }
}

suspend fun DesktopAppContainer.pairWithUri(rawUri: String): Result<P2pPeerConfig> =
    runCatching {
        val payload =
            P2pPairingPayload.parse(rawUri.trim())
                ?: throw IllegalArgumentException("Invalid ZopHop pairing URI")
        val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        val activePort = p2pServer.boundPort().takeIf { it > 0 } ?: identity.listenPort
        val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(activePort)
        val targetEndpoint =
            payload.vpnEndpoint.ifBlank { payload.lanEndpoint }
                .ifBlank { throw IllegalArgumentException("Pairing URI has no reachable endpoint") }
        val proposedSecret = payload.sharedSecret.ifBlank { P2pCrypto.generateSharedSecret() }
        val localPairProfile = buildProfileSyncPayload(identity)
        val isCompanionPair = payload.isCompanionPairing
        val handshake =
            p2pClient.sendPairHandshake(
                targetEndpoint = targetEndpoint,
                targetPinSha256 = payload.pinSha256,
                hmacSecret = proposedSecret,
                pairingToken = payload.pairingToken,
                proposedSharedSecret = proposedSecret,
                localIdentity = identity,
                localVpnEndpoint = localEndpoints.vpnEndpoint,
                localLanEndpoint = localEndpoints.lanEndpoint,
                localAvatarBase64 = localPairProfile.avatarBase64,
                localCoverBase64 = localPairProfile.coverBase64,
                role = if (isCompanionPair) P2pConstants.PAIRING_ROLE_COMPANION else P2pConstants.PAIRING_ROLE_PEER,
                platform = if (isCompanionPair) DesktopCompanionClient.detectDesktopPlatform() else "",
            ).getOrThrow()
        val resolvedPeerId = handshake.peerId.ifBlank { payload.peerId }
        val existing = P2pIdentityStore.findPeerByPeerId(credentialRepository, resolvedPeerId)
        val latestDeviceName = handshake.deviceName.ifBlank { payload.deviceName }
        val resolvedAvatarUri =
            if (handshake.avatarBase64.isNotBlank()) {
                resolveInboundProfileImagePath(
                    peerId = resolvedPeerId,
                    existingPath = existing?.avatarUri.orEmpty(),
                    encodedBase64 = handshake.avatarBase64,
                    maxBytes = DesktopProfileImageStore.MAX_REMOTE_AVATAR_BYTES,
                    isCover = false,
                )
            } else {
                existing?.avatarUri.orEmpty()
            }
        val resolvedCoverUri =
            if (handshake.coverBase64.isNotBlank()) {
                resolveInboundProfileImagePath(
                    peerId = resolvedPeerId,
                    existingPath = existing?.coverUri.orEmpty(),
                    encodedBase64 = handshake.coverBase64,
                    maxBytes = DesktopProfileImageStore.MAX_REMOTE_COVER_BYTES,
                    isCover = true,
                )
            } else {
                existing?.coverUri.orEmpty()
            }
        val (mergedPrimary, mergedFallback) =
            P2pIdentityStore.mergeEndpoints(
                existingPrimary = existing?.primaryEndpoint.orEmpty(),
                existingFallback = existing?.fallbackEndpoint.orEmpty(),
                incomingVpn = handshake.vpnEndpoint.ifBlank { payload.vpnEndpoint }.ifBlank { targetEndpoint },
                incomingLan = handshake.lanEndpoint.ifBlank { payload.lanEndpoint },
            )
        val peer =
            P2pPeerConfig(
                credentialId = existing?.credentialId.orEmpty(),
                name = P2pIdentityStore.resolveUpdatedPeerDisplayName(existing, latestDeviceName),
                peerId = resolvedPeerId,
                deviceName = latestDeviceName,
                username = handshake.username.ifBlank { payload.username }.ifBlank { existing?.username.orEmpty() },
                primaryEndpoint = mergedPrimary,
                fallbackEndpoint = mergedFallback,
                pinSha256 = handshake.pinSha256.ifBlank { payload.pinSha256 },
                previousPinSha256 = existing?.pinSha256?.takeIf { it != handshake.pinSha256.ifBlank { payload.pinSha256 } }.orEmpty(),
                sharedSecret = proposedSecret,
                previousSharedSecret = existing?.sharedSecret?.takeIf { it != proposedSecret }.orEmpty(),
                keyVersion = maxOf(existing?.keyVersion ?: 1, handshake.keyVersion),
                lastSeenAt = System.currentTimeMillis(),
                requireVpnOverride = existing?.requireVpnOverride,
                requireHealthCheckOverride = existing?.requireHealthCheckOverride,
                preconditionIds = existing?.preconditionIds.orEmpty(),
                maxAutoRetriesOverride = existing?.maxAutoRetriesOverride,
                avatarUri = resolvedAvatarUri,
                coverUri = resolvedCoverUri,
                remoteProfileUpdatedAt = maxOf(existing?.remoteProfileUpdatedAt ?: 0L, handshake.profileUpdatedAt),
                syncedLocalProfileUpdatedAt = maxOf(existing?.syncedLocalProfileUpdatedAt ?: 0L, localPairProfile.profileUpdatedAt),
            )
        if (isCompanionPair) {
            companionClient.sendUnlinkBestEffort(excludingPeerId = peer.peerId)
            val transition =
                PendingCompanionTransition(
                    primaryPeer = peer,
                    localIdentity = identity,
                    sasCode = handshake.sasCode,
                    avatarBase64 = handshake.avatarBase64,
                    coverBase64 = handshake.coverBase64,
                )
            val reloadCallback = onRequestStorageReload
            if (reloadCallback != null) {
                val currentSettings = settingsRepository.getSettings()
                settingsRepository.saveSettings(
                    DesktopCompanionClient.companionPendingSettings(
                        settings = currentSettings,
                        primaryPeerId = peer.peerId,
                        primaryDeviceName = peer.name.ifBlank { peer.deviceName },
                    ),
                )
                reloadCallback(true, transition)
            } else {
                companionClient.markPendingApproval(
                    primaryPeerId = peer.peerId,
                    primaryDeviceName = peer.name.ifBlank { peer.deviceName },
                    sasCode = handshake.sasCode,
                )
                runCatching {
                    DesktopCompanionClient.seedCompanionStorage(
                        appDirRoot = appDirRoot,
                        localIdentity = identity,
                        primaryPeer = peer,
                        avatarBase64 = handshake.avatarBase64,
                        coverBase64 = handshake.coverBase64,
                    )
                }
            }
        } else {
            P2pIdentityStore.upsertPeer(credentialRepository, peer, existing?.credentialId)
        }
        peer
    }

suspend fun DesktopAppContainer.updateLocalProfile(
    deviceName: String? = null,
    username: String? = null,
    avatarUri: String? = null,
    coverUri: String? = null,
): P2pIdentity {
    if (avatarUri == "") DesktopProfileImageStore.clearPeerImages(profileDir, DesktopProfileImageStore.SELF_PROFILE_ID, isCover = false)
    if (coverUri == "") DesktopProfileImageStore.clearPeerImages(profileDir, DesktopProfileImageStore.SELF_PROFILE_ID, isCover = true)
    val updated =
        P2pIdentityStore.updateLocalProfile(
            credentialRepository = credentialRepository,
            deviceName = deviceName,
            username = username,
            avatarUri = avatarUri,
            coverUri = coverUri,
        )
    mutableLocalIdentity.value = updated
    registerMdnsForIdentity(updated, mutableServerPort.value)
    if (companionClient.isCompanionMode()) {
        scope.launch {
            val basePayload = buildProfileSyncPayload(updated)
            val payload =
                basePayload.copy(
                    avatarBase64 = if (avatarUri != null) basePayload.avatarBase64 else "",
                    coverBase64 = if (coverUri != null) basePayload.coverBase64 else "",
                )
            val clearFlags =
                buildList {
                    if (avatarUri == "") add("clear_avatar")
                    if (coverUri == "") add("clear_cover")
                }.joinToString(",")
            companionClient.sendCommand(
                CompanionCommandPacket(
                    commandType = CompanionCommandType.UPDATE_LOCAL_PROFILE,
                    body = clearFlags,
                    payloadJson = TypingJson.encodeToString(payload),
                ),
            )
        }
    } else {
        scope.launch { syncLocalProfileToAllPeers(updated) }
    }
    return updated
}

suspend fun DesktopAppContainer.applyCompanionLocalProfile(payload: P2pProfileSyncPayload) {
    val current = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
    val nextAvatarPath =
        resolveInboundProfileImagePath(
            peerId = DesktopProfileImageStore.SELF_PROFILE_ID,
            existingPath = current.avatarUri,
            encodedBase64 = payload.avatarBase64,
            maxBytes = DesktopProfileImageStore.MAX_REMOTE_AVATAR_BYTES,
            isCover = false,
        )
    val nextCoverPath =
        resolveInboundProfileImagePath(
            peerId = DesktopProfileImageStore.SELF_PROFILE_ID,
            existingPath = current.coverUri,
            encodedBase64 = payload.coverBase64,
            maxBytes = DesktopProfileImageStore.MAX_REMOTE_COVER_BYTES,
            isCover = true,
        )
    val updated =
        P2pIdentityStore.updateLocalProfile(
            credentialRepository = credentialRepository,
            deviceName = payload.deviceName.takeIf { it.isNotBlank() },
            username = payload.username.takeIf { it.isNotBlank() },
            avatarUri = nextAvatarPath,
            coverUri = nextCoverPath,
        )
    mutableLocalIdentity.value = updated
}

suspend fun DesktopAppContainer.validateUsernameAvailable(raw: String): String? {
    val normalized = P2pIdentityStore.normalizeUsername(raw)
    if (!P2pIdentityStore.isValidUsername(normalized)) {
        return "3–24 chars: lowercase letters, digits, underscores; must start with a letter"
    }
    val localConflict =
        P2pIdentityStore.getAllPeers(credentialRepository).firstOrNull {
            it.username.equals(normalized, ignoreCase = true)
        }
    if (localConflict != null) {
        return "Already used by ${localConflict.deviceName.ifBlank { localConflict.name }}"
    }
    if (companionClient.isCompanionMode()) {
        val syncedConflict =
            companionClient.syncedPeers.value.firstOrNull {
                it.username.equals(normalized, ignoreCase = true)
            }
        if (syncedConflict != null) {
            return "Already used by ${syncedConflict.deviceName.ifBlank { syncedConflict.name }}"
        }
    }
    return null
}

internal fun DesktopAppContainer.buildProfileSyncPayload(localIdentity: P2pIdentity): P2pProfileSyncPayload {
    val avatarBytes =
        DesktopProfileImageStore.readProfileImageBytes(
            path = localIdentity.avatarUri,
            maxBytes = DesktopProfileImageStore.MAX_AVATAR_BYTES,
        )
    val coverBytes =
        DesktopProfileImageStore.readProfileImageBytes(
            path = localIdentity.coverUri,
            maxBytes = DesktopProfileImageStore.MAX_COVER_BYTES,
        )
    val encoder = Base64.getEncoder()
    return P2pProfileSyncPayload(
        profileUpdatedAt = localIdentity.profileUpdatedAt,
        deviceName = localIdentity.deviceName,
        username = localIdentity.username,
        avatarBase64 = avatarBytes?.let { encoder.encodeToString(it) }.orEmpty(),
        coverBase64 = coverBytes?.let { encoder.encodeToString(it) }.orEmpty(),
    )
}

suspend fun DesktopAppContainer.syncLocalProfileToAllPeers(identity: P2pIdentity? = null) {
    val localIdentity = identity ?: P2pIdentityStore.ensureLocalIdentity(credentialRepository)
    val payloadJson = TypingJson.encodeToString(buildProfileSyncPayload(localIdentity))
    val messageId = "${P2pConstants.PROFILE_EVENT_ID_PREFIX}${localIdentity.profileUpdatedAt}"
    val peers = P2pIdentityStore.getAllPeers(credentialRepository)
    peers.forEach { peer ->
        val outcome =
            runCatching {
                p2pClient.sendMessage(
                    P2pMessageSendRequest(
                        peer = peer,
                        localIdentity = localIdentity,
                        topic = P2pConstants.PROFILE_SYNC_TOPIC,
                        body = payloadJson,
                        messageId = messageId,
                        timeoutSeconds = 12L,
                    ),
                )
            }.getOrNull()
        if (outcome?.isSuccess == true) {
            P2pIdentityStore.markPeerLocalProfileSynced(credentialRepository, peer.peerId, localIdentity.profileUpdatedAt)
        }
    }
}

internal suspend fun DesktopAppContainer.handleInboundProfileSync(inbound: P2pInboundMessage) {
    val payload = runCatching { TypingJson.decodeFromString<P2pProfileSyncPayload>(inbound.body) }.getOrNull() ?: return
    val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, inbound.peerId) ?: return
    val incomingTs = payload.profileUpdatedAt
    if (incomingTs <= 0L || incomingTs < peer.remoteProfileUpdatedAt) return

    val nextAvatarPath =
        resolveInboundProfileImagePath(
            peerId = peer.peerId,
            existingPath = peer.avatarUri,
            encodedBase64 = payload.avatarBase64,
            maxBytes = DesktopProfileImageStore.MAX_REMOTE_AVATAR_BYTES,
            isCover = false,
        )
    val nextCoverPath =
        resolveInboundProfileImagePath(
            peerId = peer.peerId,
            existingPath = peer.coverUri,
            encodedBase64 = payload.coverBase64,
            maxBytes = DesktopProfileImageStore.MAX_REMOTE_COVER_BYTES,
            isCover = true,
        )
    P2pIdentityStore.updatePeerRemoteProfile(
        credentialRepository = credentialRepository,
        peerId = peer.peerId,
        avatarUri = nextAvatarPath,
        coverUri = nextCoverPath,
        remoteProfileUpdatedAt = incomingTs,
        deviceName = payload.deviceName,
        username = payload.username,
    )
}

internal fun DesktopAppContainer.resolveInboundProfileImagePath(
    peerId: String,
    existingPath: String,
    encodedBase64: String,
    maxBytes: Int,
    isCover: Boolean,
): String {
    val trimmed = encodedBase64.trim()
    if (trimmed.isEmpty()) {
        DesktopProfileImageStore.clearPeerImages(profileDir, peerId, isCover = isCover)
        return ""
    }
    val estimatedBytes = (trimmed.length * 3L) / 4L
    if (estimatedBytes > maxBytes) return existingPath
    val decoded = runCatching { Base64.getDecoder().decode(trimmed) }.getOrNull() ?: return existingPath
    if (decoded.isEmpty() || decoded.size > maxBytes) return existingPath
    return DesktopProfileImageStore
        .savePeerImageBytes(profileDir, peerId, decoded, isCover = isCover)
        .ifBlank { existingPath }
}

internal fun DesktopAppContainer.registerMdnsForIdentity(
    identity: P2pIdentity,
    port: Int,
) {
    val endpoints = if (port > 0) P2pNetworkUtils.detectLocalEndpoints(port) else null
    mdnsManager.start(
        peerId = identity.peerId,
        deviceName = identity.deviceName,
        port = port,
        pinSha256 = identity.pinSha256,
        username = identity.username,
        keyVersion = identity.keyVersion,
        vpnEndpoint = endpoints?.vpnEndpoint.orEmpty(),
        lanEndpoint = endpoints?.lanEndpoint.orEmpty(),
    )
}
