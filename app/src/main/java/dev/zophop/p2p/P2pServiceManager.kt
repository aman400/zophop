package dev.zophop.p2p

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.zophop.data.AppSettings
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.CredentialRepository
import dev.zophop.data.DecodedChatWire
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.data.PreconditionRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.data.WorkflowRepository
import dev.zophop.domain.engine.PreconditionEvaluator
import dev.zophop.domain.engine.PreconditionResult
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.engine.plugin.BuiltInPluginRegistry
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.Precondition
import dev.zophop.domain.model.PreconditionFailurePolicy
import dev.zophop.domain.model.Workflow
import dev.zophop.p2p.handlers.P2pDirectMessageSender
import dev.zophop.p2p.handlers.P2pEnvelopeFactory
import dev.zophop.p2p.handlers.P2pInboundHost
import dev.zophop.p2p.handlers.P2pInboundRouter
import dev.zophop.p2p.handlers.P2pInboundWorkflowDispatcher
import dev.zophop.p2p.handlers.P2pPairingCoordinator
import dev.zophop.p2p.handlers.P2pWireSyncCoordinator
import dev.zophop.plugin.p2p.ActivePairingValidationResult
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.LocalNetworkEndpoints
import dev.zophop.plugin.p2p.P2pClient
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pCrypto
import dev.zophop.plugin.p2p.P2pDeliveryOutcome
import dev.zophop.plugin.p2p.P2pEnvelope
import dev.zophop.plugin.p2p.P2pHealthResponse
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pMdnsDiscoveryState
import dev.zophop.plugin.p2p.P2pMdnsManager
import dev.zophop.plugin.p2p.P2pMessageAck
import dev.zophop.plugin.p2p.P2pMessageSendRequest
import dev.zophop.plugin.p2p.P2pNetworkUtils
import dev.zophop.plugin.p2p.P2pPairRequest
import dev.zophop.plugin.p2p.P2pPairResponse
import dev.zophop.plugin.p2p.P2pPairingPayload
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pPingPacketResult
import dev.zophop.plugin.p2p.P2pProfileSyncPayload
import dev.zophop.plugin.p2p.P2pRelayClient
import dev.zophop.plugin.p2p.P2pTlsServer
import dev.zophop.service.SmsForwarderService
import dev.zophop.worker.blob.P2pMediaTransferEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

data class P2pServerStatus(
    val isRunning: Boolean = false,
    val port: Int = P2pConstants.DEFAULT_PORT,
    val peerId: String = "",
    val deviceName: String = "",
    val pinSha256: String = "",
    val keyVersion: Int = 1,
    val networkMode: String = P2pConstants.MODE_VPN_AND_LAN,
    val vpnEndpoint: String = "",
    val lanEndpoint: String = "",
    val lastError: String = "",
    val relayEnabled: Boolean = false,
    val relayConnected: Boolean = false,
    val relayUrl: String = "",
    val relayLastError: String = "",
)

data class ActivePairingSession(
    val payload: P2pPairingPayload,
    val shortPinCode: String,
    val expiresAtMs: Long,
)

data class ChatSyncSummary(
    val remainingQueuedCount: Int = 0,
    val earliestNextRetryAtMs: Long = 0L,
)

internal data class EffectivePeerDeliveryPolicy(
    val requireVpn: Boolean,
    val requireHealthCheck: Boolean,
    val preconditionIds: List<String>,
    val maxAutoRetries: Int,
    val baseIntervalSeconds: Int,
    val queueTimeoutMinutes: Int,
)

