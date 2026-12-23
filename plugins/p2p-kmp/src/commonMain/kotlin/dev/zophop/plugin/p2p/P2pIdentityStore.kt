package dev.zophop.plugin.p2p

import dev.zophop.data.CredentialRepository
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import kotlinx.coroutines.flow.firstOrNull

object P2pIdentityStore {
    val USERNAME_REGEX: Regex = Regex("^[a-z][a-z0-9_]{2,23}$")
    private const val MAX_USERNAME_LENGTH = 24

    fun normalizeUsername(raw: String): String =
        raw.trim().removePrefix("@").lowercase()

    fun isValidUsername(raw: String): Boolean =
        USERNAME_REGEX.matches(normalizeUsername(raw))

    fun generateDefaultUsername(
        name: String,
        peerId: String,
        existingUsernames: Set<String> = emptySet(),
    ): String {
        val rawSlug =
            name
                .trim()
                .lowercase()
                .replace(Regex("[^a-z0-9_]+"), "_")
                .replace(Regex("_+"), "_")
                .trim('_')
        val baseSlug =
            when {
                rawSlug.isEmpty() -> "user"
                rawSlug[0] !in 'a'..'z' -> "u_$rawSlug"
                else -> rawSlug
            }
        val cleanPeerId =
            peerId
                .lowercase()
                .replace(Regex("[^a-z0-9]"), "")
                .ifBlank { "0000" }

        fun buildCandidate(suffix: String): String {
            val cleanSuffix = suffix.take(MAX_USERNAME_LENGTH - 2).ifBlank { "0000" }
            val maxSlugLen = (MAX_USERNAME_LENGTH - 1 - cleanSuffix.length).coerceAtLeast(1)
            val slug = baseSlug.take(maxSlugLen).trimEnd('_').ifBlank { "u" }
            val candidate = "${slug}_$cleanSuffix"
            return if (USERNAME_REGEX.matches(candidate)) candidate else "user_${cleanSuffix.take(18)}".take(MAX_USERNAME_LENGTH)
        }

        val lengthCandidate =
            (4..minOf(8, cleanPeerId.length))
                .asSequence()
                .map { len -> buildCandidate(cleanPeerId.take(len)) }
                .firstOrNull { it !in existingUsernames }
        return lengthCandidate
            ?: generateSequence(0) { it + 1 }
                .map { counter ->
                    val suffix = if (counter == 0) cleanPeerId.take(4) else "${cleanPeerId.take(4)}$counter"
                    buildCandidate(suffix)
                }.first { it !in existingUsernames }
    }

    suspend fun ensureLocalIdentity(
        credentialRepository: CredentialRepository,
        defaultPort: Int = P2pConstants.DEFAULT_PORT,
        defaultNetworkMode: String = P2pConstants.MODE_VPN_AND_LAN,
        defaultDeviceName: String = defaultLocalDeviceName(),
    ): P2pIdentity {
        val existing = findLocalIdentityCredential(credentialRepository)
        val parsed = existing?.let(::credentialToIdentity)
        if (parsed != null && parsed.certPem.isNotBlank() && parsed.privateKey.isNotBlank()) {
            return if (parsed.username.isBlank()) {
                val migrated =
                    parsed.copy(
                        username = generateDefaultUsername(parsed.deviceName, parsed.peerId),
                        profileUpdatedAt = maxOf(parsed.profileUpdatedAt, p2pCurrentEpochMillis()),
                    )
                credentialRepository.saveCredential(identityToCredential(migrated, existing.name))
                migrated
            } else {
                parsed
            }
        }

        val peerId = parsed?.peerId?.takeIf { it.isNotBlank() } ?: p2pGeneratePeerId()
        val resolvedName = parsed?.deviceName?.ifBlank { defaultDeviceName } ?: defaultDeviceName
        val resolvedUsername =
            parsed?.username?.takeIf(::isValidUsername)?.let(::normalizeUsername)
                ?: generateDefaultUsername(resolvedName, peerId)
        val generated = p2pGenerateSelfSignedIdentity(peerId)
        val newIdentity =
            P2pIdentity(
                credentialId = existing?.id ?: P2pConstants.LOCAL_IDENTITY_CREDENTIAL_ID,
                peerId = peerId,
                deviceName = resolvedName,
                listenPort = parsed?.listenPort ?: defaultPort.coerceIn(P2pConstants.MIN_PORT, P2pConstants.MAX_PORT),
                networkMode = parsed?.networkMode?.ifBlank { defaultNetworkMode } ?: defaultNetworkMode,
                certPem = generated.certPem,
                privateKey = generated.privateKeyBase64,
                pinSha256 = generated.pinSha256,
                keyVersion = parsed?.keyVersion ?: 1,
                username = resolvedUsername,
                avatarUri = parsed?.avatarUri.orEmpty(),
                coverUri = parsed?.coverUri.orEmpty(),
                profileUpdatedAt = parsed?.profileUpdatedAt ?: 0L,
            )
        credentialRepository.saveCredential(identityToCredential(newIdentity, existing?.name))
        return newIdentity
    }

