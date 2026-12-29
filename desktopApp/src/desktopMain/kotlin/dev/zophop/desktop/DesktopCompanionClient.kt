package dev.zophop.desktop

import dev.zophop.data.AppSettings
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.RoomCredentialRepository
import dev.zophop.data.createJvmAppDatabase
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.feature.calls.domain.CallSignalCodec
import dev.zophop.feature.calls.domain.P2pCallSignalPacket
import dev.zophop.plugin.immich.ImmichClient
import dev.zophop.plugin.p2p.CompanionCallEventPacket
import dev.zophop.plugin.p2p.CompanionCallEventType
import dev.zophop.plugin.p2p.CompanionCapability
import dev.zophop.plugin.p2p.CompanionCommandAck
import dev.zophop.plugin.p2p.CompanionCommandPacket
import dev.zophop.plugin.p2p.CompanionCommandType
import dev.zophop.plugin.p2p.CompanionConfigSyncPayload
import dev.zophop.plugin.p2p.CompanionEventPacket
import dev.zophop.plugin.p2p.CompanionEventType
import dev.zophop.plugin.p2p.CompanionMediaRequest
import dev.zophop.plugin.p2p.CompanionMediaResponse
import dev.zophop.plugin.p2p.CompanionMessageSnapshot
import dev.zophop.plugin.p2p.CompanionNotificationPayload
import dev.zophop.plugin.p2p.CompanionPairConfirmPacket
import dev.zophop.plugin.p2p.CompanionPeerSummary
import dev.zophop.plugin.p2p.CompanionPlatform
import dev.zophop.plugin.p2p.CompanionPresencePacket
import dev.zophop.plugin.p2p.CompanionProxiedCallSignal
import dev.zophop.plugin.p2p.CompanionReactionSnapshot
import dev.zophop.plugin.p2p.CompanionSyncBatch
import dev.zophop.plugin.p2p.CompanionSyncRequest
import dev.zophop.plugin.p2p.CompanionSyncScope
import dev.zophop.plugin.p2p.FindMyDeviceStatePayload
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pMessageSendRequest
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pProfileSyncPayload
import dev.zophop.ui.chats.peerChatId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Base64
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds

enum class CompanionConnectionStatus {
    DISCONNECTED,
    PAIRING_PENDING_APPROVAL,
    SYNCING,
    CONNECTED_LAN,
    CONNECTED_RELAY,
    OFFLINE,
    REVOKED,
}

data class DesktopCompanionState(
    val operatingMode: String = AppSettings.DESKTOP_MODE_INDEPENDENT,
    val status: CompanionConnectionStatus = CompanionConnectionStatus.DISCONNECTED,
    val primaryPeerId: String = "",
    val primaryDeviceName: String = "",
    val pendingSasCode: String = "",
    val epochId: String = "",
    val lastSyncedSeq: Long = 0L,
    val snapshotDone: Boolean = false,
    val lastSyncAtMs: Long = 0L,
    val capabilities: Set<String> = emptySet(),
    val lastError: String = "",
    val findMyDeviceRinging: Boolean = false,
) {
    fun hasCapability(capability: String): Boolean {
        if (operatingMode != AppSettings.DESKTOP_MODE_COMPANION) return true
        if (capabilities.isEmpty()) return false
        return capability in capabilities
    }
}

data class PendingCompanionTransition(
    val primaryPeer: P2pPeerConfig,
    val localIdentity: P2pIdentity,
    val sasCode: String,
    val avatarBase64: String = "",
    val coverBase64: String = "",
    val approvedEpochId: String = "",
    val approvedCapabilities: Set<String> = emptySet(),
)

