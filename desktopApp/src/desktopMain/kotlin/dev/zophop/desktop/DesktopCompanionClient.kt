package dev.zophop.desktop

import dev.zophop.data.AppSettings
import dev.zophop.data.RoomCredentialRepository
import dev.zophop.data.createJvmAppDatabase
import dev.zophop.domain.model.AppJson
import dev.zophop.feature.calls.domain.CallSignalCodec
import dev.zophop.feature.calls.domain.P2pCallSignalPacket
import dev.zophop.plugin.p2p.CompanionCallEventPacket
import dev.zophop.plugin.p2p.CompanionCallEventType
import dev.zophop.plugin.p2p.CompanionCapability
import dev.zophop.plugin.p2p.CompanionCommandAck
import dev.zophop.plugin.p2p.CompanionCommandPacket
import dev.zophop.plugin.p2p.CompanionCommandType
import dev.zophop.plugin.p2p.CompanionEventPacket
import dev.zophop.plugin.p2p.CompanionMediaRequest
import dev.zophop.plugin.p2p.CompanionMediaResponse
import dev.zophop.plugin.p2p.CompanionMessageSnapshot
import dev.zophop.plugin.p2p.CompanionPairConfirmPacket
import dev.zophop.plugin.p2p.CompanionPeerSummary
import dev.zophop.plugin.p2p.CompanionPlatform
import dev.zophop.plugin.p2p.CompanionPresencePacket
import dev.zophop.plugin.p2p.CompanionProxiedCallSignal
import dev.zophop.plugin.p2p.CompanionSyncBatch
import dev.zophop.plugin.p2p.CompanionSyncRequest
import dev.zophop.plugin.p2p.CompanionSyncScope
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pPeerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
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
    internal val container: DesktopAppContainer,
    internal val scope: CoroutineScope,
    internal val onNotify: (title: String, body: String) -> Unit,
) {
    private val _state = MutableStateFlow(DesktopCompanionState())
    val state: StateFlow<DesktopCompanionState> = _state.asStateFlow()
    internal val mutableState: MutableStateFlow<DesktopCompanionState> get() = _state

    private val _syncedPeers = MutableStateFlow<List<CompanionPeerSummary>>(emptyList())
    val syncedPeers: StateFlow<List<CompanionPeerSummary>> = _syncedPeers.asStateFlow()
    internal val mutableSyncedPeers: MutableStateFlow<List<CompanionPeerSummary>> get() = _syncedPeers

    private val _activeMirrorCall = MutableStateFlow<CompanionCallEventPacket?>(null)
    val activeMirrorCall: StateFlow<CompanionCallEventPacket?> = _activeMirrorCall.asStateFlow()

    @Volatile
    internal var mirrorCallAutoClearJob: Job? = null

    @Volatile
    internal var consecutiveAuthRejections = 0
    internal val endedMirrorCallIds = LinkedHashSet<String>()
    internal val syncDebounceLock = Any()

    private val _hasMoreOlderByChat = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val hasMoreOlderByChat: StateFlow<Map<String, Boolean>> = _hasMoreOlderByChat.asStateFlow()
    internal val mutableHasMoreOlderByChat: MutableStateFlow<Map<String, Boolean>> get() = _hasMoreOlderByChat

    private val _loadingOlderChatIds = MutableStateFlow<Set<String>>(emptySet())
    val loadingOlderChatIds: StateFlow<Set<String>> = _loadingOlderChatIds.asStateFlow()
    internal val mutableLoadingOlderChatIds: MutableStateFlow<Set<String>> get() = _loadingOlderChatIds

    internal val pendingOlderRequestChatIds = java.util.concurrent.ConcurrentHashMap<String, String>()
    internal val pendingSnapshotCountsByChat = java.util.concurrent.ConcurrentHashMap<String, Int>()

    @Volatile
    internal var pendingSnapshotRequestId: String = ""

    internal class PendingChunkBuffer(
        val slots: Array<ByteArray?>,
        val createdAtMs: Long = System.currentTimeMillis(),
    )

    internal val pendingMediaChunks = java.util.concurrent.ConcurrentHashMap<String, PendingChunkBuffer>()
    internal val configSyncMutex = Mutex()

    @Volatile
    internal var profileSyncRequestedThisSession = false

    @Volatile
    internal var relayMonitorJob: Job? = null

    @Volatile
    internal var autoSyncLoopJob: Job? = null

    @Volatile
    internal var lastSyncRequestAtMs = 0L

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

    internal fun peersCacheFile(): File = File(container.activeStorageDir, "companion_peers.json")

    internal fun capabilitiesCacheFile(): File = File(container.activeStorageDir, "companion_capabilities.json")

    internal fun loadPersistedPeers(): List<CompanionPeerSummary> {
        val file = peersCacheFile()
        if (!file.exists()) return emptyList()
        return runCatching {
            AppJson.decodeFromString<List<CompanionPeerSummary>>(file.readText())
        }.getOrDefault(emptyList())
    }

    internal fun persistSyncedPeers(peers: List<CompanionPeerSummary>) {
        runCatching {
            container.activeStorageDir.mkdirs()
            peersCacheFile().writeText(AppJson.encodeToString(peers))
        }
    }

    internal fun loadPersistedCapabilities(): Set<String> {
        val file = capabilitiesCacheFile()
        if (!file.exists()) return emptySet()
        return runCatching {
            AppJson.decodeFromString<List<String>>(file.readText()).filter(CompanionCapability::isValid).toSet()
        }.getOrDefault(emptySet())
    }

    internal fun persistCapabilities(capabilities: Set<String>) {
        runCatching {
            container.activeStorageDir.mkdirs()
            capabilitiesCacheFile().writeText(AppJson.encodeToString(capabilities.sorted()))
        }
    }

    internal fun ensurePeerFromMessage(snap: CompanionMessageSnapshot) {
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

    internal fun markMirrorCallEnded(callId: String) {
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

    internal fun clearInMemoryState() {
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
        pendingSnapshotCountsByChat.clear()
        pendingSnapshotRequestId = ""
        pendingMediaChunks.clear()
        profileSyncRequestedThisSession = false
        container.locationManager.clearAllSessions()
        container.notificationManager.updateUnreadBadge(0)
        _state.value = DesktopCompanionState(operatingMode = AppSettings.DESKTOP_MODE_INDEPENDENT)
    }

    companion object {
        const val COMPANION_SYNCED_IMMICH_CRED_ID = "companion_synced_immich"
        const val COMPANION_SYNCED_IMMICH_CRED_NAME = "Immich (Synced from Phone)"
        internal const val MAX_CONSECUTIVE_AUTH_REJECTIONS = 3
        internal const val RECENT_NOTIFY_WINDOW_MS = 120_000L
        private const val OUTGOING_CHUNK_RAW_BYTES = 450_000
        internal const val MAX_INBOUND_MEDIA_CHUNKS = 64
        internal const val CHUNK_ASSEMBLY_TTL_MS = 5L * 60L * 1000L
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