    suspend fun migrateExistingUsernames(credentialRepository: CredentialRepository) {
        val local = ensureLocalIdentity(credentialRepository)
        val peers = getAllPeers(credentialRepository)
        val used = mutableSetOf<String>()
        if (local.username.isNotBlank()) {
            used += normalizeUsername(local.username)
        }
        peers.forEach { peer ->
            if (peer.username.isNotBlank()) {
                used += normalizeUsername(peer.username)
            }
        }
        peers.forEach { peer ->
            if (peer.username.isBlank()) {
                val generated =
                    generateDefaultUsername(
                        name = peer.deviceName.ifBlank { peer.name },
                        peerId = peer.peerId.ifBlank { peer.credentialId },
                        existingUsernames = used,
                    )
                used += generated
                upsertPeer(
                    credentialRepository = credentialRepository,
                    peer = peer.copy(username = generated),
                    targetCredentialId = peer.credentialId,
                )
            }
        }
    }

    suspend fun rotateLocalIdentityCert(credentialRepository: CredentialRepository): P2pIdentity {
        val current = ensureLocalIdentity(credentialRepository)
        val generated = p2pGenerateSelfSignedIdentity(current.peerId)
        val rotated =
            current.copy(
                certPem = generated.certPem,
                privateKey = generated.privateKeyBase64,
                pinSha256 = generated.pinSha256,
                previousCertPem = current.certPem,
                previousPrivateKey = current.privateKey,
                previousPinSha256 = current.pinSha256,
                keyVersion = current.keyVersion + 1,
            )
        val existing = findLocalIdentityCredential(credentialRepository)
        credentialRepository.saveCredential(identityToCredential(rotated, existing?.name))
        return rotated
    }

    suspend fun updateIdentitySettings(
        credentialRepository: CredentialRepository,
        deviceName: String? = null,
        listenPort: Int? = null,
        networkMode: String? = null,
    ): P2pIdentity {
        val current = ensureLocalIdentity(credentialRepository)
        val updated =
            current.copy(
                deviceName = deviceName?.trim()?.takeIf { it.isNotBlank() } ?: current.deviceName,
                listenPort = listenPort?.coerceIn(P2pConstants.MIN_PORT, P2pConstants.MAX_PORT) ?: current.listenPort,
                networkMode = networkMode?.takeIf { it.isNotBlank() } ?: current.networkMode,
            )
        val existing = findLocalIdentityCredential(credentialRepository)
        credentialRepository.saveCredential(identityToCredential(updated, existing?.name))
        return updated
    }

    suspend fun updateLocalProfile(
        credentialRepository: CredentialRepository,
        deviceName: String? = null,
        username: String? = null,
        avatarUri: String? = null,
        coverUri: String? = null,
        profileUpdatedAt: Long = p2pCurrentEpochMillis(),
    ): P2pIdentity {
        val current = ensureLocalIdentity(credentialRepository)
        val nextName = deviceName?.trim()?.takeIf { it.isNotBlank() } ?: current.deviceName
        val nextUsername =
            if (username != null) {
                val normalized = normalizeUsername(username)
                require(isValidUsername(normalized)) {
                    "Username must be 3-24 lowercase characters starting with a letter (a-z, 0-9, _)"
                }
                normalized
            } else {
                current.username
            }
        val nextAvatar = avatarUri ?: current.avatarUri
        val nextCover = coverUri ?: current.coverUri
        val updated =
            current.copy(
                deviceName = nextName,
                username = nextUsername,
                avatarUri = nextAvatar,
                coverUri = nextCover,
                profileUpdatedAt = maxOf(profileUpdatedAt, current.profileUpdatedAt + 1L),
            )
        val existing = findLocalIdentityCredential(credentialRepository)
        credentialRepository.saveCredential(identityToCredential(updated, existing?.name))
        return updated
    }

