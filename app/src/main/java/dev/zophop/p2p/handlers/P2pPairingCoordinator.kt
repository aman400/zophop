package dev.zophop.p2p.handlers

import dev.zophop.data.CredentialRepository
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.p2p.P2pProfileSyncHelper
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.P2pClient
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pCrypto
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pNetworkUtils
import dev.zophop.plugin.p2p.P2pPairResponse
import dev.zophop.plugin.p2p.P2pPairingPayload
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pProfileSyncPayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Coordinates QR-code and mDNS PIN pairing handshakes, duplicate checks, and endpoint updates.
 */
internal class P2pPairingCoordinator(
    private val credentialRepository: CredentialRepository,
    private val p2pClient: P2pClient,
    private val profileSyncHelper: P2pProfileSyncHelper,
    private val discoveredMdnsPeers: StateFlow<List<DiscoveredMdnsPeer>>,
    private val serviceScope: CoroutineScope,
    private val buildProfileSyncPayload: (P2pIdentity) -> P2pProfileSyncPayload,
    private val onPairingEnabled: suspend () -> Unit,
    private val syncLocalProfileToPeer: suspend (P2pPeerConfig) -> Unit,
    private val sendPeerHello: suspend (P2pPeerConfig) -> Result<P2pPeerConfig>,
    private val mapPairingError: (Throwable?) -> String,
    private val pinTokenPrefix: String,
) {
    @Suppress("LongParameterList", "ReturnCount")
    suspend fun completeQrScanPairing(
        rawQrText: String,
        targetCredentialId: String?,
        customAlias: String,
        allowOfflineSave: Boolean,
        role: String,
    ): Result<P2pServiceManager.CompanionQrLinkResult> =
        withContext(Dispatchers.IO) {
            val payload =
                P2pPairingPayload.parse(rawQrText)
                    ?: return@withContext Result.failure(IllegalArgumentException("Invalid ZopHop P2P QR code"))
            val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            if (payload.peerId.equals(localIdentity.peerId, ignoreCase = true)) {
                return@withContext Result.failure(IllegalArgumentException("Cannot pair this device with itself"))
            }
            if (payload.sharedSecret.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("QR payload is missing shared pairing secret"))
            }
            duplicatePeerError(payload.peerId, targetCredentialId)?.let {
                return@withContext Result.failure(IllegalStateException(it))
            }

            val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(localIdentity.listenPort)
            val proposedSecret = P2pCrypto.generateSharedSecret()
            val candidates =
                listOf(payload.vpnEndpoint, payload.lanEndpoint)
                    .map { it.trim().trimEnd('/') }
                    .filter { it.isNotBlank() }
                    .distinct()

            val localPairProfile = buildProfileSyncPayload(localIdentity)
            var handshakeResponse: P2pPairResponse? = null
            var lastError: Throwable? = null
            for (endpoint in candidates) {
                val res =
                    p2pClient.sendPairHandshake(
                        targetEndpoint = endpoint,
                        targetPinSha256 = payload.pinSha256,
                        hmacSecret = payload.sharedSecret,
                        pairingToken = payload.pairingToken,
                        proposedSharedSecret = proposedSecret,
                        localIdentity = localIdentity,
                        localVpnEndpoint = localEndpoints.vpnEndpoint,
                        localLanEndpoint = localEndpoints.lanEndpoint,
                        localProfileUpdatedAt = localPairProfile.profileUpdatedAt,
                        localAvatarBase64 = localPairProfile.avatarBase64,
                        localCoverBase64 = localPairProfile.coverBase64,
                        role = role,
                    )
                if (res.isSuccess) {
                    handshakeResponse = res.getOrNull()
                    break
                }
                lastError = res.exceptionOrNull()
            }

            if (handshakeResponse == null && !allowOfflineSave) {
                return@withContext Result.failure(IOException(mapPairingError(lastError)))
            }

            val existing = findExistingPeer(payload.peerId, targetCredentialId)
            val (primaryEp, fallbackEp) =
                mergePeerEndpoints(
                    existing = existing,
                    incomingVpn = handshakeResponse?.vpnEndpoint,
                    fallbackVpn = payload.vpnEndpoint,
                    incomingLan = handshakeResponse?.lanEndpoint,
                    fallbackLan = payload.lanEndpoint,
                )
            val normalizedPin = P2pCrypto.normalizePin(handshakeResponse?.pinSha256 ?: payload.pinSha256)
            val activeSharedSecret =
                if (handshakeResponse?.sharedSecretRotated == true) proposedSecret else payload.sharedSecret
            val peerConfig =
                buildQrPairedPeerConfig(
                    payload = payload,
                    customAlias = customAlias,
                    existing = existing,
                    handshakeResponse = handshakeResponse,
                    primaryEndpoint = primaryEp,
                    fallbackEndpoint = fallbackEp,
                    normalizedPin = normalizedPin,
                    activeSharedSecret = activeSharedSecret,
                    localProfileUpdatedAt = localPairProfile.profileUpdatedAt,
                )
            val saved = P2pIdentityStore.upsertPeer(credentialRepository, peerConfig, existing?.credentialId)
            val savedPeer = P2pIdentityStore.credentialToPeer(saved)
            onPairingEnabled()
            if (role != P2pConstants.PAIRING_ROLE_COMPANION) {
                serviceScope.launch { syncLocalProfileToPeer(savedPeer) }
            }
            Result.success(
                P2pServiceManager.CompanionQrLinkResult(
                    peer = savedPeer,
                    platform = handshakeResponse?.platform.orEmpty(),
                ),
            )
        }

    @Suppress("ReturnCount")
    suspend fun completeMdnsPinPairing(
        discoveredPeer: DiscoveredMdnsPeer,
        shortPinCode: String,
        targetCredentialId: String? = null,
        customAlias: String = "",
    ): Result<P2pPeerConfig> =
        withContext(Dispatchers.IO) {
            val cleanedPin = shortPinCode.trim()
            if (cleanedPin.length != 6 || !cleanedPin.all { it.isDigit() }) {
                return@withContext Result.failure(IllegalArgumentException("Enter the 6-digit PIN shown on the peer device"))
            }
            val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            if (discoveredPeer.peerId.equals(localIdentity.peerId, ignoreCase = true)) {
                return@withContext Result.failure(IllegalArgumentException("Cannot pair this device with itself"))
            }
            duplicatePeerError(discoveredPeer.peerId, targetCredentialId)?.let {
                return@withContext Result.failure(IllegalStateException(it))
            }

            val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(localIdentity.listenPort)
            val proposedSecret = P2pCrypto.generateSharedSecret()
            val pinHmacSecret =
                P2pCrypto.derivePinPairingSecret(
                    shortPinCode = cleanedPin,
                    targetPeerId = discoveredPeer.peerId,
                    targetPinSha256 = discoveredPeer.pinSha256,
                )
            val candidates =
                listOf(discoveredPeer.vpnEndpoint, discoveredPeer.lanEndpoint)
                    .map { it.trim().trimEnd('/') }
                    .filter { it.isNotBlank() }
                    .distinct()
            if (candidates.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("No reachable endpoint advertised by mDNS peer"))
            }

            val localPairProfile = buildProfileSyncPayload(localIdentity)
            var response: P2pPairResponse? = null
            var lastError: Throwable? = null
            for (endpoint in candidates) {
                val res =
                    p2pClient.sendPairHandshake(
                        targetEndpoint = endpoint,
                        targetPinSha256 = discoveredPeer.pinSha256,
                        hmacSecret = pinHmacSecret,
                        pairingToken = "$pinTokenPrefix$cleanedPin",
                        proposedSharedSecret = proposedSecret,
                        localIdentity = localIdentity,
                        localVpnEndpoint = localEndpoints.vpnEndpoint,
                        localLanEndpoint = localEndpoints.lanEndpoint,
                        localProfileUpdatedAt = localPairProfile.profileUpdatedAt,
                        localAvatarBase64 = localPairProfile.avatarBase64,
                        localCoverBase64 = localPairProfile.coverBase64,
                    )
                if (res.isSuccess) {
                    response = res.getOrNull()
                    break
                }
                lastError = res.exceptionOrNull()
            }
            val pairResp = response ?: return@withContext Result.failure(IOException(mapPairingError(lastError)))

            val existing = findExistingPeer(discoveredPeer.peerId, targetCredentialId)
            val (primaryEp, fallbackEp) =
                mergePeerEndpoints(
                    existing = existing,
                    incomingVpn = pairResp.vpnEndpoint,
                    fallbackVpn = discoveredPeer.vpnEndpoint,
                    incomingLan = pairResp.lanEndpoint,
                    fallbackLan = discoveredPeer.lanEndpoint,
                )
            val normalizedPin = P2pCrypto.normalizePin(pairResp.pinSha256)
            val (resolvedUsername, resolvedAvatarUri, resolvedCoverUri) =
                resolvePairedProfileState(
                    peerId = discoveredPeer.peerId,
                    fallbackUsername = discoveredPeer.username,
                    handshakeResponse = pairResp,
                    existing = existing,
                )

            val peerConfig =
                P2pPeerConfig(
                    credentialId = existing?.credentialId.orEmpty(),
                    name = P2pIdentityStore.resolveUpdatedPeerDisplayName(existing, pairResp.deviceName, customAlias),
                    peerId = discoveredPeer.peerId,
                    deviceName = pairResp.deviceName,
                    username = resolvedUsername,
                    primaryEndpoint = primaryEp,
                    fallbackEndpoint = fallbackEp,
                    pinSha256 = normalizedPin,
                    previousPinSha256 = existing?.pinSha256?.takeIf { it != normalizedPin }.orEmpty(),
                    sharedSecret = proposedSecret,
                    previousSharedSecret = existing?.sharedSecret?.takeIf { it != proposedSecret }.orEmpty(),
                    keyVersion = maxOf(existing?.keyVersion ?: 1, pairResp.keyVersion),
                    lastSeenAt = System.currentTimeMillis(),
                    requireVpnOverride = existing?.requireVpnOverride,
                    requireHealthCheckOverride = existing?.requireHealthCheckOverride,
                    preconditionIds = existing?.preconditionIds.orEmpty(),
                    maxAutoRetriesOverride = existing?.maxAutoRetriesOverride,
                    avatarUri = resolvedAvatarUri,
                    coverUri = resolvedCoverUri,
                    remoteProfileUpdatedAt = maxOf(existing?.remoteProfileUpdatedAt ?: 0L, pairResp.profileUpdatedAt),
                    syncedLocalProfileUpdatedAt =
                        maxOf(existing?.syncedLocalProfileUpdatedAt ?: 0L, localPairProfile.profileUpdatedAt),
                )
            val saved = P2pIdentityStore.upsertPeer(credentialRepository, peerConfig, existing?.credentialId)
            val savedPeer = P2pIdentityStore.credentialToPeer(saved)
            onPairingEnabled()
            serviceScope.launch { syncLocalProfileToPeer(savedPeer) }
            Result.success(savedPeer)
        }

    suspend fun refreshPeerFromMdns(discoveredPeer: DiscoveredMdnsPeer): Result<P2pPeerConfig> =
        withContext(Dispatchers.IO) {
            val existing =
                P2pIdentityStore.findPeerByPeerId(credentialRepository, discoveredPeer.peerId)
                    ?: return@withContext Result.failure(IllegalArgumentException("Peer is not paired yet"))
            val incomingPin = P2pCrypto.normalizePin(discoveredPeer.pinSha256)
            val matchesKnownPin =
                P2pCrypto.constantTimeEquals(incomingPin, P2pCrypto.normalizePin(existing.pinSha256)) ||
                    (
                        existing.previousPinSha256.isNotBlank() &&
                            P2pCrypto.constantTimeEquals(incomingPin, P2pCrypto.normalizePin(existing.previousPinSha256))
                    )
            if (!matchesKnownPin) {
                return@withContext Result.failure(
                    SecurityException("mDNS peer TLS pin does not match paired peer — use Re-pair QR instead"),
                )
            }
            val updated =
                P2pIdentityStore.mergePeerEndpoints(
                    credentialRepository = credentialRepository,
                    peerId = existing.peerId,
                    incomingVpnEndpoint = discoveredPeer.vpnEndpoint,
                    incomingLanEndpoint = discoveredPeer.lanEndpoint,
                    deviceName = discoveredPeer.deviceName,
                ) ?: return@withContext Result.failure(IllegalStateException("Failed to update peer"))
            val helloResult = sendPeerHello(updated)
            Result.success(helloResult.getOrDefault(updated))
        }

    fun resolveTrustedMdnsEndpoints(peer: P2pPeerConfig): List<String> {
        val mdns =
            discoveredMdnsPeers.value.firstOrNull {
                it.peerId.equals(peer.peerId, ignoreCase = true)
            } ?: return emptyList()
        val normalizedMdnsPin = P2pCrypto.normalizePin(mdns.pinSha256)
        val matchesKnownPin =
            normalizedMdnsPin.isNotBlank() &&
                (
                    P2pCrypto.constantTimeEquals(normalizedMdnsPin, P2pCrypto.normalizePin(peer.pinSha256)) ||
                        (
                            peer.previousPinSha256.isNotBlank() &&
                                P2pCrypto.constantTimeEquals(
                                    normalizedMdnsPin,
                                    P2pCrypto.normalizePin(peer.previousPinSha256),
                                )
                        )
                )
        return if (matchesKnownPin) {
            listOf(mdns.vpnEndpoint, mdns.lanEndpoint)
                .map { it.trim().trimEnd('/') }
                .filter { it.isNotBlank() }
        } else {
            emptyList()
        }
    }

    private suspend fun duplicatePeerError(
        peerId: String,
        targetCredentialId: String?,
    ): String? {
        val duplicatePeer =
            P2pIdentityStore.findDuplicatePeer(
                credentialRepository = credentialRepository,
                peerId = peerId,
                targetCredentialId = targetCredentialId,
            ) ?: return null
        val displayName =
            duplicatePeer.name.ifBlank { duplicatePeer.deviceName }.ifBlank { duplicatePeer.peerId }
        return if (targetCredentialId.isNullOrBlank()) {
            "'$displayName' is already paired. Use 'Re-pair QR' in Vault if you want to update its keys or endpoints."
        } else {
            "'$displayName' is already saved under another credential. Select that credential to re-pair it instead."
        }
    }

    private suspend fun findExistingPeer(
        peerId: String,
        targetCredentialId: String?,
    ): P2pPeerConfig? =
        targetCredentialId?.let { P2pIdentityStore.findPeerByCredentialId(credentialRepository, it) }
            ?: P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId)

    private fun mergePeerEndpoints(
        existing: P2pPeerConfig?,
        incomingVpn: String?,
        fallbackVpn: String,
        incomingLan: String?,
        fallbackLan: String,
    ): Pair<String, String> {
        val resolvedVpn =
            incomingVpn?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() }
                ?: fallbackVpn.trim().trimEnd('/')
        val resolvedLan =
            incomingLan?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() }
                ?: fallbackLan.trim().trimEnd('/')
        return P2pIdentityStore.mergeEndpoints(
            existingPrimary = existing?.primaryEndpoint.orEmpty(),
            existingFallback = existing?.fallbackEndpoint.orEmpty(),
            incomingVpn = resolvedVpn,
            incomingLan = resolvedLan,
        )
    }

    @Suppress("LongParameterList")
    private fun buildQrPairedPeerConfig(
        payload: P2pPairingPayload,
        customAlias: String,
        existing: P2pPeerConfig?,
        handshakeResponse: P2pPairResponse?,
        primaryEndpoint: String,
        fallbackEndpoint: String,
        normalizedPin: String,
        activeSharedSecret: String,
        localProfileUpdatedAt: Long,
    ): P2pPeerConfig {
        val (resolvedUsername, resolvedAvatarUri, resolvedCoverUri) =
            resolvePairedProfileState(
                peerId = payload.peerId,
                fallbackUsername = payload.username,
                handshakeResponse = handshakeResponse,
                existing = existing,
            )
        val latestDeviceName = handshakeResponse?.deviceName?.takeIf { it.isNotBlank() } ?: payload.deviceName
        return P2pPeerConfig(
            credentialId = existing?.credentialId.orEmpty(),
            name = P2pIdentityStore.resolveUpdatedPeerDisplayName(existing, latestDeviceName, customAlias),
            peerId = payload.peerId,
            deviceName = latestDeviceName,
            username = resolvedUsername,
            primaryEndpoint = primaryEndpoint,
            fallbackEndpoint = fallbackEndpoint,
            pinSha256 = normalizedPin,
            previousPinSha256 = existing?.pinSha256?.takeIf { it != normalizedPin }.orEmpty(),
            sharedSecret = activeSharedSecret,
            previousSharedSecret = existing?.sharedSecret?.takeIf { it != activeSharedSecret }.orEmpty(),
            keyVersion = maxOf(existing?.keyVersion ?: 1, handshakeResponse?.keyVersion ?: payload.keyVersion),
            lastSeenAt = handshakeResponse?.let { System.currentTimeMillis() } ?: 0L,
            requireVpnOverride = existing?.requireVpnOverride,
            requireHealthCheckOverride = existing?.requireHealthCheckOverride,
            preconditionIds = existing?.preconditionIds.orEmpty(),
            maxAutoRetriesOverride = existing?.maxAutoRetriesOverride,
            avatarUri = resolvedAvatarUri,
            coverUri = resolvedCoverUri,
            remoteProfileUpdatedAt = maxOf(existing?.remoteProfileUpdatedAt ?: 0L, handshakeResponse?.profileUpdatedAt ?: 0L),
            syncedLocalProfileUpdatedAt =
                maxOf(
                    existing?.syncedLocalProfileUpdatedAt ?: 0L,
                    handshakeResponse?.let { localProfileUpdatedAt } ?: 0L,
                ),
        )
    }

    private fun resolvePairedProfileState(
        peerId: String,
        fallbackUsername: String,
        handshakeResponse: P2pPairResponse?,
        existing: P2pPeerConfig?,
    ): Triple<String, String, String> {
        val resolvedUsername =
            listOf(handshakeResponse?.username.orEmpty(), fallbackUsername, existing?.username.orEmpty())
                .firstOrNull { it.isNotBlank() && P2pIdentityStore.isValidUsername(it) }
                ?.let(P2pIdentityStore::normalizeUsername)
                .orEmpty()
        val avatarB64 = handshakeResponse?.avatarBase64.orEmpty()
        val resolvedAvatarUri =
            if (avatarB64.isNotBlank()) {
                profileSyncHelper.resolveInboundProfileImagePath(
                    peerId = peerId,
                    existingPath = existing?.avatarUri.orEmpty(),
                    encodedBase64 = avatarB64,
                    maxBytes = PeerProfileImageStore.MAX_REMOTE_AVATAR_BYTES,
                    isCover = false,
                )
            } else {
                existing?.avatarUri.orEmpty()
            }
        val coverB64 = handshakeResponse?.coverBase64.orEmpty()
        val resolvedCoverUri =
            if (coverB64.isNotBlank()) {
                profileSyncHelper.resolveInboundProfileImagePath(
                    peerId = peerId,
                    existingPath = existing?.coverUri.orEmpty(),
                    encodedBase64 = coverB64,
                    maxBytes = PeerProfileImageStore.MAX_REMOTE_COVER_BYTES,
                    isCover = true,
                )
            } else {
                existing?.coverUri.orEmpty()
            }
        return Triple(resolvedUsername, resolvedAvatarUri, resolvedCoverUri)
    }
}
