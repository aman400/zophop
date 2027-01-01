package dev.zophop.desktop

import dev.zophop.data.AppDatabase
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import dev.zophop.data.EncryptedSettingsRepository
import dev.zophop.data.JvmSettingsStorage
import dev.zophop.data.PreconditionRepository
import dev.zophop.data.RoomChatRepository
import dev.zophop.data.RoomCredentialRepository
import dev.zophop.data.RoomPreconditionRepository
import dev.zophop.data.RoomWorkflowRepository
import dev.zophop.data.WorkflowRepository
import dev.zophop.data.createJvmAppDatabase
import dev.zophop.domain.engine.NodeExecutorFactory
import dev.zophop.domain.engine.PreconditionEvaluator
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.engine.plugin.BuiltInPluginRegistry
import dev.zophop.domain.model.Credential
import dev.zophop.feature.calls.domain.CallCoordinator
import dev.zophop.feature.calls.domain.CallEndReason
import dev.zophop.feature.calls.domain.CallIceConfig
import dev.zophop.feature.calls.domain.CallSessionState
import dev.zophop.feature.calls.domain.CallSignalCodec
import dev.zophop.feature.calls.domain.CallTransportBridge
import dev.zophop.feature.calls.domain.CallUiNotifier
import dev.zophop.feature.calls.domain.IceServerConfigParser
import dev.zophop.feature.calls.domain.P2pCallMediaType
import dev.zophop.feature.calls.domain.P2pCallSignalPacket
import dev.zophop.plugin.gotify.GotifyPluginModule
import dev.zophop.plugin.immich.ImmichPluginModule
import dev.zophop.plugin.ntfy.NtfyPluginModule
import dev.zophop.plugin.p2p.CompanionCallEventPacket
import dev.zophop.plugin.p2p.CompanionCallEventType
import dev.zophop.plugin.p2p.CompanionCapability
import dev.zophop.plugin.p2p.P2pClient
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pCrypto
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pMessageSendRequest
import dev.zophop.plugin.p2p.P2pNetworkUtils
import dev.zophop.plugin.p2p.P2pPairResponse
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pPluginModule
import dev.zophop.plugin.p2p.P2pRelayClient
import dev.zophop.plugin.p2p.P2pTlsServer
import dev.zophop.ui.chats.peerChatId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.Call
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal const val TYPING_STATE_TTL_MS = 4000L
internal const val TYPING_SIGNAL_TIMEOUT_SECONDS = 4L
internal const val MAX_RELAY_CHUNKED_COMPANION_BYTES = 16L * 1024L * 1024L

internal const val COMPANION_SYNCED_RELAY_CRED_ID = "companion_synced_relay_auth"
internal const val COMPANION_SYNCED_RELAY_CRED_NAME = "Phone Synced WSS Relay"
internal const val COMPANION_SYNCED_TURN_CRED_ID = "companion_synced_turn_auth"
internal const val COMPANION_SYNCED_TURN_CRED_NAME = "Phone Synced STUN/TURN"

internal fun resolveRelayUrlFromCredential(credential: Credential?): String {
    if (credential == null) return ""
    return credential.dataMap["relayUrl"]?.trim()?.takeIf { it.isNotBlank() }
        ?: credential.dataMap["serverUrl"]?.trim()?.takeIf { it.isNotBlank() }
        ?: credential.dataMap["url"]?.trim()?.takeIf { it.isNotBlank() }
        ?: ""
}

internal fun resolveRelayTokenFromCredential(credential: Credential?): String {
    if (credential == null) return ""
    return credential.dataMap["token"]?.takeIf { it.isNotBlank() }
        ?: credential.dataMap["password"]?.takeIf { it.isNotBlank() }
        ?: ""
}

private val SAFE_MEDIA_ID_REGEX = Regex("[^a-zA-Z0-9._-]")
private val SAFE_MEDIA_EXT_REGEX = Regex("[^a-zA-Z0-9]")

internal fun resolveDesktopMediaTargetFile(
    mediaDir: File,
    mediaId: String,
    preferredFileName: String = "",
): File {
    val safeId = mediaId.replace(SAFE_MEDIA_ID_REGEX, "_")
    val safeExt = preferredFileName.substringAfterLast('.', "").replace(SAFE_MEDIA_EXT_REGEX, "").take(8)
    return File(mediaDir, if (safeExt.isNotBlank()) "$safeId.$safeExt" else safeId)
}

internal val TypingJson get() = dev.zophop.domain.model.AppJson