    suspend fun findLocalIdentityCredential(credentialRepository: CredentialRepository): Credential? {
        val byKnownId = credentialRepository.getCredentialById(P2pConstants.LOCAL_IDENTITY_CREDENTIAL_ID)
        if (byKnownId != null && byKnownId.type.equals(CredentialType.P2P_IDENTITY, ignoreCase = true)) {
            return byKnownId
        }
        return credentialRepository
            .getAllCredentialsFlow()
            .firstOrNull()
            .orEmpty()
            .firstOrNull { it.type.equals(CredentialType.P2P_IDENTITY, ignoreCase = true) }
    }

    suspend fun getAllPeers(credentialRepository: CredentialRepository): List<P2pPeerConfig> =
        credentialRepository
            .getAllCredentialsFlow()
            .firstOrNull()
            .orEmpty()
            .filter { it.type.equals(CredentialType.P2P_PEER, ignoreCase = true) }
            .map(::credentialToPeer)

    suspend fun findPeerByPeerId(
        credentialRepository: CredentialRepository,
        peerId: String,
    ): P2pPeerConfig? =
        if (peerId.isBlank()) {
            null
        } else {
            getAllPeers(credentialRepository).firstOrNull { it.peerId.equals(peerId, ignoreCase = true) }
        }

    suspend fun findPeerByCredentialId(
        credentialRepository: CredentialRepository,
        credentialId: String,
    ): P2pPeerConfig? {
        val cred = credentialRepository.getCredentialById(credentialId) ?: return null
        if (!cred.type.equals(CredentialType.P2P_PEER, ignoreCase = true)) return null
        return credentialToPeer(cred)
    }

    suspend fun findDuplicatePeer(
        credentialRepository: CredentialRepository,
        peerId: String,
        targetCredentialId: String? = null,
    ): P2pPeerConfig? {
        if (peerId.isBlank()) return null
        val match = findPeerByPeerId(credentialRepository, peerId) ?: return null
        val target = targetCredentialId?.trim().orEmpty()
        return if (target.isBlank() || !match.credentialId.equals(target, ignoreCase = true)) {
            match
        } else {
            null
        }
    }

    suspend fun upsertPeer(
        credentialRepository: CredentialRepository,
        peer: P2pPeerConfig,
        targetCredentialId: String? = null,
    ): Credential {
        val existingByTarget =
            targetCredentialId?.takeIf { it.isNotBlank() }?.let { credentialRepository.getCredentialById(it) }
        val existingByPeerId =
            if (peer.peerId.isNotBlank()) {
                findPeerByPeerId(credentialRepository, peer.peerId)?.let {
                    credentialRepository.getCredentialById(it.credentialId)
                }
            } else {
                null
            }
        check(existingByTarget == null || existingByPeerId == null || existingByTarget.id == existingByPeerId.id) {
            "Peer ${peer.peerId} is already paired under another credential (${existingByPeerId?.name.orEmpty()})"
        }
        val existing = existingByTarget ?: existingByPeerId
        val resolvedId = existing?.id ?: peer.credentialId.ifBlank { p2pRandomUuid() }
        val resolvedName =
            peer.name.ifBlank {
                existing?.name ?: peer.deviceName.ifBlank { "Peer ${peer.peerId.take(6)}" }
            }
        val updatedCredential =
            peerToCredential(
                peer.copy(credentialId = resolvedId, name = resolvedName),
                createdAt = existing?.createdAt ?: p2pCurrentEpochMillis(),
            )
        credentialRepository.saveCredential(updatedCredential)
        return updatedCredential
    }