class DesktopCompanionClient(
    private val container: DesktopAppContainer,
    private val scope: CoroutineScope,
    private val onNotify: (title: String, body: String) -> Unit,
) {
    private val _state = MutableStateFlow(DesktopCompanionState())
    val state: StateFlow<DesktopCompanionState> = _state.asStateFlow()

    private val _syncedPeers = MutableStateFlow<List<CompanionPeerSummary>>(emptyList())
    val syncedPeers: StateFlow<List<CompanionPeerSummary>> = _syncedPeers.asStateFlow()

    private val _activeMirrorCall = MutableStateFlow<CompanionCallEventPacket?>(null)
    val activeMirrorCall: StateFlow<CompanionCallEventPacket?> = _activeMirrorCall.asStateFlow()

    @Volatile
    private var mirrorCallAutoClearJob: Job? = null

    @Volatile
    private var consecutiveAuthRejections = 0
    private val endedMirrorCallIds = LinkedHashSet<String>()
    private val syncDebounceLock = Any()

    private val _hasMoreOlderByChat = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val hasMoreOlderByChat: StateFlow<Map<String, Boolean>> = _hasMoreOlderByChat.asStateFlow()

    private val _loadingOlderChatIds = MutableStateFlow<Set<String>>(emptySet())
    val loadingOlderChatIds: StateFlow<Set<String>> = _loadingOlderChatIds.asStateFlow()

    private val pendingOlderRequestChatIds = java.util.concurrent.ConcurrentHashMap<String, String>()

    private class PendingChunkBuffer(
        val slots: Array<ByteArray?>,
        val createdAtMs: Long = System.currentTimeMillis(),
    )

    private val pendingMediaChunks = java.util.concurrent.ConcurrentHashMap<String, PendingChunkBuffer>()
    private val configSyncMutex = Mutex()

    @Volatile
    private var profileSyncRequestedThisSession = false

    @Volatile
    private var relayMonitorJob: Job? = null

    @Volatile
    private var autoSyncLoopJob: Job? = null

    @Volatile
    private var lastSyncRequestAtMs = 0L

    fun startAutoSyncMonitor() {
        if (relayMonitorJob?.isActive != true) {
            relayMonitorJob =
                scope.launch(Dispatchers.IO) {
                    var wasRelayConnected = container.relayClient.state.value.isConnected
                    container.relayClient.state.collect { relayState ->
                        val isNowConnected = relayState.isConnected
                        val reconnected = !wasRelayConnected && isNowConnected
                        wasRelayConnected = isNowConnected
                        val st = _state.value
                        if (reconnected &&
                            st.operatingMode == AppSettings.DESKTOP_MODE_COMPANION &&
                            st.primaryPeerId.isNotBlank() &&
                            st.status != CompanionConnectionStatus.PAIRING_PENDING_APPROVAL &&
                            st.status != CompanionConnectionStatus.REVOKED
                        ) {
                            sendPresencePing()
                            requestInitialOrCatchUpSync(force = true)
                        }
                    }
                }
        }
        if (autoSyncLoopJob?.isActive != true) {
            autoSyncLoopJob =
                scope.launch(Dispatchers.IO) {
                    while (true) {
                        val st = _state.value
                        val intervalMs =
                            when (st.status) {
                                CompanionConnectionStatus.OFFLINE,
                                CompanionConnectionStatus.SYNCING,
                                -> RECONNECT_SYNC_INTERVAL_MS
                                else -> KEEPALIVE_SYNC_INTERVAL_MS
                            }
                        delay(intervalMs.milliseconds)
                        val cur = _state.value
                        if (cur.operatingMode != AppSettings.DESKTOP_MODE_COMPANION ||
                            cur.primaryPeerId.isBlank() ||
                            cur.status == CompanionConnectionStatus.PAIRING_PENDING_APPROVAL ||
                            cur.status == CompanionConnectionStatus.REVOKED
                        ) {
                            continue
                        }
                        val staleSync =
                            cur.status == CompanionConnectionStatus.OFFLINE ||
                                cur.status == CompanionConnectionStatus.SYNCING ||
                                (System.currentTimeMillis() - cur.lastSyncAtMs) >= KEEPALIVE_SYNC_INTERVAL_MS
                        if (staleSync) {
                            runCatching { sendPresencePing() }
                            runCatching { requestInitialOrCatchUpSync(force = false) }
                        }
                    }
                }
        }
    }

    fun stopAutoSyncMonitor() {
        relayMonitorJob?.cancel()
        relayMonitorJob = null
        autoSyncLoopJob?.cancel()
        autoSyncLoopJob = null
    }

    fun isCompanionMode(): Boolean = _state.value.operatingMode == AppSettings.DESKTOP_MODE_COMPANION

    fun hasCapability(capability: String): Boolean = _state.value.hasCapability(capability)

    private fun peersCacheFile(): File = File(container.activeStorageDir, "companion_peers.json")

    private fun capabilitiesCacheFile(): File = File(container.activeStorageDir, "companion_capabilities.json")

    private fun loadPersistedPeers(): List<CompanionPeerSummary> {
        val file = peersCacheFile()
        if (!file.exists()) return emptyList()
        return runCatching {
            AppJson.decodeFromString<List<CompanionPeerSummary>>(file.readText())
        }.getOrDefault(emptyList())
    }

    private fun persistSyncedPeers(peers: List<CompanionPeerSummary>) {
        runCatching {
            container.activeStorageDir.mkdirs()
            peersCacheFile().writeText(AppJson.encodeToString(peers))
        }
    }

    private fun loadPersistedCapabilities(): Set<String> {
        val file = capabilitiesCacheFile()
        if (!file.exists()) return emptySet()
        return runCatching {
            AppJson.decodeFromString<List<String>>(file.readText()).filter(CompanionCapability::isValid).toSet()
        }.getOrDefault(emptySet())
    }

    private fun persistCapabilities(capabilities: Set<String>) {
        runCatching {
            container.activeStorageDir.mkdirs()
            capabilitiesCacheFile().writeText(AppJson.encodeToString(capabilities.sorted()))
        }
    }

    private fun ensurePeerFromMessage(snap: CompanionMessageSnapshot) {
        if (!snap.sourceType.equals("P2P", ignoreCase = true)) return
        val inferredPeerId =
            snap.targetPeerId.trim().ifBlank {
                if (snap.chatId.startsWith("p2p:")) snap.chatId.removePrefix("p2p:").trim() else ""
            }
        if (inferredPeerId.isBlank()) return
        val existing = _syncedPeers.value
        if (existing.any { it.peerId.equals(inferredPeerId, ignoreCase = true) }) return
        val inferredName = snap.chatTitle.ifBlank { snap.sender.takeIf { !it.equals("You", ignoreCase = true) }.orEmpty() }
        val updated =
            existing +
                CompanionPeerSummary(
                    peerId = inferredPeerId,
                    name = inferredName.ifBlank { inferredPeerId.take(8) },
                    deviceName = inferredName,
                    lastSeenAt = snap.timestamp,
                )
        _syncedPeers.value = updated
        persistSyncedPeers(updated)
    }

    fun loadInitialState(settings: AppSettings) {
        val isCompanion = settings.desktopOperatingMode == AppSettings.DESKTOP_MODE_COMPANION
        val cachedCaps =
            if (isCompanion) {
                _syncedPeers.value = loadPersistedPeers()
                loadPersistedCapabilities()
            } else {
                emptySet()
            }
        _state.value =
            DesktopCompanionState(
                operatingMode = settings.desktopOperatingMode,
                status =
                    if (isCompanion && settings.companionPrimaryPeerId.isNotBlank()) {
                        CompanionConnectionStatus.OFFLINE
                    } else {
                        CompanionConnectionStatus.DISCONNECTED
                    },
                primaryPeerId = settings.companionPrimaryPeerId,
                primaryDeviceName = settings.companionPrimaryDeviceName,
                epochId = settings.companionEpochId,
                lastSyncedSeq = settings.companionLastSyncedSeq,
                snapshotDone = settings.companionSnapshotDone,
                capabilities = cachedCaps,
            )
    }

    fun markPendingApproval(
        primaryPeerId: String,
        primaryDeviceName: String,
        sasCode: String,
    ) {
        val current = container.settingsRepository.getSettings()
        container.settingsRepository.saveSettings(
            companionPendingSettings(current, primaryPeerId, primaryDeviceName),
        )
        restorePendingApprovalState(primaryPeerId, primaryDeviceName, sasCode)
    }

    fun restorePendingApprovalState(
        primaryPeerId: String,
        primaryDeviceName: String,
        sasCode: String,
    ) {
        _state.value =
            _state.value.copy(
                operatingMode = AppSettings.DESKTOP_MODE_COMPANION,
                status = CompanionConnectionStatus.PAIRING_PENDING_APPROVAL,
                primaryPeerId = primaryPeerId,
                primaryDeviceName = primaryDeviceName,
                pendingSasCode = sasCode,
                epochId = "",
                lastSyncedSeq = 0L,
                snapshotDone = false,
                lastError = "",
            )
    }

    fun restoreApprovedState(
        primaryPeerId: String,
        primaryDeviceName: String,
        epochId: String,
        capabilities: Set<String>,
    ) {
        persistSyncCursor(epochId, 0L, snapshotDone = false)
        _state.value =
            _state.value.copy(
                operatingMode = AppSettings.DESKTOP_MODE_COMPANION,
                status = CompanionConnectionStatus.SYNCING,
                primaryPeerId = primaryPeerId,
                primaryDeviceName = primaryDeviceName,
                pendingSasCode = "",
                epochId = epochId,
                capabilities = capabilities,
                lastSyncedSeq = 0L,
                snapshotDone = false,
                lastError = "",
            )
    }

    suspend fun requestInitialOrCatchUpSync(force: Boolean = false) {
        val st = _state.value
        if (st.operatingMode != AppSettings.DESKTOP_MODE_COMPANION || st.primaryPeerId.isBlank()) return
        val now = System.currentTimeMillis()
        val allowed =
            synchronized(syncDebounceLock) {
                if (!force && (now - lastSyncRequestAtMs) < SYNC_REQUEST_DEBOUNCE_MS) {
                    false
                } else {
                    true
                }
            }
        if (!allowed) return
        val scopeMode =
            if (!st.snapshotDone || st.lastSyncedSeq <= 0L || _syncedPeers.value.isEmpty()) {
                CompanionSyncScope.FULL_SNAPSHOT
            } else {
                CompanionSyncScope.INCREMENTAL
            }
        _state.value = st.copy(status = CompanionConnectionStatus.SYNCING, lastError = "")
        val req =
            CompanionSyncRequest(
                scope = scopeMode,
                epochId = st.epochId,
                sinceSeq = st.lastSyncedSeq,
                limitPerChat = P2pConstants.COMPANION_INITIAL_MESSAGES_PER_CHAT,
                includeWorkflowSinks = hasCapability(CompanionCapability.WORKFLOW_SINK_READ),
            )
        val sendResult = sendToPrimary(P2pConstants.COMPANION_SYNC_REQ_TOPIC, AppJson.encodeToString(req))
        if (sendResult.isSuccess) {
            synchronized(syncDebounceLock) {
                lastSyncRequestAtMs = System.currentTimeMillis()
            }
            if (scopeMode == CompanionSyncScope.INCREMENTAL && !profileSyncRequestedThisSession) {
                requestPeerProfiles()
            }
        }
    }

    suspend fun requestPeerProfiles() {
        if (!isCompanionMode() || _state.value.primaryPeerId.isBlank()) return
        profileSyncRequestedThisSession = true
        val req =
            CompanionSyncRequest(
                scope = CompanionSyncScope.PEER_PROFILES,
                epochId = _state.value.epochId,
            )
        sendToPrimary(P2pConstants.COMPANION_SYNC_REQ_TOPIC, AppJson.encodeToString(req))
    }

    suspend fun requestOlderMessages(
        chatId: String,
        beforeTimestamp: Long,
        limit: Int = P2pConstants.COMPANION_INITIAL_MESSAGES_PER_CHAT,
    ) {
        if (!isCompanionMode() || chatId.isBlank()) return
        if (chatId in _loadingOlderChatIds.value) return
        val reqId = UUID.randomUUID().toString()
        pendingOlderRequestChatIds[reqId] = chatId
        _loadingOlderChatIds.value = _loadingOlderChatIds.value + chatId
        val req =
            CompanionSyncRequest(
                requestId = reqId,
                scope = CompanionSyncScope.OLDER_MESSAGES,
                epochId = _state.value.epochId,
                chatId = chatId,
                beforeTimestamp = beforeTimestamp,
                limitPerChat = limit,
                includeWorkflowSinks = hasCapability(CompanionCapability.WORKFLOW_SINK_READ),
            )
        val res = sendToPrimary(P2pConstants.COMPANION_SYNC_REQ_TOPIC, AppJson.encodeToString(req))
        if (res.isFailure) {
            pendingOlderRequestChatIds.remove(reqId)
            _loadingOlderChatIds.value = _loadingOlderChatIds.value - chatId
        }
    }

    suspend fun requestMedia(
        mediaId: String,
        chatId: String = "",
        fileName: String = "",
        blobId: String = "",
        blobEncryptionKey: String = "",
        expectedSha256: String = "",
        targetPeerId: String = "",
    ) {
        if (!isCompanionMode() || mediaId.isBlank()) return
        if (!hasCapability(CompanionCapability.MEDIA_SYNC)) return
        val targetFile = container.mediaTargetFile(mediaId, fileName)
        val primaryId = _state.value.primaryPeerId
        if (primaryId.isNotBlank()) {
            val primaryPeer = P2pIdentityStore.findPeerByPeerId(container.credentialRepository, primaryId)
            if (primaryPeer != null) {
                val identity = P2pIdentityStore.ensureLocalIdentity(container.credentialRepository)
                val directRes =
                    container.p2pClient.downloadCompanionMedia(
                        peer = primaryPeer,
                        localIdentity = identity,
                        mediaId = mediaId,
                        targetFile = targetFile,
                    )
                if (directRes.isSuccess) return
            }
        }
        if (blobId.isNotBlank() && blobEncryptionKey.isNotBlank()) {
            val peerBlobUrl =
                _syncedPeers.value
                    .firstOrNull { it.peerId.equals(targetPeerId, ignoreCase = true) }
                    ?.blobServerUrl
                    .orEmpty()
            val blobConfig = DesktopBlobTransferClient.resolveBlobConfig(container.credentialRepository, peerBlobUrl)
            if (blobConfig != null) {
                val blobRes =
                    DesktopBlobTransferClient.downloadAndDecryptFile(
                        blobId = blobId,
                        config = blobConfig,
                        transferKeyBase64 = blobEncryptionKey,
                        expectedSha256 = expectedSha256,
                        targetFile = targetFile,
                        stagingDir = File(container.appDirRoot, "blob_tmp"),
                    )
                if (blobRes.isSuccess) return
            }
        }
        val req = CompanionMediaRequest(mediaId = mediaId, chatId = chatId)
        sendToPrimary(P2pConstants.COMPANION_MEDIA_REQ_TOPIC, AppJson.encodeToString(req))
    }

    suspend fun uploadMediaDirectToPrimary(
        mediaId: String,
        fileName: String,
        file: File,
    ): Result<String> {
        val primaryId = _state.value.primaryPeerId
        if (primaryId.isBlank()) return Result.failure(IllegalStateException("No primary Android phone linked"))
        val primaryPeer =
            P2pIdentityStore.findPeerByPeerId(container.credentialRepository, primaryId)
                ?: return Result.failure(IllegalStateException("Primary phone peer config missing"))
        val identity = P2pIdentityStore.ensureLocalIdentity(container.credentialRepository)
        return container.p2pClient.uploadCompanionMedia(
            peer = primaryPeer,
            localIdentity = identity,
            mediaId = mediaId,
            fileName = fileName,
            file = file,
        )
    }

    suspend fun sendCommand(cmd: CompanionCommandPacket): Result<Unit> =
        sendToPrimary(P2pConstants.COMPANION_CMD_TOPIC, AppJson.encodeToString(cmd))

    suspend fun sendChunkedMediaCommand(
        baseCmd: CompanionCommandPacket,
        rawBytes: ByteArray,
    ): Result<Unit> {
        val chunkSize = OUTGOING_CHUNK_RAW_BYTES
        val totalChunks = (rawBytes.size + chunkSize - 1) / chunkSize
        for (index in 0 until totalChunks) {
            val start = index * chunkSize
            val end = minOf(rawBytes.size, start + chunkSize)
            val slice = rawBytes.copyOfRange(start, end)
            val encoded = Base64.getEncoder().encodeToString(slice)
            val res =
                sendCommand(
                    baseCmd.copy(
                        commandId = UUID.randomUUID().toString(),
                        mediaBase64 = encoded,
                        chunkIndex = index,
                        totalChunks = totalChunks,
                    ),
                )
            if (res.isFailure) return res
        }
        return Result.success(Unit)
    }

    suspend fun ringPrimaryDevice(): Result<Unit> {
        val cmd = CompanionCommandPacket(commandType = CompanionCommandType.FIND_MY_DEVICE_RING)
        val res = sendCommand(cmd)
        if (res.isSuccess) {
            _state.value = _state.value.copy(findMyDeviceRinging = true)
        }
        return res
    }

    suspend fun stopRingingPrimaryDevice(): Result<Unit> {
        val cmd = CompanionCommandPacket(commandType = CompanionCommandType.FIND_MY_DEVICE_STOP)
        val res = sendCommand(cmd)
        if (res.isSuccess) {
            _state.value = _state.value.copy(findMyDeviceRinging = false)
        }
        return res
    }

    suspend fun sendProxiedCallSignal(
        callId: String,
        remotePeerId: String,
        packet: P2pCallSignalPacket,
    ): Result<String> {
        val body =
            AppJson.encodeToString(
                CompanionProxiedCallSignal(
                    callId = callId,
                    remotePeerId = remotePeerId,
                    direction = "TO_REMOTE",
                    callSignalJson = CallSignalCodec.encode(packet),
                ),
            )
        val res = sendToPrimary(P2pConstants.COMPANION_CALL_SIGNAL_TOPIC, body).map { "companion-proxy" }
        if (res.isFailure) {
            runCatching { container.relayClient.reconnectNow() }
        }
        return res
    }

    suspend fun sendCallEvent(event: CompanionCallEventPacket): Result<Unit> =
        sendToPrimary(P2pConstants.COMPANION_CALL_EVENT_TOPIC, AppJson.encodeToString(event))

    suspend fun sendPresencePing() {
        if (!isCompanionMode() || _state.value.primaryPeerId.isBlank()) return
        val identity = P2pIdentityStore.ensureLocalIdentity(container.credentialRepository)
        val ping =
            CompanionPresencePacket(
                peerId = identity.peerId,
                deviceName = identity.deviceName,
                isOnline = true,
                activeSeq = _state.value.lastSyncedSeq,
            )
        sendToPrimary(P2pConstants.COMPANION_PRESENCE_TOPIC, AppJson.encodeToString(ping))
    }

    suspend fun handleInboundCompanionMessage(msg: P2pInboundMessage): Int {
        val primaryId = _state.value.primaryPeerId
        if (primaryId.isNotBlank() && !msg.peerId.equals(primaryId, ignoreCase = true)) {
            // Strictly reject companion frames from anyone other than the paired primary phone
            return 0
        }
        val viaRelay = msg.peerIp.equals("relay", ignoreCase = true)
        when (msg.topic.lowercase()) {
            P2pConstants.COMPANION_PAIR_CONFIRM_TOPIC -> {
                val confirm = runCatching { AppJson.decodeFromString<CompanionPairConfirmPacket>(msg.body) }.getOrNull() ?: return 0
                if (confirm.status.equals("APPROVED", ignoreCase = true)) {
                    persistSyncCursor(confirm.epochId, 0L, snapshotDone = false)
                    val approvedCaps = confirm.capabilities.toSet()
                    persistCapabilities(approvedCaps)
                    _state.value =
                        _state.value.copy(
                            status = CompanionConnectionStatus.SYNCING,
                            pendingSasCode = "",
                            epochId = confirm.epochId,
                            capabilities = approvedCaps,
                            lastError = "",
                        )
                    onNotify("Companion Approved", "Syncing with ${_state.value.primaryDeviceName}...")
                    scope.launch { requestInitialOrCatchUpSync() }
                } else {
                    _state.value =
                        _state.value.copy(
                            status = CompanionConnectionStatus.DISCONNECTED,
                            pendingSasCode = "",
                            lastError = confirm.reason.ifBlank { "Pairing declined on phone" },
                        )
                    onNotify("Companion Declined", confirm.reason.ifBlank { "Pairing declined on phone" })
                }
            }
            P2pConstants.COMPANION_SYNC_BATCH_TOPIC -> {
                val batch = runCatching { AppJson.decodeFromString<CompanionSyncBatch>(msg.body) }.getOrNull() ?: return 0
                applySyncBatch(batch, viaRelay)
            }
            P2pConstants.COMPANION_EVENT_TOPIC -> {
                val ev = runCatching { AppJson.decodeFromString<CompanionEventPacket>(msg.body) }.getOrNull() ?: return 0
                applyEvent(ev, viaRelay)
            }
            P2pConstants.COMPANION_CMD_ACK_TOPIC -> {
                val ack = runCatching { AppJson.decodeFromString<CompanionCommandAck>(msg.body) }.getOrNull() ?: return 0
                if (ack.canonicalMessageId.isNotBlank() && ack.deliveryStatus.isNotBlank()) {
                    container.chatRepository.updateDeliveryStatus(
                        messageId = ack.canonicalMessageId,
                        status = ack.deliveryStatus,
                        errorMessage = if (ack.ok) "" else ack.error,
                    )
                }
            }
            P2pConstants.COMPANION_MEDIA_RESP_TOPIC -> {
                val resp = runCatching { AppJson.decodeFromString<CompanionMediaResponse>(msg.body) }.getOrNull() ?: return 0
                val key = resp.requestId.ifBlank { resp.mediaId }
                if (!resp.ok) {
                    pendingMediaChunks.remove(key)
                    return 0
                }
                if (resp.dataBase64.isNotBlank()) {
                    val bytes = runCatching { Base64.getDecoder().decode(resp.dataBase64) }.getOrNull()
                    if (bytes != null) {
                        handleDecodedMediaChunk(key, resp, bytes)
                    }
                }
            }
            P2pConstants.COMPANION_CALL_EVENT_TOPIC -> {
                _state.value =
                    _state.value.copy(
                        status = if (viaRelay) CompanionConnectionStatus.CONNECTED_RELAY else CompanionConnectionStatus.CONNECTED_LAN,
                        lastSyncAtMs = System.currentTimeMillis(),
                    )
                val ev = runCatching { AppJson.decodeFromString<CompanionCallEventPacket>(msg.body) }.getOrNull() ?: return 0
                when (ev.eventType) {
                    CompanionCallEventType.INCOMING_RINGING -> {
                        if (ev.callId.isNotBlank() && ev.callId in endedMirrorCallIds) return 0
                        _activeMirrorCall.value = ev
                        mirrorCallAutoClearJob?.cancel()
                        mirrorCallAutoClearJob =
                            scope.launch {
                                delay(MIRROR_CALL_TIMEOUT_MS.milliseconds)
                                clearMirrorCall(ev.callId)
                            }
                        container.notificationManager.notifyIncomingCall(
                            callId = ev.callId,
                            callerName = ev.remotePeerName.ifBlank { "Phone call" },
                            mediaType = ev.mediaType,
                        )
                    }
                    CompanionCallEventType.ANSWERED_ELSEWHERE -> {
                        markMirrorCallEnded(ev.callId)
                        container.notificationManager.stopIncomingCallAlert(ev.callId)
                        container.callCoordinator.dismissIncomingCallSilently(ev.callId)
                    }
                    CompanionCallEventType.CALL_ENDED -> {
                        markMirrorCallEnded(ev.callId)
                        container.notificationManager.stopIncomingCallAlert(ev.callId)
                        container.callCoordinator.dismissIncomingCallSilently(ev.callId)
                    }
                }
            }
            P2pConstants.COMPANION_CALL_SIGNAL_TOPIC -> {
                _state.value =
                    _state.value.copy(
                        status = if (viaRelay) CompanionConnectionStatus.CONNECTED_RELAY else CompanionConnectionStatus.CONNECTED_LAN,
                        lastSyncAtMs = System.currentTimeMillis(),
                    )
                val sig = runCatching { AppJson.decodeFromString<CompanionProxiedCallSignal>(msg.body) }.getOrNull() ?: return 0
                if (sig.direction == "FROM_REMOTE") {
                    val packet = CallSignalCodec.decode(sig.callSignalJson) ?: return 0
                    container.callCoordinator.onInboundSignal(
                        senderPeerId = sig.remotePeerId,
                        senderName = sig.remotePeerName.ifBlank { sig.remotePeerId.take(8) },
                        envelopeTimestamp = sig.timestampMs,
                        packet = packet,
                    )
                }
            }
            P2pConstants.COMPANION_PRESENCE_TOPIC -> {
                val pres = runCatching { AppJson.decodeFromString<CompanionPresencePacket>(msg.body) }.getOrNull() ?: return 0
                val prevStatus = _state.value.status
                val wasDisconnected =
                    prevStatus == CompanionConnectionStatus.OFFLINE ||
                        prevStatus == CompanionConnectionStatus.DISCONNECTED
                _state.value =
                    _state.value.copy(
                        status = if (viaRelay) CompanionConnectionStatus.CONNECTED_RELAY else CompanionConnectionStatus.CONNECTED_LAN,
                        lastSyncAtMs = System.currentTimeMillis(),
                    )
                if (wasDisconnected || pres.activeSeq > _state.value.lastSyncedSeq) {
                    scope.launch { requestInitialOrCatchUpSync(force = wasDisconnected) }
                }
            }
        }
        return 0
    }

    suspend fun sendUnlinkBestEffort(excludingPeerId: String = "") {
        val currentPrimaryId = _state.value.primaryPeerId
        val shouldNotify =
            isCompanionMode() &&
                currentPrimaryId.isNotBlank() &&
                _state.value.status != CompanionConnectionStatus.REVOKED &&
                !currentPrimaryId.equals(excludingPeerId, ignoreCase = true)
        if (!shouldNotify) return
        withTimeoutOrNull(UNLINK_NOTIFY_TIMEOUT_MS.milliseconds) {
            runCatching {
                sendCommand(CompanionCommandPacket(commandType = CompanionCommandType.UNLINK_COMPANION))
            }
        }
    }

    suspend fun unlinkAndSwitchToIndependentMode(wipeCompanionData: Boolean = true) {
        sendUnlinkBestEffort()
        switchToIndependentMode(wipeCompanionData = wipeCompanionData)
    }

    fun switchToIndependentMode(wipeCompanionData: Boolean = true) {
        val prevPrimaryId = _state.value.primaryPeerId
        val settings = container.settingsRepository.getSettings()
        container.settingsRepository.saveSettings(clearCompanionSettings(settings))
        clearInMemoryState()
        val reloadCallback = container.onRequestStorageReload
        if (reloadCallback != null) {
            reloadCallback(wipeCompanionData, null)
        } else if (wipeCompanionData) {
            if (prevPrimaryId.isNotBlank()) {
                runCatching { companionDirFor(container.appDirRoot, prevPrimaryId).deleteRecursively() }
            }
            wipeAllCompanionData(container.appDirRoot)
        }
    }

    fun clearMirrorCall(callId: String) {
        if (callId.isNotBlank()) {
            markMirrorCallEnded(callId)
        } else {
            mirrorCallAutoClearJob?.cancel()
            mirrorCallAutoClearJob = null
            _activeMirrorCall.value = null
        }
    }

    private fun markMirrorCallEnded(callId: String) {
        if (callId.isNotBlank()) {
            synchronized(endedMirrorCallIds) {
                endedMirrorCallIds.remove(callId)
                while (endedMirrorCallIds.size >= MAX_ENDED_MIRROR_CALL_IDS) {
                    val oldest = endedMirrorCallIds.firstOrNull() ?: break
                    endedMirrorCallIds.remove(oldest)
                }
                endedMirrorCallIds.add(callId)
            }
        }
        if (callId.isBlank() || _activeMirrorCall.value?.callId == callId) {
            mirrorCallAutoClearJob?.cancel()
            mirrorCallAutoClearJob = null
            _activeMirrorCall.value = null
        }
    }

    private fun clearInMemoryState() {
        stopAutoSyncMonitor()
        _syncedPeers.value = emptyList()
        mirrorCallAutoClearJob?.cancel()
        mirrorCallAutoClearJob = null
        synchronized(endedMirrorCallIds) {
            endedMirrorCallIds.clear()
        }
        _activeMirrorCall.value = null
        _hasMoreOlderByChat.value = emptyMap()
        _loadingOlderChatIds.value = emptySet()
        pendingOlderRequestChatIds.clear()
        pendingMediaChunks.clear()
        profileSyncRequestedThisSession = false
        container.locationManager.clearAllSessions()
        container.notificationManager.updateUnreadBadge(0)
        _state.value = DesktopCompanionState(operatingMode = AppSettings.DESKTOP_MODE_INDEPENDENT)
    }

    internal suspend fun applySyncBatch(
        batch: CompanionSyncBatch,
        viaRelay: Boolean,
    ) {
        when (batch.status) {
            "RESYNC_REQUIRED" -> {
                persistSyncCursor(batch.epochId, 0L, snapshotDone = false)
                _state.value = _state.value.copy(epochId = batch.epochId, lastSyncedSeq = 0L, snapshotDone = false)
                scope.launch { requestInitialOrCatchUpSync() }
                return
            }
            "FORBIDDEN" -> {
                _state.value = _state.value.copy(status = CompanionConnectionStatus.REVOKED, lastError = "Access revoked by phone")
                return
            }
        }
        batch.config?.let { applyConfigSync(it) }
        batch.localProfile?.let { lp ->
            if (lp.avatarBase64.isNotBlank() || lp.coverBase64.isNotBlank()) {
                container.applyCompanionLocalProfile(lp)
            }
        }
        if (batch.scope == CompanionSyncScope.FULL_SNAPSHOT || batch.peers.isNotEmpty()) {
            val previousPeerIds = _syncedPeers.value.map { it.peerId }
            val existingById = _syncedPeers.value.associateBy { it.peerId.lowercase() }
            val merged =
                batch.peers.map { incoming ->
                    val saved = savePeerProfileImages(incoming, clearWhenEmpty = false)
                    val prev = existingById[incoming.peerId.lowercase()]
                    saved.copy(
                        hasAvatar = incoming.hasAvatar || prev?.hasAvatar == true || hasCachedPeerImage(incoming.peerId, false),
                        hasCover = incoming.hasCover || prev?.hasCover == true || hasCachedPeerImage(incoming.peerId, true),
                    )
                }
            _syncedPeers.value = merged
            persistSyncedPeers(merged)
            if (batch.scope == CompanionSyncScope.FULL_SNAPSHOT) {
                val incomingIdsLower = batch.peers.map { it.peerId.lowercase() }.toSet()
                val removedIds =
                    previousPeerIds.filter { it.lowercase() !in incomingIdsLower }
                removedIds.forEach { removedId ->
                    removeSyncedPeerAndChats(removedId)
                }
            }
        }
        if (batch.messages.isNotEmpty()) {
            batch.messages.forEach(::ensurePeerFromMessage)
            val entities = batch.messages.map(::fromMessageSnapshot)
            container.chatRepository.saveMessagesIfAbsent(entities)
            entities.forEach { entity ->
                val payload = ChatRichContentCodec.parsePayload(entity.payloadJson)
                if (payload != null && payload.mediaId.isNotBlank()) {
                    val existing = container.resolveMediaFile(payload.mediaId, payload.fileName)
                    if (existing == null || !existing.exists()) {
                        scope.launch {
                            requestMedia(
                                mediaId = payload.mediaId,
                                chatId = entity.chatId,
                                fileName = payload.fileName,
                                blobId = payload.blobId,
                                blobEncryptionKey = payload.blobEncryptionKey,
                                expectedSha256 = payload.sha256,
                                targetPeerId = entity.targetPeerId,
                            )
                        }
                    }
                }
            }
        }
        batch.reactions.forEach { r ->
            container.chatRepository.upsertReactionIfNewer(fromReactionSnapshot(r))
        }
        batch.events.forEach { ev ->
            applyEvent(ev, viaRelay)
        }
        when (batch.scope) {
            CompanionSyncScope.FULL_SNAPSHOT -> {
                val countsByChat = batch.messages.groupingBy { it.chatId }.eachCount()
                val nextMap = _hasMoreOlderByChat.value.toMutableMap()
                countsByChat.forEach { (cid, count) ->
                    if (count >= P2pConstants.COMPANION_INITIAL_MESSAGES_PER_CHAT) {
                        nextMap[cid] = true
                    }
                }
                _hasMoreOlderByChat.value = nextMap
            }
            CompanionSyncScope.OLDER_MESSAGES -> {
                val targetChatId =
                    pendingOlderRequestChatIds.remove(batch.requestId)
                        ?: batch.messages.firstOrNull()?.chatId.orEmpty()
                if (targetChatId.isNotBlank()) {
                    _loadingOlderChatIds.value = _loadingOlderChatIds.value - targetChatId
                    _hasMoreOlderByChat.value = _hasMoreOlderByChat.value + (targetChatId to batch.hasMore)
                }
            }
        }
        val nextSeq = maxOf(_state.value.lastSyncedSeq, batch.latestSeq)
        val snapshotDone = _state.value.snapshotDone || batch.scope == CompanionSyncScope.FULL_SNAPSHOT
        persistSyncCursor(batch.epochId.ifBlank { _state.value.epochId }, nextSeq, snapshotDone)
        _state.value =
            _state.value.copy(
                status = if (viaRelay) CompanionConnectionStatus.CONNECTED_RELAY else CompanionConnectionStatus.CONNECTED_LAN,
                epochId = batch.epochId.ifBlank { _state.value.epochId },
                lastSyncedSeq = nextSeq,
                snapshotDone = snapshotDone,
                lastSyncAtMs = System.currentTimeMillis(),
                lastError = "",
            )
    }

    internal suspend fun applyEvent(
        ev: CompanionEventPacket,
        viaRelay: Boolean,
    ) {
        when (ev.eventType) {
            CompanionEventType.COMPANION_REVOKED -> {
                _state.value = _state.value.copy(status = CompanionConnectionStatus.REVOKED, lastError = "Unlinked from Android phone")
                onNotify("Companion Unlinked", "This computer was removed from your Android phone.")
                return
            }
            CompanionEventType.CONFIG_SYNC -> {
                runCatching { AppJson.decodeFromString<CompanionConfigSyncPayload>(ev.payloadJson) }
                    .getOrNull()?.let { applyConfigSync(it) }
            }
            CompanionEventType.PEER_UPSERT -> {
                val peer = runCatching { AppJson.decodeFromString<CompanionPeerSummary>(ev.payloadJson) }.getOrNull()
                if (peer != null) {
                    val saved = savePeerProfileImages(peer, clearWhenEmpty = true)
                    val updated =
                        _syncedPeers.value
                            .filterNot { it.peerId.equals(saved.peerId, ignoreCase = true) } + saved
                    _syncedPeers.value = updated
                    persistSyncedPeers(updated)
                }
            }
            CompanionEventType.LOCAL_PROFILE_UPDATED -> {
                val payload = runCatching { AppJson.decodeFromString<P2pProfileSyncPayload>(ev.payloadJson) }.getOrNull()
                if (payload != null) {
                    container.applyCompanionLocalProfile(payload)
                }
            }
            CompanionEventType.FIND_MY_DEVICE_STATE -> {
                val payload = runCatching { AppJson.decodeFromString<FindMyDeviceStatePayload>(ev.payloadJson) }.getOrNull()
                if (payload != null) {
                    _state.value = _state.value.copy(findMyDeviceRinging = payload.isRinging)
                }
            }
            CompanionEventType.COMPANION_NOTIFICATION -> {
                val payload = runCatching { AppJson.decodeFromString<CompanionNotificationPayload>(ev.payloadJson) }.getOrNull()
                if (payload != null) {
                    container.notificationHistoryStore.record(payload)
                    container.notificationManager.notifyCompanionAlert(
                        title = payload.title.ifBlank { "ZopHop Alert" },
                        body = payload.body,
                        playSound = payload.playSound,
                    )
                }
            }
            CompanionEventType.LIVE_LOCATION_UPDATE -> {
                if (hasCapability(CompanionCapability.LOCATION_VIEW) &&
                    ev.targetPeerId.isNotBlank() &&
                    ev.payloadJson.isNotBlank()
                ) {
                    container.locationManager.handleInboundLocationSignal(
                        peerId = ev.targetPeerId,
                        topic = P2pConstants.LIVE_LOCATION_UPDATE_TOPIC,
                        body = ev.payloadJson,
                    )
                }
            }
            CompanionEventType.LIVE_LOCATION_STOP -> {
                if (hasCapability(CompanionCapability.LOCATION_VIEW) &&
                    ev.targetPeerId.isNotBlank() &&
                    ev.payloadJson.isNotBlank()
                ) {
                    container.locationManager.handleInboundLocationSignal(
                        peerId = ev.targetPeerId,
                        topic = P2pConstants.LIVE_LOCATION_STOP_TOPIC,
                        body = ev.payloadJson,
                    )
                }
            }
            CompanionEventType.PEER_REMOVED -> {
                val removedId = ev.entityId.ifBlank { ev.targetPeerId }
                if (removedId.isNotBlank()) {
                    removeSyncedPeerAndChats(removedId)
                    val updated = _syncedPeers.value.filterNot { it.peerId.equals(removedId, ignoreCase = true) }
                    _syncedPeers.value = updated
                    persistSyncedPeers(updated)
                }
            }
            CompanionEventType.MESSAGE_UPSERT,
            CompanionEventType.MESSAGE_STATUS_UPDATED,
            CompanionEventType.MESSAGE_DELETED,
            CompanionEventType.MESSAGE_PIN_CHANGED,
            CompanionEventType.MESSAGE_STAR_CHANGED,
            -> {
                val snap = runCatching { AppJson.decodeFromString<CompanionMessageSnapshot>(ev.payloadJson) }.getOrNull()
                if (snap != null) {
                    ensurePeerFromMessage(snap)
                    val entity = fromMessageSnapshot(snap)
                    container.chatRepository.saveMessage(entity)
                    if (ev.eventType == CompanionEventType.MESSAGE_UPSERT) {
                        val payload = ChatRichContentCodec.parsePayload(entity.payloadJson)
                        if (payload != null && payload.mediaId.isNotBlank()) {
                            val existing = container.resolveMediaFile(payload.mediaId, payload.fileName)
                            if (existing == null || !existing.exists()) {
                                scope.launch {
                                    requestMedia(
                                        mediaId = payload.mediaId,
                                        chatId = entity.chatId,
                                        fileName = payload.fileName,
                                        blobId = payload.blobId,
                                        blobEncryptionKey = payload.blobEncryptionKey,
                                        expectedSha256 = payload.sha256,
                                        targetPeerId = entity.targetPeerId,
                                    )
                                }
                            }
                        }
                    }
                    if (ev.eventType == CompanionEventType.MESSAGE_UPSERT &&
                        entity.direction == ChatDirection.INCOMING &&
                        !entity.isRead &&
                        !entity.isDeleted &&
                        (System.currentTimeMillis() - entity.timestamp) < RECENT_NOTIFY_WINDOW_MS
                    ) {
                        val preview =
                            ChatRichContentFormatter.formatPreview(
                                messageType = entity.messageType,
                                body = entity.body,
                                payloadJson = entity.payloadJson,
                            )
                        val title = entity.chatTitle.ifBlank { entity.sender }.ifBlank { "New Message" }
                        container.notificationManager.notifyMessage(
                            messageId = entity.id,
                            chatId = entity.chatId,
                            senderName = title,
                            preview = preview.ifBlank { entity.body },
                        )
                    }
                }
            }
            CompanionEventType.CHAT_MARKED_READ -> {
                if (ev.chatId.isNotBlank()) container.chatRepository.markChatAsRead(ev.chatId)
            }
            CompanionEventType.REACTION_UPSERT -> {
                val snap = runCatching { AppJson.decodeFromString<CompanionReactionSnapshot>(ev.payloadJson) }.getOrNull()
                if (snap != null) container.chatRepository.upsertReactionIfNewer(fromReactionSnapshot(snap))
            }
        }
        if (ev.seq > _state.value.lastSyncedSeq) {
            persistSyncCursor(ev.epochId.ifBlank { _state.value.epochId }, ev.seq, _state.value.snapshotDone)
        }
        _state.value =
            _state.value.copy(
                status = if (viaRelay) CompanionConnectionStatus.CONNECTED_RELAY else CompanionConnectionStatus.CONNECTED_LAN,
                lastSyncedSeq = maxOf(_state.value.lastSyncedSeq, ev.seq),
                lastSyncAtMs = System.currentTimeMillis(),
            )
    }

    private suspend fun applyConfigSync(config: CompanionConfigSyncPayload) {
        configSyncMutex.withLock {
            val current = container.settingsRepository.getSettings()
            val syncedCaps = config.capabilities.toSet()
            val allowCreds = CompanionCapability.CREDENTIALS_VIEW in syncedCaps
            val allowSettings = CompanionCapability.SETTINGS_VIEW in syncedCaps
            val syncedRelayUrl = if (allowCreds) config.relayUrl.trim() else ""
            val syncedRelayToken = if (allowCreds) config.relayToken.trim() else ""
            val syncedStunUrls = if (allowCreds || allowSettings) config.callStunUrls.trim() else ""
            val syncedTurnUrl = if (allowCreds) config.callTurnUrl.trim() else ""
            val syncedTurnUser = if (allowCreds) config.callTurnUsername.trim() else ""
            val syncedTurnPass = if (allowCreds) config.callTurnPassword else ""
            val nextRelayCredId =
                if (syncedRelayUrl.isNotBlank()) {
                    COMPANION_SYNCED_RELAY_CRED_ID
                } else {
                    current.p2pRelayCredentialId.takeUnless { it == COMPANION_SYNCED_RELAY_CRED_ID }.orEmpty()
                }
            val nextTurnCredId =
                if (syncedTurnUrl.isNotBlank() || syncedStunUrls.isNotBlank()) {
                    COMPANION_SYNCED_TURN_CRED_ID
                } else {
                    current.p2pCallTurnCredentialId.takeUnless { it == COMPANION_SYNCED_TURN_CRED_ID }.orEmpty()
                }
            // Do not persist synced secrets or revoked settings into plaintext settings.properties.
            container.settingsRepository.saveSettings(
                current.copy(
                    p2pRelayEnabled = allowSettings && config.relayEnabled,
                    p2pRelayUrl = "",
                    p2pRelayToken = "",
                    p2pRelayCredentialId = if (allowCreds) nextRelayCredId else "",
                    p2pCallIceEnabled = allowSettings && config.callIceEnabled,
                    p2pCallStunUrls = syncedStunUrls,
                    p2pCallTurnUrl = "",
                    p2pCallTurnUsername = "",
                    p2pCallTurnPassword = "",
                    p2pCallTurnCredentialId = if (allowCreds) nextTurnCredId else "",
                    p2pCallForceRelay = allowSettings && config.callForceRelay,
                    mapLibreStyleUrl = if (allowSettings) config.mapLibreStyleUrl else "",
                ),
            )
            persistCapabilities(syncedCaps)
            _state.value =
                _state.value.copy(
                    primaryDeviceName = config.primaryDeviceName.ifBlank { _state.value.primaryDeviceName },
                    capabilities = syncedCaps,
                )
            val safeBlobUrl =
                if (allowCreds) {
                    DesktopBlobTransferClient.normalizeAndValidateBlobUrl(config.blobServerUrl)
                } else {
                    null
                }
            val blobToken = if (allowCreds) config.blobServerToken.trim() else ""
            val safeImmichUrl =
                if (allowCreds) {
                    ImmichClient.normalizeServerUrl(config.immichServerUrl)
                } else {
                    null
                }
            val immichApiKey = if (allowCreds) config.immichApiKey.trim() else ""
            val immichName =
                config.immichName.trim().ifBlank { COMPANION_SYNCED_IMMICH_CRED_NAME }
            if (syncedRelayUrl.isNotBlank()) {
                container.credentialRepository.saveCredential(
                    Credential(
                        id = COMPANION_SYNCED_RELAY_CRED_ID,
                        name = COMPANION_SYNCED_RELAY_CRED_NAME,
                        type = CredentialType.RELAY_AUTH,
                        dataMap =
                            buildMap {
                                put("relayUrl", syncedRelayUrl)
                                if (syncedRelayToken.isNotBlank()) put("token", syncedRelayToken)
                            },
                    ),
                )
            } else {
                container.credentialRepository.deleteCredential(COMPANION_SYNCED_RELAY_CRED_ID)
            }
            if (syncedTurnUrl.isNotBlank() || syncedStunUrls.isNotBlank()) {
                container.credentialRepository.saveCredential(
                    Credential(
                        id = COMPANION_SYNCED_TURN_CRED_ID,
                        name = COMPANION_SYNCED_TURN_CRED_NAME,
                        type = CredentialType.RELAY_AUTH,
                        dataMap =
                            buildMap {
                                if (syncedTurnUrl.isNotBlank()) put("relayUrl", syncedTurnUrl)
                                if (syncedStunUrls.isNotBlank()) put("stunUrls", syncedStunUrls)
                                if (syncedTurnUser.isNotBlank()) put("username", syncedTurnUser)
                                if (syncedTurnPass.isNotBlank()) put("token", syncedTurnPass)
                            },
                    ),
                )
            } else {
                container.credentialRepository.deleteCredential(COMPANION_SYNCED_TURN_CRED_ID)
            }
            if (safeBlobUrl != null) {
                container.credentialRepository.saveCredential(
                    Credential(
                        id = DesktopBlobTransferClient.COMPANION_SYNCED_BLOB_CRED_ID,
                        name = DesktopBlobTransferClient.COMPANION_SYNCED_BLOB_CRED_NAME,
                        type = CredentialType.BLOB_AUTH,
                        dataMap =
                            mapOf(
                                "serverUrl" to safeBlobUrl,
                                "token" to blobToken,
                            ),
                    ),
                )
            } else {
                // Always purge synced blob credential when blank, revoked, or rejected as non-HTTPS.
                container.credentialRepository.deleteCredential(DesktopBlobTransferClient.COMPANION_SYNCED_BLOB_CRED_ID)
            }
            if (safeImmichUrl != null && immichApiKey.isNotBlank()) {
                container.credentialRepository.saveCredential(
                    Credential(
                        id = COMPANION_SYNCED_IMMICH_CRED_ID,
                        name = immichName,
                        type = CredentialType.IMMICH_AUTH,
                        dataMap =
                            mapOf(
                                "serverUrl" to safeImmichUrl,
                                "apiKey" to immichApiKey,
                            ),
                    ),
                )
            } else {
                container.credentialRepository.deleteCredential(COMPANION_SYNCED_IMMICH_CRED_ID)
            }
            container.configureRelayFromSettings()
        }
    }

    private fun handleDecodedMediaChunk(
        key: String,
        resp: CompanionMediaResponse,
        bytes: ByteArray,
    ) {
        val now = System.currentTimeMillis()
        pendingMediaChunks.entries.removeIf { (_, buf) -> now - buf.createdAtMs > CHUNK_ASSEMBLY_TTL_MS }
        if (resp.totalChunks <= 1) {
            pendingMediaChunks.remove(key)
            runCatching { container.saveMediaBytes(resp.mediaId, resp.fileName, bytes) }
        } else if (resp.totalChunks <= MAX_INBOUND_MEDIA_CHUNKS && resp.chunkIndex in 0 until resp.totalChunks) {
            val buffer =
                pendingMediaChunks.computeIfAbsent(key) {
                    PendingChunkBuffer(slots = arrayOfNulls(resp.totalChunks), createdAtMs = now)
                }
            val assembled: ByteArray? =
                synchronized(buffer) {
                    if (buffer.slots.size != resp.totalChunks) {
                        null
                    } else {
                        buffer.slots[resp.chunkIndex] = bytes
                        if (buffer.slots.all { it != null }) {
                            val out = java.io.ByteArrayOutputStream()
                            buffer.slots.forEach { chunk -> if (chunk != null) out.write(chunk) }
                            out.toByteArray()
                        } else {
                            null
                        }
                    }
                }
            if (assembled != null) {
                pendingMediaChunks.remove(key)
                runCatching { container.saveMediaBytes(resp.mediaId, resp.fileName, assembled) }
            }
        }
    }

    private suspend fun removeSyncedPeerAndChats(peerId: String) {
        if (peerId.isBlank()) return
        DesktopProfileImageStore.clearPeerImages(container.profileDir, peerId, isCover = false)
        DesktopProfileImageStore.clearPeerImages(container.profileDir, peerId, isCover = true)
        container.chatRepository.deleteMessagesForPeer(peerId)
        container.chatRepository.deleteChatThread(peerChatId(peerId))
    }

    private fun savePeerProfileImages(
        peer: CompanionPeerSummary,
        clearWhenEmpty: Boolean,
    ): CompanionPeerSummary {
        saveOrClearSingleImage(
            peerId = peer.peerId,
            encodedBase64 = peer.avatarBase64,
            maxBytes = DesktopProfileImageStore.MAX_REMOTE_AVATAR_BYTES,
            isCover = false,
            clearWhenEmpty = clearWhenEmpty,
        )
        saveOrClearSingleImage(
            peerId = peer.peerId,
            encodedBase64 = peer.coverBase64,
            maxBytes = DesktopProfileImageStore.MAX_REMOTE_COVER_BYTES,
            isCover = true,
            clearWhenEmpty = clearWhenEmpty,
        )
        return peer.copy(
            avatarBase64 = "",
            coverBase64 = "",
            hasAvatar = hasCachedPeerImage(peer.peerId, isCover = false),
            hasCover = hasCachedPeerImage(peer.peerId, isCover = true),
        )
    }

    private fun saveOrClearSingleImage(
        peerId: String,
        encodedBase64: String,
        maxBytes: Int,
        isCover: Boolean,
        clearWhenEmpty: Boolean,
    ) {
        val trimmed = encodedBase64.trim()
        if (trimmed.isEmpty()) {
            if (clearWhenEmpty) {
                DesktopProfileImageStore.clearPeerImages(container.profileDir, peerId, isCover = isCover)
            }
            return
        }
        val estimatedBytes = (trimmed.length * 3L) / 4L
        if (estimatedBytes > maxBytes) return
        val decoded = runCatching { Base64.getDecoder().decode(trimmed) }.getOrNull() ?: return
        if (decoded.isEmpty() || decoded.size > maxBytes) return
        DesktopProfileImageStore.savePeerImageBytes(container.profileDir, peerId, decoded, isCover = isCover)
    }

    private fun hasCachedPeerImage(
        peerId: String,
        isCover: Boolean,
    ): Boolean = DesktopProfileImageStore.resolvePeerImagePath(container.profileDir, peerId, isCover = isCover).isNotBlank()

    private suspend fun sendToPrimary(
        topic: String,
        body: String,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            val primaryId = _state.value.primaryPeerId
            if (primaryId.isBlank()) return@withContext Result.failure(IllegalStateException("No primary Android phone linked"))
            val primaryPeer =
                P2pIdentityStore.findPeerByPeerId(container.credentialRepository, primaryId)
                    ?: return@withContext Result.failure(IllegalStateException("Primary phone peer config missing"))
            val identity = P2pIdentityStore.ensureLocalIdentity(container.credentialRepository)
            val outcome =
                container.p2pClient.sendMessage(
                    P2pMessageSendRequest(
                        peer = primaryPeer,
                        localIdentity = identity,
                        topic = topic,
                        body = body,
                        messageId = UUID.randomUUID().toString(),
                        timeoutSeconds = 12L,
                    ),
                )
            if (outcome.isSuccess) {
                consecutiveAuthRejections = 0
                Result.success(Unit)
            } else {
                val isAuthRejection = isCompanionAuthRejectionError(outcome.errorReason)
                if (isAuthRejection) {
                    consecutiveAuthRejections++
                    if (consecutiveAuthRejections >= MAX_CONSECUTIVE_AUTH_REJECTIONS) {
                        val wasRevoked = _state.value.status == CompanionConnectionStatus.REVOKED
                        _state.value =
                            _state.value.copy(
                                status = CompanionConnectionStatus.REVOKED,
                                lastError = "This computer appears to be unlinked or rejected by your phone.",
                            )
                        if (!wasRevoked) {
                            onNotify("Companion Unlinked", "Your phone rejected this computer. Re-pair or unlink to continue.")
                        }
                        return@withContext Result.failure(IllegalStateException(outcome.errorReason.ifBlank { "Companion rejected by phone" }))
                    }
                }
                _state.value = _state.value.copy(status = CompanionConnectionStatus.OFFLINE, lastError = outcome.errorReason)
                Result.failure(IllegalStateException(outcome.errorReason.ifBlank { "Phone unreachable" }))
            }
        }

    private fun isCompanionAuthRejectionError(reason: String): Boolean {
        val lower = reason.lowercase()
        return lower.contains("401") ||
            lower.contains("403") ||
            lower.contains("unauthor") ||
            lower.contains("forbidden") ||
            lower.contains("untrusted") ||
            lower.contains("not trusted") ||
            lower.contains("unknown peer") ||
            lower.contains("revoked") ||
            lower.contains("pin mismatch") ||
            lower.contains("invalid pin") ||
            lower.contains("hmac") ||
            lower.contains("signature")
    }

    private fun persistSyncCursor(
        epochId: String,
        lastSeq: Long,
        snapshotDone: Boolean,
    ) {
        val current = container.settingsRepository.getSettings()
        container.settingsRepository.saveSettings(
            current.copy(
                companionEpochId = epochId,
                companionLastSyncedSeq = lastSeq,
                companionSnapshotDone = snapshotDone,
            ),
        )
    }

    private fun fromMessageSnapshot(s: CompanionMessageSnapshot): ChatMessageEntity =
        ChatMessageEntity(
            id = s.id,
            chatId = s.chatId,
            chatTitle = s.chatTitle,
            sender = s.sender,
            body = s.body,
            topic = s.topic,
            workflowId = s.workflowId,
            workflowName = s.workflowName,
            executionId = s.executionId,
            nodeId = s.nodeId,
            sourceType = s.sourceType,
            direction = s.direction,
            isRead = s.isRead,
            timestamp = s.timestamp,
            targetPeerId = s.targetPeerId,
            deliveryStatus = s.deliveryStatus.ifBlank { ChatDeliveryStatus.DELIVERED },
            errorMessage = s.errorMessage,
            messageType = s.messageType,
            payloadJson = s.payloadJson,
            replyToMessageId = s.replyToMessageId,
            replyToSender = s.replyToSender,
            replyToPreview = s.replyToPreview,
            replyToType = s.replyToType,
            isDeleted = s.isDeleted,
            deletedAt = s.deletedAt,
            deletedBy = s.deletedBy,
            isPinned = s.isPinned,
            pinnedAt = s.pinnedAt,
            isStarred = s.isStarred,
            isEdited = s.isEdited,
            editedAt = s.editedAt,
        )

    private fun fromReactionSnapshot(r: CompanionReactionSnapshot): ChatReactionEntity =
        ChatReactionEntity(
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

    companion object {
        const val COMPANION_SYNCED_IMMICH_CRED_ID = "companion_synced_immich"
        const val COMPANION_SYNCED_IMMICH_CRED_NAME = "Immich (Synced from Phone)"
        private const val MAX_CONSECUTIVE_AUTH_REJECTIONS = 3
        private const val RECENT_NOTIFY_WINDOW_MS = 120_000L
        private const val OUTGOING_CHUNK_RAW_BYTES = 450_000
        private const val MAX_INBOUND_MEDIA_CHUNKS = 64
        private const val CHUNK_ASSEMBLY_TTL_MS = 5L * 60L * 1000L
        private const val MIRROR_CALL_TIMEOUT_MS = 55_000L
        private const val MAX_ENDED_MIRROR_CALL_IDS = 32
        private const val UNLINK_NOTIFY_TIMEOUT_MS = 2_000L
        private const val SYNC_REQUEST_DEBOUNCE_MS = 2_500L
        private const val RECONNECT_SYNC_INTERVAL_MS = 20_000L
        private const val KEEPALIVE_SYNC_INTERVAL_MS = 60_000L

        fun detectDesktopPlatform(): String {
            val os = System.getProperty("os.name").orEmpty().lowercase()
            return when {
                "mac" in os || "darwin" in os -> CompanionPlatform.MAC
                "win" in os -> CompanionPlatform.WINDOWS
                "nux" in os || "nix" in os -> CompanionPlatform.LINUX
                else -> CompanionPlatform.UNKNOWN
            }
        }

        fun companionDirFor(
            appDirRoot: File,
            primaryPeerId: String,
        ): File {
            val safeId = primaryPeerId.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "default" }
            return File(appDirRoot, "companion/$safeId")
        }

        fun resolveActiveStorageDir(
            appDirRoot: File,
            settings: AppSettings,
        ): File =
            if (settings.desktopOperatingMode == AppSettings.DESKTOP_MODE_COMPANION &&
                settings.companionPrimaryPeerId.isNotBlank()
            ) {
                companionDirFor(appDirRoot, settings.companionPrimaryPeerId)
            } else {
                appDirRoot
            }

        fun clearCompanionSettings(settings: AppSettings): AppSettings =
            settings.copy(
                desktopOperatingMode = AppSettings.DESKTOP_MODE_INDEPENDENT,
                companionPrimaryPeerId = "",
                companionPrimaryDeviceName = "",
                companionEpochId = "",
                companionLastSyncedSeq = 0L,
                companionSnapshotDone = false,
            )

        fun companionPendingSettings(
            settings: AppSettings,
            primaryPeerId: String,
            primaryDeviceName: String,
        ): AppSettings =
            settings.copy(
                desktopOperatingMode = AppSettings.DESKTOP_MODE_COMPANION,
                companionPrimaryPeerId = primaryPeerId,
                companionPrimaryDeviceName = primaryDeviceName,
                companionEpochId = "",
                companionLastSyncedSeq = 0L,
                companionSnapshotDone = false,
            )

        fun wipeAllCompanionData(appDirRoot: File) {
            runCatching { File(appDirRoot, "companion").deleteRecursively() }
            runCatching { File(appDirRoot, "blob_tmp").deleteRecursively() }
        }

        suspend fun seedCompanionStorage(
            appDirRoot: File,
            localIdentity: P2pIdentity,
            primaryPeer: P2pPeerConfig,
            avatarBase64: String = "",
            coverBase64: String = "",
        ): P2pPeerConfig {
            wipeAllCompanionData(appDirRoot)
            val compDir = companionDirFor(appDirRoot, primaryPeer.peerId).apply { mkdirs() }
            val compProfileDir = File(compDir, "profiles").apply { mkdirs() }
            File(compDir, "media").mkdirs()
            val savedAvatar =
                saveSeededImage(
                    profileDir = compProfileDir,
                    peerId = primaryPeer.peerId,
                    encodedBase64 = avatarBase64,
                    maxBytes = DesktopProfileImageStore.MAX_REMOTE_AVATAR_BYTES,
                    isCover = false,
                )
            val savedCover =
                saveSeededImage(
                    profileDir = compProfileDir,
                    peerId = primaryPeer.peerId,
                    encodedBase64 = coverBase64,
                    maxBytes = DesktopProfileImageStore.MAX_REMOTE_COVER_BYTES,
                    isCover = true,
                )
            val seededPeer =
                primaryPeer.copy(
                    credentialId = "",
                    avatarUri = savedAvatar,
                    coverUri = savedCover,
                )
            val compDb = createJvmAppDatabase(File(compDir, "zophop_db.sqlite").absolutePath)
            try {
                val compCreds = RoomCredentialRepository(compDb.credentialDao())
                compCreds.saveCredential(P2pIdentityStore.identityToCredential(localIdentity))
                P2pIdentityStore.upsertPeer(compCreds, seededPeer)
            } finally {
                compDb.close()
            }
            return seededPeer
        }

        private fun saveSeededImage(
            profileDir: File,
            peerId: String,
            encodedBase64: String,
            maxBytes: Int,
            isCover: Boolean,
        ): String {
            val trimmed = encodedBase64.trim()
            if (trimmed.isEmpty() || (trimmed.length * 3L) / 4L > maxBytes) return ""
            val decoded = runCatching { Base64.getDecoder().decode(trimmed) }.getOrNull() ?: return ""
            if (decoded.isEmpty() || decoded.size > maxBytes) return ""
            return DesktopProfileImageStore.savePeerImageBytes(profileDir, peerId, decoded, isCover = isCover)
        }
    }
}