class DesktopAppContainer(
    internal val appDir: File = File(System.getProperty("user.home"), ".zophop"),
    internal val onNotify: (title: String, body: String) -> Unit = { _, _ -> },
    val onRequestStorageReload: (
        (wipeAllCompanion: Boolean, pendingCompanion: PendingCompanionTransition?) -> Unit
    )? = null,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val isShutdownStarted = AtomicBoolean(false)
    val appDirRoot: File = appDir
    val activeStorageDir: File

    val settingsStorage: JvmSettingsStorage
    val settingsRepository: EncryptedSettingsRepository
    val vaultAuthManager: DesktopVaultAuthManager
    val database: AppDatabase
    val credentialRepository: RoomCredentialRepository
    val workflowRepository: WorkflowRepository
    val preconditionRepository: PreconditionRepository
    val chatRepository: ChatRepository
    val mediaDir: File
    val profileDir: File

    val p2pClient: P2pClient
    val p2pServer: P2pTlsServer
    val relayClient: P2pRelayClient
    val mdnsManager: DesktopMdnsManager
    val locationManager: DesktopLocationManager
    val companionClient: DesktopCompanionClient
    val notificationManager: DesktopNotificationManager
    val notificationHistoryStore: DesktopNotificationHistoryStore
    val preconditionEvaluator: PreconditionEvaluator
    val workflowEngine: WorkflowEngine
    val callMediaEngine: DesktopCallMediaEngine
    val callCoordinator: CallCoordinator

    val isCompanionMode: Boolean
        get() = companionClient.isCompanionMode()

    private val _localIdentity = MutableStateFlow<P2pIdentity?>(null)
    val localIdentity: StateFlow<P2pIdentity?> = _localIdentity.asStateFlow()
    internal val mutableLocalIdentity: MutableStateFlow<P2pIdentity?> get() = _localIdentity

    private val _serverPort = MutableStateFlow(0)
    val serverPort: StateFlow<Int> = _serverPort.asStateFlow()
    internal val mutableServerPort: MutableStateFlow<Int> get() = _serverPort

    internal val remoteTypingMap = ConcurrentHashMap<String, Long>()
    internal val typingExpiryJobs = ConcurrentHashMap<String, Job>()
    private val _remoteTypingState = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val remoteTypingState: StateFlow<Map<String, Boolean>> = _remoteTypingState.asStateFlow()
    internal val mutableRemoteTypingState: MutableStateFlow<Map<String, Boolean>> get() = _remoteTypingState

    internal class ActiveBlobDownload(
        val callRef: AtomicReference<Call?> = AtomicReference(null),
        @Volatile var job: Job? = null,
        @Volatile var pauseRequested: Boolean = false,
        @Volatile var cancelRequested: Boolean = false,
    )

    internal val activeBlobDownloads = ConcurrentHashMap<String, ActiveBlobDownload>()

    @Volatile
    internal var activePairingSession: PairingSession? = null

    @Volatile
    internal var pendingInboundCompanionTransition: PendingCompanionTransition? = null

    data class PairingSession(
        val token: String,
        val sharedSecret: String,
        val expiresAtMs: Long,
        val qrUri: String,
    )

    init {
        appDir.mkdirs()
        settingsStorage = JvmSettingsStorage(File(appDir, "settings.properties"))
        settingsRepository = EncryptedSettingsRepository(settingsStorage)
        vaultAuthManager = DesktopVaultAuthManager(settingsStorage)
        val initialSettings = settingsRepository.getSettings()
        activeStorageDir = DesktopCompanionClient.resolveActiveStorageDir(appDir, initialSettings).apply { mkdirs() }
        notificationHistoryStore = DesktopNotificationHistoryStore(activeStorageDir)
        mediaDir = File(activeStorageDir, "media").apply { mkdirs() }
        profileDir = File(activeStorageDir, "profiles").apply { mkdirs() }
        database = createJvmAppDatabase(File(activeStorageDir, "zophop_db.sqlite").absolutePath)
        credentialRepository = RoomCredentialRepository(database.credentialDao())
        workflowRepository = RoomWorkflowRepository(database.workflowDao())
        preconditionRepository = RoomPreconditionRepository(database.preconditionDao())
        chatRepository = RoomChatRepository(database.chatDao())
        companionClient =
            DesktopCompanionClient(
                container = this,
                scope = scope,
                onNotify = onNotify,
            ).also { it.loadInitialState(initialSettings) }
        notificationManager =
            DesktopNotificationManager(
                soundEnabledProvider = { settingsRepository.getSettings().enableInChatSounds },
            )

        CompanionCapability.ensureCoreRegistered()
        BuiltInPluginRegistry.registerModule(P2pPluginModule)
        BuiltInPluginRegistry.registerModule(NtfyPluginModule)
        BuiltInPluginRegistry.registerModule(GotifyPluginModule)
        BuiltInPluginRegistry.registerModule(ImmichPluginModule)
        dev.zophop.plugin.api.miniapp.MiniAppRegistry.register(dev.zophop.plugin.immich.ImmichMiniAppPlugin)
        val immichEnabled = isDesktopMiniAppPersistedEnabled(dev.zophop.plugin.immich.ImmichMiniAppPlugin.APP_ID, defaultEnabled = true)
        dev.zophop.plugin.api.miniapp.MiniAppRegistry.setEnabled(dev.zophop.plugin.immich.ImmichMiniAppPlugin.APP_ID, immichEnabled)
        initializeDesktopAppointmentsMiniApp()
        initializeDesktopPeriodsMiniApp()

        p2pClient = P2pClient()
        preconditionEvaluator =
            PreconditionEvaluator(
                context = null,
                credentialRepository = credentialRepository,
            )
        workflowEngine =
            WorkflowEngine(
                preconditionEvaluator = preconditionEvaluator,
                credentialRepository = credentialRepository,
                executorFactory =
                    NodeExecutorFactory(
                        credentialRepository = credentialRepository,
                        chatRepository = chatRepository,
                    ),
            )

        callMediaEngine = DesktopCallMediaEngine()
        callCoordinator =
            CallCoordinator(
                transportBridge =
                    object : CallTransportBridge {
                        override suspend fun sendCallSignal(
                            peerId: String,
                            packet: P2pCallSignalPacket,
                        ): Result<String> {
                            if (companionClient.isCompanionMode()) {
                                return companionClient.sendProxiedCallSignal(
                                    callId = packet.callId,
                                    remotePeerId = peerId,
                                    packet = packet,
                                )
                            }
                            val peer =
                                P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId)
                                    ?: return Result.failure(IllegalStateException("Peer '$peerId' not found"))
                            val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                            val payload = CallSignalCodec.encode(packet)
                            val outcome =
                                p2pClient.sendMessage(
                                    P2pMessageSendRequest(
                                        peer = peer,
                                        localIdentity = identity,
                                        topic = P2pConstants.CALL_SIGNAL_TOPIC,
                                        body = payload,
                                        messageId = UUID.randomUUID().toString(),
                                    ),
                                )
                            return if (outcome.isSuccess) {
                                Result.success(outcome.endpointUsed)
                            } else {
                                Result.failure(IllegalStateException(outcome.errorReason.ifBlank { "Call signal failed" }))
                            }
                        }

                        override suspend fun getLocalPeerId(): String =
                            P2pIdentityStore.ensureLocalIdentity(credentialRepository).peerId

                        override suspend fun resolvePeerDisplayName(
                            peerId: String,
                            fallbackName: String,
                        ): String =
                            P2pIdentityStore
                                .findPeerByPeerId(credentialRepository, peerId)
                                ?.let { it.name.ifBlank { it.deviceName } }
                                ?.ifBlank { fallbackName }
                                ?: fallbackName

                        override suspend fun resolveChatIdForPeer(
                            peerId: String,
                            fallbackName: String,
                        ): String = peerChatId(peerId)

                        override suspend fun logCallHistoryEvent(
                            peerId: String,
                            peerName: String,
                            chatId: String,
                            callId: String,
                            isOutgoing: Boolean,
                            mediaType: P2pCallMediaType,
                            outcome: CallEndReason,
                            durationSeconds: Long,
                        ) {
                            val resolvedName = resolvePeerDisplayName(peerId, peerName)
                            val resolvedChatId = chatId.ifBlank { resolveChatIdForPeer(peerId, resolvedName) }
                            val payload =
                                ChatRichPayload(
                                    callId = callId,
                                    callMediaType = mediaType.name,
                                    callOutcome = outcome.name,
                                    callDurationSeconds = durationSeconds,
                                )
                            val summaryText = ChatRichContentFormatter.formatCallPreview(payload)
                            chatRepository.saveMessageIfAbsent(
                                ChatMessageEntity(
                                    id = "call_$callId",
                                    chatId = resolvedChatId,
                                    chatTitle = resolvedName,
                                    sender = if (isOutgoing) "You" else resolvedName,
                                    body = summaryText,
                                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                                    sourceType = "P2P",
                                    direction = if (isOutgoing) ChatDirection.OUTGOING else ChatDirection.INCOMING,
                                    isRead = isOutgoing || outcome != CallEndReason.MISSED,
                                    timestamp = System.currentTimeMillis(),
                                    targetPeerId = peerId,
                                    deliveryStatus = ChatDeliveryStatus.DELIVERED,
                                    messageType = ChatMessageType.CALL,
                                    payloadJson = ChatRichContentCodec.encodePayload(payload),
                                ),
                            )
                        }

                        override fun isRecordAudioPermissionGranted(): Boolean = true

                        override fun isCameraPermissionGranted(): Boolean = true

                        override suspend fun getIceConfig(): CallIceConfig {
                            val s = settingsRepository.getSettings()
                            val credId = s.p2pCallTurnCredentialId.trim()
                            val cred =
                                if (credId.isNotBlank()) {
                                    credentialRepository.getCredentialById(credId)
                                } else {
                                    null
                                }
                            val stunUrls = cred?.dataMap?.get("stunUrls")?.trim().orEmpty()
                            val turnUrl = resolveRelayUrlFromCredential(cred)
                            val turnUsername = cred?.dataMap?.get("username")?.trim().orEmpty()
                            val turnPassword = resolveRelayTokenFromCredential(cred)
                            return IceServerConfigParser.buildIceConfig(
                                enabled = s.p2pCallIceEnabled,
                                stunUrlsRaw = stunUrls,
                                turnUrlRaw = turnUrl,
                                turnUsername = turnUsername,
                                turnPassword = turnPassword,
                                forceRelay = s.p2pCallForceRelay,
                            ).copy(
                                videoQuality =
                                    dev.zophop.feature.calls.domain.CallVideoQualityPreset
                                        .fromKey(s.p2pCallVideoQuality),
                                audioQuality =
                                    dev.zophop.feature.calls.domain.CallAudioQualityPreset
                                        .fromKey(s.p2pCallAudioQuality),
                            )
                        }
                    },
                mediaEngine = callMediaEngine,
                uiNotifier =
                    object : CallUiNotifier {
                        @Volatile
                        private var lastTakenCallId: String = ""

                        override fun onIncomingCallRinging(state: CallSessionState) {
                            notificationManager.notifyIncomingCall(
                                callId = state.callId,
                                callerName = state.peerName,
                                mediaType = state.mediaType.name,
                            )
                        }

                        override fun onOutgoingOrActiveCallUpdated(state: CallSessionState) {
                            if (state.phase != dev.zophop.feature.calls.domain.CallPhase.INCOMING_RINGING) {
                                notificationManager.stopIncomingCallAlert(state.callId)
                                companionClient.clearMirrorCall(state.callId)
                            }
                            if (companionClient.isCompanionMode() &&
                                !state.isOutgoing &&
                                state.callId.isNotBlank() &&
                                state.callId != lastTakenCallId &&
                                (
                                    state.phase == dev.zophop.feature.calls.domain.CallPhase.CONNECTING ||
                                        state.phase == dev.zophop.feature.calls.domain.CallPhase.ACTIVE
                                )
                            ) {
                                lastTakenCallId = state.callId
                                scope.launch {
                                    companionClient.sendCallEvent(
                                        CompanionCallEventPacket(
                                            eventType = CompanionCallEventType.TAKEN_ON_COMPANION,
                                            callId = state.callId,
                                            remotePeerId = state.peerId,
                                            remotePeerName = state.peerName,
                                            mediaType = state.mediaType.name,
                                        ),
                                    )
                                }
                            }
                        }

                        override fun onCallEnded(state: CallSessionState) {
                            notificationManager.stopIncomingCallAlert(state.callId)
                            companionClient.clearMirrorCall(state.callId)
                            val wasDismissedElsewhere =
                                state.statusDetail == dev.zophop.feature.calls.domain.CallCoordinator.DISMISSED_ELSEWHERE_DETAIL
                            if (lastTakenCallId == state.callId) {
                                lastTakenCallId = ""
                            }
                            if (companionClient.isCompanionMode() && state.callId.isNotBlank() && !wasDismissedElsewhere) {
                                scope.launch {
                                    companionClient.sendCallEvent(
                                        CompanionCallEventPacket(
                                            eventType = CompanionCallEventType.CALL_ENDED,
                                            callId = state.callId,
                                            remotePeerId = state.peerId,
                                            remotePeerName = state.peerName,
                                            mediaType = state.mediaType.name,
                                            outcome = state.endReason?.name.orEmpty(),
                                        ),
                                    )
                                }
                            }
                        }

                        override fun openCallScreen() {
                            // Handled by Desktop UI
                        }
                    },
            )

        notificationManager.openChatHandler = { chatId ->
            if (chatId.isNotBlank()) {
                _pendingOpenChatId.value = chatId
            }
        }
        notificationManager.replyHandler = { chatId, replyText ->
            val peerId = if (chatId.startsWith("p2p:")) chatId.removePrefix("p2p:").trim() else ""
            if (peerId.isNotBlank() && replyText.isNotBlank()) {
                scope.launch {
                    val peer =
                        P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId)
                            ?: companionClient.syncedPeers.value
                                .firstOrNull { it.peerId.equals(peerId, ignoreCase = true) }
                                ?.let { sp ->
                                    P2pPeerConfig(
                                        peerId = sp.peerId,
                                        name = sp.name.ifBlank { sp.deviceName },
                                        deviceName = sp.deviceName,
                                        username = sp.username,
                                        primaryEndpoint = sp.primaryEndpoint,
                                        fallbackEndpoint = sp.fallbackEndpoint,
                                    )
                                }
                    if (peer != null) {
                        sendChatMessage(peer = peer, body = replyText)
                    }
                }
            }
        }
        notificationManager.customActionHandler = { chatId, actionId, _ ->
            when (actionId) {
                DesktopNotificationManager.ACTION_MARK_READ ->
                    if (chatId.isNotBlank()) {
                        scope.launch { markChatAsReadWithSync(chatId) }
                    }
                DesktopNotificationManager.ACTION_ANSWER -> {
                    notificationManager.stopIncomingCallAlert()
                    notificationManager.activateWindowHandler()
                    callCoordinator.acceptIncomingCall()
                }
                DesktopNotificationManager.ACTION_DECLINE -> {
                    notificationManager.stopIncomingCallAlert()
                    val mirrored = companionClient.activeMirrorCall.value
                    if (callCoordinator.sessionState.value.phase == dev.zophop.feature.calls.domain.CallPhase.INCOMING_RINGING) {
                        callCoordinator.rejectIncomingCall()
                    } else if (mirrored != null) {
                        companionClient.clearMirrorCall(mirrored.callId)
                        scope.launch {
                            companionClient.sendCallEvent(
                                mirrored.copy(eventType = CompanionCallEventType.DECLINED_ON_COMPANION),
                            )
                        }
                    }
                }
            }
        }

        p2pServer =
            P2pTlsServer(
                credentialRepository = credentialRepository,
                onMessageReceived = ::handleInboundP2pMessage,
                onReceiptReceived = { senderPeerId, messageIds, status ->
                    when {
                        status.equals("READ", ignoreCase = true) -> {
                            val eligibleIds =
                                messageIds.filter { id ->
                                    val msg = chatRepository.getMessageById(id) ?: return@filter false
                                    ChatTransferState.isMediaTransferComplete(msg)
                                }
                            if (eligibleIds.isEmpty()) 0 else chatRepository.markMessagesAsReadReceipt(eligibleIds)
                        }
                        status.equals("DELIVERED", ignoreCase = true) -> {
                            val eligibleIds =
                                messageIds.filter { id ->
                                    val msg = chatRepository.getMessageById(id) ?: return@filter false
                                    msg.direction == ChatDirection.OUTGOING &&
                                        msg.deliveryStatus != ChatDeliveryStatus.READ
                                }
                            if (eligibleIds.isEmpty()) {
                                0
                            } else {
                                chatRepository.markPeerMessagesDelivered(senderPeerId, eligibleIds)
                            }
                        }
                        else -> 0
                    }
                },
                pairingValidator = ::validatePairingToken,
                onPeerPaired = { peer ->
                    P2pIdentityStore.upsertPeer(credentialRepository, peer)
                    onNotify("Device Paired", "Paired with ${peer.name.ifBlank { peer.deviceName }.ifBlank { peer.peerId }}")
                },
                onPairProfileImageSave = { peerId, avatarB64, coverB64 ->
                    val existing = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId)
                    val savedAvatar =
                        if (avatarB64.isNotBlank()) {
                            resolveInboundProfileImagePath(
                                peerId = peerId,
                                existingPath = existing?.avatarUri.orEmpty(),
                                encodedBase64 = avatarB64,
                                maxBytes = DesktopProfileImageStore.MAX_REMOTE_AVATAR_BYTES,
                                isCover = false,
                            )
                        } else {
                            ""
                        }
                    val savedCover =
                        if (coverB64.isNotBlank()) {
                            resolveInboundProfileImagePath(
                                peerId = peerId,
                                existingPath = existing?.coverUri.orEmpty(),
                                encodedBase64 = coverB64,
                                maxBytes = DesktopProfileImageStore.MAX_REMOTE_COVER_BYTES,
                                isCover = true,
                            )
                        } else {
                            ""
                        }
                    savedAvatar to savedCover
                },
                onBuildLocalPairProfile = { identity -> buildProfileSyncPayload(identity) },
                onCompanionPairRequest = { req, finalSharedSecret, normalizedPin, primaryEndpoint, fallbackEndpoint, _ ->
                    val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                    val localPairProfile = buildProfileSyncPayload(identity)
                    val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(identity.listenPort)
                    val primaryPeer =
                        P2pPeerConfig(
                            credentialId = "",
                            name = req.senderDeviceName.ifBlank { req.senderPeerId },
                            peerId = req.senderPeerId,
                            deviceName = req.senderDeviceName,
                            username = req.senderUsername,
                            primaryEndpoint = primaryEndpoint,
                            fallbackEndpoint = fallbackEndpoint,
                            pinSha256 = normalizedPin,
                            sharedSecret = finalSharedSecret,
                            keyVersion = req.keyVersion,
                            lastSeenAt = System.currentTimeMillis(),
                            remoteProfileUpdatedAt = req.senderProfileUpdatedAt,
                            syncedLocalProfileUpdatedAt = localPairProfile.profileUpdatedAt,
                        )
                    pendingInboundCompanionTransition =
                        PendingCompanionTransition(
                            primaryPeer = primaryPeer,
                            localIdentity = identity,
                            sasCode = "",
                            avatarBase64 = req.senderAvatarBase64,
                            coverBase64 = req.senderCoverBase64,
                        )
                    P2pPairResponse(
                        status = "PENDING_APPROVAL",
                        peerId = identity.peerId,
                        deviceName = identity.deviceName,
                        pinSha256 = identity.pinSha256,
                        vpnEndpoint = localEndpoints.vpnEndpoint,
                        lanEndpoint = localEndpoints.lanEndpoint,
                        keyVersion = identity.keyVersion,
                        sharedSecretRotated = req.proposedSharedSecret.isNotBlank(),
                        username = identity.username,
                        profileUpdatedAt = localPairProfile.profileUpdatedAt,
                        avatarBase64 = localPairProfile.avatarBase64,
                        coverBase64 = localPairProfile.coverBase64,
                        role = P2pConstants.PAIRING_ROLE_COMPANION,
                        platform = DesktopCompanionClient.detectDesktopPlatform(),
                        approvalRequired = false,
                        capabilities = CompanionCapability.DEFAULT_CAPABILITIES.toList(),
                    )
                },
            )
        mdnsManager = DesktopMdnsManager()
        locationManager = DesktopLocationManager(container = this, scope = scope)
        relayClient =
            P2pRelayClient(
                onInboundEnvelope = { envelope ->
                    val senderPeer = P2pIdentityStore.findPeerByPeerId(credentialRepository, envelope.senderPeerId)
                    val bodyText =
                        if (envelope.isEncrypted && senderPeer != null) {
                            P2pCrypto.decryptE2eePayload(
                                encrypted = envelope.encryptedBody,
                                primarySecret = senderPeer.sharedSecret,
                                previousSecret = senderPeer.previousSharedSecret,
                            ) ?: envelope.body
                        } else {
                            envelope.body
                        }
                    handleInboundP2pMessage(
                        P2pInboundMessage(
                            messageId = envelope.messageId,
                            peerId = envelope.senderPeerId,
                            peerName = envelope.senderDeviceName,
                            peerIp = "relay",
                            vpnInterface = "",
                            topic = envelope.topic,
                            body = bodyText,
                            timestamp = envelope.timestamp,
                            keyVersion = envelope.keyVersion,
                            credentialId = senderPeer?.credentialId.orEmpty(),
                            viaWebSocket = true,
                        ),
                    )
                    true
                },
            )
    }

    fun start() {
        scope.launch {
            val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            _localIdentity.value = identity
            val settings = settingsRepository.getSettings()
            if (settings.p2pServerEnabled) {
                try {
                    val port = p2pServer.start(identity, settings.p2pListenPort)
                    _serverPort.value = port
                    registerMdnsForIdentity(identity, port)
                } catch (_: java.io.IOException) {
                    _serverPort.value = 0
                    registerMdnsForIdentity(identity, 0)
                }
            } else {
                _serverPort.value = 0
                registerMdnsForIdentity(identity, 0)
            }
            configureRelayFromSettings()
            if (companionClient.isCompanionMode() &&
                companionClient.state.value.status != CompanionConnectionStatus.PAIRING_PENDING_APPROVAL
            ) {
                companionClient.startAutoSyncMonitor()
                companionClient.sendPresencePing()
                companionClient.requestInitialOrCatchUpSync(force = true)
            } else if (!companionClient.isCompanionMode()) {
                syncPendingEdits()
            }
            DesktopCloudBackupScheduler.start(this@DesktopAppContainer)
            DesktopStorageCleanupScheduler.start(this@DesktopAppContainer)
        }
    }

    fun configureRelayFromSettings() {
        val settings = settingsRepository.getSettings()
        val peerId = _localIdentity.value?.peerId.orEmpty()
        val credId = settings.p2pRelayCredentialId.trim()
        if (credId.isBlank()) {
            relayClient.configure(
                enabled = false,
                rawUrl = "",
                authToken = "",
                localPeerId = peerId,
            )
            return
        }
        scope.launch(Dispatchers.IO) {
            val latest = settingsRepository.getSettings()
            val latestPeerId = _localIdentity.value?.peerId.orEmpty().ifBlank { peerId }
            val latestCredId = latest.p2pRelayCredentialId.trim()
            val cred =
                if (latestCredId.isNotBlank()) {
                    credentialRepository.getCredentialById(latestCredId)
                } else {
                    null
                }
            val resolvedUrl = resolveRelayUrlFromCredential(cred)
            val resolvedToken = resolveRelayTokenFromCredential(cred)
            relayClient.configure(
                enabled = latest.p2pRelayEnabled && resolvedUrl.isNotBlank(),
                rawUrl = resolvedUrl,
                authToken = resolvedToken,
                localPeerId = latestPeerId,
            )
        }
    }

    suspend fun pingPeer(peer: P2pPeerConfig): Result<Pair<String, Long>> {
        val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        return p2pClient.pingPeer(peer, identity).map { (health, latencyMs) ->
            "${health.deviceName} (${health.status})" to latencyMs
        }
    }

    private val _pendingOpenChatId = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    val pendingOpenChatId: kotlinx.coroutines.flow.StateFlow<String?> = _pendingOpenChatId

    fun consumePendingOpenChatId() {
        _pendingOpenChatId.value = null
    }

    lateinit var appointmentsRepository: dev.zophop.plugin.appointments.AppointmentRepository
        private set

    private fun isDesktopMiniAppPersistedEnabled(
        appId: String,
        defaultEnabled: Boolean,
    ): Boolean =
        runCatching {
            val prefs = java.util.prefs.Preferences.userRoot().node("dev/zophop/miniapps")
            val key = if (appId == dev.zophop.plugin.periods.PeriodsMiniAppPlugin.APP_ID) "periods_enabled" else "${appId}_enabled"
            prefs.getBoolean(key, defaultEnabled)
        }.getOrDefault(defaultEnabled)

    fun setDesktopMiniAppEnabled(
        appId: String,
        enabled: Boolean,
    ) {
        if (appId == dev.zophop.plugin.periods.PeriodsMiniAppPlugin.APP_ID) {
            setDesktopPeriodsEnabled(enabled)
            return
        }
        dev.zophop.plugin.api.miniapp.MiniAppRegistry.setEnabled(appId, enabled)
        runCatching {
            val prefs = java.util.prefs.Preferences.userRoot().node("dev/zophop/miniapps")
            prefs.putBoolean("${appId}_enabled", enabled)
            prefs.flush()
        }
    }

    private fun initializeDesktopAppointmentsMiniApp() {
        val storageRepo = dev.zophop.data.MiniAppStorageRepository(database.miniAppStorageDao())
        val storage =
            dev.zophop.desktop.appointments.DesktopMiniAppStorageAdapter(
                appId = dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin.APP_ID,
                repository = storageRepo,
            )
        val appointmentRepo = dev.zophop.plugin.appointments.AppointmentRepository(storage = storage)
        appointmentsRepository = appointmentRepo
        val scheduler =
            dev.zophop.desktop.appointments.DesktopAppointmentReminderScheduler(
                notificationManager = notificationManager,
                onReminderFired = { id ->
                    scope.launch(Dispatchers.IO) { appointmentRepo.markReminderFired(id) }
                },
            )
        appointmentRepo.reminderHook =
            object : dev.zophop.plugin.appointments.AppointmentReminderHook {
                override fun onSchedule(record: dev.zophop.plugin.appointments.AppointmentRecord) {
                    scheduler.schedule(record)
                }

                override fun onCancel(appointmentId: String) {
                    scheduler.cancel(appointmentId)
                }
            }
        appointmentRepo.syncHook =
            object : dev.zophop.plugin.appointments.AppointmentSyncHook {
                override suspend fun onSendEnvelope(
                    peerId: String,
                    envelopeJson: String,
                ): Boolean {
                    val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return false
                    val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                    val wireBody =
                        dev.zophop.data.ChatRichContentCodec.encodeMiniAppEnvelopeWireBody(
                            appId = dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin.APP_ID,
                            payloadJson = envelopeJson,
                        )
                    return p2pClient
                        .sendMessage(
                            P2pMessageSendRequest(
                                peer = peer,
                                localIdentity = identity,
                                topic = dev.zophop.data.ChatRichLimits.MINI_APP_ENVELOPE_TOPIC,
                                body = wireBody,
                                messageId = "mini_${java.util.UUID.randomUUID()}",
                            ),
                        ).isSuccess
                }

                override suspend fun onUpdateCardMessage(
                    messageId: String,
                    cardPayload: dev.zophop.plugin.appointments.AppointmentCardPayload,
                ) {
                    val chatDao = database.chatDao()
                    val existing = chatDao.getMessageById(messageId) ?: return
                    val parsed = dev.zophop.data.ChatRichContentCodec.parsePayload(existing.payloadJson) ?: return
                    val updatedPayloadJson =
                        dev.zophop.data.ChatRichContentCodec.encodePayload(
                            parsed.copy(
                                miniAppPayloadJson = dev.zophop.domain.model.AppJson.encodeToString(cardPayload),
                            ),
                        )
                    chatDao.updatePayloadJson(messageId, updatedPayloadJson)
                }
            }
        val previousActionHandler = notificationManager.customActionHandler
        notificationManager.customActionHandler = { chatId, actionId, replyText ->
            when {
                actionId.startsWith(
                    dev.zophop.desktop.appointments.DesktopAppointmentReminderScheduler.ACTION_MARK_DONE_PREFIX,
                ) -> {
                    val id =
                        actionId.removePrefix(
                            dev.zophop.desktop.appointments.DesktopAppointmentReminderScheduler.ACTION_MARK_DONE_PREFIX,
                        )
                    scope.launch(Dispatchers.IO) { appointmentRepo.completeOccurrence(id) }
                }
                actionId.startsWith(
                    dev.zophop.desktop.appointments.DesktopAppointmentReminderScheduler.ACTION_SNOOZE_10M_PREFIX,
                ) -> {
                    val id =
                        actionId.removePrefix(
                            dev.zophop.desktop.appointments.DesktopAppointmentReminderScheduler.ACTION_SNOOZE_10M_PREFIX,
                        )
                    scope.launch(Dispatchers.IO) {
                        appointmentRepo.snooze(id, System.currentTimeMillis() + 10L * 60_000L)
                    }
                }
                else -> previousActionHandler?.invoke(chatId, actionId, replyText)
            }
        }
        dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin.activeRepository = appointmentRepo
        dev.zophop.plugin.api.miniapp.MiniAppRegistry.register(
            dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin,
        )
        val appointmentsEnabled =
            isDesktopMiniAppPersistedEnabled(
                dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin.APP_ID,
                defaultEnabled = true,
            )
        dev.zophop.plugin.api.miniapp.MiniAppRegistry.setEnabled(
            dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin.APP_ID,
            appointmentsEnabled,
        )
        dev.zophop.core.ui.miniapp.MiniAppUiRegistry.registerCardRenderer(
            dev.zophop.desktop.appointments.DesktopAppointmentCardRenderer(
                repository = appointmentRepo,
                companionStateFlow = companionClient.state,
            ),
        )
        scope.launch(Dispatchers.IO) {
            runCatching {
                appointmentRepo.getPendingReminders().forEach { scheduler.schedule(it) }
            }
            runCatching {
                appointmentRepo.flushPendingSync()
            }
        }
    }

    lateinit var periodsRepository: dev.zophop.plugin.periods.PeriodRepository
        private set

    fun setDesktopPeriodsEnabled(enabled: Boolean) {
        dev.zophop.plugin.api.miniapp.MiniAppRegistry.setEnabled(
            dev.zophop.plugin.periods.PeriodsMiniAppPlugin.APP_ID,
            enabled,
        )
        runCatching {
            val prefs = java.util.prefs.Preferences.userRoot().node("dev/zophop/miniapps")
            prefs.putBoolean("periods_enabled", enabled)
            prefs.flush()
        }
        if (!enabled) {
            desktopPeriodsScheduler?.cancelAll()
        } else {
            scope.launch(Dispatchers.IO) {
                periodsRepository.hydrateIfNeeded()
                periodsRepository.rescheduleReminders()
            }
        }
    }

    private var desktopPeriodsScheduler: dev.zophop.desktop.periods.DesktopPeriodReminderScheduler? = null

    private fun initializeDesktopPeriodsMiniApp() {
        val storageRepo = dev.zophop.data.MiniAppStorageRepository(database.miniAppStorageDao())
        val storage =
            dev.zophop.desktop.appointments.DesktopMiniAppStorageAdapter(
                appId = dev.zophop.plugin.periods.PeriodsMiniAppPlugin.APP_ID,
                repository = storageRepo,
            )
        val periodRepo = dev.zophop.plugin.periods.PeriodRepository(storage = storage)
        periodsRepository = periodRepo
        val scheduler = dev.zophop.desktop.periods.DesktopPeriodReminderScheduler(notificationManager)
        desktopPeriodsScheduler = scheduler
        periodRepo.isEnabledProvider = {
            dev.zophop.plugin.api.miniapp.MiniAppRegistry.isEnabled(
                dev.zophop.plugin.periods.PeriodsMiniAppPlugin.APP_ID,
            )
        }
        periodRepo.reminderHook =
            object : dev.zophop.plugin.periods.PeriodReminderHook {
                override fun onScheduleNextPeriod(triggerAtMs: Long, daysBefore: Int, discreet: Boolean) {
                    scheduler.scheduleNextPeriod(triggerAtMs, daysBefore, discreet)
                }

                override fun onScheduleLateCheckIn(triggerAtMs: Long, discreet: Boolean) {
                    scheduler.scheduleLateCheckIn(triggerAtMs, discreet)
                }

                override fun onScheduleOvulation(triggerAtMs: Long, discreet: Boolean) {
                    scheduler.scheduleOvulation(triggerAtMs, discreet)
                }

                override fun onScheduleDailyLog(hour: Int, minute: Int, discreet: Boolean) {
                    scheduler.scheduleDailyLog(hour, minute, discreet)
                }

                override fun onCancelAll() {
                    scheduler.cancelAll()
                }
            }
        periodRepo.syncHook =
            object : dev.zophop.plugin.periods.PeriodSyncHook {
                override suspend fun onSendEnvelope(
                    peerId: String,
                    envelopeJson: String,
                ): Boolean {
                    val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return false
                    val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                    val wireBody =
                        dev.zophop.data.ChatRichContentCodec.encodeMiniAppEnvelopeWireBody(
                            appId = dev.zophop.plugin.periods.PeriodsMiniAppPlugin.APP_ID,
                            payloadJson = envelopeJson,
                        )
                    return p2pClient
                        .sendMessage(
                            P2pMessageSendRequest(
                                peer = peer,
                                localIdentity = identity,
                                topic = dev.zophop.data.ChatRichLimits.MINI_APP_ENVELOPE_TOPIC,
                                body = wireBody,
                                messageId = "mini_${java.util.UUID.randomUUID()}",
                            ),
                        ).isSuccess
                }
            }
        dev.zophop.plugin.periods.PeriodsMiniAppPlugin.activeRepository = periodRepo
        dev.zophop.plugin.api.miniapp.MiniAppRegistry.register(
            dev.zophop.plugin.periods.PeriodsMiniAppPlugin,
        )
        // Disabled by default until explicitly enabled in Desktop UI
        val enabled =
            runCatching {
                java.util.prefs.Preferences.userRoot().node("dev/zophop/miniapps").getBoolean("periods_enabled", false)
            }.getOrDefault(false)
        dev.zophop.plugin.api.miniapp.MiniAppRegistry.setEnabled(
            dev.zophop.plugin.periods.PeriodsMiniAppPlugin.APP_ID,
            enabled,
        )
        dev.zophop.core.ui.miniapp.MiniAppUiRegistry.registerCardRenderer(
            dev.zophop.desktop.periods.DesktopPeriodCardRenderer(),
        )
        if (enabled) {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    periodRepo.hydrateIfNeeded()
                    periodRepo.rescheduleReminders()
                }
            }
        }
    }

    private fun stopResources() {
        companionClient.stopAutoSyncMonitor()
        notificationManager.shutdown()
        runCatching { locationManager.shutdown() }
        runCatching { mdnsManager.stop() }
        runCatching { relayClient.disconnect() }
        runCatching { p2pServer.stop() }
        runCatching { callMediaEngine.release() }
        runCatching { database.close() }
    }

    fun shutdownAndAwait() {
        if (!isShutdownStarted.compareAndSet(false, true)) return
        stopResources()
        scope.cancel()
    }

    fun shutdown() {
        if (!isShutdownStarted.compareAndSet(false, true)) return
        scope.launch {
            stopResources()
            scope.cancel()
        }
    }
}