    fun mergeEndpoints(
        existingPrimary: String,
        existingFallback: String,
        incomingVpn: String,
        incomingLan: String,
    ): Pair<String, String> {
        val curPrimary = existingPrimary.trim().trimEnd('/')
        val curFallback = existingFallback.trim().trimEnd('/')
        val vpn = incomingVpn.trim().trimEnd('/')
        val lan = incomingLan.trim().trimEnd('/')
        return when {
            vpn.isNotBlank() && lan.isNotBlank() ->
                vpn to lan.takeIf { it != vpn }.orEmpty()
            vpn.isNotBlank() -> {
                val preservedLan =
                    listOf(curFallback, curPrimary)
                        .firstOrNull { it.isNotBlank() && it != vpn && !p2pIsVpnEndpointUrl(it) }
                        .orEmpty()
                vpn to preservedLan
            }
            lan.isNotBlank() -> {
                val preservedVpn =
                    listOf(curPrimary, curFallback)
                        .firstOrNull { it.isNotBlank() && it != lan && p2pIsVpnEndpointUrl(it) }
                        .orEmpty()
                val otherFallback =
                    preservedVpn.ifBlank {
                        listOf(curPrimary, curFallback)
                            .firstOrNull { it.isNotBlank() && it != lan }
                            .orEmpty()
                    }
                lan to otherFallback
            }
            else -> curPrimary to curFallback.takeIf { it != curPrimary }.orEmpty()
        }
    }

    fun resolveUpdatedPeerDisplayName(
        existing: P2pPeerConfig?,
        incomingDeviceName: String,
        customAlias: String = "",
    ): String {
        val alias = customAlias.trim()
        val incoming = incomingDeviceName.trim()
        val existingName = existing?.name?.trim().orEmpty()
        val existingDeviceName = existing?.deviceName?.trim().orEmpty()
        val hasExplicitCustomAlias =
            existingName.isNotBlank() &&
                existingDeviceName.isNotBlank() &&
                !existingName.equals(existingDeviceName, ignoreCase = true)
        return when {
            alias.isNotBlank() -> alias
            hasExplicitCustomAlias -> existingName
            incoming.isNotBlank() -> incoming
            existingName.isNotBlank() -> existingName
            else -> existing?.peerId?.take(6)?.let { "Peer $it" }.orEmpty()
        }
    }

    suspend fun mergePeerEndpoints(
        credentialRepository: CredentialRepository,
        peerId: String,
        incomingVpnEndpoint: String,
        incomingLanEndpoint: String,
        deviceName: String,
        lastSeenAt: Long = p2pCurrentEpochMillis(),
    ): P2pPeerConfig? {
        val existing = findPeerByPeerId(credentialRepository, peerId) ?: return null
        val (nextPrimary, nextFallback) =
            mergeEndpoints(
                existingPrimary = existing.primaryEndpoint,
                existingFallback = existing.fallbackEndpoint,
                incomingVpn = incomingVpnEndpoint,
                incomingLan = incomingLanEndpoint,
            )
        val updated =
            existing.copy(
                name = resolveUpdatedPeerDisplayName(existing, deviceName),
                deviceName = deviceName.ifBlank { existing.deviceName },
                primaryEndpoint = nextPrimary,
                fallbackEndpoint = nextFallback,
                lastSeenAt = lastSeenAt,
            )
        upsertPeer(credentialRepository, updated, targetCredentialId = existing.credentialId)
        return updated
    }

    suspend fun updatePeerEndpoints(
        credentialRepository: CredentialRepository,
        peerId: String,
        primaryEndpoint: String,
        fallbackEndpoint: String,
        deviceName: String,
        lastSeenAt: Long = p2pCurrentEpochMillis(),
    ): P2pPeerConfig? {
        val existing = findPeerByPeerId(credentialRepository, peerId) ?: return null
        val resolvedPrimary = primaryEndpoint.trim().trimEnd('/').ifBlank { existing.primaryEndpoint }
        val resolvedFallback =
            fallbackEndpoint
                .trim()
                .trimEnd('/')
                .ifBlank { existing.fallbackEndpoint }
                .takeIf { it != resolvedPrimary }
                .orEmpty()
        val updated =
            existing.copy(
                name = resolveUpdatedPeerDisplayName(existing, deviceName),
                deviceName = deviceName.ifBlank { existing.deviceName },
                primaryEndpoint = resolvedPrimary,
                fallbackEndpoint = resolvedFallback,
                lastSeenAt = lastSeenAt,
            )
        upsertPeer(credentialRepository, updated, targetCredentialId = existing.credentialId)
        return updated
    }