@Suppress("TooManyFunctions", "LongParameterList")
@Singleton
class P2pServiceManager
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val settingsRepository: SettingsRepository,
        private val credentialRepository: CredentialRepository,
        private val workflowRepository: WorkflowRepository,
        private val workflowEngine: WorkflowEngine,
        private val chatRepository: ChatRepository? = null,
        private val preconditionRepository: PreconditionRepository? = null,
        private val preconditionEvaluator: PreconditionEvaluator? = null,
        private val p2pMediaTransferEngine: P2pMediaTransferEngine? = null,
    ) {
        private val appContext = context.applicationContext ?: context
        private val syncMutex = Mutex()
        private val exceptionHandler =
            CoroutineExceptionHandler { _, throwable ->
                if (throwable !is CancellationException) {
                    Log.e(TAG, "P2P background error: ${throwable.message}", throwable)
                }
            }
        private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob() + exceptionHandler)

        private val p2pPrefs = appContext.getSharedPreferences(P2P_PREFS_NAME, Context.MODE_PRIVATE)
        private val mdnsManager = P2pMdnsManager(appContext)

        @androidx.annotation.VisibleForTesting
        internal var p2pClient = P2pClient()
        private val resolvedEvaluator: PreconditionEvaluator by lazy {
            preconditionEvaluator ?: PreconditionEvaluator(appContext, credentialRepository = credentialRepository)
        }
        private val resolvedTransferEngine: P2pMediaTransferEngine by lazy {
            p2pMediaTransferEngine ?: P2pMediaTransferEngine(appContext)
        }

        @androidx.annotation.VisibleForTesting
        internal var currentTimeMsProvider: () -> Long = { System.currentTimeMillis() }

        @androidx.annotation.VisibleForTesting
        internal var schedulerHook: ((Context, Long) -> Unit)? = null

        @Volatile
        private var activePairingSession: ActivePairingSession? = null

        @Volatile
        private var lastExpiredPairingToken: String? = null
        private val failedPinAttempts = AtomicInteger(0)
        private val inFlightPullPeers = ConcurrentHashMap.newKeySet<String>()
        private val lastPeerOpportunisticSyncMs = ConcurrentHashMap<String, Long>()
        private val lastPeerHelloMs = ConcurrentHashMap<String, Long>()

        @Volatile
        private var lastAnnouncedEndpoints: Pair<String, String>? = null

        private val _serverStatus = MutableStateFlow(P2pServerStatus())
        val serverStatus: StateFlow<P2pServerStatus> = _serverStatus.asStateFlow()

        private val _pairingEvents = MutableSharedFlow<P2pPeerConfig>(extraBufferCapacity = 8)
        val pairingEvents: SharedFlow<P2pPeerConfig> = _pairingEvents.asSharedFlow()

        private val _p2pAutoEnabledEvents = MutableSharedFlow<Boolean>(extraBufferCapacity = 4)
        val p2pAutoEnabledEvents: SharedFlow<Boolean> = _p2pAutoEnabledEvents.asSharedFlow()

        val discoveredMdnsPeers: StateFlow<List<DiscoveredMdnsPeer>> = mdnsManager.discoveredPeers
        val mdnsDiscoveryState: StateFlow<P2pMdnsDiscoveryState> = mdnsManager.discoveryState

        private var activeServerIdentity: P2pIdentity? = null

        @Volatile
        private var inboundCallSignalListener: (suspend (P2pInboundMessage) -> Unit)? = null

        @Volatile
        private var inboundLiveLocationListener: ((peerId: String, topic: String, body: String) -> Unit)? = null

        @Volatile
        private var hasActiveLiveLocationPeerCheck: ((peerId: String) -> Boolean)? = null

        @Volatile
        private var peerHasActiveLiveLocationListener: ((peerId: String) -> Unit)? = null

        @Volatile
        private var companionPairRequestHandler: (
            suspend (
                req: P2pPairRequest,
                finalSharedSecret: String,
                normalizedPin: String,
                pairingToken: String,
            ) -> P2pPairResponse?
        )? = null

        @Volatile
        private var companionInboundListener: (suspend (P2pInboundMessage) -> Boolean)? = null

        @Volatile
        private var companionMessageStoredListener: (suspend (List<ChatMessageEntity>) -> Unit)? = null

        @Volatile
        private var companionCallSignalProxyListener: (suspend (P2pInboundMessage) -> Boolean)? = null

        @Volatile
        private var companionPeerProfileUpdatedListener: (suspend (String) -> Unit)? = null

        @Volatile
        private var companionLocalProfileUpdatedListener: (suspend () -> Unit)? = null

        @Volatile
        private var companionPeerRemovedListener: (suspend (String) -> Unit)? = null

        @Volatile
        private var companionMediaUploadHandler: (
            suspend (peerId: String, mediaId: String, fileName: String, input: java.io.InputStream) -> Boolean
        )? = null

        @Volatile
        private var companionMediaDownloadHandler: (
            suspend (peerId: String, mediaId: String, output: java.io.OutputStream) -> Boolean
        )? = null
        private var companionMediaDownloadCheckHandler: (
            suspend (peerId: String, mediaId: String) -> Int
        )? = null

        fun setCompanionMediaStreamHooks(
            onUpload: suspend (peerId: String, mediaId: String, fileName: String, input: java.io.InputStream) -> Boolean,
            onDownload: suspend (peerId: String, mediaId: String, output: java.io.OutputStream) -> Boolean,
            onDownloadCheck: (suspend (peerId: String, mediaId: String) -> Int)? = null,
        ) {
            companionMediaUploadHandler = onUpload
            companionMediaDownloadHandler = onDownload
            companionMediaDownloadCheckHandler = onDownloadCheck
        }

        fun setCompanionProfileSyncHooks(
            onPeerProfileUpdated: suspend (peerId: String) -> Unit,
            onLocalProfileUpdated: suspend () -> Unit,
            onPeerRemoved: (suspend (peerId: String) -> Unit)? = null,
        ) {
            companionPeerProfileUpdatedListener = onPeerProfileUpdated
            companionLocalProfileUpdatedListener = onLocalProfileUpdated
            companionPeerRemovedListener = onPeerRemoved
        }

        suspend fun notifyCompanionPeerRemoved(peerId: String) {
            if (peerId.isNotBlank()) {
                companionPeerRemovedListener?.invoke(peerId)
            }
        }

        fun setCompanionHooks(
            onPairRequest: suspend (
                req: P2pPairRequest,
                finalSharedSecret: String,
                normalizedPin: String,
                pairingToken: String,
            ) -> P2pPairResponse?,
            onInboundCompanionMessage: suspend (P2pInboundMessage) -> Boolean,
            onMessagesStored: suspend (List<ChatMessageEntity>) -> Unit,
            onMaybeProxyInboundCallSignal: suspend (P2pInboundMessage) -> Boolean,
        ) {
            companionPairRequestHandler = onPairRequest
            companionInboundListener = onInboundCompanionMessage
            companionMessageStoredListener = onMessagesStored
            companionCallSignalProxyListener = onMaybeProxyInboundCallSignal
        }

        suspend fun maybeProxyInboundCallSignalToCompanions(inbound: P2pInboundMessage): Boolean =
            companionCallSignalProxyListener?.invoke(inbound) ?: false

        fun setInboundCallSignalListener(listener: (suspend (P2pInboundMessage) -> Unit)?) {
            inboundCallSignalListener = listener
        }

        fun setInboundLiveLocationListener(listener: ((peerId: String, topic: String, body: String) -> Unit)?) {
            inboundLiveLocationListener = listener
        }

        fun setLiveLocationSyncHooks(
            hasActiveForPeer: (peerId: String) -> Boolean,
            onPeerHasActiveLiveLocation: (peerId: String) -> Unit,
        ) {
            hasActiveLiveLocationPeerCheck = hasActiveForPeer
            peerHasActiveLiveLocationListener = onPeerHasActiveLiveLocation
        }

        interface P2pFileTransferHandler {
            fun isTransferActiveForMessage(messageId: String): Boolean

            @Suppress("LongParameterList")
            fun startOutgoingTransfer(
                peerId: String,
                messageId: String,
                mediaId: String,
                fileName: String,
                mimeType: String,
                messageType: String,
                caption: String,
                sizeBytes: Long,
                sha256: String,
                transferId: String,
            ): Boolean

            fun pauseByMessageId(messageId: String): Boolean = false

            fun cancelByMessageId(messageId: String)

            suspend fun sendCancelSignal(
                peerId: String,
                transferId: String,
                mediaId: String,
                messageId: String,
                reason: String = "Cancelled by user",
            ): Result<String> = Result.failure(IllegalStateException("Cancel signal unsupported"))

            suspend fun requestResumeFromPeer(
                peerId: String,
                transferId: String,
                mediaId: String,
                messageId: String,
            ): Result<String> = Result.failure(IllegalStateException("Resume unsupported"))
        }

        @Volatile
        var p2pFileTransferHandler: P2pFileTransferHandler? = null

        @Volatile
        private var inboundFileTransferSignalListener: (suspend (P2pInboundMessage) -> Unit)? = null

        fun setInboundFileTransferSignalListener(listener: (suspend (P2pInboundMessage) -> Unit)?) {
            inboundFileTransferSignalListener = listener
        }

        private val typingTracker =
            P2pTypingTracker(
                scope = serviceScope,
                ttlMs = TYPING_STATE_TTL_MS,
            )

        private val profileSyncHelper =
            P2pProfileSyncHelper(
                appContext = appContext,
                credentialRepository = credentialRepository,
                chatRepository = chatRepository,
                onRemotePeerProfileUpdated = { peerId ->
                    companionPeerProfileUpdatedListener?.invoke(peerId)
                },
            )

        val remoteTypingState: StateFlow<Map<String, Boolean>> = typingTracker.remoteTypingState

        fun isPeerTyping(peerId: String): Boolean = typingTracker.isPeerTyping(peerId)

        private fun updateTypingState(
            peerId: String,
            isTyping: Boolean,
        ) {
            typingTracker.updateTypingState(peerId, isTyping)
        }

        @androidx.annotation.VisibleForTesting
        internal var relayClient =
            P2pRelayClient(
                allowLoopbackEndpoints = false,
                onInboundEnvelope = { envelope ->
                    val ack = tlsServer.processExternalEnvelope(envelope)
                    ack.status.equals("ok", ignoreCase = true)
                },
            )

        init {
            P2pNetworkUtils.registerContext(appContext)
            observeTrustedMdnsEndpointUpdates()
            serviceScope.launch {
                var wasRelayConnected = false
                relayClient.state.collect { relayState ->
                    _serverStatus.value =
                        _serverStatus.value.copy(
                            relayEnabled = relayState.isEnabled,
                            relayConnected = relayState.isConnected,
                            relayUrl = relayState.relayUrl,
                            relayLastError = relayState.lastError,
                        )
                    if (relayState.isConnected && !wasRelayConnected) {
                        serviceScope.launch { syncPendingProfiles() }
                    }
                    wasRelayConnected = relayState.isConnected
                }
            }
            serviceScope.launch {
                runCatching { P2pIdentityStore.migrateExistingUsernames(credentialRepository) }
            }
        }

        private val tlsServer =
            P2pTlsServer(
                credentialRepository = credentialRepository,
                onMessageReceived = { inbound -> handleInboundMessage(inbound) },
                pairingValidator = { token -> validatePairingToken(token) },
                onPeerPaired = { peer ->
                    serviceScope.launch {
                        enableListenerAfterPairing()
                        _pairingEvents.emit(peer)
                        syncLocalProfileToPeer(peer)
                    }
                },
                allowLoopback = false,
                onReceiptReceived = { _, messageIds, status ->
                    if (status.equals("READ", ignoreCase = true)) {
                        chatRepository?.markMessagesAsReadReceipt(messageIds) ?: 0
                    } else {
                        0
                    }
                },
                onCountPendingForPeer = { peerId, isVpnTransport ->
                    countDeliverablePendingForPeer(peerId, isVpnTransport)
                },
                onPullPendingForPeer = { peerId, limit, isVpnTransport ->
                    buildPullEnvelopesForPeer(peerId, limit, isVpnTransport)
                },
                onPullAckFromPeer = { peerId, messageIds ->
                    val deliveredCount = chatRepository?.markPeerMessagesDelivered(peerId, messageIds) ?: 0
                    val syncedReactions = chatRepository?.markReactionsSyncedByEventIds(peerId, messageIds) ?: 0
                    val deleteTargetIds =
                        messageIds
                            .filter { it.startsWith(ChatRichLimits.DELETE_EVENT_ID_PREFIX) }
                            .map { it.removePrefix(ChatRichLimits.DELETE_EVENT_ID_PREFIX) }
                    val syncedDeletes =
                        if (deleteTargetIds.isNotEmpty()) {
                            chatRepository?.markDeletesSynced(deleteTargetIds) ?: 0
                        } else {
                            0
                        }
                    val editTargetIds =
                        messageIds
                            .filter { it.startsWith(ChatRichLimits.EDIT_EVENT_ID_PREFIX) }
                            .map { it.removePrefix(ChatRichLimits.EDIT_EVENT_ID_PREFIX).substringBeforeLast('_') }
                            .filter { it.isNotBlank() }
                    val syncedEdits =
                        if (editTargetIds.isNotEmpty()) {
                            chatRepository?.markEditsSynced(editTargetIds) ?: 0
                        } else {
                            0
                        }
                    val profileAckCount =
                        messageIds
                            .filter { it.startsWith(P2pConstants.PROFILE_EVENT_ID_PREFIX) }
                            .mapNotNull { it.removePrefix(P2pConstants.PROFILE_EVENT_ID_PREFIX).toLongOrNull() }
                            .maxOrNull()
                            ?.let { ts ->
                                P2pIdentityStore.markPeerLocalProfileSynced(credentialRepository, peerId, ts)
                                1
                            } ?: 0
                    deliveredCount + syncedReactions + syncedDeletes + syncedEdits + profileAckCount
                },
                onPeerAuthenticatedRequest = { peerId ->
                    triggerOpportunisticPeerSync(peerId)
                },
                onPairProfileImageSave = { peerId, avatarB64, coverB64 ->
                    val avatarPath =
                        if (avatarB64.isNotBlank()) {
                            profileSyncHelper.resolveInboundProfileImagePath(
                                peerId = peerId,
                                existingPath = "",
                                encodedBase64 = avatarB64,
                                maxBytes = PeerProfileImageStore.MAX_REMOTE_AVATAR_BYTES,
                                isCover = false,
                            )
                        } else {
                            ""
                        }
                    val coverPath =
                        if (coverB64.isNotBlank()) {
                            profileSyncHelper.resolveInboundProfileImagePath(
                                peerId = peerId,
                                existingPath = "",
                                encodedBase64 = coverB64,
                                maxBytes = PeerProfileImageStore.MAX_REMOTE_COVER_BYTES,
                                isCover = true,
                            )
                        } else {
                            ""
                        }
                    avatarPath to coverPath
                },
                onBuildLocalPairProfile = { identity ->
                    buildProfileSyncPayload(identity)
                },
                onPullProfileForPeer = { peerId, isVpnTransport ->
                    buildForcedProfileEnvelopeForPeer(peerId, isVpnTransport)
                },
                onHasActiveLiveLocationForPeer = { peerId ->
                    hasActiveLiveLocationPeerCheck?.invoke(peerId) ?: false
                },
                onCompanionPairRequest = { req, finalSharedSecret, normalizedPin, _, _, pairingToken ->
                    companionPairRequestHandler?.invoke(req, finalSharedSecret, normalizedPin, pairingToken)
                },
                onCompanionMediaUpload = { peerId, mediaId, fileName, input ->
                    companionMediaUploadHandler?.invoke(peerId, mediaId, fileName, input) ?: false
                },
                onCompanionMediaDownload = { peerId, mediaId, output ->
                    companionMediaDownloadHandler?.invoke(peerId, mediaId, output) ?: false
                },
                onCompanionMediaDownloadCheck = { peerId, mediaId ->
                    companionMediaDownloadCheckHandler?.invoke(peerId, mediaId) ?: 200
                },
            )

        fun markP2pExplicitlyDisabled(disabled: Boolean) {
            p2pPrefs.edit { putBoolean(KEY_EXPLICITLY_DISABLED, disabled) }
        }

        private suspend fun maybeAutoEnableForExistingPeers(settings: AppSettings): AppSettings {
            val eligibleSettings = !settings.p2pServerEnabled
            val canAutoEnable =
                eligibleSettings &&
                    !p2pPrefs.getBoolean(KEY_EXPLICITLY_DISABLED, false) &&
                    P2pIdentityStore.getAllPeers(credentialRepository).isNotEmpty()
            return if (canAutoEnable) {
                val updated = settings.copy(p2pServerEnabled = true)
                settingsRepository.saveSettings(updated)
                _p2pAutoEnabledEvents.tryEmit(true)
                updated
            } else {
                settings
            }
        }

        private suspend fun enableListenerAfterPairing() {
            markP2pExplicitlyDisabled(false)
            val current = settingsRepository.getSettings()
            if (!current.p2pServerEnabled) {
                settingsRepository.saveSettings(current.copy(p2pServerEnabled = true))
                _p2pAutoEnabledEvents.tryEmit(true)
            }
            SmsForwarderService.startService(appContext)
            syncListenerState()
        }

        private suspend fun resolveWssRelayConfig(
            settings: dev.zophop.data.AppSettings,
        ): Pair<String, String> {
            val credId = settings.p2pRelayCredentialId.trim()
            if (credId.isNotBlank()) {
                val cred = credentialRepository.getCredentialById(credId)
                if (cred != null) {
                    val url =
                        cred.dataMap["relayUrl"]?.trim()?.takeIf { it.isNotBlank() }
                            ?: cred.dataMap["serverUrl"]?.trim()?.takeIf { it.isNotBlank() }
                            ?: cred.dataMap["url"]?.trim()?.takeIf { it.isNotBlank() }
                            ?: settings.p2pRelayUrl
                    val token =
                        cred.dataMap["token"]?.trim()?.takeIf { it.isNotBlank() }
                            ?: cred.dataMap["password"]?.trim()?.takeIf { it.isNotBlank() }
                            ?: settings.p2pRelayToken
                    return url to token
                }
            }
            return settings.p2pRelayUrl to settings.p2pRelayToken
        }

        suspend fun shouldRunForegroundService(): Boolean {
            val settings = maybeAutoEnableForExistingPeers(settingsRepository.getSettings())
            val (resolvedRelayUrl, _) = resolveWssRelayConfig(settings)
            val relayActive =
                settings.p2pRelayEnabled &&
                    resolvedRelayUrl.isNotBlank()
            return settings.isEnabled ||
                relayActive ||
                settings.p2pServerEnabled ||
                hasActiveP2pTriggerWorkflow()
        }

        suspend fun hasActiveP2pTriggerWorkflow(): Boolean =
            workflowRepository.getActiveWorkflows().any { wf ->
                wf.nodes.any { it.isEnabled && it.type.contains("P2P_MESSAGE_TRIGGER", ignoreCase = true) }
            }

        suspend fun syncListenerState(forceRestart: Boolean = false) {
            syncMutex.withLock {
                val settings = maybeAutoEnableForExistingPeers(settingsRepository.getSettings())
                val identity =
                    P2pIdentityStore.updateIdentitySettings(
                        credentialRepository = credentialRepository,
                        listenPort = settings.p2pListenPort,
                        networkMode = settings.p2pNetworkMode,
                    )
                val endpoints = P2pNetworkUtils.detectLocalEndpoints(identity.listenPort)
                val (resolvedRelayUrl, resolvedRelayToken) = resolveWssRelayConfig(settings)
                val shouldRunRelay =
                    settings.p2pRelayEnabled &&
                        resolvedRelayUrl.isNotBlank()
                relayClient.configure(
                    enabled = shouldRunRelay,
                    rawUrl = resolvedRelayUrl,
                    authToken = resolvedRelayToken,
                    localPeerId = identity.peerId,
                )

                val hasPairing = activePairingSession?.let { System.currentTimeMillis() < it.expiresAtMs } == true
                val shouldRun =
                    hasPairing ||
                        settings.p2pServerEnabled ||
                        hasActiveP2pTriggerWorkflow()

                if (!shouldRun) {
                    stopInternal(identity, endpoints)
                    return
                }

                val wasRunning = tlsServer.isServerRunning()
                val needsRestart =
                    forceRestart ||
                        !wasRunning ||
                        activeServerIdentity?.listenPort != identity.listenPort ||
                        activeServerIdentity?.pinSha256 != identity.pinSha256 ||
                        activeServerIdentity?.networkMode != identity.networkMode

                if (needsRestart) {
                    try {
                        val boundPort = tlsServer.start(identity, identity.listenPort)
                        activeServerIdentity = identity
                        mdnsManager.register(identity, endpoints.vpnEndpoint, endpoints.lanEndpoint)
                        mdnsManager.ensureDiscoveryStarted(identity.peerId)
                        _serverStatus.value =
                            mergeRelayState(
                                P2pServerStatus(
                                    isRunning = true,
                                    port = boundPort,
                                    peerId = identity.peerId,
                                    deviceName = identity.deviceName,
                                    pinSha256 = identity.pinSha256,
                                    keyVersion = identity.keyVersion,
                                    networkMode = identity.networkMode,
                                    vpnEndpoint = endpoints.vpnEndpoint,
                                    lanEndpoint = endpoints.lanEndpoint,
                                ),
                            )
                        scheduleHelloIfEndpointsChanged(endpoints, force = !wasRunning)
                    } catch (e: IOException) {
                        Log.w(TAG, "Failed to start P2P TLS server: ${e.message}")
                        _serverStatus.value =
                            mergeRelayState(
                                P2pServerStatus(
                                    isRunning = false,
                                    port = identity.listenPort,
                                    peerId = identity.peerId,
                                    deviceName = identity.deviceName,
                                    pinSha256 = identity.pinSha256,
                                    keyVersion = identity.keyVersion,
                                    networkMode = identity.networkMode,
                                    vpnEndpoint = endpoints.vpnEndpoint,
                                    lanEndpoint = endpoints.lanEndpoint,
                                    lastError = e.message ?: "Failed to bind P2P TLS port ${identity.listenPort}",
                                ),
                            )
                    }
                } else {
                    mdnsManager.register(identity, endpoints.vpnEndpoint, endpoints.lanEndpoint)
                    mdnsManager.ensureDiscoveryStarted(identity.peerId)
                    _serverStatus.value =
                        _serverStatus.value.copy(
                            isRunning = true,
                            port = tlsServer.boundPort().takeIf { it > 0 } ?: identity.listenPort,
                            peerId = identity.peerId,
                            deviceName = identity.deviceName,
                            pinSha256 = identity.pinSha256,
                            keyVersion = identity.keyVersion,
                            networkMode = identity.networkMode,
                            vpnEndpoint = endpoints.vpnEndpoint,
                            lanEndpoint = endpoints.lanEndpoint,
                            lastError = "",
                        )
                    scheduleHelloIfEndpointsChanged(endpoints, force = false)
                }
            }
        }

        fun stopServer() {
            serviceScope.launch {
                syncMutex.withLock {
                    mdnsManager.stopDiscovery()
                    mdnsManager.unregister()
                    tlsServer.stop()
                    relayClient.disconnect()
                    activeServerIdentity = null
                    _serverStatus.value = _serverStatus.value.copy(isRunning = false)
                }
            }
        }

        private fun stopInternal(
            identity: P2pIdentity,
            endpoints: LocalNetworkEndpoints,
        ) {
            mdnsManager.stopDiscovery()
            mdnsManager.unregister()
            tlsServer.stop()
            activeServerIdentity = null
            _serverStatus.value =
                mergeRelayState(
                    P2pServerStatus(
                        isRunning = false,
                        port = identity.listenPort,
                        peerId = identity.peerId,
                        deviceName = identity.deviceName,
                        pinSha256 = identity.pinSha256,
                        keyVersion = identity.keyVersion,
                        networkMode = identity.networkMode,
                        vpnEndpoint = endpoints.vpnEndpoint,
                        lanEndpoint = endpoints.lanEndpoint,
                    ),
                )
        }

        private fun mergeRelayState(base: P2pServerStatus): P2pServerStatus {
            val relayState = relayClient.state.value
            return base.copy(
                relayEnabled = relayState.isEnabled,
                relayConnected = relayState.isConnected,
                relayUrl = relayState.relayUrl,
                relayLastError = relayState.lastError,
            )
        }

        suspend fun refreshLocalEndpoints(): P2pServerStatus {
            val settings = settingsRepository.getSettings()
            val identity =
                P2pIdentityStore.updateIdentitySettings(
                    credentialRepository = credentialRepository,
                    listenPort = settings.p2pListenPort,
                    networkMode = settings.p2pNetworkMode,
                )
            val endpoints = P2pNetworkUtils.detectLocalEndpoints(identity.listenPort)
            if (tlsServer.isServerRunning()) {
                mdnsManager.register(identity, endpoints.vpnEndpoint, endpoints.lanEndpoint)
            }
            val updated =
                _serverStatus.value.copy(
                    isRunning = tlsServer.isServerRunning(),
                    port = tlsServer.boundPort().takeIf { it > 0 } ?: identity.listenPort,
                    peerId = identity.peerId,
                    deviceName = identity.deviceName,
                    pinSha256 = identity.pinSha256,
                    keyVersion = identity.keyVersion,
                    networkMode = identity.networkMode,
                    vpnEndpoint = endpoints.vpnEndpoint,
                    lanEndpoint = endpoints.lanEndpoint,
                )
            _serverStatus.value = updated
            return updated
        }

        suspend fun onNetworkChanged() {
            withContext(Dispatchers.IO) {
                syncListenerState()
                relayClient.reconnectNow()
                val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                val endpoints = P2pNetworkUtils.detectLocalEndpoints(identity.listenPort)
                announceEndpointsIfChanged(endpoints)
            }
        }

        private fun scheduleHelloIfEndpointsChanged(
            endpoints: LocalNetworkEndpoints,
            force: Boolean,
        ) {
            val pair = endpoints.vpnEndpoint to endpoints.lanEndpoint
            if (!force && pair == lastAnnouncedEndpoints) return
            serviceScope.launch {
                announceEndpointsToPairedPeers(endpoints, force = force)
            }
        }

        private suspend fun announceEndpointsIfChanged(endpoints: LocalNetworkEndpoints) {
            val pair = endpoints.vpnEndpoint to endpoints.lanEndpoint
            if (pair != lastAnnouncedEndpoints) {
                announceEndpointsToPairedPeers(endpoints, force = false)
            }
        }

        suspend fun announceEndpointsToPairedPeers(
            endpointsOverride: LocalNetworkEndpoints? = null,
            force: Boolean = false,
        ): Int =
            withContext(Dispatchers.IO) {
                val peers = P2pIdentityStore.getAllPeers(credentialRepository)
                if (peers.isEmpty()) return@withContext 0
                val identity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                val endpoints = endpointsOverride ?: P2pNetworkUtils.detectLocalEndpoints(identity.listenPort)
                if (endpoints.vpnEndpoint.isBlank() && endpoints.lanEndpoint.isBlank()) {
                    return@withContext 0
                }
                val currentPair = endpoints.vpnEndpoint to endpoints.lanEndpoint
                val endpointsChanged = currentPair != lastAnnouncedEndpoints
                lastAnnouncedEndpoints = currentPair
                val now = currentTimeMsProvider()
                var updatedCount = 0
                for (peer in peers) {
                    val lastHello = lastPeerHelloMs[peer.peerId] ?: 0L
                    val withinCooldown = !force && !endpointsChanged && (now - lastHello < HELLO_ANNOUNCE_COOLDOWN_MS)
                    if (withinCooldown) continue
                    val res = sendPeerHello(peer, localEndpointsOverride = endpoints)
                    if (res.isSuccess) {
                        updatedCount++
                    }
                }
                updatedCount
            }

        private fun observeTrustedMdnsEndpointUpdates() {
            serviceScope.launch {
                mdnsManager.discoveredPeers.collect { discoveredList ->
                    if (discoveredList.isEmpty()) return@collect
                    for (mdns in discoveredList) {
                        val existing = P2pIdentityStore.findPeerByPeerId(credentialRepository, mdns.peerId) ?: continue
                        val incomingPin = P2pCrypto.normalizePin(mdns.pinSha256)
                        val pinMatches =
                            incomingPin.isNotBlank() &&
                                (
                                    P2pCrypto.constantTimeEquals(incomingPin, P2pCrypto.normalizePin(existing.pinSha256)) ||
                                        (
                                            existing.previousPinSha256.isNotBlank() &&
                                                P2pCrypto.constantTimeEquals(
                                                    incomingPin,
                                                    P2pCrypto.normalizePin(existing.previousPinSha256),
                                                )
                                        )
                                )
                        if (!pinMatches) continue
                        val (mergedPrimary, mergedFallback) =
                            P2pIdentityStore.mergeEndpoints(
                                existingPrimary = existing.primaryEndpoint,
                                existingFallback = existing.fallbackEndpoint,
                                incomingVpn = mdns.vpnEndpoint,
                                incomingLan = mdns.lanEndpoint,
                            )
                        val changed =
                            mergedPrimary != existing.primaryEndpoint ||
                                mergedFallback != existing.fallbackEndpoint
                        if (changed) {
                            val updated =
                                P2pIdentityStore.mergePeerEndpoints(
                                    credentialRepository = credentialRepository,
                                    peerId = existing.peerId,
                                    incomingVpnEndpoint = mdns.vpnEndpoint,
                                    incomingLanEndpoint = mdns.lanEndpoint,
                                    deviceName = mdns.deviceName,
                                )
                            if (updated != null) {
                                sendPeerHello(updated)
                            }
                        }
                    }
                }
            }
        }

        suspend fun createPairingSession(
            customVpnEndpointOverride: String = "",
            ttlMs: Long = DEFAULT_PAIRING_TTL_MS,
            role: String = P2pConstants.PAIRING_ROLE_PEER,
        ): ActivePairingSession {
            val settings = settingsRepository.getSettings()
            val identity =
                P2pIdentityStore.updateIdentitySettings(
                    credentialRepository = credentialRepository,
                    listenPort = settings.p2pListenPort,
                    networkMode = settings.p2pNetworkMode,
                )
            val endpoints = P2pNetworkUtils.detectLocalEndpoints(identity.listenPort)
            val resolvedVpn =
                customVpnEndpointOverride
                    .trim()
                    .trimEnd('/')
                    .ifBlank { endpoints.vpnEndpoint }

            val nowMs = currentTimeMsProvider()
            val payload =
                P2pPairingPayload(
                    version = P2pConstants.PROTOCOL_VERSION,
                    peerId = identity.peerId,
                    deviceName = identity.deviceName,
                    pinSha256 = identity.pinSha256,
                    vpnEndpoint = resolvedVpn,
                    lanEndpoint = endpoints.lanEndpoint,
                    port = identity.listenPort,
                    sharedSecret = P2pCrypto.generateSharedSecret(),
                    pairingToken = P2pCrypto.generateNonce(),
                    keyVersion = identity.keyVersion,
                    generatedAtMs = nowMs,
                    username = identity.username,
                    role = role,
                    expiresAtMs = if (role.equals(P2pConstants.PAIRING_ROLE_COMPANION, ignoreCase = true)) nowMs + ttlMs else 0L,
                )
            val session =
                ActivePairingSession(
                    payload = payload,
                    shortPinCode = P2pCrypto.generateShortPairingCode(),
                    expiresAtMs = nowMs + ttlMs,
                )
            activePairingSession = session
            lastExpiredPairingToken = null
            failedPinAttempts.set(0)
            syncListenerState()
            return session
        }

        fun closePairingSession(expectedToken: String? = null) {
            val current = activePairingSession
            if (expectedToken != null && current != null && current.payload.pairingToken != expectedToken) {
                return
            }
            activePairingSession = null
            failedPinAttempts.set(0)
            serviceScope.launch { syncListenerState() }
        }

        fun startMdnsDiscovery(
            forceRestart: Boolean = false,
            clearExistingPeers: Boolean = false,
        ) {
            serviceScope.launch {
                val local = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                if (forceRestart) {
                    mdnsManager.startDiscovery(local.peerId, clearExistingPeers = clearExistingPeers)
                } else {
                    mdnsManager.ensureDiscoveryStarted(local.peerId)
                }
            }
        }

        fun stopMdnsDiscovery() {
            if (!tlsServer.isServerRunning() && activePairingSession == null) {
                mdnsManager.stopDiscovery()
            }
        }

        data class CompanionQrLinkResult(
            val peer: P2pPeerConfig,
            val platform: String = "",
        )

        suspend fun completeCompanionQrScanPairing(
            rawQrText: String,
            customAlias: String = "",
        ): Result<CompanionQrLinkResult> =
            withContext(Dispatchers.IO) {
                val payload =
                    P2pPairingPayload.parse(rawQrText)
                        ?: return@withContext Result.failure(IllegalArgumentException("Invalid ZopHop pairing URI"))
                val existing = P2pIdentityStore.findPeerByPeerId(credentialRepository, payload.peerId)
                completeQrScanPairingInternal(
                    rawQrText = rawQrText,
                    targetCredentialId = existing?.credentialId,
                    customAlias = customAlias,
                    allowOfflineSave = false,
                    role = P2pConstants.PAIRING_ROLE_COMPANION,
                )
            }

        suspend fun completeQrScanPairing(
            rawQrText: String,
            targetCredentialId: String? = null,
            customAlias: String = "",
            allowOfflineSave: Boolean = false,
        ): Result<P2pPeerConfig> =
            completeQrScanPairingInternal(
                rawQrText = rawQrText,
                targetCredentialId = targetCredentialId,
                customAlias = customAlias,
                allowOfflineSave = allowOfflineSave,
                role = P2pConstants.PAIRING_ROLE_PEER,
            ).map { it.peer }

        private val pairingCoordinator: P2pPairingCoordinator by lazy {
            P2pPairingCoordinator(
                credentialRepository = credentialRepository,
                p2pClient = p2pClient,
                profileSyncHelper = profileSyncHelper,
                discoveredMdnsPeers = discoveredMdnsPeers,
                serviceScope = serviceScope,
                buildProfileSyncPayload = ::buildProfileSyncPayload,
                onPairingEnabled = ::enableListenerAfterPairing,
                syncLocalProfileToPeer = { peer -> syncLocalProfileToPeer(peer) },
                sendPeerHello = { peer -> sendPeerHello(peer) },
                mapPairingError = ::mapPairingError,
                pinTokenPrefix = PIN_TOKEN_PREFIX,
            )
        }

        private suspend fun completeQrScanPairingInternal(
            rawQrText: String,
            targetCredentialId: String?,
            customAlias: String,
            allowOfflineSave: Boolean,
            role: String,
        ): Result<CompanionQrLinkResult> =
            pairingCoordinator.completeQrScanPairing(
                rawQrText = rawQrText,
                targetCredentialId = targetCredentialId,
                customAlias = customAlias,
                allowOfflineSave = allowOfflineSave,
                role = role,
            )

        suspend fun completeMdnsPinPairing(
            discoveredPeer: DiscoveredMdnsPeer,
            shortPinCode: String,
            targetCredentialId: String? = null,
            customAlias: String = "",
        ): Result<P2pPeerConfig> =
            pairingCoordinator.completeMdnsPinPairing(
                discoveredPeer = discoveredPeer,
                shortPinCode = shortPinCode,
                targetCredentialId = targetCredentialId,
                customAlias = customAlias,
            )

        suspend fun refreshPeerFromMdns(discoveredPeer: DiscoveredMdnsPeer): Result<P2pPeerConfig> =
            pairingCoordinator.refreshPeerFromMdns(discoveredPeer)

        private fun resolveTrustedMdnsEndpoints(peer: P2pPeerConfig): List<String> =
            pairingCoordinator.resolveTrustedMdnsEndpoints(peer)

        private fun resolveEffectiveRequireVpn(peer: P2pPeerConfig): Boolean =
            peer.requireVpnOverride ?: settingsRepository.getSettings().p2pChatRequireVpn

        suspend fun pingPeer(
            peer: P2pPeerConfig,
            pullPending: Boolean = true,
        ): Result<Pair<P2pHealthResponse, Long>> =
            withContext(Dispatchers.IO) {
                val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                val result =
                    p2pClient.pingPeer(
                        peer = peer,
                        localIdentity = localIdentity,
                        extraEndpoints = resolveTrustedMdnsEndpoints(peer),
                        requireVpn = resolveEffectiveRequireVpn(peer),
                    )
                val health = result.getOrNull()?.first
                if (health != null) {
                    val missingCachedImage =
                        (peer.avatarUri.isNotBlank() && !peer.avatarUri.startsWith("content://") && !java.io.File(peer.avatarUri).exists()) ||
                            (peer.coverUri.isNotBlank() && !peer.coverUri.startsWith("content://") && !java.io.File(peer.coverUri).exists())
                    val needsProfileRefresh =
                        (health.profileUpdatedAt > peer.remoteProfileUpdatedAt) ||
                            (health.deviceName.isNotBlank() && health.deviceName != peer.deviceName) ||
                            (health.username.isNotBlank() && health.username != peer.username) ||
                            missingCachedImage
                    if (pullPending && (health.pendingMessageCount > 0 || needsProfileRefresh)) {
                        pullAndProcessPendingMessages(peer, forceProfileSync = needsProfileRefresh)
                    }
                    if (health.hasActiveLiveLocation) {
                        peerHasActiveLiveLocationListener?.invoke(peer.peerId)
                    }
                }
                result
            }

        suspend fun pullAndProcessPendingMessages(
            peer: P2pPeerConfig,
            forceProfileSync: Boolean = false,
        ): Int =
            withContext(Dispatchers.IO) {
                if (peer.peerId.isBlank() || !inFlightPullPeers.add(peer.peerId)) return@withContext 0
                try {
                    val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                    val extras = resolveTrustedMdnsEndpoints(peer)
                    val requireVpn = resolveEffectiveRequireVpn(peer)
                    var totalPulled = 0
                    var page = 0
                    var hasMore = true
                    while (page < MAX_PULL_PAGES && hasMore) {
                        page++
                        val pullRes =
                            p2pClient.pullPendingMessages(
                                peer = peer,
                                localIdentity = localIdentity,
                                limit = DEFAULT_PULL_LIMIT,
                                extraEndpoints = extras,
                                requireVpn = requireVpn,
                                includeProfile = forceProfileSync && page == 1,
                            )
                        val body = pullRes.getOrNull()
                        if (body == null || body.envelopes.isEmpty()) {
                            hasMore = false
                        } else {
                            val ackedIds = mutableListOf<String>()
                            for (envelope in body.envelopes) {
                                if (processPulledEnvelope(envelope, peer, localIdentity)) {
                                    ackedIds += envelope.messageId
                                    totalPulled++
                                }
                            }
                            if (ackedIds.isNotEmpty()) {
                                p2pClient.ackPulledMessages(
                                    peer = peer,
                                    localIdentity = localIdentity,
                                    messageIds = ackedIds,
                                    extraEndpoints = extras,
                                    requireVpn = requireVpn,
                                )
                            }
                            hasMore = body.hasMore
                        }
                    }
                    totalPulled
                } finally {
                    inFlightPullPeers.remove(peer.peerId)
                }
            }

        @androidx.annotation.VisibleForTesting
        internal suspend fun processPulledEnvelope(
            envelope: P2pEnvelope,
            peer: P2pPeerConfig,
            localIdentity: P2pIdentity,
        ): Boolean {
            val targetMatches =
                envelope.targetPeerId.isBlank() ||
                    envelope.targetPeerId.equals(localIdentity.peerId, ignoreCase = true)
            val validMetadata =
                envelope.senderPeerId.equals(peer.peerId, ignoreCase = true) &&
                    targetMatches &&
                    envelope.messageId.isNotBlank() &&
                    envelope.isEncrypted &&
                    verifyPulledEnvelopeSignature(envelope, peer)
            val plaintext =
                if (validMetadata) {
                    P2pCrypto.decryptE2eePayload(
                        encrypted = envelope.encryptedBody,
                        primarySecret = peer.sharedSecret,
                        previousSecret = peer.previousSharedSecret,
                    )
                } else {
                    null
                } ?: return false

            val allowLoopback = p2pClient.isLoopbackEndpointsAllowed()
            val validVpn = envelope.senderVpnEndpoint.trim().trimEnd('/').takeIf { P2pNetworkUtils.isValidPeerEndpointUrl(it, allowLoopback) }.orEmpty()
            val validLan = envelope.senderLanEndpoint.trim().trimEnd('/').takeIf { P2pNetworkUtils.isValidPeerEndpointUrl(it, allowLoopback) }.orEmpty()
            val senderPrimary = validVpn.ifBlank { validLan }
            val peerIp =
                senderPrimary
                    .substringAfter("://", "")
                    .substringBefore(':')
                    .ifBlank { peer.primaryEndpoint.substringAfter("://", "").substringBefore(':') }
            val vpnIface =
                when {
                    validVpn.isNotBlank() -> "vpn"
                    validLan.isNotBlank() -> "lan"
                    else -> ""
                }
            val inbound =
                P2pInboundMessage(
                    messageId = envelope.messageId,
                    peerId = peer.peerId,
                    peerName = envelope.senderDeviceName.ifBlank { peer.deviceName.ifBlank { peer.name } },
                    peerIp = peerIp,
                    vpnInterface = vpnIface,
                    topic = envelope.topic.ifBlank { P2pConstants.DIRECT_CHAT_TOPIC },
                    body = plaintext,
                    timestamp = sanitizeInboundTimestamp(envelope.timestamp),
                    keyVersion = envelope.keyVersion,
                    credentialId = peer.credentialId,
                    viaWebSocket = false,
                )
            handleInboundMessage(inbound)
            return true
        }

        private fun verifyPulledEnvelopeSignature(
            envelope: P2pEnvelope,
            peer: P2pPeerConfig,
        ): Boolean {
            if (envelope.signature.isBlank() || envelope.nonce.isBlank()) return false
            val unsignedBytes = AppJson.encodeToString(envelope.copy(signature = "")).toByteArray(StandardCharsets.UTF_8)
            val canonical =
                P2pCrypto.buildCanonicalSignaturePayload(
                    method = "POST",
                    path = P2pConstants.PATH_PULL,
                    peerId = envelope.senderPeerId,
                    timestamp = envelope.timestamp,
                    nonce = envelope.nonce,
                    keyVersion = envelope.keyVersion,
                    bodyBytes = unsignedBytes,
                )
            return P2pCrypto.verifyHmacWithRotation(
                signature = envelope.signature,
                canonicalPayload = canonical,
                primarySecret = peer.sharedSecret,
                previousSecret = peer.previousSharedSecret,
            )
        }

        private fun sanitizeInboundTimestamp(
            rawTimestamp: Long,
            nowMs: Long = currentTimeMsProvider(),
        ): Long =
            when {
                rawTimestamp <= 0L -> nowMs
                rawTimestamp > nowMs + MAX_FUTURE_TIMESTAMP_SKEW_MS -> nowMs + MAX_FUTURE_TIMESTAMP_SKEW_MS
                else -> rawTimestamp
            }

        @androidx.annotation.VisibleForTesting
        internal suspend fun countDeliverablePendingForPeer(
            peerId: String,
            isVpnTransport: Boolean,
        ): Int {
            val repo = chatRepository
            val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId)
            return if (peer == null || peer.sharedSecret.isBlank()) {
                0
            } else {
                val canControlSync = canDeliverReactionForPeer(peer, isVpnTransport)
                val pendingProfileCount =
                    if (canControlSync && localIdentity.profileUpdatedAt > peer.syncedLocalProfileUpdatedAt) 1 else 0
                if (repo == null) {
                    pendingProfileCount
                } else {
                    val deliverableMsgs = filterDeliverableQueuedMessagesForPeer(peer, isVpnTransport).size
                    val reactionCount = repo.getPendingOutgoingReactionsForPeer(peerId).size
                    val deleteCount = repo.getPendingDeleteMessagesForPeer(peerId).size
                    val editCount = repo.getPendingEditMessagesForPeer(peerId).size
                    val deliverableReactions = if (reactionCount > 0 && canControlSync) reactionCount else 0
                    val deliverableDeletes = if (deleteCount > 0 && canControlSync) deleteCount else 0
                    val deliverableEdits = if (editCount > 0 && canControlSync) editCount else 0
                    deliverableMsgs + deliverableReactions + deliverableDeletes + deliverableEdits + pendingProfileCount
                }
            }
        }

        private fun canDeliverReactionForPeer(
            peer: P2pPeerConfig,
            isVpnTransport: Boolean,
        ): Boolean {
            val settings = settingsRepository.getSettings()
            val policy = resolveEffectivePolicy(peer, settings)
            return !policy.requireVpn || isVpnTransport
        }

        @androidx.annotation.VisibleForTesting
        internal suspend fun buildPullEnvelopesForPeer(
            peerId: String,
            limit: Int,
            isVpnTransport: Boolean = false,
        ): List<P2pEnvelope> {
            val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return emptyList()
            if (peer.sharedSecret.isBlank()) return emptyList()
            val safeLimit = limit.coerceIn(1, 100)
            val queued = filterDeliverableQueuedMessagesForPeer(peer, isVpnTransport).take(safeLimit)
            val repo = chatRepository
            val canControlSync = canDeliverReactionForPeer(peer, isVpnTransport)
            val controlLimit = (safeLimit - queued.size).coerceAtLeast(0)
            val batch = loadPullControlBatch(repo, peerId, controlLimit, canControlSync)
            val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            val totalItems = queued.size + batch.totalCount
            val needsProfileSync =
                canControlSync &&
                    localIdentity.profileUpdatedAt > peer.syncedLocalProfileUpdatedAt &&
                    totalItems < safeLimit
            if (totalItems == 0 && !needsProfileSync) {
                return emptyList()
            }
            val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(localIdentity.listenPort)
            return buildList {
                addAll(createQueuedMessageEnvelopes(queued, peer, localIdentity, localEndpoints))
                addAll(createReactionEnvelopes(batch.reactions, peer, localIdentity, localEndpoints))
                addAll(createDeleteEnvelopes(batch.deletes, peer, localIdentity, localEndpoints))
                addAll(createEditEnvelopes(batch.edits, peer, localIdentity, localEndpoints))
                if (needsProfileSync) {
                    add(createProfileSyncEnvelope(peer, localIdentity, localEndpoints))
                }
            }
        }

        private data class PullControlBatch(
            val reactions: List<ChatReactionEntity> = emptyList(),
            val deletes: List<ChatMessageEntity> = emptyList(),
            val edits: List<ChatMessageEntity> = emptyList(),
        ) {
            val totalCount: Int
                get() = reactions.size + deletes.size + edits.size
        }

        private suspend fun loadPullControlBatch(
            repo: ChatRepository?,
            peerId: String,
            limit: Int,
            canControlSync: Boolean,
        ): PullControlBatch {
            if (repo == null || limit <= 0 || !canControlSync) {
                return PullControlBatch()
            }
            val reactions = repo.getPendingOutgoingReactionsForPeer(peerId).take(limit)
            val remainingAfterReactions = (limit - reactions.size).coerceAtLeast(0)
            val deletes =
                if (remainingAfterReactions > 0) {
                    repo.getPendingDeleteMessagesForPeer(peerId).take(remainingAfterReactions)
                } else {
                    emptyList()
                }
            val remainingAfterDeletes = (remainingAfterReactions - deletes.size).coerceAtLeast(0)
            val edits =
                if (remainingAfterDeletes > 0) {
                    repo.getPendingEditMessagesForPeer(peerId).take(remainingAfterDeletes)
                } else {
                    emptyList()
                }
            return PullControlBatch(reactions = reactions, deletes = deletes, edits = edits)
        }

        private fun createQueuedMessageEnvelopes(
            queued: List<ChatMessageEntity>,
            peer: P2pPeerConfig,
            localIdentity: P2pIdentity,
            localEndpoints: dev.zophop.plugin.p2p.LocalNetworkEndpoints,
        ): List<P2pEnvelope> =
            P2pEnvelopeFactory.createQueuedMessageEnvelopes(
                appContext = appContext,
                queued = queued,
                peer = peer,
                localIdentity = localIdentity,
                localEndpoints = localEndpoints,
                nowMs = currentTimeMsProvider,
            )

        private fun createReactionEnvelopes(
            pendingReactions: List<ChatReactionEntity>,
            peer: P2pPeerConfig,
            localIdentity: P2pIdentity,
            localEndpoints: dev.zophop.plugin.p2p.LocalNetworkEndpoints,
        ): List<P2pEnvelope> =
            P2pEnvelopeFactory.createReactionEnvelopes(
                pendingReactions = pendingReactions,
                peer = peer,
                localIdentity = localIdentity,
                localEndpoints = localEndpoints,
                nowMs = currentTimeMsProvider,
            )

        private fun createDeleteEnvelopes(
            pendingDeletes: List<ChatMessageEntity>,
            peer: P2pPeerConfig,
            localIdentity: P2pIdentity,
            localEndpoints: dev.zophop.plugin.p2p.LocalNetworkEndpoints,
        ): List<P2pEnvelope> =
            P2pEnvelopeFactory.createDeleteEnvelopes(
                pendingDeletes = pendingDeletes,
                peer = peer,
                localIdentity = localIdentity,
                localEndpoints = localEndpoints,
                nowMs = currentTimeMsProvider,
            )

        private fun createEditEnvelopes(
            pendingEdits: List<ChatMessageEntity>,
            peer: P2pPeerConfig,
            localIdentity: P2pIdentity,
            localEndpoints: dev.zophop.plugin.p2p.LocalNetworkEndpoints,
        ): List<P2pEnvelope> =
            P2pEnvelopeFactory.createEditEnvelopes(
                pendingEdits = pendingEdits,
                peer = peer,
                localIdentity = localIdentity,
                localEndpoints = localEndpoints,
                nowMs = currentTimeMsProvider,
            )

        private fun createProfileSyncEnvelope(
            peer: P2pPeerConfig,
            localIdentity: P2pIdentity,
            localEndpoints: dev.zophop.plugin.p2p.LocalNetworkEndpoints,
        ): P2pEnvelope =
            P2pEnvelopeFactory.createProfileSyncEnvelope(
                peer = peer,
                localIdentity = localIdentity,
                localEndpoints = localEndpoints,
                profilePayload = buildProfileSyncPayload(localIdentity),
            )

        private suspend fun buildForcedProfileEnvelopeForPeer(
            peerId: String,
            isVpnTransport: Boolean,
        ): P2pEnvelope? {
            val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return null
            if (peer.sharedSecret.isBlank()) return null
            if (!canDeliverReactionForPeer(peer, isVpnTransport)) return null
            val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(localIdentity.listenPort)
            val ts = localIdentity.profileUpdatedAt.takeIf { it > 0L } ?: currentTimeMsProvider()
            val payload =
                buildProfileSyncPayload(localIdentity).let {
                    if (it.profileUpdatedAt > 0L) it else it.copy(profileUpdatedAt = ts)
                }
            return P2pClient.createSignedEncryptedEnvelope(
                peer = peer,
                localIdentity = localIdentity,
                messageId = "${P2pConstants.PROFILE_EVENT_ID_PREFIX}$ts",
                topic = P2pConstants.PROFILE_SYNC_TOPIC,
                body = AppJson.encodeToString(payload),
                messageTimestampMs = ts,
                localVpnEndpoint = localEndpoints.vpnEndpoint,
                localLanEndpoint = localEndpoints.lanEndpoint,
            )
        }

        private suspend fun filterDeliverableQueuedMessagesForPeer(
            peer: P2pPeerConfig,
            isVpnTransport: Boolean,
        ): List<ChatMessageEntity> {
            val repo = chatRepository ?: return emptyList()
            val queued = repo.getQueuedOutgoingMessagesForPeer(peer.peerId)
            if (queued.isEmpty()) return emptyList()
            val settings = settingsRepository.getSettings()
            val policyCache = HashMap<EffectivePeerDeliveryPolicy, Boolean>()
            return queued.filter { msg ->
                val payloadObj = ChatRichContentCodec.parsePayload(msg.payloadJson)
                val requiresStreamTransfer =
                    payloadObj != null &&
                        payloadObj.sizeBytes > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES &&
                        payloadObj.blobId.isBlank()
                if (requiresStreamTransfer) {
                    false
                } else {
                    val msgPolicy = resolveEffectivePolicy(peer, settings, msg.preconditionIdsJson)
                    policyCache.getOrPut(msgPolicy) {
                        val vpnAllowed = !msgPolicy.requireVpn || isVpnTransport
                        if (!vpnAllowed) {
                            false
                        } else if (msgPolicy.preconditionIds.isEmpty()) {
                            true
                        } else {
                            evaluateAttachedVaultPreconditions(msgPolicy) is PreconditionResult.Passed
                        }
                    }
                }
            }
        }

        private fun triggerOpportunisticPeerSync(peerId: String) {
            if (peerId.isBlank()) return
            val now = currentTimeMsProvider()
            val last = lastPeerOpportunisticSyncMs[peerId] ?: 0L
            if (now - last < OPPORTUNISTIC_SYNC_DEBOUNCE_MS) return
            lastPeerOpportunisticSyncMs[peerId] = now
            serviceScope.launch {
                val repo = chatRepository
                val count = repo?.countQueuedOutgoingMessagesForPeer(peerId) ?: 0
                val reactionCount = repo?.getPendingOutgoingReactionsForPeer(peerId)?.size ?: 0
                val deleteCount = repo?.getPendingDeleteMessagesForPeer(peerId)?.size ?: 0
                val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId)
                val needsProfileSync = peer != null && localIdentity.profileUpdatedAt > peer.syncedLocalProfileUpdatedAt
                val hasPendingChatData = count > 0 || reactionCount > 0 || deleteCount > 0
                if (hasPendingChatData || needsProfileSync) {
                    syncPendingChatMessages(targetPeerId = peerId, ignoreBackoff = true)
                }
            }
        }

        suspend fun sendTypingSignal(
            peer: P2pPeerConfig,
            chatId: String,
            isTyping: Boolean,
        ): Result<P2pDeliveryOutcome> =
            withContext(Dispatchers.IO) {
                val payload = dev.zophop.plugin.p2p.P2pTypingSignalPayload(chatId = chatId, isTyping = isTyping)
                val json = AppJson.encodeToString(payload)
                sendDirectChatMessage(
                    peer = peer,
                    body = json,
                    topic = P2pConstants.TYPING_SIGNAL_TOPIC,
                    requireVpn = false,
                    timeoutSecondsOverride = 4L,
                )
            }

        suspend fun sendDirectChatMessage(
            peer: P2pPeerConfig,
            body: String,
            topic: String = P2pConstants.DIRECT_CHAT_TOPIC,
            messageId: String = "",
            requireVpn: Boolean = false,
            timeoutSecondsOverride: Long? = null,
            onTransportSent: (() -> Unit)? = null,
        ): Result<P2pDeliveryOutcome> =
            withContext(Dispatchers.IO) {
                val trimmedBody = body.trim()
                if (trimmedBody.isBlank()) {
                    return@withContext Result.failure(IllegalArgumentException("Message body cannot be blank"))
                }
                val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(localIdentity.listenPort)
                val liveExtras = resolveTrustedMdnsEndpoints(peer)
                val timeoutSec =
                    timeoutSecondsOverride
                        ?: if (trimmedBody.length > LARGE_PAYLOAD_THRESHOLD_CHARS) 25L else 10L
                val outcome =
                    p2pClient.sendMessage(
                        P2pMessageSendRequest(
                            peer = peer,
                            localIdentity = localIdentity,
                            topic = topic,
                            body = trimmedBody,
                            messageId = messageId,
                            transport = "HTTPS",
                            encryptPayload = true,
                            requireVpn = requireVpn,
                            extraEndpoints = liveExtras,
                            localVpnEndpoint = localEndpoints.vpnEndpoint,
                            localLanEndpoint = localEndpoints.lanEndpoint,
                            timeoutSeconds = timeoutSec,
                            onTransportSent = onTransportSent,
                        ),
                    )
                if (outcome.isSuccess) {
                    val secondaryCandidate =
                        (listOf(peer.primaryEndpoint, peer.fallbackEndpoint) + liveExtras)
                            .map { it.trim().trimEnd('/') }
                            .firstOrNull { it.isNotBlank() && it != outcome.endpointUsed }
                            .orEmpty()
                    P2pIdentityStore.recordSuccessfulEndpoint(
                        credentialRepository = credentialRepository,
                        peerId = peer.peerId,
                        endpointUsed = outcome.endpointUsed,
                        secondaryCandidateEndpoint = secondaryCandidate,
                        lastSeenAt = System.currentTimeMillis(),
                    )
                    return@withContext Result.success(outcome)
                }

                val relayResult =
                    if (!requireVpn) {
                        sendViaWssRelayIfEnabled(
                            peer = peer,
                            localIdentity = localIdentity,
                            topic = topic,
                            body = trimmedBody,
                            messageId = messageId.ifBlank { java.util.UUID.randomUUID().toString() },
                            localEndpoints = localEndpoints,
                            timeoutSeconds = timeoutSec,
                            onTransportSent = onTransportSent,
                        )
                    } else {
                        null
                    }
                if (relayResult != null && relayResult.isSuccess) {
                    relayResult
                } else {
                    val reason =
                        relayResult?.exceptionOrNull()?.message
                            ?: outcome.errorReason.ifBlank { "Failed to send P2P message" }
                    Result.failure(IOException(reason))
                }
            }

        suspend fun getLocalPeerId(): String =
            withContext(Dispatchers.IO) {
                P2pIdentityStore.ensureLocalIdentity(credentialRepository).peerId
            }

        suspend fun getPeerConfig(peerId: String): P2pPeerConfig? =
            withContext(Dispatchers.IO) {
                P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId)
            }

        suspend fun getAllPeers(): List<P2pPeerConfig> =
            withContext(Dispatchers.IO) {
                P2pIdentityStore.getAllPeers(credentialRepository)
            }

        suspend fun resolvePeerDisplayName(
            peerId: String,
            fallbackName: String = "",
        ): String =
            withContext(Dispatchers.IO) {
                val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId)
                peer?.deviceName?.ifBlank { peer.name }
                    ?: fallbackName.ifBlank { "Peer ${peerId.take(6)}" }
            }

        suspend fun sendCallSignalToPeer(
            peerId: String,
            body: String,
        ): Result<String> =
            withContext(Dispatchers.IO) {
                val peer =
                    P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId)
                        ?: return@withContext Result.failure(IllegalArgumentException("Unknown peer: $peerId"))
                val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(localIdentity.listenPort)
                val liveExtras = resolveTrustedMdnsEndpoints(peer)
                val requireVpn = resolveEffectiveRequireVpn(peer)
                val msgId = java.util.UUID.randomUUID().toString()
                val outcome =
                    p2pClient.sendMessage(
                        P2pMessageSendRequest(
                            peer = peer,
                            localIdentity = localIdentity,
                            topic = P2pConstants.CALL_SIGNAL_TOPIC,
                            body = body,
                            messageId = msgId,
                            transport = "AUTO",
                            encryptPayload = true,
                            requireVpn = requireVpn,
                            extraEndpoints = liveExtras,
                            localVpnEndpoint = localEndpoints.vpnEndpoint,
                            localLanEndpoint = localEndpoints.lanEndpoint,
                            timeoutSeconds = 4L,
                        ),
                    )
                if (outcome.isSuccess) {
                    return@withContext Result.success(outcome.endpointUsed)
                }

                val relayResult =
                    if (!requireVpn) {
                        sendViaWssRelayIfEnabled(
                            peer = peer,
                            localIdentity = localIdentity,
                            topic = P2pConstants.CALL_SIGNAL_TOPIC,
                            body = body,
                            messageId = msgId,
                            localEndpoints = localEndpoints,
                            timeoutSeconds = 6L,
                        )
                    } else {
                        null
                    }
                if (relayResult != null && relayResult.isSuccess) {
                    Result.success(relayResult.getOrThrow().endpointUsed)
                } else {
                    val reason =
                        relayResult?.exceptionOrNull()?.message
                            ?: outcome.errorReason.ifBlank { "Failed to send call signal" }
                    Result.failure(IOException(reason))
                }
            }

        suspend fun sendFileTransferSignalToPeer(
            peerId: String,
            body: String,
        ): Result<String> =
            withContext(Dispatchers.IO) {
                val peer =
                    P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId)
                        ?: return@withContext Result.failure(IllegalArgumentException("Unknown peer: $peerId"))
                val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(localIdentity.listenPort)
                val liveExtras = resolveTrustedMdnsEndpoints(peer)
                val requireVpn = resolveEffectiveRequireVpn(peer)
                val msgId = java.util.UUID.randomUUID().toString()
                val outcome =
                    p2pClient.sendMessage(
                        P2pMessageSendRequest(
                            peer = peer,
                            localIdentity = localIdentity,
                            topic = P2pConstants.FILE_TRANSFER_SIGNAL_TOPIC,
                            body = body,
                            messageId = msgId,
                            transport = "AUTO",
                            encryptPayload = true,
                            requireVpn = requireVpn,
                            extraEndpoints = liveExtras,
                            localVpnEndpoint = localEndpoints.vpnEndpoint,
                            localLanEndpoint = localEndpoints.lanEndpoint,
                            timeoutSeconds = 4L,
                        ),
                    )
                if (outcome.isSuccess) {
                    return@withContext Result.success(outcome.endpointUsed)
                }

                val relayResult =
                    if (!requireVpn) {
                        sendViaWssRelayIfEnabled(
                            peer = peer,
                            localIdentity = localIdentity,
                            topic = P2pConstants.FILE_TRANSFER_SIGNAL_TOPIC,
                            body = body,
                            messageId = msgId,
                            localEndpoints = localEndpoints,
                            timeoutSeconds = 6L,
                        )
                    } else {
                        null
                    }
                if (relayResult != null && relayResult.isSuccess) {
                    Result.success(relayResult.getOrThrow().endpointUsed)
                } else {
                    val reason =
                        relayResult?.exceptionOrNull()?.message
                            ?: outcome.errorReason.ifBlank { "Failed to send file transfer signal" }
                    Result.failure(IOException(reason))
                }
            }

        suspend fun isPeerReachableForDirectP2p(peerId: String): Boolean =
            withContext(Dispatchers.IO) {
                val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return@withContext false
                if (pingPeer(peer, pullPending = false).isSuccess) {
                    true
                } else {
                    val settings = settingsRepository.getSettings()
                    !resolveEffectiveRequireVpn(peer) &&
                        settings.p2pRelayEnabled &&
                        settings.p2pRelayUrl.isNotBlank() &&
                        relayClient.state.value.isConnected
                }
            }

        @Suppress("LongParameterList")
        private suspend fun sendViaWssRelayIfEnabled(
            peer: P2pPeerConfig,
            localIdentity: P2pIdentity,
            topic: String,
            body: String,
            messageId: String,
            localEndpoints: LocalNetworkEndpoints,
            timeoutSeconds: Long,
            onTransportSent: (() -> Unit)? = null,
        ): Result<P2pDeliveryOutcome>? {
            val settings = settingsRepository.getSettings()
            return when {
                !settings.p2pRelayEnabled || settings.p2pRelayUrl.isBlank() -> null
                peer.peerId.isBlank() || peer.sharedSecret.isBlank() ->
                    Result.failure(IOException("Peer credentials missing for WSS relay"))
                else -> {
                    val envelope =
                        P2pClient.createSignedEncryptedEnvelope(
                            peer = peer,
                            localIdentity = localIdentity,
                            messageId = messageId,
                            topic = topic,
                            body = body,
                            messageTimestampMs = System.currentTimeMillis(),
                            localVpnEndpoint = localEndpoints.vpnEndpoint,
                            localLanEndpoint = localEndpoints.lanEndpoint,
                            canonicalPath = P2pConstants.PATH_RELAY_WS,
                        )
                    val relayOutcome =
                        relayClient.sendEnvelope(
                            rawUrl = settings.p2pRelayUrl,
                            authToken = settings.p2pRelayToken,
                            localPeerId = localIdentity.peerId,
                            envelope = envelope,
                            timeoutSeconds = timeoutSeconds,
                        )
                    if (relayOutcome.isSuccess) {
                        onTransportSent?.invoke()
                        Result.success(
                            P2pDeliveryOutcome(
                                isSuccess = true,
                                endpointUsed = relayOutcome.endpointUsed,
                                ack =
                                    P2pMessageAck(
                                        status = relayOutcome.deliveryStatus.ifBlank { "ok" },
                                        messageId = envelope.messageId,
                                        receiverPeerId = peer.peerId,
                                    ),
                            ),
                        )
                    } else {
                        Result.failure(IOException(relayOutcome.errorReason.ifBlank { "WSS relay delivery failed" }))
                    }
                }
            }
        }

        suspend fun updatePeerDeliveryPolicy(
            peerId: String,
            requireVpnOverride: Boolean?,
            requireHealthCheckOverride: Boolean?,
            preconditionIds: List<String>,
            maxAutoRetriesOverride: Int?,
        ): P2pPeerConfig? {
            val updated =
                P2pIdentityStore.updatePeerDeliveryPolicy(
                    credentialRepository = credentialRepository,
                    peerId = peerId,
                    requireVpnOverride = requireVpnOverride,
                    requireHealthCheckOverride = requireHealthCheckOverride,
                    preconditionIds = preconditionIds,
                    maxAutoRetriesOverride = maxAutoRetriesOverride,
                )
            if (updated != null) {
                serviceScope.launch {
                    syncPendingChatMessages(targetPeerId = peerId, ignoreBackoff = true)
                }
            }
            return updated
        }

        internal var blobServerCapabilityChecker: (suspend (String) -> Boolean)? = null

        private val chatSyncCoordinator: dev.zophop.p2p.handlers.P2pChatSyncCoordinator by lazy {
            dev.zophop.p2p.handlers.P2pChatSyncCoordinator(
                appContext = appContext,
                settingsRepository = settingsRepository,
                credentialRepository = credentialRepository,
                chatRepository = chatRepository,
                preconditionRepository = preconditionRepository,
                p2pClient = p2pClient,
                serviceScope = serviceScope,
                host =
                    object : dev.zophop.p2p.handlers.P2pChatSyncHost {
                        override fun nowMs(): Long = currentTimeMsProvider()

                        override fun evaluator(): PreconditionEvaluator = resolvedEvaluator

                        override fun transferEngine(): P2pMediaTransferEngine = resolvedTransferEngine

                        override fun fileTransferHandler(): P2pFileTransferHandler? = p2pFileTransferHandler

                        override fun schedulerHook(): ((Context, Long) -> Unit)? = schedulerHook

                        override fun blobServerCapabilityChecker(): (suspend (String) -> Boolean)? = blobServerCapabilityChecker

                        override fun resolveEffectiveRequireVpn(peer: P2pPeerConfig): Boolean =
                            this@P2pServiceManager.resolveEffectiveRequireVpn(peer)

                        override fun resolveTrustedMdnsEndpoints(peer: P2pPeerConfig): List<String> =
                            this@P2pServiceManager.resolveTrustedMdnsEndpoints(peer)

                        override suspend fun isPeerReachable(peerId: String): Boolean =
                            isPeerReachableForDirectP2p(peerId)

                        override fun createQueuedEnvelopes(
                            queued: List<ChatMessageEntity>,
                            peer: P2pPeerConfig,
                            localIdentity: P2pIdentity,
                            localEndpoints: LocalNetworkEndpoints,
                        ): List<P2pEnvelope> =
                            createQueuedMessageEnvelopes(queued, peer, localIdentity, localEndpoints)

                        override fun createProfileEnvelope(
                            peer: P2pPeerConfig,
                            localIdentity: P2pIdentity,
                            localEndpoints: LocalNetworkEndpoints,
                        ): P2pEnvelope =
                            createProfileSyncEnvelope(peer, localIdentity, localEndpoints)

                        override suspend fun syncReactions(
                            repo: ChatRepository,
                            targetPeerId: String?,
                            settings: AppSettings,
                        ) = syncPendingReactions(repo, targetPeerId, settings)

                        override suspend fun syncDeletes(
                            repo: ChatRepository,
                            targetPeerId: String?,
                            settings: AppSettings,
                        ) = syncPendingDeletes(repo, targetPeerId, settings)

                        override suspend fun syncEdits(
                            repo: ChatRepository,
                            targetPeerId: String?,
                            settings: AppSettings,
                        ) = syncPendingEdits(repo, targetPeerId, settings)

                        override suspend fun syncProfiles(
                            targetPeerId: String?,
                            settings: AppSettings,
                        ) = syncPendingProfiles(targetPeerId, settings)

                        override suspend fun pingPeer(
                            peer: P2pPeerConfig,
                            pullPending: Boolean,
                        ): Result<Pair<P2pHealthResponse, Long>> =
                            this@P2pServiceManager.pingPeer(peer, pullPending)

                        override fun encodeWirePayloadForMessage(message: ChatMessageEntity): String? =
                            this@P2pServiceManager.encodeWirePayloadForMessage(message)

                        override suspend fun sendDirectMessage(
                            peer: P2pPeerConfig,
                            body: String,
                            topic: String,
                            messageId: String,
                            requireVpn: Boolean,
                            timeoutSecondsOverride: Long?,
                            onTransportSent: (() -> Unit)?,
                        ): Result<P2pDeliveryOutcome> =
                            sendDirectChatMessage(
                                peer = peer,
                                body = body,
                                topic = topic,
                                messageId = messageId,
                                requireVpn = requireVpn,
                                timeoutSecondsOverride = timeoutSecondsOverride,
                                onTransportSent = onTransportSent,
                            )
                    },
            )
        }

        suspend fun enqueueAndSyncOutgoingMessage(message: ChatMessageEntity) =
            chatSyncCoordinator.enqueueAndSyncOutgoingMessage(message)

        suspend fun retryChatMessage(messageId: String) =
            chatSyncCoordinator.retryChatMessage(messageId)

        suspend fun retryQueuedChatMessages(targetPeerId: String? = null) =
            chatSyncCoordinator.retryQueuedChatMessages(targetPeerId)

        suspend fun pauseChatTransfer(messageId: String) =
            chatSyncCoordinator.pauseChatTransfer(messageId)

        suspend fun cancelQueuedChatMessage(messageId: String) =
            chatSyncCoordinator.cancelQueuedChatMessage(messageId)

        suspend fun syncPendingChatMessages(
            targetPeerId: String? = null,
            ignoreBackoff: Boolean = false,
        ): ChatSyncSummary = chatSyncCoordinator.syncPendingChatMessages(targetPeerId, ignoreBackoff)

        private suspend fun evaluatePeerPreconditions(policy: EffectivePeerDeliveryPolicy): PreconditionResult =
            chatSyncCoordinator.evaluatePeerPreconditions(policy)

        private suspend fun evaluateAttachedVaultPreconditions(policy: EffectivePeerDeliveryPolicy): PreconditionResult =
            chatSyncCoordinator.evaluateAttachedVaultPreconditions(policy)

        private fun resolveEffectivePolicy(
            peer: P2pPeerConfig?,
            settings: AppSettings,
            preconditionIdsJson: String = "",
        ): EffectivePeerDeliveryPolicy =
            chatSyncCoordinator.resolveEffectivePolicy(peer, settings, preconditionIdsJson)

        fun scheduleChatSync(delayMs: Long = 10_000L) =
            chatSyncCoordinator.scheduleChatSync(delayMs)

        suspend fun syncOutgoingMessageById(messageId: String): Boolean =
            chatSyncCoordinator.syncOutgoingMessageById(messageId)

        private suspend fun isBlobServerSupported(peerId: String?): Boolean =
            chatSyncCoordinator.isBlobServerSupported(peerId)

        private suspend fun resolveBlobServerUrl(peer: P2pPeerConfig? = null): String =
            chatSyncCoordinator.resolveBlobServerUrl(peer)

        suspend fun handleP2pTransferExhausted(
            messageId: String,
            transferId: String,
            reason: String,
        ) = chatSyncCoordinator.handleP2pTransferExhausted(messageId, transferId, reason)

        suspend fun sendReadReceiptsForChat(chatId: String) =
            chatSyncCoordinator.sendReadReceiptsForChat(chatId)

        suspend fun sendReplyFromNotification(
            chatId: String,
            chatTitle: String,
            peerId: String = "",
            body: String,
        ): ChatMessageEntity? =
            chatSyncCoordinator.sendReplyFromNotification(chatId, chatTitle, peerId, body)

        fun createPingClient(peer: P2pPeerConfig): okhttp3.OkHttpClient = p2pClient.createPingClient(peer)

        suspend fun pingPeerPacket(
            peer: P2pPeerConfig,
            sequence: Int,
            existingClient: okhttp3.OkHttpClient? = null,
        ): P2pPingPacketResult =
            withContext(Dispatchers.IO) {
                val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                val sample =
                    p2pClient.pingSinglePacket(
                        peer = peer,
                        localIdentity = localIdentity,
                        sequence = sequence,
                        existingClient = existingClient,
                        extraEndpoints = resolveTrustedMdnsEndpoints(peer),
                        requireVpn = resolveEffectiveRequireVpn(peer),
                    )
                val health = sample.health
                if (sample.isSuccess && health != null && health.pendingMessageCount > 0) {
                    serviceScope.launch { pullAndProcessPendingMessages(peer) }
                }
                sample
            }

        suspend fun sendPeerHello(
            peer: P2pPeerConfig,
            localEndpointsOverride: LocalNetworkEndpoints? = null,
        ): Result<P2pPeerConfig> =
            withContext(Dispatchers.IO) {
                val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                val localEndpoints = localEndpointsOverride ?: P2pNetworkUtils.detectLocalEndpoints(localIdentity.listenPort)
                p2pClient.sendHello(
                    peer = peer,
                    localIdentity = localIdentity,
                    localVpnEndpoint = localEndpoints.vpnEndpoint,
                    localLanEndpoint = localEndpoints.lanEndpoint,
                    extraEndpoints = resolveTrustedMdnsEndpoints(peer),
                    requireVpn = resolveEffectiveRequireVpn(peer),
                ).map { resp ->
                    val allowLoopback = p2pClient.isLoopbackEndpointsAllowed()
                    val validVpn =
                        resp.receiverVpnEndpoint.trim().trimEnd('/').takeIf {
                            P2pNetworkUtils.isValidPeerEndpointUrl(it, allowLoopback)
                        }.orEmpty()
                    val validLan =
                        resp.receiverLanEndpoint.trim().trimEnd('/').takeIf {
                            P2pNetworkUtils.isValidPeerEndpointUrl(it, allowLoopback)
                        }.orEmpty()
                    val mergedPeer =
                        if (validVpn.isNotBlank() || validLan.isNotBlank() || resp.receiverDeviceName.isNotBlank()) {
                            P2pIdentityStore.mergePeerEndpoints(
                                credentialRepository = credentialRepository,
                                peerId = peer.peerId,
                                incomingVpnEndpoint = validVpn,
                                incomingLanEndpoint = validLan,
                                deviceName = resp.receiverDeviceName,
                                lastSeenAt = currentTimeMsProvider(),
                            ) ?: peer
                        } else {
                            peer
                        }
                    val normalizedRemoteUsername =
                        resp.receiverUsername
                            .takeIf { it.isNotBlank() && P2pIdentityStore.isValidUsername(it) }
                            ?.let(P2pIdentityStore::normalizeUsername)
                            .orEmpty()
                    val updatedPeer =
                        if (normalizedRemoteUsername.isNotBlank() && normalizedRemoteUsername != mergedPeer.username) {
                            P2pIdentityStore.credentialToPeer(
                                P2pIdentityStore.upsertPeer(
                                    credentialRepository = credentialRepository,
                                    peer = mergedPeer.copy(username = normalizedRemoteUsername),
                                    targetCredentialId = mergedPeer.credentialId,
                                ),
                            )
                        } else {
                            mergedPeer
                        }
                    lastPeerHelloMs[peer.peerId] = currentTimeMsProvider()
                    if (resp.pendingMessageCount > 0) {
                        serviceScope.launch { pullAndProcessPendingMessages(updatedPeer) }
                    }
                    if (localIdentity.profileUpdatedAt > updatedPeer.syncedLocalProfileUpdatedAt) {
                        serviceScope.launch { syncLocalProfileToPeer(updatedPeer) }
                    }
                    updatedPeer
                }
            }

        suspend fun rotatePeerSecret(peer: P2pPeerConfig): Result<P2pPeerConfig> =
            withContext(Dispatchers.IO) {
                val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                val newSecret = P2pCrypto.generateSharedSecret()
                val nextVersion = peer.keyVersion + 1
                val res =
                    p2pClient.sendRotateKey(
                        peer = peer,
                        localIdentity = localIdentity,
                        newSharedSecret = newSecret,
                        newKeyVersion = nextVersion,
                        extraEndpoints = resolveTrustedMdnsEndpoints(peer),
                        requireVpn = resolveEffectiveRequireVpn(peer),
                    )
                res.map {
                    P2pIdentityStore.applyPeerKeyRotation(
                        credentialRepository = credentialRepository,
                        peerId = peer.peerId,
                        newSharedSecret = newSecret,
                        newKeyVersion = nextVersion,
                    ) ?: peer
                }
            }

        suspend fun rotateLocalIdentityAndNotifyPeers(): Pair<P2pIdentity, Int> =
            withContext(Dispatchers.IO) {
                val oldPeers = P2pIdentityStore.getAllPeers(credentialRepository)
                val rotatedIdentity = P2pIdentityStore.rotateLocalIdentityCert(credentialRepository)
                syncListenerState(forceRestart = true)

                var notified = 0
                for (peer in oldPeers) {
                    val res =
                        p2pClient.sendRotateKey(
                            peer = peer,
                            localIdentity = rotatedIdentity,
                            newPinSha256 = rotatedIdentity.pinSha256,
                            newKeyVersion = rotatedIdentity.keyVersion,
                            extraEndpoints = resolveTrustedMdnsEndpoints(peer),
                            requireVpn = resolveEffectiveRequireVpn(peer),
                        )
                    if (res.isSuccess) {
                        notified++
                    }
                }
                rotatedIdentity to notified
            }

        @androidx.annotation.VisibleForTesting
        internal fun validatePairingToken(token: String): ActivePairingValidationResult {
            val session = activePairingSession
            val nowMs = currentTimeMsProvider()
            val expired = session != null && nowMs > session.expiresAtMs
            if (expired) {
                lastExpiredPairingToken = session.payload.pairingToken
                activePairingSession = null
            }

            val result =
                when {
                    session == null &&
                        token.isNotBlank() &&
                        lastExpiredPairingToken?.let { P2pCrypto.constantTimeEquals(token, it) } == true ->
                        ActivePairingValidationResult(false, errorReason = "Pairing session expired")
                    session == null ->
                        ActivePairingValidationResult(false, errorReason = "No active pairing session")
                    expired ->
                        ActivePairingValidationResult(false, errorReason = "Pairing session expired")
                    token.startsWith(PIN_TOKEN_PREFIX) ->
                        validateShortPinToken(token, session)
                    token.isNotBlank() && P2pCrypto.constantTimeEquals(token, session.payload.pairingToken) ->
                        ActivePairingValidationResult(isValid = true, sharedSecret = session.payload.sharedSecret)
                    else ->
                        ActivePairingValidationResult(false, errorReason = "Invalid pairing token")
                }
            if (!result.isValid) {
                Log.w(
                    TAG,
                    "Pairing validation failed (${result.errorReason}); hasSession=${session != null}, " +
                        "pinMode=${token.startsWith(PIN_TOKEN_PREFIX)}",
                )
            }
            return result
        }

        private fun validateShortPinToken(
            token: String,
            session: ActivePairingSession,
        ): ActivePairingValidationResult {
            val suppliedPin = token.removePrefix(PIN_TOKEN_PREFIX).trim()
            return when {
                failedPinAttempts.get() >= MAX_PIN_ATTEMPTS -> {
                    activePairingSession = null
                    ActivePairingValidationResult(false, errorReason = "Too many invalid PIN attempts")
                }
                !P2pCrypto.constantTimeEquals(suppliedPin, session.shortPinCode) -> {
                    failedPinAttempts.incrementAndGet()
                    ActivePairingValidationResult(false, errorReason = "Incorrect pairing PIN")
                }
                else -> {
                    val pinSecret =
                        P2pCrypto.derivePinPairingSecret(
                            shortPinCode = session.shortPinCode,
                            targetPeerId = session.payload.peerId,
                            targetPinSha256 = session.payload.pinSha256,
                        )
                    ActivePairingValidationResult(isValid = true, sharedSecret = pinSecret)
                }
            }
        }

        private fun handleInboundChunk(
            inbound: P2pInboundMessage,
            chunk: dev.zophop.plugin.p2p.P2pChunkPayload,
        ) {
            val bytes = runCatching { java.util.Base64.getDecoder().decode(chunk.chunkDataBase64) }.getOrNull() ?: return
            val calculatedSha256 = ChatRichContentCodec.sha256Hex(bytes)
            if (chunk.chunkSha256.isNotBlank() && !calculatedSha256.equals(chunk.chunkSha256, ignoreCase = true)) {
                Log.w(TAG, "Chunk SHA-256 mismatch for mediaId ${chunk.mediaId} index ${chunk.chunkIndex} from ${inbound.peerId}")
                return
            }
            Log.d(TAG, "Received valid P2P chunk ${chunk.chunkIndex}/${chunk.totalChunks} for mediaId ${chunk.mediaId} from ${inbound.peerId}")
        }

        private fun handleInboundChunkResume(
            inbound: P2pInboundMessage,
            request: dev.zophop.plugin.p2p.P2pChunkResumeRequest,
        ) {
            Log.d(TAG, "Received P2P chunk resume request for mediaId ${request.mediaId} from ${inbound.peerId}")
        }

        private val inboundHost =
            object : P2pInboundHost {
                override val context: Context get() = this@P2pServiceManager.context

                override suspend fun onCompanionInbound(inbound: P2pInboundMessage) {
                    companionInboundListener?.invoke(inbound)
                }

                override suspend fun onChunk(
                    inbound: P2pInboundMessage,
                    payload: dev.zophop.plugin.p2p.P2pChunkPayload,
                ) = handleInboundChunk(inbound, payload)

                override suspend fun onChunkResume(
                    inbound: P2pInboundMessage,
                    request: dev.zophop.plugin.p2p.P2pChunkResumeRequest,
                ) = handleInboundChunkResume(inbound, request)

                override fun onTyping(peerId: String, isTyping: Boolean) = updateTypingState(peerId, isTyping)

                override suspend fun onProfileSync(inbound: P2pInboundMessage) = handleInboundProfileSync(inbound)

                override suspend fun onBatchChat(inbound: P2pInboundMessage): Int = handleInboundBatchChatMessage(inbound)

                override suspend fun onCallSignal(inbound: P2pInboundMessage) {
                    inboundCallSignalListener?.invoke(inbound)
                }

                override fun onLiveLocation(peerId: String, topic: String, body: String) {
                    inboundLiveLocationListener?.invoke(peerId, topic, body)
                }

                override suspend fun onFileTransferSignal(inbound: P2pInboundMessage) {
                    inboundFileTransferSignalListener?.invoke(inbound)
                }

                override suspend fun onReaction(inbound: P2pInboundMessage, reaction: DecodedChatWire.Reaction) =
                    handleInboundReaction(inbound, reaction)

                override suspend fun onDelete(inbound: P2pInboundMessage, delete: DecodedChatWire.Delete) =
                    handleInboundDelete(inbound, delete)

                override suspend fun onEdit(inbound: P2pInboundMessage, edit: DecodedChatWire.Edit) =
                    handleInboundEdit(inbound, edit)

                override suspend fun onChatMessage(
                    inbound: P2pInboundMessage,
                    message: DecodedChatWire.Message,
                ): Int = processInboundChatOrWorkflowMessage(inbound, message)
            }

        @androidx.annotation.VisibleForTesting
        internal suspend fun handleInboundMessage(inbound: P2pInboundMessage): Int =
            P2pInboundRouter.default.dispatch(inbound, inboundHost)

        private suspend fun processInboundChatOrWorkflowMessage(
            inbound: P2pInboundMessage,
            messageDecoded: DecodedChatWire.Message,
        ): Int {
            val settings = settingsRepository.getSettings()
            val isDirectChatTopic = inbound.topic.equals(P2pConstants.DIRECT_CHAT_TOPIC, ignoreCase = true)
            val isDirectUserMessage = isDirectChatTopic && !inbound.messageId.startsWith("p2p_")
            if (isDirectUserMessage) {
                storeDirectInboundChatMessage(inbound, messageDecoded)
            }

            val workflowInbound =
                if (messageDecoded.messageType == ChatMessageType.TEXT) {
                    inbound.copy(body = messageDecoded.body)
                } else {
                    val previewText =
                        ChatRichContentFormatter.formatPreview(
                            messageType = messageDecoded.messageType,
                            body = messageDecoded.body,
                            payloadJson = ChatRichContentCodec.encodePayload(messageDecoded.payload),
                        )
                    inbound.copy(body = previewText)
                }

            var launched = 0
            var handledByMessageSinkWorkflow = false
            run {
                BuiltInPluginRegistry.discoverBundledModules()

                val p2pWorkflows =
                    workflowRepository.getActiveWorkflows().filter { wf ->
                        wf.nodes.any { node ->
                            node.isEnabled &&
                                node.type.contains("P2P_MESSAGE_TRIGGER", ignoreCase = true) &&
                                (!isDirectUserMessage || hasExplicitChatTopicFilter(node.configJson))
                        }
                    }
                if (p2pWorkflows.isNotEmpty()) {
                    val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, inbound.peerId)
                    val resolvedPeerName =
                        peer?.name?.ifBlank { peer.deviceName }
                            ?: inbound.peerName.ifBlank { "Peer ${inbound.peerId.take(6)}" }
                    val launchedWorkflows = dispatchInboundWorkflows(p2pWorkflows, workflowInbound, settings, resolvedPeerName)
                    launched = launchedWorkflows.size
                    handledByMessageSinkWorkflow =
                        launchedWorkflows.any { wf ->
                            hasMatchingP2pTriggerWithReachableSink(
                                workflow = wf,
                                inbound = workflowInbound,
                                resolvedPeerName = resolvedPeerName,
                            )
                        }
                }
            }
            if (!isDirectUserMessage && !handledByMessageSinkWorkflow) {
                storeDirectInboundChatMessage(inbound, messageDecoded)
            }
            return launched
        }

        private suspend fun handleInboundBatchChatMessage(inbound: P2pInboundMessage): Int {
            val batchWire = runCatching { AppJson.decodeFromString<dev.zophop.plugin.p2p.P2pBatchWirePayload>(inbound.body) }.getOrNull() ?: return 0
            if (batchWire.items.isEmpty()) return 0
            var count = 0
            for (wireItem in batchWire.items) {
                val decoded = ChatRichContentCodec.decodeWireBody(wireItem) as? DecodedChatWire.Message ?: continue
                storeDirectInboundChatMessage(inbound, decoded)
                count++
            }
            return count
        }

        private val wireSyncCoordinator: P2pWireSyncCoordinator by lazy {
            P2pWireSyncCoordinator(
                appContext = appContext,
                credentialRepository = credentialRepository,
                chatRepository = chatRepository,
                settingsRepository = settingsRepository,
                profileSyncHelper = profileSyncHelper,
                serviceScope = serviceScope,
                nowMs = currentTimeMsProvider,
                sanitizeInboundTimestamp = { ts -> sanitizeInboundTimestamp(ts) },
                resolveEffectivePolicy = { peer, settings -> resolveEffectivePolicy(peer, settings) },
                evaluatePeerPreconditions = { policy -> evaluatePeerPreconditions(policy) },
                sendDirectChatMessage =
                    object : P2pDirectMessageSender {
                        override suspend fun send(
                            peer: P2pPeerConfig,
                            body: String,
                            topic: String,
                            messageId: String,
                            requireVpn: Boolean,
                            timeoutSecondsOverride: Long?,
                        ): Result<P2pDeliveryOutcome> =
                            sendDirectChatMessage(
                                peer = peer,
                                body = body,
                                topic = topic,
                                messageId = messageId,
                                requireVpn = requireVpn,
                                timeoutSecondsOverride = timeoutSecondsOverride,
                            )
                    },
                onSyncPendingChatMessages = { targetPeerId ->
                    syncPendingChatMessages(targetPeerId = targetPeerId, ignoreBackoff = true)
                },
                onCompanionLocalProfileUpdated = {
                    companionLocalProfileUpdatedListener?.invoke()
                },
                buildProfileSyncPayload = ::buildProfileSyncPayload,
            )
        }

        private val inboundWorkflowDispatcher: P2pInboundWorkflowDispatcher by lazy {
            P2pInboundWorkflowDispatcher(
                appContext = appContext,
                credentialRepository = credentialRepository,
                workflowRepository = workflowRepository,
                workflowEngine = workflowEngine,
                chatRepository = chatRepository,
                settingsRepository = settingsRepository,
                serviceScope = serviceScope,
                transferEngine = { resolvedTransferEngine },
                sanitizeInboundTimestamp = { ts -> sanitizeInboundTimestamp(ts) },
                onUpdateTypingState = ::updateTypingState,
                onCompanionMessagesStored = { saved -> companionMessageStoredListener?.invoke(saved) },
                resolveBlobServerUrl = { peer -> resolveBlobServerUrl(peer) },
            )
        }

        private suspend fun handleInboundReaction(inbound: P2pInboundMessage, reaction: DecodedChatWire.Reaction) =
            wireSyncCoordinator.handleInboundReaction(inbound, reaction)

        suspend fun toggleMessageReaction(message: ChatMessageEntity, emoji: String, targetPeerId: String) =
            wireSyncCoordinator.toggleMessageReaction(message, emoji, targetPeerId)

        private suspend fun syncPendingReactions(repo: ChatRepository, targetPeerId: String?, settings: AppSettings) =
            wireSyncCoordinator.syncPendingReactions(repo, targetPeerId, settings)

        private suspend fun handleInboundDelete(inbound: P2pInboundMessage, delete: DecodedChatWire.Delete) =
            wireSyncCoordinator.handleInboundDelete(inbound, delete)

        suspend fun deleteMessageForEveryone(messageId: String, deleteMedia: Boolean = true): Boolean =
            wireSyncCoordinator.deleteMessageForEveryone(messageId, deleteMedia)

        private suspend fun syncPendingDeletes(repo: ChatRepository, targetPeerId: String?, settings: AppSettings) =
            wireSyncCoordinator.syncPendingDeletes(repo, targetPeerId, settings)

        private suspend fun handleInboundEdit(inbound: P2pInboundMessage, edit: DecodedChatWire.Edit) =
            wireSyncCoordinator.handleInboundEdit(inbound, edit)

        suspend fun editMessage(messageId: String, newBody: String): Boolean =
            wireSyncCoordinator.editMessage(messageId, newBody)

        private suspend fun syncPendingEdits(repo: ChatRepository, targetPeerId: String?, settings: AppSettings) =
            wireSyncCoordinator.syncPendingEdits(repo, targetPeerId, settings)

        private fun buildProfileSyncPayload(localIdentity: P2pIdentity): P2pProfileSyncPayload =
            wireSyncCoordinator.buildProfileSyncPayload(localIdentity)

        suspend fun syncLocalProfileToAllPeers() = wireSyncCoordinator.syncLocalProfileToAllPeers()

        suspend fun syncLocalProfileToPeer(peer: P2pPeerConfig) = wireSyncCoordinator.syncLocalProfileToPeer(peer)

        private suspend fun syncPendingProfiles(
            targetPeerId: String? = null,
            settings: AppSettings = settingsRepository.getSettings(),
        ) = wireSyncCoordinator.syncPendingProfiles(targetPeerId, settings)

        private suspend fun handleInboundProfileSync(inbound: P2pInboundMessage) =
            wireSyncCoordinator.handleInboundProfileSync(inbound)

        private fun encodeWirePayloadForMessage(message: ChatMessageEntity): String? =
            P2pEnvelopeFactory.encodeWirePayloadForMessage(appContext, message)

        private suspend fun hasMatchingP2pTriggerWithReachableSink(
            workflow: Workflow,
            inbound: P2pInboundMessage,
            resolvedPeerName: String,
        ): Boolean = inboundWorkflowDispatcher.hasMatchingP2pTriggerWithReachableSink(workflow, inbound, resolvedPeerName)

        private fun hasExplicitChatTopicFilter(configJson: String): Boolean =
            inboundWorkflowDispatcher.hasExplicitChatTopicFilter(configJson)

        private suspend fun storeDirectInboundChatMessage(inbound: P2pInboundMessage, decoded: DecodedChatWire.Message) =
            inboundWorkflowDispatcher.storeDirectInboundChatMessage(inbound, decoded)

        private suspend fun storeDirectInboundChatMessages(
            inbound: P2pInboundMessage,
            decodedMessages: List<DecodedChatWire.Message>,
        ) = inboundWorkflowDispatcher.storeDirectInboundChatMessages(inbound, decodedMessages)

        private fun dispatchInboundWorkflows(
            p2pWorkflows: List<Workflow>,
            inbound: P2pInboundMessage,
            settings: AppSettings,
            resolvedPeerName: String,
        ): List<Workflow> = inboundWorkflowDispatcher.dispatchInboundWorkflows(p2pWorkflows, inbound, settings, resolvedPeerName)

        companion object {
            private const val TAG = "P2pServiceManager"
            private const val P2P_PREFS_NAME = "zophop_p2p_prefs"
            private const val KEY_EXPLICITLY_DISABLED = "p2p_explicitly_disabled"
            private const val DEFAULT_PAIRING_TTL_MS = 180_000L
            private const val MAX_PIN_ATTEMPTS = 5
            private const val PIN_TOKEN_PREFIX = "pin:"
            private const val MAX_PULL_PAGES = 10
            private const val DEFAULT_PULL_LIMIT = 50
            private const val OPPORTUNISTIC_SYNC_DEBOUNCE_MS = 5_000L
            private const val HELLO_ANNOUNCE_COOLDOWN_MS = 15_000L
            private const val MAX_FUTURE_TIMESTAMP_SKEW_MS = 300_000L
            private const val LARGE_PAYLOAD_THRESHOLD_CHARS = 128 * 1024
            private const val TYPING_STATE_TTL_MS = 4000L

            private fun mapPairingError(error: Throwable?): String {
                val msg = error?.message ?: "Peer did not respond to live pairing handshake"
                return when {
                    msg.contains("Connection refused", ignoreCase = true) ||
                        msg.contains("timeout", ignoreCase = true) ||
                        msg.contains("unreachable", ignoreCase = true) ->
                        "Could not reach the peer device. Ensure both devices are on the same Wi-Fi or VPN, and the app is open."

                    msg.contains("CertPathValidatorException", ignoreCase = true) ||
                        msg.contains("SSLHandshakeException", ignoreCase = true) ->
                        "Security certificate mismatch. Ensure you are scanning the correct device."

                    msg.contains("Pairing timestamp expired", ignoreCase = true) ->
                        "Device clocks are out of sync. Please check the date and time on both devices."

                    msg.contains("Too many invalid PIN", ignoreCase = true) ->
                        "Too many incorrect PIN attempts. Please generate a new pairing PIN on the peer."

                    msg.contains("Incorrect pairing PIN", ignoreCase = true) ||
                        msg.contains("Invalid pairing HMAC", ignoreCase = true) ->
                        "Incorrect PIN or secret. Please verify the code and try again."

                    msg.contains("Invalid pairing session", ignoreCase = true) ||
                        msg.contains("No active pairing session", ignoreCase = true) ->
                        "The pairing session has expired or is invalid. Please start over on the other device."

                    msg.contains("Pairing rejected: HTTP", ignoreCase = true) -> {
                        val jsonError = runCatching<String?> {
                            val jsonPart = msg.substringAfter("{").let { "{$it" }
                            val root = AppJson.parseToJsonElement(jsonPart)
                            root.jsonObject["error"]?.jsonPrimitive?.content
                        }.getOrNull()
                        jsonError ?: "Pairing request was rejected by the peer device."
                    }

                    else -> msg
                }
            }

            internal fun parsePreconditionIds(raw: String): List<String> =
                raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()

            internal fun isTerminalP2pDeliveryError(reason: String): Boolean {
                val lower = reason.lowercase()
                return lower.contains("http 401") ||
                    lower.contains("http 403") ||
                    lower.contains("paired peer not found") ||
                    lower.contains("message body cannot be blank") ||
                    lower.contains("attachment data no longer available") ||
                    (lower.contains("missing") && (lower.contains("pin") || lower.contains("sharedsecret")))
            }

            internal fun Precondition.withNonBlockingQueueProbePolicy(): Precondition =
                if (onFailureAction.equals(PreconditionFailurePolicy.FAIL_IMMEDIATELY, ignoreCase = true)) {
                    this
                } else {
                    when (this) {
                        is Precondition.InternetCheck -> copy(onFailureAction = PreconditionFailurePolicy.QUEUE)
                        is Precondition.VpnCheck -> copy(onFailureAction = PreconditionFailurePolicy.QUEUE)
                        is Precondition.HealthCheck -> copy(onFailureAction = PreconditionFailurePolicy.QUEUE)
                        is Precondition.SimCheck -> copy(onFailureAction = PreconditionFailurePolicy.QUEUE)
                        is Precondition.GpsCheck -> copy(onFailureAction = PreconditionFailurePolicy.QUEUE)
                        is Precondition.BatteryCheck -> copy(onFailureAction = PreconditionFailurePolicy.QUEUE)
                        is Precondition.ChainCheck -> copy(onFailureAction = PreconditionFailurePolicy.QUEUE)
                    }
                }
        }
    }
