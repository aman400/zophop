package dev.zophop.p2p

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMutationListener
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.CompanionDeviceEntity
import dev.zophop.data.CompanionRepository
import dev.zophop.data.CredentialRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.domain.engine.executors.CompanionNotificationDispatchRequest
import dev.zophop.domain.engine.executors.CompanionNotificationDispatchResult
import dev.zophop.domain.model.AppJson
import dev.zophop.p2p.handlers.CompanionCallAndLocationHandler
import dev.zophop.p2p.handlers.CompanionCommandHandler
import dev.zophop.p2p.handlers.CompanionMediaHandler
import dev.zophop.p2p.handlers.CompanionPairingHandler
import dev.zophop.p2p.handlers.CompanionSyncHandler
import dev.zophop.plugin.p2p.CompanionCallEventPacket
import dev.zophop.plugin.p2p.CompanionCapability
import dev.zophop.plugin.p2p.CompanionCommandPacket
import dev.zophop.plugin.p2p.CompanionEventPacket
import dev.zophop.plugin.p2p.CompanionEventType
import dev.zophop.plugin.p2p.CompanionMediaRequest
import dev.zophop.plugin.p2p.CompanionNotificationPayload
import dev.zophop.plugin.p2p.CompanionPresencePacket
import dev.zophop.plugin.p2p.CompanionProxiedCallSignal
import dev.zophop.plugin.p2p.CompanionSyncRequest
import dev.zophop.plugin.p2p.FindMyDeviceStatePayload
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pPairRequest
import dev.zophop.plugin.p2p.P2pPairResponse
import dev.zophop.plugin.p2p.P2pPeerConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.io.InputStream
import java.io.OutputStream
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

        private val activeProxiedCalls = ConcurrentHashMap<String, String>()
        private val knownCompanionIds = ConcurrentHashMap.newKeySet<String>()
        private var activeLiveLocationsProvider: (() -> List<Triple<String, String, String>>)? = null

        private val syncHandler =
            CompanionSyncHandler(
                appContext = appContext,
                companionRepository = companionRepository,
                credentialRepository = credentialRepository,
                chatRepository = chatRepository,
                settingsRepository = settingsRepository,
                scope = scope,
                epochId = epochId,
                hasActiveCompanions = ::hasActiveCompanions,
                isCompanionDevicePeerId = ::isCompanionDevicePeerId,
                activeLiveLocationsProvider = { activeLiveLocationsProvider?.invoke().orEmpty() },
                sendToCompanion = ::sendToCompanion,
            )

        private val pairingHandler =
            CompanionPairingHandler(
                companionRepository = companionRepository,
                credentialRepository = credentialRepository,
                epochId = epochId,
                hubMutex = hubMutex,
                pendingApproval = _pendingApproval,
                knownCompanionIds = knownCompanionIds,
                onlinePeerIds = _onlinePeerIds,
                activeProxiedCalls = activeProxiedCalls,
                buildConfigSyncPayload = syncHandler::buildConfigSyncPayload,
                sendToCompanion = ::sendToCompanion,
            )

        private val mediaHandler =
            CompanionMediaHandler(
                appContext = appContext,
                companionRepository = companionRepository,
                sendToCompanion = ::sendToCompanion,
            )

        private val commandHandler =
            CompanionCommandHandler(
                appContext = appContext,
                credentialRepository = credentialRepository,
                chatRepository = chatRepository,
                p2pServiceManager = p2pServiceManager,
                scope = scope,
                mediaHandler = mediaHandler,
                removeCompanionDevice = ::removeCompanionDevice,
                onLiveLocationRequestFromCompanion = null,
                ensureFindMyDeviceListener = ::ensureFindMyDeviceListener,
                sendToCompanion = ::sendToCompanion,
            )

        private val callAndLocationHandler =
            CompanionCallAndLocationHandler(
                companionRepository = companionRepository,
                p2pServiceManager = p2pServiceManager,
                scope = scope,
                epochId = epochId,
                activeProxiedCalls = activeProxiedCalls,
                hasActiveCompanions = ::hasActiveCompanions,
                sendToCompanion = ::sendToCompanion,
            )

        val devicesFlow: Flow<List<CompanionDeviceEntity>> = companionRepository.getAllDevicesFlow()

        fun setCallHooks(
            onDecline: suspend (callId: String) -> Unit,
            onDismissRinging: suspend (callId: String) -> Unit,
        ) {
            callAndLocationHandler.onDeclineCallOnPhone = onDecline
            callAndLocationHandler.onDismissRingingCallOnPhone = onDismissRinging
        }

        fun setLiveLocationHook(
            hook: suspend (peerId: String, sessionId: String, leaseMs: Long, action: String) -> Unit,
        ) {
            commandHandler.liveLocationHook = hook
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
                return CompanionNotificationDispatchResult(ok = false, error = validationError)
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
                CompanionNotificationDispatchResult(ok = true, deliveredTargets = deliveredTargets)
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
                        syncHandler.recordAndBroadcastMessage(msg, CompanionEventType.MESSAGE_UPSERT)
                    }
                }

                override suspend fun onMessageStatusChanged(messageIds: List<String>) {
                    if (!hasActiveCompanions() || messageIds.isEmpty()) return
                    chatRepository.getMessagesByIds(messageIds).forEach { msg ->
                        syncHandler.recordAndBroadcastMessage(msg, CompanionEventType.MESSAGE_STATUS_UPDATED)
                    }
                }

                override suspend fun onMessageUpdated(messageId: String) {
                    if (!hasActiveCompanions()) return
                    chatRepository.getMessageById(messageId)?.let { msg ->
                        syncHandler.recordAndBroadcastMessage(msg, CompanionEventType.MESSAGE_UPSERT)
                    }
                }

                override suspend fun onMessageDeleted(messageId: String) {
                    if (!hasActiveCompanions()) return
                    chatRepository.getMessageById(messageId)?.let { msg ->
                        syncHandler.recordAndBroadcastMessage(msg, CompanionEventType.MESSAGE_DELETED)
                    }
                }

                override suspend fun onMessagePinChanged(messageId: String) {
                    if (!hasActiveCompanions()) return
                    chatRepository.getMessageById(messageId)?.let { msg ->
                        syncHandler.recordAndBroadcastMessage(msg, CompanionEventType.MESSAGE_PIN_CHANGED)
                    }
                }

                override suspend fun onMessageStarChanged(messageId: String) {
                    if (!hasActiveCompanions()) return
                    chatRepository.getMessageById(messageId)?.let { msg ->
                        syncHandler.recordAndBroadcastMessage(msg, CompanionEventType.MESSAGE_STAR_CHANGED)
                    }
                }

                override suspend fun onChatMarkedRead(chatId: String) {
                    if (!hasActiveCompanions() || chatId.isBlank()) return
                    syncHandler.recordAndBroadcastEvent(CompanionEventType.CHAT_MARKED_READ, chatId = chatId)
                }

                override suspend fun onReactionUpserted(reaction: ChatReactionEntity) {
                    if (!hasActiveCompanions()) return
                    syncHandler.recordAndBroadcastEvent(
                        eventType = CompanionEventType.REACTION_UPSERT,
                        entityId = reaction.messageId,
                        chatId = reaction.chatId,
                        targetPeerId = reaction.targetPeerId,
                        payloadJson = AppJson.encodeToString(syncHandler.toReactionSnapshot(reaction)),
                    )
                }
            }

        fun isCompanionDevicePeerId(peerId: String): Boolean {
            if (peerId.isBlank()) return false
            return knownCompanionIds.contains(peerId.lowercase())
        }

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
        ): P2pPairResponse = pairingHandler.handleCompanionPairRequest(req, finalSharedSecret, normalizedPin, pairingToken)

        suspend fun approvePendingCompanion(
            capabilities: Set<String> = CompanionCapability.DEFAULT_CAPABILITIES,
        ): Result<CompanionDeviceEntity> = pairingHandler.approvePendingCompanion(capabilities)

        suspend fun linkScannedCompanion(
            peer: P2pPeerConfig,
            platform: String = "DESKTOP",
            capabilities: Set<String> = CompanionCapability.DEFAULT_CAPABILITIES,
        ): Result<CompanionDeviceEntity> = pairingHandler.linkScannedCompanion(peer, platform, capabilities)

        suspend fun rejectPendingCompanion() = pairingHandler.rejectPendingCompanion()

        suspend fun revokeCompanionDevice(
            desktopPeerId: String,
            notifyDesktop: Boolean = true,
        ) = pairingHandler.revokeCompanionDevice(desktopPeerId, notifyDesktop)

        suspend fun removeCompanionDevice(
            desktopPeerId: String,
            notifyDesktop: Boolean = true,
        ) = pairingHandler.removeCompanionDevice(desktopPeerId, notifyDesktop)

        suspend fun updateCompanionCapabilities(
            desktopPeerId: String,
            capabilities: Set<String>,
        ) = pairingHandler.updateCompanionCapabilities(desktopPeerId, capabilities)

        suspend fun broadcastConfigSyncToAllCompanions() = syncHandler.broadcastConfigSyncToAllCompanions()

        fun scheduleConfigSyncBroadcast() = syncHandler.scheduleConfigSyncBroadcast()

        suspend fun handleInboundCompanionMessage(inbound: P2pInboundMessage): Boolean {
            val device = companionRepository.getDeviceByPeerId(inbound.peerId)
            return if (device == null || device.isRevoked) {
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
                dispatchInboundCompanionTopic(device, CompanionSyncHandler.parseCapabilities(device.capabilitiesJson), inbound)
            }
        }

        private suspend fun dispatchInboundCompanionTopic(
            device: CompanionDeviceEntity,
            caps: Set<String>,
            inbound: P2pInboundMessage,
        ): Boolean =
            when (inbound.topic.lowercase()) {
                P2pConstants.COMPANION_SYNC_REQ_TOPIC -> {
                    val req = runCatching { AppJson.decodeFromString<CompanionSyncRequest>(inbound.body) }.getOrNull()
                    if (req != null) syncHandler.handleSyncRequest(device, caps, req)
                    req != null
                }
                P2pConstants.COMPANION_CMD_TOPIC -> {
                    val cmd = runCatching { AppJson.decodeFromString<CompanionCommandPacket>(inbound.body) }.getOrNull()
                    if (cmd != null) commandHandler.handleCommand(device, caps, cmd)
                    cmd != null
                }
                P2pConstants.COMPANION_MEDIA_REQ_TOPIC -> {
                    val req = runCatching { AppJson.decodeFromString<CompanionMediaRequest>(inbound.body) }.getOrNull()
                    if (req != null) mediaHandler.handleMediaRequest(device, caps, req)
                    req != null
                }
                P2pConstants.COMPANION_CALL_EVENT_TOPIC -> {
                    val ev = runCatching { AppJson.decodeFromString<CompanionCallEventPacket>(inbound.body) }.getOrNull()
                    if (ev != null) callAndLocationHandler.handleCallEventFromCompanion(device, caps, ev)
                    ev != null
                }
                P2pConstants.COMPANION_CALL_SIGNAL_TOPIC -> {
                    val sig = runCatching { AppJson.decodeFromString<CompanionProxiedCallSignal>(inbound.body) }.getOrNull()
                    if (sig != null) callAndLocationHandler.handleProxiedCallSignalFromCompanion(device, caps, sig)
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

        suspend fun handleCompanionMediaUpload(
            peerId: String,
            mediaId: String,
            @Suppress("UNUSED_PARAMETER") fileName: String,
            input: InputStream,
        ): Boolean = mediaHandler.handleCompanionMediaUpload(peerId, mediaId, input)

        suspend fun checkCompanionMediaDownloadStatus(
            peerId: String,
            mediaId: String,
        ): Int = mediaHandler.checkCompanionMediaDownloadStatus(peerId, mediaId)

        suspend fun handleCompanionMediaDownload(
            peerId: String,
            mediaId: String,
            output: OutputStream,
        ): Boolean = mediaHandler.handleCompanionMediaDownload(peerId, mediaId, output)

        fun isCallProxiedToCompanion(callId: String): Boolean =
            callAndLocationHandler.isCallProxiedToCompanion(callId)

        suspend fun maybeProxyInboundCallSignal(
            remotePeerId: String,
            remotePeerName: String,
            callId: String,
            callSignalJson: String,
        ): Boolean =
            callAndLocationHandler.maybeProxyInboundCallSignal(
                remotePeerId = remotePeerId,
                remotePeerName = remotePeerName,
                callId = callId,
                callSignalJson = callSignalJson,
            )

        suspend fun broadcastCallEvent(
            event: CompanionCallEventPacket,
            excludePeerId: String = "",
        ) = callAndLocationHandler.broadcastCallEvent(event, excludePeerId)

        suspend fun recordAndBroadcastMessage(
            message: ChatMessageEntity,
            eventType: String = CompanionEventType.MESSAGE_UPSERT,
        ) = syncHandler.recordAndBroadcastMessage(message, eventType)

        suspend fun recordAndBroadcastEvent(
            eventType: String,
            entityId: String = "",
            chatId: String = "",
            targetPeerId: String = "",
            payloadJson: String = "",
        ) = syncHandler.recordAndBroadcastEvent(eventType, entityId, chatId, targetPeerId, payloadJson)

        suspend fun broadcastPeerProfile(peerId: String) = syncHandler.broadcastPeerProfile(peerId)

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

        suspend fun broadcastLocalProfile() = syncHandler.broadcastLocalProfile()

        fun broadcastLiveLocationSignal(
            peerId: String,
            topic: String,
            body: String,
        ) = callAndLocationHandler.broadcastLiveLocationSignal(peerId, topic, body)

        private suspend fun sendToCompanion(
            desktopPeerId: String,
            topic: String,
            body: String,
        ) {
            val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, desktopPeerId) ?: return
            p2pServiceManager
                .sendDirectChatMessage(
                    peer = peer,
                    body = body,
                    topic = topic,
                    messageId = UUID.randomUUID().toString(),
                    timeoutSecondsOverride = 12L,
                ).onFailure { err ->
                    Log.w(TAG, "Failed sending $topic to companion $desktopPeerId: ${err.message}")
                }
        }

        private companion object {
            private const val TAG = "CompanionHubManager"
            private const val PREFS_NAME = "zophop_companion_hub_prefs"
            private const val KEY_EPOCH_ID = "companion_epoch_id"
        }
    }