    suspend fun recordSuccessfulEndpoint(
        credentialRepository: CredentialRepository,
        peerId: String,
        endpointUsed: String,
        secondaryCandidateEndpoint: String = "",
        lastSeenAt: Long = p2pCurrentEpochMillis(),
    ): P2pPeerConfig? {
        val existing = findPeerByPeerId(credentialRepository, peerId) ?: return null
        val normalizedUsed = endpointUsed.trim().trimEnd('/')
        val normalizedSecondary = secondaryCandidateEndpoint.trim().trimEnd('/')
        val nextPrimary = normalizedUsed.ifBlank { existing.primaryEndpoint }
        val nextFallback =
            when {
                normalizedUsed.isNotBlank() && normalizedUsed != existing.primaryEndpoint ->
                    existing.primaryEndpoint.takeIf { it.isNotBlank() }
                        ?: existing.fallbackEndpoint.takeIf { it.isNotBlank() && it != normalizedUsed }.orEmpty()
                existing.fallbackEndpoint.isNotBlank() && existing.fallbackEndpoint != nextPrimary ->
                    existing.fallbackEndpoint
                normalizedSecondary.isNotBlank() && normalizedSecondary != nextPrimary ->
                    normalizedSecondary
                else -> ""
            }
        val updated =
            existing.copy(
                primaryEndpoint = nextPrimary,
                fallbackEndpoint = nextFallback,
                lastSeenAt = lastSeenAt,
            )
        upsertPeer(credentialRepository, updated, targetCredentialId = existing.credentialId)
        return updated
    }

    suspend fun applyPeerKeyRotation(
        credentialRepository: CredentialRepository,
        peerId: String,
        newSharedSecret: String = "",
        newPinSha256: String = "",
        newKeyVersion: Int,
    ): P2pPeerConfig? {
        val existing = findPeerByPeerId(credentialRepository, peerId) ?: return null
        val nextSecret = newSharedSecret.trim().ifBlank { existing.sharedSecret }
        val prevSecret =
            if (newSharedSecret.isNotBlank() && newSharedSecret != existing.sharedSecret) {
                existing.sharedSecret
            } else {
                existing.previousSharedSecret
            }
        val nextPin =
            if (newPinSha256.isNotBlank()) p2pNormalizePin(newPinSha256) else existing.pinSha256
        val prevPin =
            if (newPinSha256.isNotBlank() && nextPin != existing.pinSha256) {
                existing.pinSha256
            } else {
                existing.previousPinSha256
            }
        val updated =
            existing.copy(
                sharedSecret = nextSecret,
                previousSharedSecret = prevSecret,
                pinSha256 = nextPin,
                previousPinSha256 = prevPin,
                keyVersion = maxOf(existing.keyVersion + 1, newKeyVersion),
                lastSeenAt = p2pCurrentEpochMillis(),
            )
        upsertPeer(credentialRepository, updated, targetCredentialId = existing.credentialId)
        return updated
    }

    suspend fun updatePeerDeliveryPolicy(
        credentialRepository: CredentialRepository,
        peerId: String,
        requireVpnOverride: Boolean?,
        requireHealthCheckOverride: Boolean?,
        preconditionIds: List<String>,
        maxAutoRetriesOverride: Int?,
    ): P2pPeerConfig? {
        val existing = findPeerByPeerId(credentialRepository, peerId) ?: return null
        val updated =
            existing.copy(
                requireVpnOverride = requireVpnOverride,
                requireHealthCheckOverride = requireHealthCheckOverride,
                preconditionIds = preconditionIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                maxAutoRetriesOverride = maxAutoRetriesOverride?.coerceIn(0, 25),
            )
        upsertPeer(credentialRepository, updated, targetCredentialId = existing.credentialId)
        return updated
    }

