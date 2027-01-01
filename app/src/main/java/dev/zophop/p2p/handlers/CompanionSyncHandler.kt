package dev.zophop.p2p.handlers

import android.content.Context
import android.util.Base64
import android.util.Log
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.CompanionDeviceEntity
import dev.zophop.data.CompanionRepository
import dev.zophop.data.CredentialRepository
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.data.SettingsRepository
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.plugin.p2p.CompanionCapability
import dev.zophop.plugin.p2p.CompanionConfigSyncPayload
import dev.zophop.plugin.p2p.CompanionEventPacket
import dev.zophop.plugin.p2p.CompanionEventType
import dev.zophop.plugin.p2p.CompanionMessageSnapshot
import dev.zophop.plugin.p2p.CompanionPeerSummary
import dev.zophop.plugin.p2p.CompanionReactionSnapshot
import dev.zophop.plugin.p2p.CompanionSyncBatch
import dev.zophop.plugin.p2p.CompanionSyncRequest
import dev.zophop.plugin.p2p.CompanionSyncScope
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pProfileSyncPayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Suppress("LongParameterList", "TooManyFunctions")
internal class CompanionSyncHandler(
    private val appContext: Context,
    private val companionRepository: CompanionRepository,
    private val credentialRepository: CredentialRepository,
    private val chatRepository: ChatRepository,
    private val settingsRepository: SettingsRepository,
    private val scope: CoroutineScope,
    private val epochId: String,
    private val hasActiveCompanions: () -> Boolean,
    private val isCompanionDevicePeerId: (String) -> Boolean,
    private val activeLiveLocationsProvider: () -> List<Triple<String, String, String>>,
    private val sendToCompanion: suspend (desktopPeerId: String, topic: String, body: String) -> Unit,
) {
    suspend fun broadcastConfigSyncToAllCompanions() =
        withContext(Dispatchers.IO) {
            val activeDevices = companionRepository.getActiveDevices()
            for (device in activeDevices) {
                val caps = parseCapabilities(device.capabilitiesJson)
                val allowImmich =
                    dev.zophop.plugin.immich.ImmichMiniAppPlugin.CAP_IMMICH_BROWSE in caps ||
                        dev.zophop.plugin.immich.ImmichMiniAppPlugin.CAP_IMMICH_PUSH in caps
                if (CompanionCapability.CREDENTIALS_VIEW !in caps &&
                    CompanionCapability.SETTINGS_VIEW !in caps &&
                    !allowImmich
                ) {
                    continue
                }
                val configPayload = buildConfigSyncPayload(caps.toList())
                val event =
                    CompanionEventPacket(
                        seq = 0L,
                        epochId = epochId,
                        eventType = CompanionEventType.CONFIG_SYNC,
                        payloadJson = AppJson.encodeToString(configPayload),
                    )
                scope.launch {
                    sendToCompanion(device.desktopPeerId, P2pConstants.COMPANION_EVENT_TOPIC, AppJson.encodeToString(event))
                }
            }
        }

    fun scheduleConfigSyncBroadcast() {
        scope.launch {
            runCatching { broadcastConfigSyncToAllCompanions() }
                .onFailure { err -> Log.w(TAG, "Failed broadcasting companion config sync: ${err.message}") }
        }
    }

    suspend fun handleSyncRequest(
        device: CompanionDeviceEntity,
        caps: Set<String>,
        req: CompanionSyncRequest,
    ) {
        if (CompanionCapability.CHAT_READ !in caps) {
            sendSyncBatch(
                device.desktopPeerId,
                CompanionSyncBatch(requestId = req.requestId, scope = req.scope, epochId = epochId, status = "FORBIDDEN"),
            )
            return
        }
        val latestSeq = companionRepository.getLatestSeq()
        val allowSinks = req.includeWorkflowSinks && CompanionCapability.WORKFLOW_SINK_READ in caps
        val allowCallHistory = CompanionCapability.CALL_HISTORY_READ in caps

        when (req.scope) {
            CompanionSyncScope.FULL_SNAPSHOT -> {
                val threads = chatRepository.getChatThreadsFlow().first()
                val filteredThreads =
                    threads.filter { thread ->
                        allowSinks || thread.chatId.startsWith("p2p:")
                    }
                val limitPerChat = req.limitPerChat.coerceIn(10, 100)
                val messages = mutableListOf<CompanionMessageSnapshot>()
                val reactions = mutableListOf<CompanionReactionSnapshot>()
                for (thread in filteredThreads) {
                    val chatMsgs =
                        chatRepository
                            .getMessagesForChatFlow(thread.chatId, limitPerChat)
                            .first()
                            .filter { allowCallHistory || !it.messageType.equals(ChatMessageType.CALL, ignoreCase = true) }
                    messages.addAll(chatMsgs.map(::toMessageSnapshot))
                    val chatReacts = chatRepository.getReactionsForChatFlow(thread.chatId).first()
                    reactions.addAll(chatReacts.map(::toReactionSnapshot))
                }
                val allPeers =
                    P2pIdentityStore.getAllPeers(credentialRepository)
                        .filter { !isCompanionDevicePeerId(it.peerId) }
                        .map { toPeerSummary(it, includeImages = false) }
                val localProfile = buildLocalProfilePayload(includeImages = false)
                val batch =
                    CompanionSyncBatch(
                        requestId = req.requestId,
                        scope = req.scope,
                        epochId = epochId,
                        status = "OK",
                        latestSeq = latestSeq,
                        hasMore = false,
                        localProfile = localProfile,
                        config = buildConfigSyncPayload(caps.toList()),
                        peers = allPeers,
                        messages = messages,
                        reactions = reactions,
                    )
                val chunks = chunkFullSnapshotBatch(batch)
                for (chunk in chunks) {
                    sendSyncBatch(device.desktopPeerId, chunk)
                }
                companionRepository.updateLastAckedSeq(device.desktopPeerId, latestSeq)
                scope.launch { pushAllProfilesToCompanion(device.desktopPeerId) }
            }

            CompanionSyncScope.PEER_PROFILES -> {
                scope.launch { pushAllProfilesToCompanion(device.desktopPeerId) }
            }

            CompanionSyncScope.OLDER_MESSAGES -> {
                if (req.chatId.isNotBlank() && (req.chatId.startsWith("p2p:") || allowSinks)) {
                    val allChatMsgs = chatRepository.getMessagesForChatFlow(req.chatId).first()
                    val older =
                        allChatMsgs
                            .filter { req.beforeTimestamp <= 0L || it.timestamp < req.beforeTimestamp }
                            .filter { allowCallHistory || !it.messageType.equals(ChatMessageType.CALL, ignoreCase = true) }
                            .sortedByDescending { it.timestamp }
                            .take(req.limitPerChat.coerceIn(10, 100))
                    val batch =
                        CompanionSyncBatch(
                            requestId = req.requestId,
                            scope = req.scope,
                            epochId = epochId,
                            status = "OK",
                            latestSeq = latestSeq,
                            hasMore = older.size >= req.limitPerChat.coerceIn(10, 100),
                            messages = older.map(::toMessageSnapshot),
                        )
                    sendSyncBatch(device.desktopPeerId, batch)
                }
            }

            else -> handleIncrementalSync(device, caps, req, latestSeq)
        }
    }

    private suspend fun handleIncrementalSync(
        device: CompanionDeviceEntity,
        caps: Set<String>,
        req: CompanionSyncRequest,
        latestSeq: Long,
    ) {
        val oldestSeq = companionRepository.getOldestSeq()
        val epochMismatch = req.epochId.isNotBlank() && req.epochId != epochId
        val gapTooLarge = oldestSeq != null && req.sinceSeq > 0L && req.sinceSeq < oldestSeq - 1L
        if (epochMismatch || gapTooLarge) {
            sendSyncBatch(
                device.desktopPeerId,
                CompanionSyncBatch(
                    requestId = req.requestId,
                    scope = CompanionSyncScope.INCREMENTAL,
                    epochId = epochId,
                    status = "RESYNC_REQUIRED",
                    latestSeq = latestSeq,
                    config = buildConfigSyncPayload(caps.toList()),
                ),
            )
            return
        }

        val allowChatRead = CompanionCapability.CHAT_READ in caps
        val allowWorkflowSink = CompanionCapability.WORKFLOW_SINK_READ in caps
        val allowCallHistory = CompanionCapability.CALL_HISTORY_READ in caps
        val allowLocation = CompanionCapability.LOCATION_VIEW in caps
        val messageEventTypes =
            setOf(
                CompanionEventType.MESSAGE_UPSERT,
                CompanionEventType.MESSAGE_STATUS_UPDATED,
                CompanionEventType.MESSAGE_DELETED,
                CompanionEventType.MESSAGE_PIN_CHANGED,
                CompanionEventType.MESSAGE_STAR_CHANGED,
            )
        val rawEvents =
            companionRepository.getEventsSince(req.sinceSeq, CompanionRepository.DEFAULT_EVENT_PAGE_SIZE)
                .map { ev ->
                    CompanionEventPacket(
                        seq = ev.seq,
                        epochId = epochId,
                        eventType = ev.eventType,
                        entityId = ev.entityId,
                        chatId = ev.chatId,
                        targetPeerId = ev.targetPeerId,
                        payloadJson = ev.payloadJson,
                        timestampMs = ev.createdAtMs,
                    )
                }
        val events =
            rawEvents.filter { ev ->
                val isSink = ev.chatId.isNotBlank() && !ev.chatId.startsWith("p2p:")
                when (ev.eventType) {
                    in messageEventTypes ->
                        allowChatRead &&
                            (!isSink || allowWorkflowSink) &&
                            (allowCallHistory || !isCallEventPayload(ev.payloadJson))
                    CompanionEventType.CHAT_MARKED_READ,
                    CompanionEventType.REACTION_UPSERT,
                    -> allowChatRead && (!isSink || allowWorkflowSink)
                    CompanionEventType.LIVE_LOCATION_UPDATE,
                    CompanionEventType.LIVE_LOCATION_STOP,
                    -> allowLocation
                    else -> true
                }
            }
        val lastSeqInPage = rawEvents.lastOrNull()?.seq ?: req.sinceSeq
        sendSyncBatch(
            device.desktopPeerId,
            CompanionSyncBatch(
                requestId = req.requestId,
                scope = CompanionSyncScope.INCREMENTAL,
                epochId = epochId,
                status = "OK",
                latestSeq = latestSeq,
                hasMore = lastSeqInPage < latestSeq,
                config = buildConfigSyncPayload(caps.toList()),
                events = events,
            ),
        )
        companionRepository.updateLastAckedSeq(device.desktopPeerId, lastSeqInPage)
    }

    suspend fun recordAndBroadcastMessage(
        message: ChatMessageEntity,
        eventType: String = CompanionEventType.MESSAGE_UPSERT,
    ) {
        val isSink = !message.chatId.startsWith("p2p:")
        val snapshotJson = AppJson.encodeToString(toMessageSnapshot(message))
        val seq =
            companionRepository.appendChangeEvent(
                eventType = eventType,
                entityId = message.id,
                chatId = message.chatId,
                targetPeerId = message.targetPeerId,
                payloadJson = snapshotJson,
            )
        val packet =
            CompanionEventPacket(
                seq = seq,
                epochId = epochId,
                eventType = eventType,
                entityId = message.id,
                chatId = message.chatId,
                targetPeerId = message.targetPeerId,
                payloadJson = snapshotJson,
            )
        val encoded = AppJson.encodeToString(packet)
        val isCallMsg = message.messageType.equals(ChatMessageType.CALL, ignoreCase = true)
        companionRepository.getActiveDevices().forEach { dev ->
            val caps = parseCapabilities(dev.capabilitiesJson)
            if (CompanionCapability.CHAT_READ !in caps) return@forEach
            if (isSink && CompanionCapability.WORKFLOW_SINK_READ !in caps) return@forEach
            if (isCallMsg && CompanionCapability.CALL_HISTORY_READ !in caps) return@forEach
            scope.launch {
                sendToCompanion(dev.desktopPeerId, P2pConstants.COMPANION_EVENT_TOPIC, encoded)
            }
        }
    }

    suspend fun recordAndBroadcastEvent(
        eventType: String,
        entityId: String = "",
        chatId: String = "",
        targetPeerId: String = "",
        payloadJson: String = "",
    ) {
        val seq =
            companionRepository.appendChangeEvent(
                eventType = eventType,
                entityId = entityId,
                chatId = chatId,
                targetPeerId = targetPeerId,
                payloadJson = payloadJson,
            )
        val packet =
            CompanionEventPacket(
                seq = seq,
                epochId = epochId,
                eventType = eventType,
                entityId = entityId,
                chatId = chatId,
                targetPeerId = targetPeerId,
                payloadJson = payloadJson,
            )
        val encoded = AppJson.encodeToString(packet)
        val isSink = chatId.isNotBlank() && !chatId.startsWith("p2p:")
        companionRepository.getActiveDevices().forEach { dev ->
            val caps = parseCapabilities(dev.capabilitiesJson)
            val allowed =
                when (eventType) {
                    CompanionEventType.CHAT_MARKED_READ,
                    CompanionEventType.REACTION_UPSERT,
                    -> CompanionCapability.CHAT_READ in caps && (!isSink || CompanionCapability.WORKFLOW_SINK_READ in caps)
                    CompanionEventType.LIVE_LOCATION_UPDATE,
                    CompanionEventType.LIVE_LOCATION_STOP,
                    -> CompanionCapability.LOCATION_VIEW in caps
                    else -> CompanionCapability.CHAT_READ in caps
                }
            if (!allowed) return@forEach
            scope.launch {
                sendToCompanion(dev.desktopPeerId, P2pConstants.COMPANION_EVENT_TOPIC, encoded)
            }
        }
    }

    suspend fun broadcastPeerProfile(peerId: String) {
        if (!hasActiveCompanions() || peerId.isBlank() || isCompanionDevicePeerId(peerId)) return
        val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return
        val summaryJson = AppJson.encodeToString(toPeerSummary(peer, includeImages = true))
        val event =
            CompanionEventPacket(
                seq = 0L,
                epochId = epochId,
                eventType = CompanionEventType.PEER_UPSERT,
                entityId = peer.peerId,
                targetPeerId = peer.peerId,
                payloadJson = summaryJson,
            )
        val encoded = AppJson.encodeToString(event)
        companionRepository.getActiveDevices().forEach { dev ->
            val caps = parseCapabilities(dev.capabilitiesJson)
            if (CompanionCapability.CHAT_READ !in caps) return@forEach
            scope.launch {
                sendToCompanion(dev.desktopPeerId, P2pConstants.COMPANION_EVENT_TOPIC, encoded)
            }
        }
    }

    suspend fun broadcastLocalProfile() {
        if (!hasActiveCompanions()) return
        val payloadJson = AppJson.encodeToString(buildLocalProfilePayload(includeImages = true))
        val event =
            CompanionEventPacket(
                seq = 0L,
                epochId = epochId,
                eventType = CompanionEventType.LOCAL_PROFILE_UPDATED,
                payloadJson = payloadJson,
            )
        val encoded = AppJson.encodeToString(event)
        companionRepository.getActiveDevices().forEach { dev ->
            val caps = parseCapabilities(dev.capabilitiesJson)
            if (CompanionCapability.CHAT_READ !in caps) return@forEach
            scope.launch {
                sendToCompanion(dev.desktopPeerId, P2pConstants.COMPANION_EVENT_TOPIC, encoded)
            }
        }
    }

    suspend fun buildConfigSyncPayload(capabilities: List<String>): CompanionConfigSyncPayload {
        val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        val settings = settingsRepository.getSettings()
        val allowSettings = CompanionCapability.SETTINGS_VIEW in capabilities
        val allowCredentials = CompanionCapability.CREDENTIALS_VIEW in capabilities
        val allowImmich =
            allowCredentials ||
                dev.zophop.plugin.immich.ImmichMiniAppPlugin.CAP_IMMICH_BROWSE in capabilities ||
                dev.zophop.plugin.immich.ImmichMiniAppPlugin.CAP_IMMICH_PUSH in capabilities

        val relayCred = loadAllowedCredential(allowCredentials, settings.p2pRelayCredentialId)
        val turnCred = loadAllowedCredential(allowCredentials, settings.p2pCallTurnCredentialId)
        val allCreds = if (allowCredentials || allowImmich) credentialRepository.getAllCredentials() else emptyList()
        val blobCred = if (allowCredentials) resolveBlobCredential(allCreds, settings.p2pBlobCredentialId) else null
        val immichCred = if (allowImmich) resolveImmichCredential(allCreds, settings.immichCredentialId) else null

        val urlKeys = listOf("relayUrl", "serverUrl", "url")
        val secretKeys = listOf("token", "password")
        val resolvedStunUrls = resolveStunUrls(allowCredentials, allowSettings, turnCred, settings.p2pCallStunUrls)

        return CompanionConfigSyncPayload(
            primaryPeerId = identity.peerId,
            primaryDeviceName = identity.deviceName,
            primaryUsername = identity.username,
            relayEnabled = allowSettings && settings.p2pRelayEnabled,
            relayUrl = if (allowCredentials) firstNonBlank(relayCred?.dataMap, urlKeys) ?: settings.p2pRelayUrl else "",
            relayToken = if (allowCredentials) firstNonBlank(relayCred?.dataMap, secretKeys) ?: settings.p2pRelayToken else "",
            callIceEnabled = allowSettings && settings.p2pCallIceEnabled,
            callStunUrls = resolvedStunUrls,
            callTurnUrl = if (allowCredentials) firstNonBlank(turnCred?.dataMap, urlKeys) ?: settings.p2pCallTurnUrl else "",
            callTurnUsername =
                if (allowCredentials) firstNonBlank(turnCred?.dataMap, listOf("username")) ?: settings.p2pCallTurnUsername else "",
            callTurnPassword =
                if (allowCredentials) firstNonBlank(turnCred?.dataMap, secretKeys, trim = false) ?: settings.p2pCallTurnPassword else "",
            callForceRelay = allowSettings && settings.p2pCallForceRelay,
            mapLibreStyleUrl = if (allowSettings) settings.mapLibreStyleUrl else "",
            blobServerUrl = blobCred?.dataMap?.get("serverUrl").orEmpty().trim(),
            blobServerToken = blobCred?.dataMap?.get("token").orEmpty().trim(),
            immichServerUrl = immichCred?.dataMap?.get("serverUrl").orEmpty().trim(),
            immichApiKey = firstNonBlank(immichCred?.dataMap, listOf("apiKey", "token")).orEmpty(),
            immichName = immichCred?.name.orEmpty().trim(),
            capabilities = capabilities,
            epochId = epochId,
        )
    }

    private fun resolveBlobCredential(
        allCreds: List<dev.zophop.domain.model.Credential>,
        preferredId: String,
    ): dev.zophop.domain.model.Credential? =
        selectPreferredCredential(
            candidates =
                allCreds.filter { cred ->
                    cred.type == CredentialType.BLOB_AUTH && !cred.dataMap["serverUrl"].isNullOrBlank()
                },
            preferredId = preferredId,
        )

    private fun resolveImmichCredential(
        allCreds: List<dev.zophop.domain.model.Credential>,
        preferredId: String,
    ): dev.zophop.domain.model.Credential? =
        selectPreferredCredential(
            candidates =
                allCreds.filter { cred ->
                    cred.type.equals(CredentialType.IMMICH_AUTH, ignoreCase = true) &&
                        !cred.dataMap["serverUrl"].isNullOrBlank() &&
                        (!cred.dataMap["apiKey"].isNullOrBlank() || !cred.dataMap["token"].isNullOrBlank())
                },
            preferredId = preferredId,
        )

    private fun resolveStunUrls(
        allowCredentials: Boolean,
        allowSettings: Boolean,
        turnCred: dev.zophop.domain.model.Credential?,
        fallbackUrls: String,
    ): String =
        when {
            allowCredentials ->
                firstNonBlank(turnCred?.dataMap, listOf("stunUrls"))
                    ?: if (allowSettings) fallbackUrls else ""
            allowSettings -> fallbackUrls
            else -> ""
        }

    private suspend fun pushAllProfilesToCompanion(desktopPeerId: String) {
        val localPayload = buildLocalProfilePayload(includeImages = true)
        val localEvent =
            CompanionEventPacket(
                seq = 0L,
                epochId = epochId,
                eventType = CompanionEventType.LOCAL_PROFILE_UPDATED,
                payloadJson = AppJson.encodeToString(localPayload),
            )
        sendToCompanion(desktopPeerId, P2pConstants.COMPANION_EVENT_TOPIC, AppJson.encodeToString(localEvent))

        val peers =
            P2pIdentityStore.getAllPeers(credentialRepository)
                .filter { !isCompanionDevicePeerId(it.peerId) }
        for (peer in peers) {
            val summary = toPeerSummary(peer, includeImages = true)
            val peerEvent =
                CompanionEventPacket(
                    seq = 0L,
                    epochId = epochId,
                    eventType = CompanionEventType.PEER_UPSERT,
                    entityId = peer.peerId,
                    targetPeerId = peer.peerId,
                    payloadJson = AppJson.encodeToString(summary),
                )
            sendToCompanion(desktopPeerId, P2pConstants.COMPANION_EVENT_TOPIC, AppJson.encodeToString(peerEvent))
        }

        val activeLocations = runCatching { activeLiveLocationsProvider() }.getOrDefault(emptyList())
        val device = companionRepository.getDeviceByPeerId(desktopPeerId)
        if (device != null && !device.isRevoked && CompanionCapability.LOCATION_VIEW in parseCapabilities(device.capabilitiesJson)) {
            for ((peerId, topic, body) in activeLocations) {
                val eventType =
                    when {
                        topic.equals(P2pConstants.LIVE_LOCATION_UPDATE_TOPIC, ignoreCase = true) ->
                            CompanionEventType.LIVE_LOCATION_UPDATE
                        topic.equals(P2pConstants.LIVE_LOCATION_STOP_TOPIC, ignoreCase = true) ->
                            CompanionEventType.LIVE_LOCATION_STOP
                        else -> continue
                    }
                val event =
                    CompanionEventPacket(
                        seq = 0L,
                        epochId = epochId,
                        eventType = eventType,
                        targetPeerId = peerId,
                        payloadJson = body,
                    )
                sendToCompanion(desktopPeerId, P2pConstants.COMPANION_EVENT_TOPIC, AppJson.encodeToString(event))
            }
        }
    }

    private suspend fun sendSyncBatch(
        desktopPeerId: String,
        batch: CompanionSyncBatch,
    ) {
        sendToCompanion(desktopPeerId, P2pConstants.COMPANION_SYNC_BATCH_TOPIC, AppJson.encodeToString(batch))
    }

    private fun selectPreferredCredential(
        candidates: List<Credential>,
        preferredId: String,
    ): Credential? {
        val trimmedId = preferredId.trim()
        return if (trimmedId.isNotBlank()) {
            candidates.firstOrNull { it.id == trimmedId } ?: candidates.firstOrNull()
        } else {
            candidates.firstOrNull()
        }
    }

    private suspend fun loadAllowedCredential(
        allowCredentials: Boolean,
        credentialId: String,
    ): Credential? =
        if (allowCredentials && credentialId.isNotBlank()) {
            credentialRepository.getCredentialById(credentialId.trim())
        } else {
            null
        }

    private fun firstNonBlank(
        dataMap: Map<String, String>?,
        keys: List<String>,
        trim: Boolean = true,
    ): String? {
        val raw = keys.firstNotNullOfOrNull { key -> dataMap?.get(key)?.takeIf { it.isNotBlank() } }
        return if (trim) raw?.trim() else raw
    }

    private suspend fun buildLocalProfilePayload(includeImages: Boolean): P2pProfileSyncPayload {
        val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        val avatarB64 =
            if (includeImages) {
                encodeProfileImageBase64(
                    pathOrUri = identity.avatarUri,
                    peerId = PeerProfileImageStore.SELF_PROFILE_ID,
                    displayName = identity.deviceName,
                    isCover = false,
                    maxBytes = PeerProfileImageStore.MAX_AVATAR_BYTES,
                )
            } else {
                ""
            }
        val coverB64 =
            if (includeImages) {
                encodeProfileImageBase64(
                    pathOrUri = identity.coverUri,
                    peerId = PeerProfileImageStore.SELF_PROFILE_ID,
                    displayName = identity.deviceName,
                    isCover = true,
                    maxBytes = PeerProfileImageStore.MAX_COVER_BYTES,
                )
            } else {
                ""
            }
        return P2pProfileSyncPayload(
            profileUpdatedAt = identity.profileUpdatedAt,
            deviceName = identity.deviceName,
            username = identity.username,
            avatarBase64 = avatarB64,
            coverBase64 = coverB64,
        )
    }

    private fun encodeProfileImageBase64(
        pathOrUri: String,
        peerId: String,
        displayName: String,
        isCover: Boolean,
        maxBytes: Int,
    ): String {
        val resolved =
            PeerProfileImageStore.resolvePeerImagePath(
                context = appContext,
                pathOrUri = pathOrUri,
                peerId = peerId,
                name = displayName,
                isCover = isCover,
            )
        if (resolved.isBlank()) return ""
        return PeerProfileImageStore
            .readProfileImageBytes(resolved, maxBytes)
            ?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
            .orEmpty()
    }

    private fun toPeerSummary(
        peer: P2pPeerConfig,
        includeImages: Boolean,
    ): CompanionPeerSummary {
        val displayName = peer.name.ifBlank { peer.deviceName }
        val resolvedAvatarPath =
            PeerProfileImageStore.resolvePeerImagePath(
                context = appContext,
                pathOrUri = peer.avatarUri,
                peerId = peer.peerId,
                name = displayName,
                isCover = false,
            )
        val resolvedCoverPath =
            PeerProfileImageStore.resolvePeerImagePath(
                context = appContext,
                pathOrUri = peer.coverUri,
                peerId = peer.peerId,
                name = displayName,
                isCover = true,
            )
        val avatarB64 =
            if (includeImages && resolvedAvatarPath.isNotBlank()) {
                PeerProfileImageStore
                    .readProfileImageBytes(resolvedAvatarPath, PeerProfileImageStore.MAX_AVATAR_BYTES)
                    ?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
                    .orEmpty()
            } else {
                ""
            }
        val coverB64 =
            if (includeImages && resolvedCoverPath.isNotBlank()) {
                PeerProfileImageStore
                    .readProfileImageBytes(resolvedCoverPath, PeerProfileImageStore.MAX_COVER_BYTES)
                    ?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
                    .orEmpty()
            } else {
                ""
            }
        return CompanionPeerSummary(
            peerId = peer.peerId,
            name = peer.name,
            deviceName = peer.deviceName,
            username = peer.username,
            primaryEndpoint = peer.primaryEndpoint,
            fallbackEndpoint = peer.fallbackEndpoint,
            lastSeenAt = peer.lastSeenAt,
            isOnline = false,
            remoteProfileUpdatedAt = peer.remoteProfileUpdatedAt,
            avatarBase64 = avatarB64,
            coverBase64 = coverB64,
            hasAvatar = resolvedAvatarPath.isNotBlank(),
            hasCover = resolvedCoverPath.isNotBlank(),
            blobServerUrl = peer.blobServerUrl.trim(),
        )
    }

    private fun toMessageSnapshot(m: ChatMessageEntity): CompanionMessageSnapshot =
        CompanionMessageSnapshot(
            id = m.id,
            chatId = m.chatId,
            chatTitle = m.chatTitle,
            sender = m.sender,
            body = m.body,
            topic = m.topic,
            workflowId = m.workflowId,
            workflowName = m.workflowName,
            executionId = m.executionId,
            nodeId = m.nodeId,
            sourceType = m.sourceType,
            direction = m.direction,
            isRead = m.isRead,
            timestamp = m.timestamp,
            targetPeerId = m.targetPeerId,
            deliveryStatus = m.deliveryStatus,
            errorMessage = m.errorMessage,
            messageType = m.messageType,
            payloadJson = m.payloadJson,
            replyToMessageId = m.replyToMessageId,
            replyToSender = m.replyToSender,
            replyToPreview = m.replyToPreview,
            replyToType = m.replyToType,
            isDeleted = m.isDeleted,
            deletedAt = m.deletedAt,
            deletedBy = m.deletedBy,
            isPinned = m.isPinned,
            pinnedAt = m.pinnedAt,
            isStarred = m.isStarred,
            isEdited = m.isEdited,
            editedAt = m.editedAt,
        )

    fun toReactionSnapshot(r: ChatReactionEntity): CompanionReactionSnapshot =
        CompanionReactionSnapshot(
            messageId = r.messageId,
            chatId = r.chatId,
            reactorPeerId = r.reactorPeerId,
            reactorName = r.reactorName,
            emoji = r.emoji,
            isRemoved = r.isRemoved,
            updatedAt = r.updatedAt,
            lastEventId = r.lastEventId,
            targetPeerId = r.targetPeerId,
        )

    private fun isCallEventPayload(payloadJson: String): Boolean =
        runCatching {
            AppJson.decodeFromString(CompanionMessageSnapshot.serializer(), payloadJson)
                .messageType.equals(ChatMessageType.CALL, ignoreCase = true)
        }.getOrDefault(true)

    companion object {
        private const val TAG = "CompanionSyncHandler"
        internal const val MAX_SYNC_BATCH_JSON_BYTES = 400_000
        private const val EMPTY_CHUNK_OVERHEAD_BYTES = 256

        internal fun chunkFullSnapshotBatch(
            batch: CompanionSyncBatch,
            maxBatchJsonBytes: Int = MAX_SYNC_BATCH_JSON_BYTES,
        ): List<CompanionSyncBatch> {
            val encodedSize = AppJson.encodeToString(batch).toByteArray(Charsets.UTF_8).size
            if (encodedSize <= maxBatchJsonBytes || (batch.messages.isEmpty() && batch.reactions.isEmpty())) {
                return listOf(batch)
            }

            val metaOnlyBatch = batch.copy(messages = emptyList(), reactions = emptyList())
            var currentBytes = AppJson.encodeToString(metaOnlyBatch).toByteArray(Charsets.UTF_8).size
            var hasMetaInCurrent = true
            var currentMessages = mutableListOf<CompanionMessageSnapshot>()
            var currentReactions = mutableListOf<CompanionReactionSnapshot>()
            val rawChunks = mutableListOf<CompanionSyncBatch>()

            fun flushCurrent() {
                val isFirst = rawChunks.isEmpty()
                rawChunks +=
                    if (isFirst) {
                        batch.copy(
                            messages = currentMessages,
                            reactions = currentReactions,
                        )
                    } else {
                        CompanionSyncBatch(
                            requestId = batch.requestId,
                            scope = batch.scope,
                            epochId = batch.epochId,
                            status = batch.status,
                            latestSeq = 0L,
                            messages = currentMessages,
                            reactions = currentReactions,
                        )
                    }
                currentMessages = mutableListOf()
                currentReactions = mutableListOf()
                hasMetaInCurrent = false
                currentBytes = EMPTY_CHUNK_OVERHEAD_BYTES
            }

            for (msg in batch.messages) {
                val itemBytes = AppJson.encodeToString(msg).toByteArray(Charsets.UTF_8).size + 1
                val hasContent = currentMessages.isNotEmpty() || currentReactions.isNotEmpty() || hasMetaInCurrent
                if (hasContent && currentBytes + itemBytes > maxBatchJsonBytes) {
                    flushCurrent()
                }
                currentMessages += msg
                currentBytes += itemBytes
            }

            for (reaction in batch.reactions) {
                val itemBytes = AppJson.encodeToString(reaction).toByteArray(Charsets.UTF_8).size + 1
                val hasContent = currentMessages.isNotEmpty() || currentReactions.isNotEmpty() || hasMetaInCurrent
                if (hasContent && currentBytes + itemBytes > maxBatchJsonBytes) {
                    flushCurrent()
                }
                currentReactions += reaction
                currentBytes += itemBytes
            }

            if (currentMessages.isNotEmpty() || currentReactions.isNotEmpty() || hasMetaInCurrent) {
                flushCurrent()
            }

            val total = rawChunks.size
            return if (total == 1) {
                rawChunks
            } else {
                rawChunks.mapIndexed { index, chunk ->
                    val isLast = index == total - 1
                    chunk.copy(
                        latestSeq = if (isLast) batch.latestSeq else 0L,
                        hasMore = !isLast,
                        nextPageToken = "chunk:${index + 1}/$total",
                    )
                }
            }
        }

        fun parseCapabilities(rawJson: String): Set<String> {
            if (rawJson.isBlank()) return emptySet()
            CompanionCapability.ensureCoreRegistered()
            return runCatching {
                AppJson.decodeFromString<List<String>>(rawJson).filter(CompanionCapability::isValid).toSet()
            }.getOrDefault(emptySet())
        }

        fun requireCap(
            caps: Set<String>,
            needed: String,
        ) {
            if (needed !in caps) {
                throw SecurityException("Companion lacks required capability: $needed")
            }
        }
    }
}
