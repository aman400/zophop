package dev.zophop.desktop

import dev.zophop.data.AppDatabase
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMarkdownParser
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import dev.zophop.data.DecodedChatWire
import dev.zophop.data.EncryptedSettingsRepository
import dev.zophop.data.JvmSettingsStorage
import dev.zophop.data.PreconditionRepository
import dev.zophop.data.RoomChatRepository
import dev.zophop.data.RoomCredentialRepository
import dev.zophop.data.RoomPreconditionRepository
import dev.zophop.data.RoomWorkflowRepository
import dev.zophop.data.WorkflowExecutionLogEntity
import dev.zophop.data.WorkflowRepository
import dev.zophop.data.createJvmAppDatabase
import dev.zophop.domain.engine.NodeExecutorFactory
import dev.zophop.domain.engine.PreconditionEvaluator
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.engine.WorkflowExecutionResult
import dev.zophop.domain.engine.plugin.BuiltInPluginRegistry
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.Workflow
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
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.gotify.GotifyPluginModule
import dev.zophop.plugin.immich.ImmichPluginModule
import dev.zophop.plugin.ntfy.NtfyPluginModule
import dev.zophop.plugin.p2p.ActivePairingValidationResult
import dev.zophop.plugin.p2p.CompanionCallEventPacket
import dev.zophop.plugin.p2p.CompanionCallEventType
import dev.zophop.plugin.p2p.CompanionCapability
import dev.zophop.plugin.p2p.CompanionCommandPacket
import dev.zophop.plugin.p2p.CompanionCommandType
import dev.zophop.plugin.p2p.CompanionPairConfirmPacket
import dev.zophop.plugin.p2p.CompanionTopicHelper
import dev.zophop.plugin.p2p.P2pClient
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pCrypto
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pMessageSendRequest
import dev.zophop.plugin.p2p.P2pNetworkUtils
import dev.zophop.plugin.p2p.P2pPairResponse
import dev.zophop.plugin.p2p.P2pPairingPayload
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pPluginModule
import dev.zophop.plugin.p2p.P2pProfileSyncPayload
import dev.zophop.plugin.p2p.P2pRelayClient
import dev.zophop.plugin.p2p.P2pTlsServer
import dev.zophop.plugin.p2p.P2pTypingSignalPayload
import dev.zophop.ui.chats.peerChatId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Call
import java.io.File
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.milliseconds

private const val TYPING_STATE_TTL_MS = 4000L
private const val TYPING_SIGNAL_TIMEOUT_SECONDS = 4L
private const val MAX_RELAY_CHUNKED_COMPANION_BYTES = 16L * 1024L * 1024L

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

internal fun resolveDesktopMediaTargetFile(
    mediaDir: File,
    mediaId: String,
    preferredFileName: String = "",
): File {
    val safeId = mediaId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
    val safeExt = preferredFileName.substringAfterLast('.', "").replace(Regex("[^a-zA-Z0-9]"), "").take(8)
    return File(mediaDir, if (safeExt.isNotBlank()) "$safeId.$safeExt" else safeId)
}

private val TypingJson = Json { ignoreUnknownKeys = true }