    suspend fun markPeerLocalProfileSynced(
        credentialRepository: CredentialRepository,
        peerId: String,
        profileUpdatedAt: Long,
    ): P2pPeerConfig? {
        val existing = findPeerByPeerId(credentialRepository, peerId) ?: return null
        if (existing.syncedLocalProfileUpdatedAt >= profileUpdatedAt) return existing
        val updated = existing.copy(syncedLocalProfileUpdatedAt = profileUpdatedAt)
        upsertPeer(credentialRepository, updated, targetCredentialId = existing.credentialId)
        return updated
    }

    suspend fun updatePeerRemoteProfile(
        credentialRepository: CredentialRepository,
        peerId: String,
        avatarUri: String,
        coverUri: String,
        remoteProfileUpdatedAt: Long,
        deviceName: String = "",
        username: String = "",
    ): P2pPeerConfig? {
        val existing = findPeerByPeerId(credentialRepository, peerId) ?: return null
        if (remoteProfileUpdatedAt < existing.remoteProfileUpdatedAt) return existing
        val nextUsername =
            username
                .takeIf { it.isNotBlank() && isValidUsername(it) }
                ?.let(::normalizeUsername)
                ?: existing.username
        val updated =
            existing.copy(
                avatarUri = avatarUri,
                coverUri = coverUri,
                remoteProfileUpdatedAt = remoteProfileUpdatedAt,
                deviceName = deviceName.trim().ifBlank { existing.deviceName },
                username = nextUsername,
            )
        upsertPeer(credentialRepository, updated, targetCredentialId = existing.credentialId)
        return updated
    }

    fun credentialToIdentity(credential: Credential): P2pIdentity {
        val data = credential.dataMap
        return P2pIdentity(
            credentialId = credential.id,
            peerId = data["peerId"].orEmpty(),
            deviceName = data["deviceName"].orEmpty().ifBlank { defaultLocalDeviceName() },
            listenPort = data["listenPort"]?.toIntOrNull()?.coerceIn(P2pConstants.MIN_PORT, P2pConstants.MAX_PORT)
                ?: P2pConstants.DEFAULT_PORT,
            networkMode = data["networkMode"].orEmpty().ifBlank { P2pConstants.MODE_VPN_AND_LAN },
            certPem = data["certPem"].orEmpty(),
            privateKey = data["privateKey"].orEmpty(),
            pinSha256 = data["pinSha256"].orEmpty(),
            previousCertPem = data["previousCertPem"].orEmpty(),
            previousPrivateKey = data["previousPrivateKey"].orEmpty(),
            previousPinSha256 = data["previousPinSha256"].orEmpty(),
            keyVersion = data["keyVersion"]?.toIntOrNull() ?: 1,
            username = data["username"].orEmpty().trim().let { if (it.isBlank()) "" else normalizeUsername(it) },
            avatarUri = data["avatarUri"].orEmpty().trim(),
            coverUri = data["coverUri"].orEmpty().trim(),
            profileUpdatedAt = data["profileUpdatedAt"]?.toLongOrNull() ?: 0L,
        )
    }

    fun identityToCredential(
        identity: P2pIdentity,
        existingName: String? = null,
    ): Credential {
        val data =
            linkedMapOf(
                "peerId" to identity.peerId,
                "deviceName" to identity.deviceName,
                "listenPort" to identity.listenPort.toString(),
                "networkMode" to identity.networkMode,
                "pinSha256" to identity.pinSha256,
                "certPem" to identity.certPem,
                "privateKey" to identity.privateKey,
                "previousPinSha256" to identity.previousPinSha256,
                "previousCertPem" to identity.previousCertPem,
                "previousPrivateKey" to identity.previousPrivateKey,
                "keyVersion" to identity.keyVersion.toString(),
                "username" to identity.username,
                "avatarUri" to identity.avatarUri,
                "coverUri" to identity.coverUri,
                "profileUpdatedAt" to identity.profileUpdatedAt.toString(),
            )
        return Credential(
            id = identity.credentialId.ifBlank { P2pConstants.LOCAL_IDENTITY_CREDENTIAL_ID },
            name = existingName?.ifBlank { null } ?: "This Device P2P Identity",
            type = CredentialType.P2P_IDENTITY,
            dataMap = data,
        )
    }

