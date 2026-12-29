package dev.zophop.p2p

import android.content.Context
import android.util.Base64
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatMutationListener
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.CompanionDeviceEntity
import dev.zophop.data.CompanionRepository
import dev.zophop.data.CredentialRepository
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.data.SettingsRepository
import dev.zophop.domain.engine.executors.CompanionNotificationDispatchRequest
import dev.zophop.domain.engine.executors.CompanionNotificationDispatchResult
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.CredentialType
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
import dev.zophop.plugin.p2p.CompanionPresencePacket
import dev.zophop.plugin.p2p.CompanionProxiedCallSignal
import dev.zophop.plugin.p2p.CompanionReactionSnapshot
import dev.zophop.plugin.p2p.CompanionSasHelper
import dev.zophop.plugin.p2p.CompanionSyncBatch
import dev.zophop.plugin.p2p.CompanionSyncRequest
import dev.zophop.plugin.p2p.CompanionSyncScope
import dev.zophop.plugin.p2p.FindMyDeviceStatePayload
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pNetworkUtils
import dev.zophop.plugin.p2p.P2pPairRequest
import dev.zophop.plugin.p2p.P2pPairResponse
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pProfileSyncPayload
import dev.zophop.ui.chats.peerChatId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class PendingCompanionApproval(
    val desktopPeerId: String,
    val deviceName: String,
    val platform: String,
    val pinSha256: String,
    val sharedSecret: String,
    val sasCode: String,
    val requestedAtMs: Long,
)