class DesktopAppContainer(
    private val appDir: File = File(System.getProperty("user.home"), ".zophop"),
    private val onNotify: (title: String, body: String) -> Unit = { _, _ -> },
    val onRequestStorageReload: (
        (wipeAllCompanion: Boolean, pendingCompanion: PendingCompanionTransition?) -> Unit
    )? = null,
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isShutdownStarted = AtomicBoolean(false)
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

    private val _serverPort = MutableStateFlow(0)
    val serverPort: StateFlow<Int> = _serverPort.asStateFlow()

    private val remoteTypingMap = ConcurrentHashMap<String, Long>()
    private val typingExpiryJobs = ConcurrentHashMap<String, Job>()
    private val _remoteTypingState = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val remoteTypingState: StateFlow<Map<String, Boolean>> = _remoteTypingState.asStateFlow()

    private class ActiveBlobDownload(
        val callRef: AtomicReference<Call?> = AtomicReference(null),
        @Volatile var job: Job? = null,
        @Volatile var pauseRequested: Boolean = false,
        @Volatile var cancelRequested: Boolean = false,
    )

    private val activeBlobDownloads = ConcurrentHashMap<String, ActiveBlobDownload>()

    @Volatile
    private var activePairingSession: PairingSession? = null

    @Volatile
    private var pendingInboundCompanionTransition: PendingCompanionTransition? = null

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

        BuiltInPluginRegistry.registerModule(P2pPluginModule)
        BuiltInPluginRegistry.registerModule(NtfyPluginModule)
        BuiltInPluginRegistry.registerModule(GotifyPluginModule)
        BuiltInPluginRegistry.registerModule(ImmichPluginModule)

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

        p2pServer =
            P2pTlsServer(
                credentialRepository = credentialRepository,
                onMessageReceived = ::handleInboundP2pMessage,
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
            val hasPeers = P2pIdentityStore.getAllPeers(credentialRepository).isNotEmpty()
            if (settings.p2pServerEnabled || hasPeers) {
                val port = p2pServer.start(identity, settings.p2pListenPort)
                _serverPort.value = port
                registerMdnsForIdentity(identity, port)
            } else {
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

    private fun updateTypingState(
        peerId: String,
        isTyping: Boolean,
    ) {
        val now = System.currentTimeMillis()
        typingExpiryJobs.remove(peerId)?.cancel()
        if (isTyping) {
            remoteTypingMap[peerId] = now + TYPING_STATE_TTL_MS
            typingExpiryJobs[peerId] =
                scope.launch {
                    delay(TYPING_STATE_TTL_MS.milliseconds)
                    val expireAt = remoteTypingMap[peerId]
                    if (expireAt != null && System.currentTimeMillis() >= expireAt) {
                        remoteTypingMap.remove(peerId)
                        publishActiveTypingMap(System.currentTimeMillis())
                    }
                    typingExpiryJobs.remove(peerId)
                }
        } else {
            remoteTypingMap.remove(peerId)
        }
        publishActiveTypingMap(now)
    }

    private fun publishActiveTypingMap(now: Long) {
        _remoteTypingState.value =
            remoteTypingMap.entries
                .filter { it.value > now }
                .associate { it.key to true }
    }

    suspend fun sendTypingSignal(
        peer: P2pPeerConfig,
        chatId: String,
        isTyping: Boolean,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (companionClient.isCompanionMode()) {
                return@withContext companionClient.sendCommand(
                    CompanionCommandPacket(
                        commandType = CompanionCommandType.SET_TYPING,
                        chatId = chatId,
                        targetPeerId = peer.peerId,
                        isTyping = isTyping,
                    ),
                )
            }
            val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            val json = TypingJson.encodeToString(P2pTypingSignalPayload(chatId = chatId, isTyping = isTyping))
            val outcome =
                p2pClient.sendMessage(
                    P2pMessageSendRequest(
                        peer = peer,
                        localIdentity = identity,
                        topic = P2pConstants.TYPING_SIGNAL_TOPIC,
                        body = json,
                        messageId = UUID.randomUUID().toString(),
                        requireVpn = false,
                        timeoutSeconds = TYPING_SIGNAL_TIMEOUT_SECONDS,
                    ),
                )
            if (outcome.isSuccess) {
                Result.success(Unit)
            } else {
                Result.failure(IllegalStateException(outcome.errorReason.ifBlank { "Failed to send typing signal" }))
            }
        }

    fun mediaTargetFile(
        mediaId: String,
        preferredFileName: String = "",
    ): File = resolveDesktopMediaTargetFile(mediaDir, mediaId, preferredFileName)

    fun resolveMediaFile(
        mediaId: String,
        preferredFileName: String = "",
    ): File? {
        if (mediaId.isBlank()) return null
        val safeId = mediaId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val candidates =
            buildList {
                if (preferredFileName.isNotBlank()) {
                    add(mediaTargetFile(mediaId, preferredFileName))
                }
                add(File(mediaDir, safeId))
            }
        candidates.firstOrNull { it.exists() && it.isFile }?.let { return it }
        return mediaDir.listFiles()?.firstOrNull { it.isFile && (it.name == safeId || it.name.startsWith("$safeId.")) }
    }

    fun saveMediaBytes(
        mediaId: String,
        fileName: String,
        bytes: ByteArray,
    ): File {
        mediaDir.mkdirs()
        val outFile = mediaTargetFile(mediaId, fileName)
        outFile.writeBytes(bytes)
        return outFile
    }

    private suspend fun handleInboundP2pMessage(msg: P2pInboundMessage): Int {
        if (msg.topic.equals(P2pConstants.COMPANION_PAIR_CONFIRM_TOPIC, ignoreCase = true)) {
            val staged = pendingInboundCompanionTransition
            if (staged != null && staged.primaryPeer.peerId.equals(msg.peerId, ignoreCase = true)) {
                pendingInboundCompanionTransition = null
                val confirm = runCatching { AppJson.decodeFromString<CompanionPairConfirmPacket>(msg.body) }.getOrNull()
                if (confirm != null && confirm.status.equals("APPROVED", ignoreCase = true)) {
                    val approvedTransition =
                        staged.copy(
                            approvedEpochId = confirm.epochId,
                            approvedCapabilities = confirm.capabilities.toSet().ifEmpty { CompanionCapability.DEFAULT_CAPABILITIES },
                        )
                    companionClient.sendUnlinkBestEffort(excludingPeerId = approvedTransition.primaryPeer.peerId)
                    val reloadCallback = onRequestStorageReload
                    if (reloadCallback != null) {
                        val currentSettings = settingsRepository.getSettings()
                        settingsRepository.saveSettings(
                            DesktopCompanionClient.companionPendingSettings(
                                settings = currentSettings,
                                primaryPeerId = approvedTransition.primaryPeer.peerId,
                                primaryDeviceName =
                                    approvedTransition.primaryPeer.name.ifBlank { approvedTransition.primaryPeer.deviceName },
                            ),
                        )
                        reloadCallback(true, approvedTransition)
                        return 1
                    } else {
                        runCatching {
                            DesktopCompanionClient.seedCompanionStorage(
                                appDirRoot = appDirRoot,
                                localIdentity = approvedTransition.localIdentity,
                                primaryPeer = approvedTransition.primaryPeer,
                                avatarBase64 = approvedTransition.avatarBase64,
                                coverBase64 = approvedTransition.coverBase64,
                            )
                        }
                        companionClient.restoreApprovedState(
                            primaryPeerId = approvedTransition.primaryPeer.peerId,
                            primaryDeviceName =
                                approvedTransition.primaryPeer.name.ifBlank { approvedTransition.primaryPeer.deviceName },
                            epochId = approvedTransition.approvedEpochId,
                            capabilities = approvedTransition.approvedCapabilities,
                        )
                        onNotify(
                            "Companion Linked",
                            "Syncing with ${approvedTransition.primaryPeer.name.ifBlank { approvedTransition.primaryPeer.deviceName }}...",
                        )
                        companionClient.startAutoSyncMonitor()
                        scope.launch { companionClient.requestInitialOrCatchUpSync(force = true) }
                        return 1
                    }
                }
            }
        }
        if (CompanionTopicHelper.isCompanionTopic(msg.topic)) {
            return companionClient.handleInboundCompanionMessage(msg)
        }
        if (msg.topic == P2pConstants.CALL_SIGNAL_TOPIC) {
            val packet = CallSignalCodec.decode(msg.body)
            if (packet != null) {
                callCoordinator.onInboundSignal(
                    senderPeerId = msg.peerId,
                    senderName = msg.peerName.ifBlank { msg.peerId.take(8) },
                    envelopeTimestamp = msg.timestamp,
                    packet = packet,
                )
            }
            return 1
        }
        if (msg.topic.equals(P2pConstants.TYPING_SIGNAL_TOPIC, ignoreCase = true)) {
            val typingPayload = runCatching { TypingJson.decodeFromString<P2pTypingSignalPayload>(msg.body) }.getOrNull()
            val isTyping = typingPayload?.isTyping ?: true
            updateTypingState(msg.peerId, isTyping)
            return 0
        }
        if (msg.topic.equals(P2pConstants.PROFILE_SYNC_TOPIC, ignoreCase = true)) {
            handleInboundProfileSync(msg)
            return 0
        }
        if (locationManager.isLiveLocationTopic(msg.topic)) {
            locationManager.handleInboundLocationSignal(msg.peerId, msg.topic, msg.body)
            return 0
        }

        val decoded = ChatRichContentCodec.decodeWireBody(msg.body)
        return when (decoded) {
            is DecodedChatWire.Invalid -> 0
            is DecodedChatWire.Reaction -> {
                val target = chatRepository.getMessageById(decoded.targetMessageId)
                if (target != null) {
                    chatRepository.upsertReactionIfNewer(
                        ChatReactionEntity(
                            messageId = decoded.targetMessageId,
                            chatId = target.chatId,
                            reactorPeerId = msg.peerId,
                            reactorName = msg.peerName.ifBlank { msg.peerId.take(8) },
                            emoji = decoded.emoji,
                            isRemoved = decoded.removed,
                            updatedAt = decoded.updatedAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                            lastEventId = msg.messageId.ifBlank { UUID.randomUUID().toString() },
                            targetPeerId = msg.peerId,
                        ),
                    )
                }
                0
            }
            is DecodedChatWire.Delete -> {
                val target = chatRepository.getMessageById(decoded.targetMessageId)
                if (target != null && target.direction == ChatDirection.INCOMING) {
                    chatRepository.markMessageDeleted(
                        messageId = decoded.targetMessageId,
                        deletedAt = decoded.deletedAt.takeIf { it > 0L } ?: System.currentTimeMillis(),
                        deletedBy = msg.peerId,
                        pendingDeleteSync = false,
                    )
                }
                0
            }
            is DecodedChatWire.Edit -> {
                val target = chatRepository.getMessageById(decoded.targetMessageId)
                val peerMatches =
                    target != null &&
                        (target.targetPeerId.isBlank() || target.targetPeerId.equals(msg.peerId, ignoreCase = true))
                val allowByDirection =
                    target != null &&
                        (
                            target.direction == ChatDirection.INCOMING ||
                                ChatMarkdownParser.isChecklistOnlyToggle(target.body, decoded.newBody)
                        )
                if (target != null &&
                    peerMatches &&
                    allowByDirection &&
                    !target.isDeleted &&
                    target.messageType.equals(ChatMessageType.TEXT, ignoreCase = true)
                ) {
                    val editedAt = decoded.editedAt.takeIf { it > 0L } ?: System.currentTimeMillis()
                    if (!target.isEdited || editedAt >= target.editedAt) {
                        chatRepository.markMessageEdited(
                            messageId = decoded.targetMessageId,
                            newBody = decoded.newBody,
                            editedAt = editedAt,
                            pendingEditSync = false,
                        )
                    }
                }
                0
            }
            is DecodedChatWire.Message -> {
                if (msg.topic.equals(ChatRichLimits.REACTION_TOPIC, ignoreCase = true) ||
                    msg.topic.equals(ChatRichLimits.DELETE_TOPIC, ignoreCase = true) ||
                    msg.topic.equals(ChatRichLimits.EDIT_TOPIC, ignoreCase = true)
                ) {
                    return 0
                }
                updateTypingState(msg.peerId, false)
                val payload = decoded.payload
                if (payload != null && decoded.mediaBytes != null && decoded.mediaBytes!!.isNotEmpty() && payload.mediaId.isNotBlank()) {
                    runCatching { saveMediaBytes(payload.mediaId, payload.fileName, decoded.mediaBytes!!) }
                }
                val chatId = peerChatId(msg.peerId)
                val senderName = msg.peerName.ifBlank { msg.peerId.take(8) }
                val payloadJson = ChatRichContentCodec.encodePayload(payload)
                val msgId = msg.messageId.ifBlank { UUID.randomUUID().toString() }
                chatRepository.saveMessage(
                    ChatMessageEntity(
                        id = msgId,
                        chatId = chatId,
                        chatTitle = senderName,
                        sender = senderName,
                        body = decoded.body,
                        topic = msg.topic.ifBlank { P2pConstants.DIRECT_CHAT_TOPIC },
                        sourceType = "P2P",
                        direction = ChatDirection.INCOMING,
                        targetPeerId = msg.peerId,
                        messageType = decoded.messageType,
                        payloadJson = payloadJson,
                        replyToMessageId = decoded.replyTo?.messageId.orEmpty(),
                        replyToSender = decoded.replyTo?.sender.orEmpty(),
                        replyToPreview = decoded.replyTo?.preview.orEmpty(),
                        replyToType = decoded.replyTo?.messageType.orEmpty(),
                        deliveryStatus = ChatDeliveryStatus.DELIVERED,
                        timestamp = System.currentTimeMillis(),
                    ),
                )
                val preview = ChatRichContentFormatter.formatPreview(decoded.messageType, decoded.body, payloadJson)
                notificationManager.notifyMessage(
                    messageId = msgId,
                    chatId = chatId,
                    senderName = senderName,
                    preview = preview.ifBlank { decoded.body },
                )
                onNotify(senderName, preview.ifBlank { decoded.body })
                1
            }
        }
    }

    suspend fun sendChatMessage(
        peer: P2pPeerConfig,
        body: String,
        replyTo: ChatMessageEntity? = null,
        messageType: String = ChatMessageType.TEXT,
        payloadJson: String = "",
        mediaBytes: ByteArray? = null,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            val messageId = UUID.randomUUID().toString()
            val chatId = peerChatId(peer.peerId)
            val peerTitle = peer.name.ifBlank { peer.deviceName }.ifBlank { peer.peerId.take(8) }
            val parsedPayload = ChatRichContentCodec.parsePayload(payloadJson)
            if (parsedPayload != null && mediaBytes != null && mediaBytes.isNotEmpty() && parsedPayload.mediaId.isNotBlank()) {
                runCatching { saveMediaBytes(parsedPayload.mediaId, parsedPayload.fileName, mediaBytes) }
            }
            val entity =
                ChatMessageEntity(
                    id = messageId,
                    chatId = chatId,
                    chatTitle = peerTitle,
                    sender = identity.deviceName,
                    body = body,
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    targetPeerId = peer.peerId,
                    messageType = messageType,
                    payloadJson = payloadJson,
                    replyToMessageId = replyTo?.id.orEmpty(),
                    replyToSender = replyTo?.sender.orEmpty(),
                    replyToPreview = replyTo?.let { ChatRichContentFormatter.formatReplyPreview(it) }.orEmpty(),
                    replyToType = replyTo?.messageType.orEmpty(),
                    deliveryStatus = ChatDeliveryStatus.PENDING,
                    timestamp = System.currentTimeMillis(),
                )
            chatRepository.saveMessage(entity)
            if (companionClient.isCompanionMode()) {
                return@withContext sendCompanionChatMessageHybrid(
                    entity = entity,
                    peer = peer,
                    mediaBytes = mediaBytes,
                )
            }
            val wireBytes =
                mediaBytes?.takeIf { it.isNotEmpty() && it.size <= ChatRichLimits.MAX_INLINE_TRANSFER_BYTES }
            val wireBody =
                runCatching { ChatRichContentCodec.encodeOutgoingMessageWireBody(entity, wireBytes) }
                    .getOrElse { body }
            val outcome =
                p2pClient.sendMessage(
                    P2pMessageSendRequest(
                        peer = peer,
                        localIdentity = identity,
                        topic = P2pConstants.DIRECT_CHAT_TOPIC,
                        body = wireBody,
                        messageId = messageId,
                    ),
                )
            if (outcome.isSuccess) {
                chatRepository.updateDeliveryStatus(messageId, ChatDeliveryStatus.DELIVERED)
                Result.success(Unit)
            } else {
                chatRepository.updateDeliveryStatus(messageId, ChatDeliveryStatus.FAILED, outcome.errorReason)
                Result.failure(IllegalStateException(outcome.errorReason.ifBlank { "Failed to send P2P message" }))
            }
        }

    /**
     * Stages all selected media messages immediately into the local DB (so albums render in the
     * timeline right away with circular upload indicators) and then compresses/uploads them
     * concurrently with bounded parallelism.
     */
    suspend fun sendMediaBatch(
        peer: P2pPeerConfig,
        files: List<File>,
        caption: String,
        preserveOriginal: Boolean,
        replyTo: ChatMessageEntity? = null,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            if (files.isEmpty()) return@withContext Result.success(Unit)
            val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            val chatId = peerChatId(peer.peerId)
            val peerTitle = peer.name.ifBlank { peer.deviceName }.ifBlank { peer.peerId.take(8) }
            val cleanCaption = caption.trim()
            val photoCount = files.count { DesktopMediaHelper.isImageFile(it) }
            val sharedAlbumId = if (photoCount >= 2) UUID.randomUUID().toString() else ""
            val baseTimestamp = System.currentTimeMillis()
            var nextPhotoIdx = 0

            data class StagedMediaEntry(
                val sourceFile: File,
                val mediaId: String,
                val msgType: String,
                val entity: ChatMessageEntity,
                val albumIndex: Int,
                val albumTotal: Int,
                val albumId: String,
            )

            val stagedEntries =
                files.mapIndexed { idx, file ->
                    val mediaId = UUID.randomUUID().toString()
                    val isImage = DesktopMediaHelper.isImageFile(file)
                    val msgType = if (isImage) ChatMessageType.PHOTO else ChatMessageType.VIDEO
                    val aIdx = if (isImage && sharedAlbumId.isNotBlank()) nextPhotoIdx++ else 0
                    val aTotal = if (isImage && sharedAlbumId.isNotBlank()) photoCount else 0
                    val aId = if (isImage) sharedAlbumId else ""
                    val initialPayload =
                        ChatRichPayload(
                            mediaId = mediaId,
                            fileName = file.name,
                            mimeType = DesktopMediaHelper.guessMimeType(file.name),
                            sizeBytes = file.length(),
                            albumId = aId,
                            albumIndex = aIdx,
                            albumTotal = aTotal,
                            transferStatus = dev.zophop.data.ChatTransferState.UPLOADING,
                        )
                    val activeReply = if (idx == 0) replyTo else null
                    val body =
                        when {
                            idx == 0 && cleanCaption.isNotEmpty() -> cleanCaption
                            isImage -> ""
                            else -> file.name
                        }
                    val entity =
                        ChatMessageEntity(
                            id = UUID.randomUUID().toString(),
                            chatId = chatId,
                            chatTitle = peerTitle,
                            sender = identity.deviceName,
                            body = body,
                            topic = P2pConstants.DIRECT_CHAT_TOPIC,
                            sourceType = "P2P",
                            direction = ChatDirection.OUTGOING,
                            targetPeerId = peer.peerId,
                            messageType = msgType,
                            payloadJson = ChatRichContentCodec.encodePayload(initialPayload),
                            replyToMessageId = activeReply?.id.orEmpty(),
                            replyToSender = activeReply?.sender.orEmpty(),
                            replyToPreview = activeReply?.let { ChatRichContentFormatter.formatReplyPreview(it) }.orEmpty(),
                            replyToType = activeReply?.messageType.orEmpty(),
                            deliveryStatus = ChatDeliveryStatus.PENDING,
                            timestamp = baseTimestamp + idx,
                        )
                    chatRepository.saveMessage(entity)
                    StagedMediaEntry(file, mediaId, msgType, entity, aIdx, aTotal, aId)
                }

            val semaphore = Semaphore(permits = 3)
            val firstError = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
            kotlinx.coroutines.coroutineScope {
                stagedEntries.forEach { entry ->
                    launch {
                        semaphore.withPermit {
                            val cachedTarget = mediaTargetFile(entry.mediaId, entry.sourceFile.name)
                            var activeTarget = cachedTarget
                            val stageRes =
                                runCatching {
                                    mediaDir.mkdirs()
                                    val usable = mediaDir.usableSpace
                                    val needed = entry.sourceFile.length() + ChatRichLimits.MIN_FREE_DISK_MARGIN_BYTES
                                    if (usable in 1L until needed) {
                                        throw java.io.IOException("Not enough free disk space to stage attachment")
                                    }
                                    if (entry.msgType == ChatMessageType.PHOTO) {
                                        val finalTarget =
                                            if (!preserveOriginal &&
                                                entry.sourceFile.extension.lowercase(java.util.Locale.ROOT) !in setOf("gif", "webp")
                                            ) {
                                                mediaTargetFile(
                                                    entry.mediaId,
                                                    entry.sourceFile.name.substringBeforeLast('.') + ".jpg",
                                                )
                                            } else {
                                                cachedTarget
                                            }
                                        activeTarget = finalTarget
                                        val built =
                                            DesktopMediaHelper.stageAndBuildPhotoPayload(
                                                sourceFile = entry.sourceFile,
                                                targetFile = finalTarget,
                                                mediaId = entry.mediaId,
                                                preserveOriginal = preserveOriginal,
                                            )
                                        built.copy(
                                            albumId = entry.albumId,
                                            albumIndex = entry.albumIndex,
                                            albumTotal = entry.albumTotal,
                                            transferStatus = dev.zophop.data.ChatTransferState.COMPLETED,
                                        ) to finalTarget
                                    } else {
                                        entry.sourceFile.copyTo(cachedTarget, overwrite = true)
                                        ChatRichPayload(
                                            mediaId = entry.mediaId,
                                            fileName = entry.sourceFile.name,
                                            mimeType = DesktopMediaHelper.guessMimeType(entry.sourceFile.name),
                                            sizeBytes = cachedTarget.length(),
                                            transferStatus = dev.zophop.data.ChatTransferState.COMPLETED,
                                        ) to cachedTarget
                                    }
                                }
                            if (stageRes.isFailure) {
                                activeTarget.delete()
                                if (activeTarget != cachedTarget) cachedTarget.delete()
                                val errMsg = stageRes.exceptionOrNull()?.message ?: "Failed to stage attachment"
                                chatRepository.updateDeliveryStatus(entry.entity.id, ChatDeliveryStatus.FAILED, errMsg)
                                firstError.compareAndSet(null, stageRes.exceptionOrNull())
                                return@withPermit
                            }
                            val (finalPayload, targetFile) = stageRes.getOrThrow()
                            val completedPayloadJson = ChatRichContentCodec.encodePayload(finalPayload)
                            val uploadingPayloadJson =
                                ChatRichContentCodec.encodePayload(
                                    finalPayload.copy(transferStatus = dev.zophop.data.ChatTransferState.UPLOADING),
                                )
                            chatRepository.updateMessagePayloadJson(entry.entity.id, uploadingPayloadJson)
                            val wireEntity = entry.entity.copy(payloadJson = completedPayloadJson)
                            val rawBytes =
                                targetFile.takeIf { it.length() <= ChatRichLimits.MAX_INLINE_TRANSFER_BYTES }
                                    ?.let { runCatching { it.readBytes() }.getOrNull() }
                            val sendRes =
                                if (companionClient.isCompanionMode()) {
                                    sendCompanionChatMessageHybrid(
                                        entity = wireEntity,
                                        peer = peer,
                                        mediaBytes = rawBytes,
                                    )
                                } else {
                                    val wireBytes =
                                        rawBytes?.takeIf { it.isNotEmpty() && it.size <= ChatRichLimits.MAX_INLINE_TRANSFER_BYTES }
                                    val wireBody =
                                        runCatching {
                                            ChatRichContentCodec.encodeOutgoingMessageWireBody(wireEntity, wireBytes)
                                        }.getOrElse { wireEntity.body }
                                    val outcome =
                                        p2pClient.sendMessage(
                                            P2pMessageSendRequest(
                                                peer = peer,
                                                localIdentity = identity,
                                                topic = P2pConstants.DIRECT_CHAT_TOPIC,
                                                body = wireBody,
                                                messageId = wireEntity.id,
                                            ),
                                        )
                                    if (outcome.isSuccess) {
                                        chatRepository.updateDeliveryStatus(wireEntity.id, ChatDeliveryStatus.DELIVERED)
                                        Result.success(Unit)
                                    } else {
                                        chatRepository.updateDeliveryStatus(
                                            wireEntity.id,
                                            ChatDeliveryStatus.FAILED,
                                            outcome.errorReason,
                                        )
                                        Result.failure(
                                            IllegalStateException(outcome.errorReason.ifBlank { "Failed to send media" }),
                                        )
                                    }
                                }
                            if (sendRes.isSuccess) {
                                chatRepository.updateMessagePayloadJson(entry.entity.id, completedPayloadJson)
                            } else {
                                val failedPayloadJson =
                                    ChatRichContentCodec.encodePayload(
                                        finalPayload.copy(transferStatus = dev.zophop.data.ChatTransferState.FAILED),
                                    )
                                chatRepository.updateMessagePayloadJson(entry.entity.id, failedPayloadJson)
                                firstError.compareAndSet(null, sendRes.exceptionOrNull())
                            }
                        }
                    }
                }
            }
            firstError.get()?.let { Result.failure(it) } ?: Result.success(Unit)
        }

    suspend fun retryChatMessage(
        peer: P2pPeerConfig,
        message: ChatMessageEntity,
    ): Result<Unit> {
        val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        val payload = ChatRichContentCodec.parsePayload(message.payloadJson)
        val mediaBytes =
            payload?.mediaId?.let { resolveMediaFile(it, payload.fileName) }
                ?.takeIf { it.length() <= ChatRichLimits.MAX_INLINE_TRANSFER_BYTES }
                ?.let { runCatching { it.readBytes() }.getOrNull() }
        val wireBody =
            runCatching { ChatRichContentCodec.encodeOutgoingMessageWireBody(message, mediaBytes) }
                .getOrElse { message.body }
        chatRepository.updateDeliveryStatus(message.id, ChatDeliveryStatus.PENDING)
        if (companionClient.isCompanionMode()) {
            return sendCompanionChatMessageHybrid(
                entity = message,
                peer = peer,
                mediaBytes = mediaBytes,
            )
        }
        val outcome =
            p2pClient.sendMessage(
                P2pMessageSendRequest(
                    peer = peer,
                    localIdentity = identity,
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    body = wireBody,
                    messageId = message.id,
                ),
            )
        return if (outcome.isSuccess) {
            chatRepository.updateDeliveryStatus(message.id, ChatDeliveryStatus.DELIVERED)
            Result.success(Unit)
        } else {
            chatRepository.updateDeliveryStatus(message.id, ChatDeliveryStatus.FAILED, outcome.errorReason)
            Result.failure(IllegalStateException(outcome.errorReason.ifBlank { "Failed to resend P2P message" }))
        }
    }

    /**
     * 3-tier hybrid Companion send:
     * - Tier 1 (<= 700 KB): inline Base64 inside CompanionCommandPacket.
     * - Tier 2 (> 700 KB, disk-bounded): direct pinned-TLS LAN/VPN binary stream to Android.
     * - Tier 3a (> 700 KB off-LAN, up to 60 GiB ZMEDIA1 cap): encrypted self-hosted Blob Server upload.
     * - Tier 3b (> 700 KB off-LAN, no Blob Server, <= 16 MB): chunked Base64 relay fallback.
     */
    private suspend fun sendCompanionChatMessageHybrid(
        entity: ChatMessageEntity,
        peer: P2pPeerConfig,
        mediaBytes: ByteArray?,
    ): Result<Unit> {
        val baseCmd =
            CompanionCommandPacket(
                commandType = CompanionCommandType.SEND_MESSAGE,
                chatId = entity.chatId,
                targetPeerId = peer.peerId,
                messageId = entity.id,
                body = entity.body,
                messageType = entity.messageType,
                payloadJson = entity.payloadJson,
                replyToMessageId = entity.replyToMessageId,
                replyToSender = entity.replyToSender,
                replyToPreview = entity.replyToPreview,
                replyToType = entity.replyToType,
                timestampMs = entity.timestamp,
            )
        val parsedPayload = ChatRichContentCodec.parsePayload(entity.payloadJson)
        val localFile = parsedPayload?.mediaId?.takeIf { it.isNotBlank() }?.let { resolveMediaFile(it, parsedPayload.fileName) }
        val fileSize = localFile?.length() ?: mediaBytes?.size?.toLong() ?: 0L

        val sendRes =
            when {
                fileSize <= 0L -> companionClient.sendCommand(baseCmd)
                fileSize <= ChatRichLimits.MAX_AUDIO_ATTACHMENT_BYTES -> {
                    val bytes = mediaBytes ?: localFile?.let { runCatching { it.readBytes() }.getOrNull() }
                    val b64 = bytes?.takeIf { it.isNotEmpty() }?.let { Base64.getEncoder().encodeToString(it) }.orEmpty()
                    companionClient.sendCommand(baseCmd.copy(mediaBase64 = b64))
                }
                else ->
                    sendLargeCompanionMedia(
                        entity = entity,
                        peer = peer,
                        baseCmd = baseCmd,
                        parsedPayload = parsedPayload,
                        mediaBytes = mediaBytes,
                    )
            }
        val status =
            when {
                sendRes.isSuccess -> ChatDeliveryStatus.SENT
                fileSize > MAX_RELAY_CHUNKED_COMPANION_BYTES -> ChatDeliveryStatus.FAILED
                else -> ChatDeliveryStatus.QUEUED
            }
        chatRepository.updateDeliveryStatus(entity.id, status, sendRes.exceptionOrNull()?.message.orEmpty())
        return sendRes
    }

    private suspend fun sendLargeCompanionMedia(
        entity: ChatMessageEntity,
        peer: P2pPeerConfig,
        baseCmd: CompanionCommandPacket,
        parsedPayload: ChatRichPayload?,
        mediaBytes: ByteArray?,
    ): Result<Unit> {
        val localFile = parsedPayload?.mediaId?.takeIf { it.isNotBlank() }?.let { resolveMediaFile(it, parsedPayload.fileName) }
        val fileSize = localFile?.length() ?: mediaBytes?.size?.toLong() ?: 0L
        val mediaId = parsedPayload?.mediaId.orEmpty()
        val fileName = parsedPayload?.fileName.orEmpty().ifBlank { localFile?.name.orEmpty() }
        val uploadedDirect =
            localFile != null &&
                localFile.exists() &&
                mediaId.isNotBlank() &&
                companionClient.uploadMediaDirectToPrimary(mediaId, fileName, localFile).isSuccess
        val blobConfig =
            if (!uploadedDirect && localFile != null && localFile.exists() && mediaId.isNotBlank()) {
                val peerBlobUrl =
                    peer.blobServerUrl.ifBlank {
                        companionClient.syncedPeers.value
                            .firstOrNull { it.peerId.equals(peer.peerId, ignoreCase = true) }
                            ?.blobServerUrl
                            .orEmpty()
                    }
                DesktopBlobTransferClient.resolveBlobConfig(credentialRepository, peerBlobUrl)
            } else {
                null
            }
        return when {
            uploadedDirect -> companionClient.sendCommand(baseCmd)
            blobConfig != null && localFile != null && parsedPayload != null && fileSize <= ChatRichLimits.MAX_ZMEDIA1_BLOB_BYTES ->
                uploadViaBlobAndSendCommand(entity, baseCmd, parsedPayload, localFile, blobConfig)
            fileSize <= MAX_RELAY_CHUNKED_COMPANION_BYTES -> {
                val bytes = mediaBytes ?: localFile?.let { runCatching { it.readBytes() }.getOrNull() }
                if (bytes != null && bytes.isNotEmpty()) {
                    companionClient.sendChunkedMediaCommand(baseCmd, bytes)
                } else {
                    Result.failure(IllegalStateException("Could not read attachment for relay upload."))
                }
            }
            else ->
                Result.failure(
                    IllegalStateException(
                        "File exceeds 16 MB relay limit. Connect on the same LAN/VPN or configure a Blob Server (BLOB_AUTH).",
                    ),
                )
        }
    }

    private suspend fun uploadViaBlobAndSendCommand(
        entity: ChatMessageEntity,
        baseCmd: CompanionCommandPacket,
        parsedPayload: ChatRichPayload,
        localFile: File,
        blobConfig: DesktopBlobServerConfig,
    ): Result<Unit> {
        val uploadRes =
            DesktopBlobTransferClient.uploadEncryptedFile(
                sourceFile = localFile,
                mediaId = parsedPayload.mediaId,
                config = blobConfig,
                stagingDir = File(appDirRoot, "blob_tmp"),
                existingTransferKeyBase64 = parsedPayload.blobEncryptionKey,
            )
        return uploadRes.fold(
            onSuccess = { uploaded ->
                val updatedPayloadJson =
                    ChatRichContentCodec.encodePayload(
                        parsedPayload.copy(
                            blobId = uploaded.blobId,
                            blobEncryptionKey = uploaded.encryptionKeyBase64,
                            transferMode = "BLOB_SERVER",
                            transferStatus = "COMPLETED",
                        ),
                    )
                chatRepository.updateMessagePayloadJson(entity.id, updatedPayloadJson)
                companionClient.sendCommand(baseCmd.copy(payloadJson = updatedPayloadJson))
            },
            onFailure = { err -> Result.failure(err) },
        )
    }

    fun startBlobDownload(
        message: ChatMessageEntity,
        peer: P2pPeerConfig? = null,
    ) {
        val parsedPayload = ChatRichContentCodec.parsePayload(message.payloadJson) ?: return
        if (parsedPayload.blobId.isBlank() ||
            parsedPayload.blobEncryptionKey.isBlank() ||
            parsedPayload.mediaId.isBlank()
        ) {
            return
        }
        if (resolveMediaFile(parsedPayload.mediaId, parsedPayload.fileName)?.exists() == true) {
            return
        }
        val handle = ActiveBlobDownload()
        if (activeBlobDownloads.putIfAbsent(message.id, handle) != null) {
            return
        }
        handle.job =
            scope.launch(Dispatchers.IO) {
                try {
                    val resolvedPeer =
                        peer ?: P2pIdentityStore.findPeerByPeerId(credentialRepository, message.targetPeerId)
                    val peerBlobUrl = resolvedPeer?.blobServerUrl.orEmpty()
                    val blobConfig = DesktopBlobTransferClient.resolveBlobConfig(credentialRepository, peerBlobUrl)
                    if (blobConfig == null) {
                        val failedJson =
                            ChatRichContentCodec.encodePayload(
                                parsedPayload.copy(
                                    transferMode = "BLOB_SERVER",
                                    transferStatus = ChatTransferState.FAILED,
                                ),
                            )
                        chatRepository.updateMessagePayloadJson(message.id, failedJson)
                        return@launch
                    }
                    val targetFile = mediaTargetFile(parsedPayload.mediaId, parsedPayload.fileName)
                    val stagingDir = File(appDirRoot, "blob_tmp")
                    var latestPayload =
                        parsedPayload.copy(
                            transferMode = "BLOB_SERVER",
                            transferStatus = ChatTransferState.DOWNLOADING,
                            completedChunks = 0,
                            totalChunks = 100,
                        )
                    chatRepository.updateMessagePayloadJson(
                        message.id,
                        ChatRichContentCodec.encodePayload(latestPayload),
                    )
                    var lastProgressUpdateMs = 0L
                    var lastPct = 0
                    val result =
                        DesktopBlobTransferClient.downloadAndDecryptFile(
                            blobId = parsedPayload.blobId,
                            config = blobConfig,
                            transferKeyBase64 = parsedPayload.blobEncryptionKey,
                            expectedSha256 = parsedPayload.sha256,
                            targetFile = targetFile,
                            stagingDir = stagingDir,
                            onProgress = { downloaded, total ->
                                val denom = if (total > 0L) total else parsedPayload.sizeBytes
                                val pct =
                                    if (denom > 0L) {
                                        ((downloaded * 100L) / denom).toInt().coerceIn(0, 99)
                                    } else {
                                        0
                                    }
                                val now = System.currentTimeMillis()
                                if ((pct >= lastPct + 2 || now - lastProgressUpdateMs >= 250L) &&
                                    !handle.pauseRequested &&
                                    !handle.cancelRequested
                                ) {
                                    lastPct = pct
                                    lastProgressUpdateMs = now
                                    latestPayload =
                                        latestPayload.copy(
                                            completedChunks = pct,
                                            totalChunks = 100,
                                            transferStatus = ChatTransferState.DOWNLOADING,
                                        )
                                    scope.launch(Dispatchers.IO) {
                                        chatRepository.updateMessagePayloadJson(
                                            message.id,
                                            ChatRichContentCodec.encodePayload(latestPayload),
                                        )
                                    }
                                }
                            },
                            activeCallRef = handle.callRef,
                            preservePartialOnCancel = { handle.pauseRequested },
                        )
                    val finalPayload =
                        when {
                            result.isSuccess ->
                                latestPayload.copy(
                                    transferStatus = ChatTransferState.COMPLETED,
                                    completedChunks = 0,
                                    totalChunks = 0,
                                )
                            handle.pauseRequested ->
                                latestPayload.copy(
                                    transferStatus = ChatTransferState.PAUSED,
                                )
                            handle.cancelRequested ->
                                latestPayload.copy(
                                    transferStatus = ChatTransferState.CANCELLED,
                                    completedChunks = 0,
                                    totalChunks = 0,
                                )
                            else ->
                                latestPayload.copy(
                                    transferStatus = ChatTransferState.FAILED,
                                )
                        }
                    chatRepository.updateMessagePayloadJson(
                        message.id,
                        ChatRichContentCodec.encodePayload(finalPayload),
                    )
                } finally {
                    activeBlobDownloads.remove(message.id)
                }
            }
    }

    fun pauseBlobDownload(message: ChatMessageEntity) {
        val handle = activeBlobDownloads[message.id]
        if (handle != null) {
            handle.pauseRequested = true
            handle.cancelRequested = false
            handle.callRef.get()?.cancel()
            handle.job?.cancel()
        }
        val parsedPayload = ChatRichContentCodec.parsePayload(message.payloadJson) ?: return
        scope.launch(Dispatchers.IO) {
            chatRepository.updateMessagePayloadJson(
                message.id,
                ChatRichContentCodec.encodePayload(
                    parsedPayload.copy(
                        transferMode = "BLOB_SERVER",
                        transferStatus = ChatTransferState.PAUSED,
                    ),
                ),
            )
        }
    }

    fun cancelBlobDownload(message: ChatMessageEntity) {
        val handle = activeBlobDownloads[message.id]
        if (handle != null) {
            handle.cancelRequested = true
            handle.pauseRequested = false
            handle.callRef.get()?.cancel()
            handle.job?.cancel()
        }
        val parsedPayload = ChatRichContentCodec.parsePayload(message.payloadJson) ?: return
        scope.launch(Dispatchers.IO) {
            if (parsedPayload.blobId.isNotBlank()) {
                runCatching { File(File(appDirRoot, "blob_tmp"), "${parsedPayload.blobId}.dl").delete() }
            }
            chatRepository.updateMessagePayloadJson(
                message.id,
                ChatRichContentCodec.encodePayload(
                    parsedPayload.copy(
                        transferMode = "BLOB_SERVER",
                        transferStatus = ChatTransferState.CANCELLED,
                        completedChunks = 0,
                        totalChunks = 0,
                    ),
                ),
            )
        }
    }

    suspend fun toggleReaction(
        message: ChatMessageEntity,
        emoji: String,
        peer: P2pPeerConfig? = null,
    ) = withContext(Dispatchers.IO) {
        if (companionClient.isCompanionMode()) {
            companionClient.sendCommand(
                CompanionCommandPacket(
                    commandType = CompanionCommandType.TOGGLE_REACTION,
                    chatId = message.chatId,
                    targetPeerId = message.targetPeerId,
                    messageId = message.id,
                    emoji = emoji,
                ),
            )
            return@withContext
        }
        val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        val existing = chatRepository.getReaction(message.id, identity.peerId)
        val remove = existing != null && !existing.isRemoved && existing.emoji == emoji
        val now = System.currentTimeMillis()
        chatRepository.upsertReactionIfNewer(
            ChatReactionEntity(
                messageId = message.id,
                chatId = message.chatId,
                reactorPeerId = identity.peerId,
                reactorName = identity.deviceName,
                emoji = emoji,
                isRemoved = remove,
                updatedAt = now,
                lastEventId = UUID.randomUUID().toString(),
                targetPeerId = message.targetPeerId,
            ),
        )
        val targetPeer = peer ?: P2pIdentityStore.findPeerByPeerId(credentialRepository, message.targetPeerId)
        if (targetPeer != null) {
            val wire =
                ChatRichContentCodec.encodeReactionWireBody(
                    targetMessageId = message.id,
                    emoji = emoji,
                    removed = remove,
                    updatedAt = now,
                )
            p2pClient.sendMessage(
                P2pMessageSendRequest(
                    peer = targetPeer,
                    localIdentity = identity,
                    topic = ChatRichLimits.REACTION_TOPIC,
                    body = wire,
                    messageId = UUID.randomUUID().toString(),
                    timeoutSeconds = 6L,
                ),
            )
        }
    }

    suspend fun togglePinWithSync(message: ChatMessageEntity) =
        withContext(Dispatchers.IO) {
            chatRepository.togglePinnedStatus(message.id)
            if (companionClient.isCompanionMode()) {
                scope.launch {
                    companionClient.sendCommand(
                        CompanionCommandPacket(
                            commandType = CompanionCommandType.TOGGLE_PIN,
                            chatId = message.chatId,
                            targetPeerId = message.targetPeerId,
                            messageId = message.id,
                        ),
                    )
                }
            }
        }

    suspend fun toggleStarWithSync(message: ChatMessageEntity) =
        withContext(Dispatchers.IO) {
            chatRepository.toggleStarredStatus(message.id)
            if (companionClient.isCompanionMode()) {
                scope.launch {
                    companionClient.sendCommand(
                        CompanionCommandPacket(
                            commandType = CompanionCommandType.TOGGLE_STAR,
                            chatId = message.chatId,
                            targetPeerId = message.targetPeerId,
                            messageId = message.id,
                        ),
                    )
                }
            }
        }

    suspend fun markChatAsReadWithSync(chatId: String) =
        withContext(Dispatchers.IO) {
            if (chatId.isBlank()) return@withContext
            chatRepository.markChatAsRead(chatId)
            if (companionClient.isCompanionMode()) {
                scope.launch {
                    companionClient.sendCommand(
                        CompanionCommandPacket(
                            commandType = CompanionCommandType.MARK_CHAT_READ,
                            chatId = chatId,
                        ),
                    )
                }
            }
        }

    suspend fun deleteMessageWithSync(
        message: ChatMessageEntity,
        peer: P2pPeerConfig? = null,
        deleteLocalMedia: Boolean = false,
    ): Result<Unit> {
        val now = System.currentTimeMillis()
        val payload = ChatRichContentCodec.parsePayload(message.payloadJson)
        val mediaId = payload?.mediaId.orEmpty()
        if (mediaId.isNotBlank()) {
            if (deleteLocalMedia) {
                if (!isDesktopMediaReferencedElsewhere(this, mediaId, excludingMessageId = message.id)) {
                    unmarkDesktopMediaKept(this, mediaId)
                    runCatching { resolveMediaFile(mediaId, payload?.fileName.orEmpty())?.delete() }
                }
            } else {
                markDesktopMediaKept(this, mediaId)
            }
        }
        chatRepository.markMessageDeleted(
            messageId = message.id,
            deletedAt = now,
            deletedBy = ChatRichLimits.LOCAL_SELF_REACTOR_ID,
            pendingDeleteSync = false,
        )
        if (companionClient.isCompanionMode()) {
            return companionClient.sendCommand(
                CompanionCommandPacket(
                    commandType = CompanionCommandType.DELETE_MESSAGE,
                    chatId = message.chatId,
                    targetPeerId = message.targetPeerId,
                    messageId = message.id,
                ),
            )
        }
        if (message.direction == ChatDirection.OUTGOING) {
            val targetPeer = peer ?: P2pIdentityStore.findPeerByPeerId(credentialRepository, message.targetPeerId)
            if (targetPeer != null) {
                val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                val wire =
                    ChatRichContentCodec.encodeDeleteWireBody(
                        targetMessageId = message.id,
                        deletedAt = now,
                    )
                val outcome =
                    p2pClient.sendMessage(
                        P2pMessageSendRequest(
                            peer = targetPeer,
                            localIdentity = identity,
                            topic = ChatRichLimits.DELETE_TOPIC,
                            body = wire,
                            messageId = "${ChatRichLimits.DELETE_EVENT_ID_PREFIX}${UUID.randomUUID()}",
                            timeoutSeconds = 6L,
                        ),
                    )
                if (!outcome.isSuccess) {
                    return Result.failure(IllegalStateException(outcome.errorReason.ifBlank { "Delete sync failed" }))
                }
            }
        }
        return Result.success(Unit)
    }

    suspend fun editMessageWithSync(
        message: ChatMessageEntity,
        newBody: String,
        peer: P2pPeerConfig? = null,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            val trimmed = newBody.trim().take(ChatRichLimits.MAX_CAPTION_LENGTH)
            if (trimmed.isBlank()) return@withContext Result.failure(IllegalArgumentException("Message cannot be empty"))
            val allowByDirection =
                message.direction == ChatDirection.OUTGOING ||
                    ChatMarkdownParser.isChecklistOnlyToggle(message.body, trimmed)
            if (!allowByDirection ||
                message.isDeleted ||
                !message.messageType.equals(ChatMessageType.TEXT, ignoreCase = true)
            ) {
                return@withContext Result.failure(IllegalStateException("Message cannot be edited"))
            }
            if (trimmed == message.body) return@withContext Result.success(Unit)
            val wasUnsentLocally =
                message.deliveryStatus == ChatDeliveryStatus.PENDING ||
                    message.deliveryStatus == ChatDeliveryStatus.QUEUED ||
                    message.deliveryStatus == ChatDeliveryStatus.FAILED
            val shouldSyncToPeer =
                !companionClient.isCompanionMode() && !wasUnsentLocally && message.targetPeerId.isNotBlank()
            val now = System.currentTimeMillis()
            chatRepository.markMessageEdited(
                messageId = message.id,
                newBody = trimmed,
                editedAt = now,
                pendingEditSync = shouldSyncToPeer,
            )
            if (companionClient.isCompanionMode()) {
                return@withContext companionClient.sendCommand(
                    CompanionCommandPacket(
                        commandType = CompanionCommandType.EDIT_MESSAGE,
                        chatId = message.chatId,
                        targetPeerId = message.targetPeerId,
                        messageId = message.id,
                        body = trimmed,
                    ),
                )
            }
            if (!shouldSyncToPeer) {
                return@withContext Result.success(Unit)
            }
            val targetPeer = peer ?: P2pIdentityStore.findPeerByPeerId(credentialRepository, message.targetPeerId)
            if (targetPeer != null) {
                val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                val wire =
                    ChatRichContentCodec.encodeEditWireBody(
                        targetMessageId = message.id,
                        newBody = trimmed,
                        editedAt = now,
                    )
                val outcome =
                    p2pClient.sendMessage(
                        P2pMessageSendRequest(
                            peer = targetPeer,
                            localIdentity = identity,
                            topic = ChatRichLimits.EDIT_TOPIC,
                            body = wire,
                            messageId = "${ChatRichLimits.EDIT_EVENT_ID_PREFIX}${message.id}_$now",
                            timeoutSeconds = 6L,
                        ),
                    )
                if (outcome.isSuccess) {
                    chatRepository.markEditsSynced(listOf(message.id))
                } else {
                    return@withContext Result.failure(IllegalStateException(outcome.errorReason.ifBlank { "Edit sync failed" }))
                }
            }
            Result.success(Unit)
        }

    suspend fun syncPendingEdits(targetPeerId: String? = null) {
        if (companionClient.isCompanionMode()) return
        val pending =
            if (targetPeerId.isNullOrBlank()) {
                chatRepository.getAllPendingEditMessages()
            } else {
                chatRepository.getPendingEditMessagesForPeer(targetPeerId)
            }
        if (pending.isEmpty()) return
        val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        pending.groupBy { it.targetPeerId }.forEach { (peerId, editedMsgs) ->
            if (peerId.isBlank()) return@forEach
            val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return@forEach
            val syncedIds = mutableListOf<String>()
            for (msg in editedMsgs) {
                val wire =
                    ChatRichContentCodec.encodeEditWireBody(
                        targetMessageId = msg.id,
                        newBody = msg.body,
                        editedAt = msg.editedAt,
                    )
                val outcome =
                    p2pClient.sendMessage(
                        P2pMessageSendRequest(
                            peer = peer,
                            localIdentity = identity,
                            topic = ChatRichLimits.EDIT_TOPIC,
                            body = wire,
                            messageId = "${ChatRichLimits.EDIT_EVENT_ID_PREFIX}${msg.id}_${msg.editedAt}",
                            timeoutSeconds = 6L,
                        ),
                    )
                if (outcome.isSuccess) {
                    syncedIds += msg.id
                } else {
                    break
                }
            }
            if (syncedIds.isNotEmpty()) {
                chatRepository.markEditsSynced(syncedIds)
            }
        }
    }

    suspend fun runWorkflowManually(workflow: Workflow): WorkflowExecutionResult {
        val result =
            workflowEngine.executeWorkflow(
                workflow = workflow,
                context =
                    ExecutionContext(
                        mutableMapOf(
                            "body" to "Triggered from ZopHop Desktop",
                            "sender" to (_localIdentity.value?.deviceName ?: "Desktop"),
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

    private fun validatePairingToken(token: String): ActivePairingValidationResult {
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

    suspend fun createPairingSession(): PairingSession {
        val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        _localIdentity.value = identity
        if (!p2pServer.isServerRunning()) {
            val settings = settingsRepository.getSettings()
            val port = p2pServer.start(identity, settings.p2pListenPort)
            _serverPort.value = port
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
        return PairingSession(
            token = token,
            sharedSecret = sharedSecret,
            expiresAtMs = System.currentTimeMillis() + 5 * 60_000L,
            qrUri = qrUri,
        ).also { activePairingSession = it }
    }

    suspend fun pairWithUri(rawUri: String): Result<P2pPeerConfig> =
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

    suspend fun updateLocalProfile(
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
        _localIdentity.value = updated
        registerMdnsForIdentity(updated, _serverPort.value)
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

    suspend fun applyCompanionLocalProfile(payload: P2pProfileSyncPayload) {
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
        _localIdentity.value = updated
    }

    suspend fun validateUsernameAvailable(raw: String): String? {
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

    private fun buildProfileSyncPayload(localIdentity: P2pIdentity): P2pProfileSyncPayload {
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

    suspend fun syncLocalProfileToAllPeers(identity: P2pIdentity? = null) {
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

    private suspend fun handleInboundProfileSync(inbound: P2pInboundMessage) {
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

    private fun resolveInboundProfileImagePath(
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

    internal fun registerMdnsForIdentity(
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