    fun credentialToPeer(credential: Credential): P2pPeerConfig {
        val data = credential.dataMap
        return P2pPeerConfig(
            credentialId = credential.id,
            name = credential.name,
            peerId = data["peerId"].orEmpty().trim(),
            deviceName = data["deviceName"].orEmpty().trim(),
            username = data["username"].orEmpty().trim().let { if (it.isBlank()) "" else normalizeUsername(it) },
            primaryEndpoint = data["primaryEndpoint"].orEmpty().trim().trimEnd('/'),
            fallbackEndpoint = data["fallbackEndpoint"].orEmpty().trim().trimEnd('/'),
            blobServerUrl = data["blobServerUrl"].orEmpty().trim(),
            pinSha256 = data["pinSha256"].orEmpty().trim(),
            previousPinSha256 = data["previousPinSha256"].orEmpty().trim(),
            sharedSecret = data["sharedSecret"].orEmpty().trim(),
            previousSharedSecret = data["previousSharedSecret"].orEmpty().trim(),
            keyVersion = data["keyVersion"]?.toIntOrNull() ?: 1,
            lastSeenAt = data["lastSeenAt"]?.toLongOrNull() ?: 0L,
            requireVpnOverride = data["requireVpnOverride"]?.takeIf { it.isNotBlank() }?.toBooleanStrictOrNull(),
            requireHealthCheckOverride =
                data["requireHealthCheckOverride"]?.takeIf { it.isNotBlank() }?.toBooleanStrictOrNull(),
            preconditionIds =
                data["preconditionIds"]
                    .orEmpty()
                    .split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct(),
            maxAutoRetriesOverride = data["maxAutoRetriesOverride"]?.takeIf { it.isNotBlank() }?.toIntOrNull(),
            avatarUri = data["avatarUri"].orEmpty().trim(),
            coverUri = data["coverUri"].orEmpty().trim(),
            remoteProfileUpdatedAt = data["remoteProfileUpdatedAt"]?.toLongOrNull() ?: 0L,
            syncedLocalProfileUpdatedAt = data["syncedLocalProfileUpdatedAt"]?.toLongOrNull() ?: 0L,
        )
    }

    fun peerToCredential(
        peer: P2pPeerConfig,
        createdAt: Long = p2pCurrentEpochMillis(),
    ): Credential {
        val data =
            linkedMapOf(
                "peerId" to peer.peerId,
                "deviceName" to peer.deviceName,
                "username" to peer.username,
                "primaryEndpoint" to peer.primaryEndpoint.trim().trimEnd('/'),
                "fallbackEndpoint" to peer.fallbackEndpoint.trim().trimEnd('/'),
                "blobServerUrl" to peer.blobServerUrl.trim(),
                "pinSha256" to peer.pinSha256,
                "previousPinSha256" to peer.previousPinSha256,
                "sharedSecret" to peer.sharedSecret,
                "previousSharedSecret" to peer.previousSharedSecret,
                "keyVersion" to peer.keyVersion.toString(),
                "lastSeenAt" to peer.lastSeenAt.toString(),
                "requireVpnOverride" to (peer.requireVpnOverride?.toString() ?: ""),
                "requireHealthCheckOverride" to (peer.requireHealthCheckOverride?.toString() ?: ""),
                "preconditionIds" to peer.preconditionIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(","),
                "maxAutoRetriesOverride" to (peer.maxAutoRetriesOverride?.toString() ?: ""),
                "avatarUri" to peer.avatarUri,
                "coverUri" to peer.coverUri,
                "remoteProfileUpdatedAt" to peer.remoteProfileUpdatedAt.toString(),
                "syncedLocalProfileUpdatedAt" to peer.syncedLocalProfileUpdatedAt.toString(),
            )
        return Credential(
            id = peer.credentialId.ifBlank { p2pRandomUuid() },
            name = peer.name.ifBlank { peer.deviceName.ifBlank { "P2P Peer" } },
            type = CredentialType.P2P_PEER,
            dataMap = data,
            createdAt = createdAt,
            updatedAt = p2pCurrentEpochMillis(),
        )
    }

    fun defaultLocalDeviceName(): String = p2pDefaultLocalDeviceName()
}