@Suppress("TooManyFunctions", "LargeClass")
@Singleton
class CompanionHubManager
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val companionRepository: CompanionRepository,
        private val credentialRepository: CredentialRepository,
        private val chatRepository: ChatRepository,
        private val settingsRepository: SettingsRepository,
        private val p2pServiceManager: P2pServiceManager,
    ) {
        private val appContext = context.applicationContext ?: context
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        private val epochId: String by lazy {
            prefs.getString(KEY_EPOCH_ID, null)?.takeIf { it.isNotBlank() }
                ?: UUID.randomUUID().toString().also { generated ->
                    prefs.edit().putString(KEY_EPOCH_ID, generated).apply()
                }
        }
        private val hubMutex = Mutex()
        private val _pendingApproval = MutableStateFlow<PendingCompanionApproval?>(null)
        val pendingApproval: StateFlow<PendingCompanionApproval?> = _pendingApproval.asStateFlow()

        private val _onlinePeerIds = MutableStateFlow<Set<String>>(emptySet())
        val onlinePeerIds: StateFlow<Set<String>> = _onlinePeerIds.asStateFlow()

        // callId -> desktopPeerId currently handling this call via signaling proxy (Phase 5b)
        private val activeProxiedCalls = ConcurrentHashMap<String, String>()

        private class PendingChunkBuffer(
            val slots: Array<ByteArray?>,
            val createdAtMs: Long = System.currentTimeMillis(),
        )

        private val pendingOutgoingChunks = ConcurrentHashMap<String, PendingChunkBuffer>()

        private var onDeclineCallOnPhone: (suspend (callId: String) -> Unit)? = null
        private var onDismissRingingCallOnPhone: (suspend (callId: String) -> Unit)? = null
        private var onLiveLocationRequestFromCompanion: (suspend (peerId: String, sessionId: String, leaseMs: Long, action: String) -> Unit)? =
            null
        private var activeLiveLocationsProvider: (() -> List<Triple<String, String, String>>)? = null

        val devicesFlow: Flow<List<CompanionDeviceEntity>> = companionRepository.getAllDevicesFlow()

        fun setCallHooks(
            onDecline: suspend (callId: String) -> Unit,
            onDismissRinging: suspend (callId: String) -> Unit,
        ) {
            onDeclineCallOnPhone = onDecline
            onDismissRingingCallOnPhone = onDismissRinging
        }

        fun setLiveLocationHook(
            hook: suspend (peerId: String, sessionId: String, leaseMs: Long, action: String) -> Unit,
        ) {
            onLiveLocationRequestFromCompanion = hook
        }

        fun setActiveLiveLocationsProvider(provider: () -> List<Triple<String, String, String>>) {
            activeLiveLocationsProvider = provider
        }

        private fun ensureFindMyDeviceListener() {
            FindMyDeviceAlarmHelper.onStateChanged = { ringing ->
                scope.launch {
                    val payload = AppJson.encodeToString(FindMyDeviceStatePayload(isRinging = ringing))
                    val event =
                        CompanionEventPacket(
                            seq = 0L,
                            epochId = epochId,
                            eventType = CompanionEventType.FIND_MY_DEVICE_STATE,
                            payloadJson = payload,
                        )
                    val encoded = AppJson.encodeToString(event)
                    companionRepository.getActiveDevices().forEach { dev ->
                        scope.launch {
                            sendToCompanion(dev.desktopPeerId, P2pConstants.COMPANION_EVENT_TOPIC, encoded)
                        }
                    }
                }
            }
        }

        fun hasActiveCompanions(): Boolean = knownCompanionIds.isNotEmpty()

        suspend fun sendCompanionNotification(
            request: CompanionNotificationDispatchRequest,
        ): CompanionNotificationDispatchResult {
            val activeDevices = companionRepository.getActiveDevices()
            val targets =
                if (request.targetPeerId.isBlank() || request.targetPeerId.equals("ALL", ignoreCase = true)) {
                    activeDevices
                } else {
                    activeDevices.filter { it.desktopPeerId.equals(request.targetPeerId, ignoreCase = true) }
                }
            val validationError =
                when {
                    activeDevices.isEmpty() -> "No active linked companion devices"
                    targets.isEmpty() ->
                        "Selected companion device '${request.targetPeerId}' is not linked or has been revoked"
                    else -> null
                }
            if (validationError != null) {
                return CompanionNotificationDispatchResult(
                    ok = false,
                    error = validationError,
                )
            }

            val localIdentity = runCatching { P2pIdentityStore.ensureLocalIdentity(credentialRepository) }.getOrNull()
            val payload =
                CompanionNotificationPayload(
                    title = request.title,
                    body = request.body,
                    workflowId = request.workflowId,
                    workflowName = request.workflowName,
                    sourceDeviceName = localIdentity?.deviceName.orEmpty(),
                    playSound = request.playSound,
                    otpCode = request.otpCode,
                )
            val payloadJson = AppJson.encodeToString(payload)

            val deliveredTargets = mutableListOf<String>()
            val errors = mutableListOf<String>()

            targets.forEach { dev ->
                val label = dev.deviceName.ifBlank { dev.desktopPeerId.take(12) }
                val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, dev.desktopPeerId)
                if (peer == null) {
                    errors.add("$label: peer credentials missing")
                    return@forEach
                }
                val event =
                    CompanionEventPacket(
                        seq = 0L,
                        epochId = epochId,
                        eventType = CompanionEventType.COMPANION_NOTIFICATION,
                        entityId = payload.notificationId,
                        targetPeerId = dev.desktopPeerId,
                        payloadJson = payloadJson,
                        timestampMs = payload.timestampMs,
                    )
                val delivery =
                    p2pServiceManager.sendDirectChatMessage(
                        peer = peer,
                        body = AppJson.encodeToString(event),
                        topic = P2pConstants.COMPANION_EVENT_TOPIC,
                        messageId = UUID.randomUUID().toString(),
                        timeoutSecondsOverride = 12L,
                    )
                if (delivery.isSuccess) {
                    deliveredTargets.add(label)
                } else {
                    errors.add("$label: ${delivery.exceptionOrNull()?.message ?: "delivery failed"}")
                }
            }

            return if (deliveredTargets.isNotEmpty()) {
                CompanionNotificationDispatchResult(
                    ok = true,
                    deliveredTargets = deliveredTargets,
                )
            } else {
                CompanionNotificationDispatchResult(
                    ok = false,
                    error = errors.joinToString("; ").ifBlank { "Failed to deliver companion notification" },
                )
            }
        }

        val chatMutationListener: ChatMutationListener =
            object : ChatMutationListener {
                override suspend fun onMessagesSaved(messages: List<ChatMessageEntity>) {
                    if (!hasActiveCompanions()) return
                    messages.forEach { msg ->
                        recordAndBroadcastMessage(msg, CompanionEventType.MESSAGE_UPSERT)
                    }
                }

                override suspend fun onMessageStatusChanged(messageIds: List<String>) {
                    if (!hasActiveCompanions() || messageIds.isEmpty()) return
                    chatRepository.getMessagesByIds(messageIds).forEach { msg ->
                        recordAndBroadcastMessage(msg, CompanionEventType.MESSAGE_STATUS_UPDATED)
                    }
                }

                override suspend fun onMessageUpdated(messageId: String) {
                    if (!hasActiveCompanions()) return
                    chatRepository.getMessageById(messageId)?.let { msg ->
                        recordAndBroadcastMessage(msg, CompanionEventType.MESSAGE_UPSERT)
                    }
                }

                override suspend fun onMessageDeleted(messageId: String) {
                    if (!hasActiveCompanions()) return
                    chatRepository.getMessageById(messageId)?.let { msg ->
                        recordAndBroadcastMessage(msg, CompanionEventType.MESSAGE_DELETED)
                    }
                }

                override suspend fun onMessagePinChanged(messageId: String) {
                    if (!hasActiveCompanions()) return
                    chatRepository.getMessageById(messageId)?.let { msg ->
                        recordAndBroadcastMessage(msg, CompanionEventType.MESSAGE_PIN_CHANGED)
                    }
                }

                override suspend fun onMessageStarChanged(messageId: String) {
                    if (!hasActiveCompanions()) return
                    chatRepository.getMessageById(messageId)?.let { msg ->
                        recordAndBroadcastMessage(msg, CompanionEventType.MESSAGE_STAR_CHANGED)
                    }
                }

                override suspend fun onChatMarkedRead(chatId: String) {
                    if (!hasActiveCompanions() || chatId.isBlank()) return
                    recordAndBroadcastEvent(CompanionEventType.CHAT_MARKED_READ, chatId = chatId)
                }

                override suspend fun onReactionUpserted(reaction: ChatReactionEntity) {
                    if (!hasActiveCompanions()) return
                    recordAndBroadcastEvent(
                        eventType = CompanionEventType.REACTION_UPSERT,
                        entityId = reaction.messageId,
                        chatId = reaction.chatId,
                        targetPeerId = reaction.targetPeerId,
                        payloadJson = AppJson.encodeToString(toReactionSnapshot(reaction)),
                    )
                }
            }

        fun isCompanionDevicePeerId(peerId: String): Boolean {
            if (peerId.isBlank()) return false
            return knownCompanionIds.contains(peerId.lowercase())
        }

        private val knownCompanionIds = ConcurrentHashMap.newKeySet<String>()

        init {
            scope.launch {
                companionRepository.getActiveDevicesFlow().collect { list ->
                    knownCompanionIds.clear()
                    list.forEach { knownCompanionIds.add(it.desktopPeerId.lowercase()) }
                }
            }
            scope.launch {
                runCatching { companionRepository.pruneChangeLog() }
            }
        }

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
            val approval =
                PendingCompanionApproval(
                    desktopPeerId = req.senderPeerId,
                    deviceName = req.senderDeviceName.ifBlank { "Desktop Device" },
                    platform = req.platform.ifBlank { "UNKNOWN" },
                    pinSha256 = normalizedPin,
                    sharedSecret = finalSharedSecret,
                    sasCode = sasCode,
                    requestedAtMs = System.currentTimeMillis(),
                )
            _pendingApproval.value = approval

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
                    _pendingApproval.value
                        ?: return@withLock Result.failure(IllegalStateException("No pending companion request"))
                val activeCount = companionRepository.countActiveDevices()
                val existing = companionRepository.getDeviceByPeerId(pending.desktopPeerId)
                if ((existing == null || existing.isRevoked) && activeCount >= P2pConstants.MAX_ACTIVE_COMPANION_DEVICES) {
                    _pendingApproval.value = null
                    return@withLock Result.failure(
                        IllegalStateException("Maximum of ${P2pConstants.MAX_ACTIVE_COMPANION_DEVICES} linked desktops reached"),
                    )
                }

                val entity =
                    CompanionDeviceEntity(
                        desktopPeerId = pending.desktopPeerId,
                        deviceName = pending.deviceName,
                        platform = pending.platform,
                        pinSha256 = pending.pinSha256,
                        sharedSecret = pending.sharedSecret,
                        capabilitiesJson = AppJson.encodeToString(capabilities.toList()),
                        linkedAtMs = System.currentTimeMillis(),
                        lastSeenAtMs = System.currentTimeMillis(),
                        lastAckedSeq = companionRepository.getLatestSeq(),
                        isRevoked = false,
                        revokedAtMs = 0L,
                    )
                companionRepository.upsertDevice(entity)
                knownCompanionIds.add(entity.desktopPeerId.lowercase())
                _pendingApproval.value = null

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
            peer: dev.zophop.plugin.p2p.P2pPeerConfig,
            platform: String = "",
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
            val pending = _pendingApproval.value ?: return
            _pendingApproval.value = null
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
            _onlinePeerIds.value = _onlinePeerIds.value - desktopPeerId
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

        /**
         * Pushes a fresh live [CompanionEventType.CONFIG_SYNC] event (not written to the change log
         * so secrets never sit in plaintext DB rows) to every active linked companion device.
         */
        suspend fun broadcastConfigSyncToAllCompanions() = withContext(Dispatchers.IO) {
            val activeDevices = companionRepository.getActiveDevices()
            for (device in activeDevices) {
                val caps = parseCapabilities(device.capabilitiesJson)
                if (CompanionCapability.CREDENTIALS_VIEW !in caps && CompanionCapability.SETTINGS_VIEW !in caps) {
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

        suspend fun handleInboundCompanionMessage(inbound: P2pInboundMessage): Boolean {
            val device = companionRepository.getDeviceByPeerId(inbound.peerId)
            val handled =
                if (device == null || device.isRevoked) {
                    Log.w(TAG, "Ignoring companion message on ${inbound.topic} from unapproved/revoked peer ${inbound.peerId}")
                    if (device != null && device.isRevoked) {
                        val revokedEvent =
                            CompanionEventPacket(
                                seq = 0L,
                                epochId = epochId,
                                eventType = CompanionEventType.COMPANION_REVOKED,
                                entityId = device.desktopPeerId,
                            )
                        scope.launch {
                            sendToCompanion(device.desktopPeerId, P2pConstants.COMPANION_EVENT_TOPIC, AppJson.encodeToString(revokedEvent))
                        }
                    }
                    false
                } else {
                    companionRepository.updateLastSeen(inbound.peerId)
                    _onlinePeerIds.value = _onlinePeerIds.value + inbound.peerId
                    dispatchInboundCompanionTopic(device, parseCapabilities(device.capabilitiesJson), inbound)
                }
            return handled
        }

        private suspend fun dispatchInboundCompanionTopic(
            device: CompanionDeviceEntity,
            caps: Set<String>,
            inbound: P2pInboundMessage,
        ): Boolean =
            when (inbound.topic.lowercase()) {
                P2pConstants.COMPANION_SYNC_REQ_TOPIC -> {
                    val req = runCatching { AppJson.decodeFromString<CompanionSyncRequest>(inbound.body) }.getOrNull()
                    if (req != null) handleSyncRequest(device, caps, req)
                    req != null
                }
                P2pConstants.COMPANION_CMD_TOPIC -> {
                    val cmd = runCatching { AppJson.decodeFromString<CompanionCommandPacket>(inbound.body) }.getOrNull()
                    if (cmd != null) handleCommand(device, caps, cmd)
                    cmd != null
                }
                P2pConstants.COMPANION_MEDIA_REQ_TOPIC -> {
                    val req = runCatching { AppJson.decodeFromString<CompanionMediaRequest>(inbound.body) }.getOrNull()
                    if (req != null) handleMediaRequest(device, caps, req)
                    req != null
                }
                P2pConstants.COMPANION_CALL_EVENT_TOPIC -> {
                    val ev = runCatching { AppJson.decodeFromString<CompanionCallEventPacket>(inbound.body) }.getOrNull()
                    if (ev != null) handleCallEventFromCompanion(device, caps, ev)
                    ev != null
                }
                P2pConstants.COMPANION_CALL_SIGNAL_TOPIC -> {
                    val sig = runCatching { AppJson.decodeFromString<CompanionProxiedCallSignal>(inbound.body) }.getOrNull()
                    if (sig != null) handleProxiedCallSignalFromCompanion(device, caps, sig)
                    sig != null
                }
                P2pConstants.COMPANION_PRESENCE_TOPIC -> {
                    val pres = runCatching { AppJson.decodeFromString<CompanionPresencePacket>(inbound.body) }.getOrNull()
                    if (pres != null && pres.activeSeq > 0L) {
                        companionRepository.updateLastAckedSeq(device.desktopPeerId, pres.activeSeq)
                    }
                    val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                    val pong =
                        CompanionPresencePacket(
                            peerId = identity.peerId,
                            deviceName = identity.deviceName,
                            isOnline = true,
                            activeSeq = companionRepository.getLatestSeq(),
                        )
                    sendToCompanion(device.desktopPeerId, P2pConstants.COMPANION_PRESENCE_TOPIC, AppJson.encodeToString(pong))
                    true
                }
                else -> false
            }

        private suspend fun handleSyncRequest(
            device: CompanionDeviceEntity,
            caps: Set<String>,
            req: CompanionSyncRequest,
        ) {
            if (CompanionCapability.CHAT_READ !in caps) {
                sendSyncBatch(
                    device.desktopPeerId,
                    CompanionSyncBatch(requestId = req.requestId, scope = req.scope, epochId = epochId, status = "FORBIDDEN"),
                )
            } else {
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
                        sendSyncBatch(device.desktopPeerId, batch)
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
            } else {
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
        }

        private suspend fun handleCommand(
            device: CompanionDeviceEntity,
            caps: Set<String>,
            cmd: CompanionCommandPacket,
        ) {
            if (cmd.commandType == CompanionCommandType.UNLINK_COMPANION) {
                removeCompanionDevice(device.desktopPeerId, notifyDesktop = false)
                return
            }
            val ack =
                try {
                    dispatchCommand(device, caps, cmd)
                } catch (e: SecurityException) {
                    CompanionCommandAck(cmd.commandId, ok = false, error = e.message ?: "Forbidden")
                } catch (e: IllegalArgumentException) {
                    CompanionCommandAck(cmd.commandId, ok = false, error = e.message ?: "Invalid command")
                } catch (e: IllegalStateException) {
                    CompanionCommandAck(cmd.commandId, ok = false, error = e.message ?: "Command failed")
                } catch (e: kotlinx.serialization.SerializationException) {
                    CompanionCommandAck(cmd.commandId, ok = false, error = e.message ?: "Invalid payload")
                } catch (e: java.io.IOException) {
                    CompanionCommandAck(cmd.commandId, ok = false, error = e.message ?: "I/O error")
                }
            sendToCompanion(device.desktopPeerId, P2pConstants.COMPANION_CMD_ACK_TOPIC, AppJson.encodeToString(ack))
        }

        private suspend fun dispatchCommand(
            device: CompanionDeviceEntity,
            caps: Set<String>,
            cmd: CompanionCommandPacket,
        ): CompanionCommandAck =
            when (cmd.commandType) {
                CompanionCommandType.SEND_MESSAGE -> executeSendMessageCommand(caps, cmd)
                CompanionCommandType.MARK_CHAT_READ -> {
                    requireCap(caps, CompanionCapability.CHAT_READ)
                    if (cmd.chatId.isNotBlank()) chatRepository.markChatAsRead(cmd.chatId)
                    CompanionCommandAck(cmd.commandId, ok = true)
                }
                CompanionCommandType.TOGGLE_REACTION -> executeToggleReactionCommand(caps, cmd)
                CompanionCommandType.DELETE_MESSAGE -> executeDeleteCommand(caps, cmd)
                CompanionCommandType.EDIT_MESSAGE -> executeEditCommand(caps, cmd)
                CompanionCommandType.TOGGLE_PIN -> {
                    requireCap(caps, CompanionCapability.CHAT_SEND)
                    if (cmd.messageId.isNotBlank()) chatRepository.togglePinnedStatus(cmd.messageId)
                    CompanionCommandAck(cmd.commandId, ok = true, canonicalMessageId = cmd.messageId)
                }
                CompanionCommandType.TOGGLE_STAR -> {
                    requireCap(caps, CompanionCapability.CHAT_READ)
                    if (cmd.messageId.isNotBlank()) chatRepository.toggleStarredStatus(cmd.messageId)
                    CompanionCommandAck(cmd.commandId, ok = true, canonicalMessageId = cmd.messageId)
                }
                CompanionCommandType.SET_TYPING -> executeSetTypingCommand(caps, cmd)
                CompanionCommandType.REQUEST_LIVE_LOCATION,
                CompanionCommandType.WATCH_LIVE_LOCATION,
                CompanionCommandType.STOP_WATCH_LIVE_LOCATION,
                -> {
                    requireCap(caps, CompanionCapability.LOCATION_VIEW)
                    onLiveLocationRequestFromCompanion?.invoke(
                        cmd.targetPeerId,
                        cmd.liveSessionId,
                        cmd.leaseDurationMs,
                        cmd.commandType,
                    )
                    CompanionCommandAck(cmd.commandId, ok = true)
                }
                CompanionCommandType.FIND_MY_DEVICE_RING -> {
                    requireCap(caps, CompanionCapability.LOCATION_VIEW)
                    ensureFindMyDeviceListener()
                    FindMyDeviceAlarmHelper.startRinging(
                        context = appContext,
                        sourceDeviceName = device.deviceName.ifBlank { "Companion Desktop" },
                    )
                    CompanionCommandAck(cmd.commandId, ok = true)
                }
                CompanionCommandType.FIND_MY_DEVICE_STOP -> {
                    requireCap(caps, CompanionCapability.LOCATION_VIEW)
                    ensureFindMyDeviceListener()
                    FindMyDeviceAlarmHelper.stopRinging(appContext)
                    CompanionCommandAck(cmd.commandId, ok = true)
                }
                CompanionCommandType.UPDATE_LOCAL_PROFILE -> executeUpdateLocalProfileCommand(caps, cmd)
                else -> CompanionCommandAck(cmd.commandId, ok = false, error = "Unsupported command: ${cmd.commandType}")
            }

        private suspend fun executeSetTypingCommand(
            caps: Set<String>,
            cmd: CompanionCommandPacket,
        ): CompanionCommandAck {
            requireCap(caps, CompanionCapability.CHAT_SEND)
            if (cmd.targetPeerId.isNotBlank()) {
                val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, cmd.targetPeerId)
                if (peer != null) {
                    p2pServiceManager.sendTypingSignal(peer, cmd.chatId.ifBlank { peerChatId(peer.peerId) }, cmd.isTyping)
                }
            }
            return CompanionCommandAck(cmd.commandId, ok = true)
        }

        suspend fun handleCompanionMediaUpload(
            peerId: String,
            mediaId: String,
            @Suppress("UNUSED_PARAMETER") fileName: String,
            input: java.io.InputStream,
        ): Boolean {
            val device = companionRepository.getDeviceByPeerId(peerId)
            val allowed =
                device != null &&
                    !device.isRevoked &&
                    CompanionCapability.CHAT_SEND in parseCapabilities(device.capabilitiesJson)
            return if (!allowed) {
                false
            } else {
                val res =
                    ChatMediaStore.saveEncryptedMediaFromStream(
                        context = appContext,
                        mediaId = mediaId,
                        inputStream = input,
                        maxBytes = ChatRichLimits.MAX_ATTACHMENT_BYTES,
                    )
                res.success
            }
        }

        suspend fun checkCompanionMediaDownloadStatus(
            peerId: String,
            mediaId: String,
        ): Int {
            val device = companionRepository.getDeviceByPeerId(peerId)
            val allowed =
                device != null &&
                    !device.isRevoked &&
                    CompanionCapability.MEDIA_SYNC in parseCapabilities(device.capabilitiesJson)
            return when {
                !allowed -> HTTP_FORBIDDEN
                !ChatMediaStore.hasMedia(appContext, mediaId) -> HTTP_NOT_FOUND
                else -> HTTP_OK
            }
        }

        suspend fun handleCompanionMediaDownload(
            peerId: String,
            mediaId: String,
            output: java.io.OutputStream,
        ): Boolean =
            if (checkCompanionMediaDownloadStatus(peerId, mediaId) != HTTP_OK) {
                false
            } else {
                ChatMediaStore.decryptToStream(
                    context = appContext,
                    mediaId = mediaId,
                    outputStream = output,
                )
            }

        private fun assembleChunkedOutgoingMedia(cmd: CompanionCommandPacket): ByteArray? {
            val now = System.currentTimeMillis()
            pendingOutgoingChunks.entries.removeIf { (_, buf) -> now - buf.createdAtMs > CHUNK_ASSEMBLY_TTL_MS }
            val validBounds = cmd.totalChunks in 2..MAX_OUTGOING_RELAY_CHUNKS && cmd.chunkIndex in 0 until cmd.totalChunks
            val chunkBytes = if (validBounds) runCatching { Base64.decode(cmd.mediaBase64, Base64.DEFAULT) }.getOrNull() else null
            return if (chunkBytes == null) {
                null
            } else {
                val key = cmd.messageId.ifBlank { cmd.commandId }
                val buffer =
                    pendingOutgoingChunks.computeIfAbsent(key) {
                        PendingChunkBuffer(slots = arrayOfNulls(cmd.totalChunks), createdAtMs = now)
                    }
                val assembled: ByteArray? =
                    synchronized(buffer) {
                        if (buffer.slots.size != cmd.totalChunks) {
                            null
                        } else {
                            buffer.slots[cmd.chunkIndex] = chunkBytes
                            if (buffer.slots.all { it != null }) {
                                val out = java.io.ByteArrayOutputStream()
                                buffer.slots.forEach { piece -> if (piece != null) out.write(piece) }
                                out.toByteArray()
                            } else {
                                null
                            }
                        }
                    }
                if (assembled != null) pendingOutgoingChunks.remove(key)
                assembled
            }
        }

        private fun persistIncomingCommandMedia(
            cmd: CompanionCommandPacket,
            mediaId: String,
        ): Boolean =
            when {
                cmd.totalChunks > 1 && cmd.mediaBase64.isNotBlank() -> {
                    val combined = assembleChunkedOutgoingMedia(cmd)
                    if (combined == null) {
                        false
                    } else {
                        if (mediaId.isNotBlank()) {
                            ChatMediaStore.saveEncryptedMedia(appContext, mediaId, combined)
                        }
                        true
                    }
                }
                cmd.mediaBase64.isNotBlank() && mediaId.isNotBlank() -> {
                    val raw = runCatching { Base64.decode(cmd.mediaBase64, Base64.DEFAULT) }.getOrNull()
                    if (raw != null && raw.isNotEmpty()) {
                        ChatMediaStore.saveEncryptedMedia(appContext, mediaId, raw)
                    }
                    true
                }
                else -> true
            }

        private fun resolveOutgoingMediaBytes(
            cmd: CompanionCommandPacket,
            mediaId: String,
        ): ByteArray? =
            when {
                mediaId.isNotBlank() && ChatMediaStore.hasMedia(appContext, mediaId) ->
                    runCatching { ChatMediaStore.readDecryptedMedia(appContext, mediaId) }.getOrNull()
                cmd.mediaBase64.isNotBlank() ->
                    runCatching { Base64.decode(cmd.mediaBase64, Base64.DEFAULT) }.getOrNull()
                else -> null
            }

        private suspend fun dispatchSavedCompanionMessage(
            peer: P2pPeerConfig,
            savedMsg: ChatMessageEntity,
            cmd: CompanionCommandPacket,
            parsedPayload: ChatRichPayload?,
        ): CompanionCommandAck {
            val mediaId = parsedPayload?.mediaId.orEmpty()
            val hasStoredMedia = mediaId.isNotBlank() && ChatMediaStore.hasMedia(appContext, mediaId)
            val storedFileSize =
                if (hasStoredMedia) {
                    ChatMediaStore.getMediaFile(appContext, mediaId)?.length() ?: 0L
                } else {
                    parsedPayload?.sizeBytes ?: 0L
                }
            val needsLargeTransfer = hasStoredMedia && storedFileSize > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES
            val fileTransferHandler = p2pServiceManager.p2pFileTransferHandler
            return if (needsLargeTransfer && fileTransferHandler != null) {
                fileTransferHandler.startOutgoingTransfer(
                    peerId = peer.peerId,
                    messageId = savedMsg.id,
                    mediaId = mediaId,
                    fileName = parsedPayload?.fileName.orEmpty().ifBlank { "attachment" },
                    mimeType = parsedPayload?.mimeType.orEmpty().ifBlank { "application/octet-stream" },
                    messageType = savedMsg.messageType,
                    caption = cmd.body,
                    sizeBytes = parsedPayload?.sizeBytes ?: storedFileSize,
                    sha256 = parsedPayload?.sha256.orEmpty(),
                    transferId = UUID.randomUUID().toString(),
                )
                CompanionCommandAck(
                    commandId = cmd.commandId,
                    ok = true,
                    canonicalMessageId = savedMsg.id,
                    deliveryStatus = ChatDeliveryStatus.PENDING,
                )
            } else {
                val wireBody =
                    ChatRichContentCodec.encodeOutgoingMessageWireBody(
                        message = savedMsg,
                        mediaBytes = resolveOutgoingMediaBytes(cmd, mediaId),
                    )
                val sendResult =
                    p2pServiceManager.sendDirectChatMessage(
                        peer = peer,
                        body = wireBody,
                        topic = P2pConstants.DIRECT_CHAT_TOPIC,
                        messageId = savedMsg.id,
                    )
                val finalStatus = if (sendResult.isSuccess) ChatDeliveryStatus.SENT else ChatDeliveryStatus.QUEUED
                chatRepository.saveMessage(savedMsg.copy(deliveryStatus = finalStatus))
                CompanionCommandAck(
                    commandId = cmd.commandId,
                    ok = sendResult.isSuccess,
                    canonicalMessageId = savedMsg.id,
                    deliveryStatus = finalStatus,
                    error = sendResult.exceptionOrNull()?.message.orEmpty(),
                )
            }
        }

        private suspend fun executeSendMessageCommand(
            caps: Set<String>,
            cmd: CompanionCommandPacket,
        ): CompanionCommandAck {
            requireCap(caps, CompanionCapability.CHAT_SEND)
            val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, cmd.targetPeerId)
            val parsedPayload = ChatRichContentCodec.parsePayload(cmd.payloadJson)
            val mediaId = parsedPayload?.mediaId.orEmpty()
            val messageId = cmd.messageId.ifBlank { UUID.randomUUID().toString() }
            return when {
                peer == null ->
                    CompanionCommandAck(cmd.commandId, ok = false, error = "Unknown peer: ${cmd.targetPeerId}")
                !persistIncomingCommandMedia(cmd, mediaId) ->
                    CompanionCommandAck(
                        commandId = cmd.commandId,
                        ok = true,
                        canonicalMessageId = messageId,
                        deliveryStatus = ChatDeliveryStatus.PENDING,
                    )
                else -> {
                    val peerName = peer.name.ifBlank { peer.deviceName }.ifBlank { peer.peerId.take(8) }
                    val savedMsg =
                        ChatMessageEntity(
                            id = messageId,
                            chatId = cmd.chatId.ifBlank { peerChatId(peer.peerId) },
                            chatTitle = peerName,
                            sender = "You",
                            body = cmd.body,
                            topic = P2pConstants.DIRECT_CHAT_TOPIC,
                            sourceType = "P2P",
                            direction = ChatDirection.OUTGOING,
                            isRead = true,
                            timestamp = cmd.timestampMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
                            targetPeerId = peer.peerId,
                            deliveryStatus = ChatDeliveryStatus.PENDING,
                            messageType = cmd.messageType.ifBlank { ChatMessageType.TEXT },
                            payloadJson = cmd.payloadJson,
                            replyToMessageId = cmd.replyToMessageId,
                            replyToSender = cmd.replyToSender,
                            replyToPreview = cmd.replyToPreview,
                            replyToType = cmd.replyToType,
                        )
                    chatRepository.saveMessage(savedMsg)
                    dispatchSavedCompanionMessage(peer, savedMsg, cmd, parsedPayload)
                }
            }
        }

        private suspend fun executeToggleReactionCommand(
            caps: Set<String>,
            cmd: CompanionCommandPacket,
        ): CompanionCommandAck {
            requireCap(caps, CompanionCapability.CHAT_SEND)
            val targetMsg =
                if (cmd.emoji.trim().isBlank()) null else chatRepository.getMessageById(cmd.messageId)
            return when {
                cmd.emoji.trim().isBlank() ->
                    CompanionCommandAck(cmd.commandId, ok = false, error = "Emoji is required")
                targetMsg == null ->
                    CompanionCommandAck(cmd.commandId, ok = false, error = "Message not found")
                else -> {
                    p2pServiceManager.toggleMessageReaction(
                        message = targetMsg,
                        emoji = cmd.emoji,
                        targetPeerId = targetMsg.targetPeerId,
                    )
                    CompanionCommandAck(cmd.commandId, ok = true, canonicalMessageId = cmd.messageId)
                }
            }
        }

        private suspend fun executeDeleteCommand(
            caps: Set<String>,
            cmd: CompanionCommandPacket,
        ): CompanionCommandAck {
            requireCap(caps, CompanionCapability.CHAT_SEND)
            val targetMsg =
                chatRepository.getMessageById(cmd.messageId)
                    ?: return CompanionCommandAck(cmd.commandId, ok = false, error = "Message not found")
            val now = System.currentTimeMillis()
            val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            chatRepository.markMessageDeleted(cmd.messageId, now, identity.peerId, pendingDeleteSync = true)
            val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, targetMsg.targetPeerId)
            if (peer != null) {
                val wire = ChatRichContentCodec.encodeDeleteWireBody(cmd.messageId, now)
                p2pServiceManager.sendDirectChatMessage(
                    peer = peer,
                    body = wire,
                    topic = ChatRichLimits.DELETE_TOPIC,
                    messageId = "${ChatRichLimits.DELETE_EVENT_ID_PREFIX}${cmd.messageId}",
                )
            }
            return CompanionCommandAck(cmd.commandId, ok = true, canonicalMessageId = cmd.messageId)
        }

        private suspend fun executeEditCommand(
            caps: Set<String>,
            cmd: CompanionCommandPacket,
        ): CompanionCommandAck {
            requireCap(caps, CompanionCapability.CHAT_SEND)
            val newBody = cmd.body.trim()
            if (cmd.messageId.isBlank() || newBody.isBlank()) {
                return CompanionCommandAck(cmd.commandId, ok = false, error = "Invalid edit payload")
            }
            val ok = p2pServiceManager.editMessage(cmd.messageId, newBody)
            return if (ok) {
                CompanionCommandAck(cmd.commandId, ok = true, canonicalMessageId = cmd.messageId)
            } else {
                CompanionCommandAck(cmd.commandId, ok = false, error = "Message cannot be edited")
            }
        }

        private suspend fun executeUpdateLocalProfileCommand(
            caps: Set<String>,
            cmd: CompanionCommandPacket,
        ): CompanionCommandAck {
            requireCap(caps, CompanionCapability.SETTINGS_VIEW)
            val payload =
                runCatching { AppJson.decodeFromString<P2pProfileSyncPayload>(cmd.payloadJson) }.getOrNull()
                    ?: return CompanionCommandAck(cmd.commandId, ok = false, error = "Invalid profile payload")
            val flags = cmd.body.split(",").map { it.trim() }.toSet()
            val current = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            val nextAvatarPath =
                resolveLocalProfileImageFromBase64(
                    existingPath = current.avatarUri,
                    encodedBase64 = payload.avatarBase64,
                    isCover = false,
                    allowClear = "clear_avatar" in flags,
                )
            val nextCoverPath =
                resolveLocalProfileImageFromBase64(
                    existingPath = current.coverUri,
                    encodedBase64 = payload.coverBase64,
                    isCover = true,
                    allowClear = "clear_cover" in flags,
                )
            P2pIdentityStore.updateLocalProfile(
                credentialRepository = credentialRepository,
                deviceName = payload.deviceName.takeIf { it.isNotBlank() },
                username = payload.username.takeIf { it.isNotBlank() },
                avatarUri = nextAvatarPath,
                coverUri = nextCoverPath,
            )
            scope.launch {
                p2pServiceManager.refreshLocalEndpoints()
                p2pServiceManager.syncLocalProfileToAllPeers()
            }
            return CompanionCommandAck(cmd.commandId, ok = true)
        }

        private fun resolveLocalProfileImageFromBase64(
            existingPath: String,
            encodedBase64: String,
            isCover: Boolean,
            allowClear: Boolean,
        ): String {
            val trimmed = encodedBase64.trim()
            val maxBytes =
                if (isCover) PeerProfileImageStore.MAX_REMOTE_COVER_BYTES else PeerProfileImageStore.MAX_REMOTE_AVATAR_BYTES
            return when {
                trimmed.isEmpty() && allowClear -> {
                    PeerProfileImageStore.clearPeerImages(
                        appContext,
                        PeerProfileImageStore.SELF_PROFILE_ID,
                        isCover = isCover,
                    )
                    ""
                }
                trimmed.isEmpty() || (trimmed.length * 3L) / 4L > maxBytes -> existingPath
                else -> {
                    val decoded = runCatching { Base64.decode(trimmed, Base64.DEFAULT) }.getOrNull()
                    if (decoded == null || decoded.isEmpty() || decoded.size > maxBytes) {
                        existingPath
                    } else {
                        PeerProfileImageStore
                            .savePeerImageBytes(
                                context = appContext,
                                peerId = PeerProfileImageStore.SELF_PROFILE_ID,
                                imageBytes = decoded,
                                isCover = isCover,
                            ).ifBlank { existingPath }
                    }
                }
            }
        }

        private suspend fun handleMediaRequest(
            device: CompanionDeviceEntity,
            caps: Set<String>,
            req: CompanionMediaRequest,
        ) {
            val mediaFile = ChatMediaStore.getMediaFile(appContext, req.mediaId)
            val exists = ChatMediaStore.hasMedia(appContext, req.mediaId) && mediaFile != null
            val fileLength = if (exists) mediaFile.length() else 0L
            // Guard against loading multi-GB encrypted files into RAM before rejecting relay fallback
            val tooLargeForRelay = fileLength > MAX_CHUNKED_COMPANION_MEDIA_BYTES + ENCRYPTION_OVERHEAD_TOLERANCE_BYTES
            val displayFileName =
                mediaFile?.name.orEmpty().takeUnless { it.endsWith(".enc", ignoreCase = true) }.orEmpty()
            when {
                CompanionCapability.MEDIA_SYNC !in caps ->
                    sendToCompanion(
                        device.desktopPeerId,
                        P2pConstants.COMPANION_MEDIA_RESP_TOPIC,
                        AppJson.encodeToString(CompanionMediaResponse(req.requestId, req.mediaId, ok = false, error = "Forbidden")),
                    )
                !exists ->
                    sendToCompanion(
                        device.desktopPeerId,
                        P2pConstants.COMPANION_MEDIA_RESP_TOPIC,
                        AppJson.encodeToString(
                            CompanionMediaResponse(
                                req.requestId,
                                req.mediaId,
                                ok = false,
                                transferMode = "UNAVAILABLE",
                                error = "Not found",
                            ),
                        ),
                    )
                tooLargeForRelay ->
                    sendToCompanion(
                        device.desktopPeerId,
                        P2pConstants.COMPANION_MEDIA_RESP_TOPIC,
                        AppJson.encodeToString(
                            CompanionMediaResponse(
                                requestId = req.requestId,
                                mediaId = req.mediaId,
                                ok = false,
                                fileName = displayFileName,
                                sizeBytes = fileLength,
                                transferMode = "UNAVAILABLE",
                                error = "File exceeds companion relay transfer limit (16 MB)",
                            ),
                        ),
                    )
                else -> {
                    val decryptedBytes =
                        runCatching { ChatMediaStore.readDecryptedMedia(appContext, req.mediaId) }.getOrNull()
                    when {
                        decryptedBytes == null ->
                            sendToCompanion(
                                device.desktopPeerId,
                                P2pConstants.COMPANION_MEDIA_RESP_TOPIC,
                                AppJson.encodeToString(
                                    CompanionMediaResponse(
                                        req.requestId,
                                        req.mediaId,
                                        ok = false,
                                        transferMode = "UNAVAILABLE",
                                        error = "Not found",
                                    ),
                                ),
                            )
                        decryptedBytes.size.toLong() > MAX_CHUNKED_COMPANION_MEDIA_BYTES ->
                            sendToCompanion(
                                device.desktopPeerId,
                                P2pConstants.COMPANION_MEDIA_RESP_TOPIC,
                                AppJson.encodeToString(
                                    CompanionMediaResponse(
                                        requestId = req.requestId,
                                        mediaId = req.mediaId,
                                        ok = false,
                                        fileName = displayFileName,
                                        sizeBytes = decryptedBytes.size.toLong(),
                                        transferMode = "UNAVAILABLE",
                                        error = "File exceeds companion relay transfer limit (16 MB)",
                                    ),
                                ),
                            )
                        decryptedBytes.size.toLong() > MAX_INLINE_MEDIA_BYTES ->
                            sendChunkedMediaResponse(device.desktopPeerId, req, displayFileName, decryptedBytes)
                        else -> {
                            val encoded = Base64.encodeToString(decryptedBytes, Base64.NO_WRAP)
                            sendToCompanion(
                                device.desktopPeerId,
                                P2pConstants.COMPANION_MEDIA_RESP_TOPIC,
                                AppJson.encodeToString(
                                    CompanionMediaResponse(
                                        requestId = req.requestId,
                                        mediaId = req.mediaId,
                                        ok = true,
                                        fileName = displayFileName,
                                        sizeBytes = decryptedBytes.size.toLong(),
                                        dataBase64 = encoded,
                                        transferMode = "INLINE",
                                    ),
                                ),
                            )
                        }
                    }
                }
            }
        }

        private suspend fun sendChunkedMediaResponse(
            desktopPeerId: String,
            req: CompanionMediaRequest,
            fileName: String,
            decryptedBytes: ByteArray,
        ) {
            val chunkSize = CHUNK_RAW_BYTES
            val totalChunks = (decryptedBytes.size + chunkSize - 1) / chunkSize
            for (index in 0 until totalChunks) {
                val start = index * chunkSize
                val end = minOf(decryptedBytes.size, start + chunkSize)
                val slice = decryptedBytes.copyOfRange(start, end)
                val encodedChunk = Base64.encodeToString(slice, Base64.NO_WRAP)
                sendToCompanion(
                    desktopPeerId,
                    P2pConstants.COMPANION_MEDIA_RESP_TOPIC,
                    AppJson.encodeToString(
                        CompanionMediaResponse(
                            requestId = req.requestId,
                            mediaId = req.mediaId,
                            ok = true,
                            fileName = fileName,
                            sizeBytes = decryptedBytes.size.toLong(),
                            dataBase64 = encodedChunk,
                            transferMode = "CHUNKED",
                            chunkIndex = index,
                            totalChunks = totalChunks,
                        ),
                    ),
                )
            }
        }

        private suspend fun handleCallEventFromCompanion(
            device: CompanionDeviceEntity,
            caps: Set<String>,
            ev: CompanionCallEventPacket,
        ) {
            if (CompanionCapability.CALL_CONTROL !in caps) return
            when (ev.eventType) {
                CompanionCallEventType.DECLINED_ON_COMPANION -> {
                    activeProxiedCalls.remove(ev.callId)
                    onDeclineCallOnPhone?.invoke(ev.callId)
                }
                CompanionCallEventType.TAKEN_ON_COMPANION -> {
                    if (CompanionCapability.CALL_MEDIA in caps) {
                        activeProxiedCalls[ev.callId] = device.desktopPeerId
                        onDismissRingingCallOnPhone?.invoke(ev.callId)
                        broadcastCallEvent(
                            ev.copy(eventType = CompanionCallEventType.ANSWERED_ELSEWHERE, sourceDevicePeerId = device.desktopPeerId),
                            excludePeerId = device.desktopPeerId,
                        )
                    }
                }
                CompanionCallEventType.CALL_ENDED -> {
                    activeProxiedCalls.remove(ev.callId)
                    broadcastCallEvent(ev, excludePeerId = device.desktopPeerId)
                }
            }
        }

        fun isCallProxiedToCompanion(callId: String): Boolean =
            callId.isNotBlank() && activeProxiedCalls.containsKey(callId)

        private suspend fun handleProxiedCallSignalFromCompanion(
            device: CompanionDeviceEntity,
            caps: Set<String>,
            sig: CompanionProxiedCallSignal,
        ) {
            if (CompanionCapability.CALL_MEDIA !in caps) return
            if (sig.direction != "TO_REMOTE") return
            val signalType =
                runCatching {
                    dev.zophop.feature.calls.domain.CallSignalCodec.decode(sig.callSignalJson)?.type
                }.getOrNull()
            // Only take ownership of the call when the companion actually places or answers it
            // (never on auto-emitted RINGING packets before the user clicks Answer).
            val shouldClaimOwnership =
                signalType == dev.zophop.feature.calls.domain.P2pCallSignalType.INVITE ||
                    signalType == dev.zophop.feature.calls.domain.P2pCallSignalType.ANSWER ||
                    signalType == dev.zophop.feature.calls.domain.P2pCallSignalType.RECONNECT_OFFER
            if (shouldClaimOwnership) {
                activeProxiedCalls[sig.callId] = device.desktopPeerId
                if (signalType == dev.zophop.feature.calls.domain.P2pCallSignalType.ANSWER) {
                    onDismissRingingCallOnPhone?.invoke(sig.callId)
                }
            }
            p2pServiceManager.sendCallSignalToPeer(sig.remotePeerId, sig.callSignalJson)
        }

        /**
         * Called by Android's inbound call signal listener (Phase 5b).
         * Returns true if the signal was consumed by an active Desktop-proxied call session.
         */
        suspend fun maybeProxyInboundCallSignal(
            remotePeerId: String,
            remotePeerName: String,
            callId: String,
            callSignalJson: String,
        ): Boolean {
            val ownerDesktop = activeProxiedCalls[callId]
            val packet =
                CompanionProxiedCallSignal(
                    callId = callId,
                    remotePeerId = remotePeerId,
                    remotePeerName = remotePeerName,
                    chatId = peerChatId(remotePeerId),
                    direction = "FROM_REMOTE",
                    callSignalJson = callSignalJson,
                )
            val encoded = AppJson.encodeToString(packet)
            if (ownerDesktop != null) {
                sendToCompanion(ownerDesktop, P2pConstants.COMPANION_CALL_SIGNAL_TOPIC, encoded)
                return true
            }
            // Mirror incoming offer/candidates to all CALL_MEDIA-capable active desktops so user can answer on Desktop!
            val eligible =
                companionRepository.getActiveDevices().filter { dev ->
                    CompanionCapability.CALL_MEDIA in parseCapabilities(dev.capabilitiesJson)
                }
            eligible.forEach { dev ->
                sendToCompanion(dev.desktopPeerId, P2pConstants.COMPANION_CALL_SIGNAL_TOPIC, encoded)
            }
            return false
        }

        suspend fun broadcastCallEvent(
            event: CompanionCallEventPacket,
            excludePeerId: String = "",
        ) {
            if (event.eventType == CompanionCallEventType.CALL_ENDED) {
                activeProxiedCalls.remove(event.callId)
            }
            val encoded = AppJson.encodeToString(event)
            val activeDevices = companionRepository.getActiveDevices()
            for (dev in activeDevices) {
                if (excludePeerId.isNotBlank() && dev.desktopPeerId.equals(excludePeerId, ignoreCase = true)) continue
                if (CompanionCapability.CALL_CONTROL !in parseCapabilities(dev.capabilitiesJson)) continue
                sendToCompanion(dev.desktopPeerId, P2pConstants.COMPANION_CALL_EVENT_TOPIC, encoded)
            }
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

        private suspend fun sendSyncBatch(
            desktopPeerId: String,
            batch: CompanionSyncBatch,
        ) {
            sendToCompanion(desktopPeerId, P2pConstants.COMPANION_SYNC_BATCH_TOPIC, AppJson.encodeToString(batch))
        }

        private suspend fun sendToCompanion(
            desktopPeerId: String,
            topic: String,
            body: String,
        ) {
            val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, desktopPeerId) ?: return
            p2pServiceManager.sendDirectChatMessage(
                peer = peer,
                body = body,
                topic = topic,
                messageId = UUID.randomUUID().toString(),
                timeoutSecondsOverride = 12L,
            )
        }

        private suspend fun buildConfigSyncPayload(capabilities: List<String>): CompanionConfigSyncPayload {
            val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            val settings = settingsRepository.getSettings()
            val allowSettings = CompanionCapability.SETTINGS_VIEW in capabilities
            val allowCredentials = CompanionCapability.CREDENTIALS_VIEW in capabilities

            val relayCred =
                loadAllowedCredential(allowCredentials, settings.p2pRelayCredentialId)
            val turnCred =
                loadAllowedCredential(allowCredentials, settings.p2pCallTurnCredentialId)
            val allCreds = if (allowCredentials) credentialRepository.getAllCredentials() else emptyList()
            val blobCred =
                selectPreferredCredential(
                    candidates =
                        allCreds.filter { cred ->
                            cred.type == CredentialType.BLOB_AUTH &&
                                !cred.dataMap["serverUrl"].isNullOrBlank()
                        },
                    preferredId = settings.p2pBlobCredentialId,
                )
            val immichCred =
                selectPreferredCredential(
                    candidates =
                        allCreds.filter { cred ->
                            cred.type.equals(CredentialType.IMMICH_AUTH, ignoreCase = true) &&
                                !cred.dataMap["serverUrl"].isNullOrBlank() &&
                                (!cred.dataMap["apiKey"].isNullOrBlank() || !cred.dataMap["token"].isNullOrBlank())
                        },
                    preferredId = settings.immichCredentialId,
                )

            val urlKeys = listOf("relayUrl", "serverUrl", "url")
            val secretKeys = listOf("token", "password")
            val resolvedStunUrls =
                when {
                    allowCredentials ->
                        firstNonBlank(turnCred?.dataMap, listOf("stunUrls"))
                            ?: if (allowSettings) settings.p2pCallStunUrls else ""
                    allowSettings -> settings.p2pCallStunUrls
                    else -> ""
                }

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

        private fun selectPreferredCredential(
            candidates: List<dev.zophop.domain.model.Credential>,
            preferredId: String,
        ): dev.zophop.domain.model.Credential? {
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
        ) = if (allowCredentials && credentialId.isNotBlank()) {
            credentialRepository.getCredentialById(credentialId.trim())
        } else {
            null
        }

        private fun firstNonBlank(
            dataMap: Map<String, String>?,
            keys: List<String>,
            trim: Boolean = true,
        ): String? =
            keys.firstNotNullOfOrNull { key ->
                dataMap?.get(key)?.let { if (trim) it.trim() else it }?.takeIf { it.isNotBlank() }
            }

        private fun isCallEventPayload(payloadJson: String): Boolean =
            runCatching {
                AppJson.decodeFromString(CompanionMessageSnapshot.serializer(), payloadJson)
                    .messageType.equals(ChatMessageType.CALL, ignoreCase = true)
            }.getOrDefault(true)

        private fun parseCapabilities(rawJson: String): Set<String> {
            if (rawJson.isBlank()) return emptySet()
            return runCatching {
                AppJson.decodeFromString<List<String>>(rawJson).filter(CompanionCapability::isValid).toSet()
            }.getOrDefault(emptySet())
        }

        private fun requireCap(
            caps: Set<String>,
            needed: String,
        ) {
            if (needed !in caps) {
                throw SecurityException("Companion lacks required capability: $needed")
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

        suspend fun broadcastPeerRemoved(peerId: String) {
            if (peerId.isBlank()) return
            val isCompanion = companionRepository.getDeviceByPeerId(peerId) != null || isCompanionDevicePeerId(peerId)
            if (isCompanion) {
                removeCompanionDevice(peerId, notifyDesktop = true)
                return
            }
            if (!hasActiveCompanions()) return
            recordAndBroadcastEvent(
                eventType = CompanionEventType.PEER_REMOVED,
                entityId = peerId,
                targetPeerId = peerId,
            )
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

        fun broadcastLiveLocationSignal(
            peerId: String,
            topic: String,
            body: String,
        ) {
            if (!hasActiveCompanions() || peerId.isBlank() || body.isBlank()) return
            val eventType =
                when {
                    topic.equals(P2pConstants.LIVE_LOCATION_UPDATE_TOPIC, ignoreCase = true) ->
                        CompanionEventType.LIVE_LOCATION_UPDATE
                    topic.equals(P2pConstants.LIVE_LOCATION_STOP_TOPIC, ignoreCase = true) ->
                        CompanionEventType.LIVE_LOCATION_STOP
                    else -> return
                }
            val event =
                CompanionEventPacket(
                    seq = 0L,
                    epochId = epochId,
                    eventType = eventType,
                    targetPeerId = peerId,
                    payloadJson = body,
                )
            val encoded = AppJson.encodeToString(event)
            scope.launch {
                companionRepository.getActiveDevices().forEach { dev ->
                    val caps = parseCapabilities(dev.capabilitiesJson)
                    if (CompanionCapability.LOCATION_VIEW !in caps) return@forEach
                    scope.launch {
                        sendToCompanion(dev.desktopPeerId, P2pConstants.COMPANION_EVENT_TOPIC, encoded)
                    }
                }
            }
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

            // Also push currently active incoming live location sessions only to the requesting companion
            val activeLocations = runCatching { activeLiveLocationsProvider?.invoke().orEmpty() }.getOrDefault(emptyList())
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
        ): String =
            PeerProfileImageStore
                .resolvePeerImagePath(
                    context = appContext,
                    pathOrUri = pathOrUri,
                    peerId = peerId,
                    name = displayName,
                    isCover = isCover,
                ).takeIf { it.isNotBlank() }
                ?.let { PeerProfileImageStore.readProfileImageBytes(path = it, maxBytes = maxBytes) }
                ?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
                .orEmpty()

        private fun toPeerSummary(
            peer: P2pPeerConfig,
            includeImages: Boolean = false,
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

        private fun toReactionSnapshot(r: ChatReactionEntity): CompanionReactionSnapshot =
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

        private companion object {
            private const val TAG = "CompanionHubManager"
            private const val PREFS_NAME = "zophop_companion_hub_prefs"
            private const val KEY_EPOCH_ID = "companion_epoch_id"
            private const val MAX_INLINE_MEDIA_BYTES = 700_000L
            private const val CHUNK_RAW_BYTES = 450_000
            private const val MAX_CHUNKED_COMPANION_MEDIA_BYTES = 16L * 1024L * 1024L
            private const val ENCRYPTION_OVERHEAD_TOLERANCE_BYTES = 64L * 1024L
            private const val MAX_OUTGOING_RELAY_CHUNKS = 64
            private const val CHUNK_ASSEMBLY_TTL_MS = 5L * 60L * 1000L
            private const val HTTP_OK = 200
            private const val HTTP_FORBIDDEN = 403
            private const val HTTP_NOT_FOUND = 404
        }
    }
