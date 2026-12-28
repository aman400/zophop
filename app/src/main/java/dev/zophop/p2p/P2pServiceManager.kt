package dev.zophop.p2p

import android.content.Context
import android.os.PowerManager
import android.util.Log
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.zophop.data.AppSettings
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMarkdownParser
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import dev.zophop.data.CredentialRepository
import dev.zophop.data.DatabaseEncryption
import dev.zophop.data.DecodedChatWire
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.data.PreconditionRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.data.WorkflowExecutionLogEntity
import dev.zophop.data.WorkflowRepository
import dev.zophop.data.toDomain
import dev.zophop.domain.engine.ExecutionConcurrencyGate
import dev.zophop.domain.engine.ExecutionJobRegistry
import dev.zophop.domain.engine.NodeExecutionStep
import dev.zophop.domain.engine.PreconditionEvaluator
import dev.zophop.domain.engine.PreconditionResult
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.engine.WorkflowExecutionResult
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.domain.engine.executors.ChatNotifyMode
import dev.zophop.domain.engine.plugin.BuiltInPluginRegistry
import dev.zophop.domain.engine.toJsonString
import dev.zophop.domain.engine.toNodeExecutionSteps
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.Precondition
import dev.zophop.domain.model.PreconditionFailurePolicy
import dev.zophop.domain.model.RetryStrategy
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.calculateRetryDelaySeconds
import dev.zophop.domain.model.generateShortWorkflowId
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.p2p.ActivePairingValidationResult
import dev.zophop.plugin.p2p.CompanionTopicHelper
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
import dev.zophop.plugin.p2p.P2pTriggerExecutor
import dev.zophop.service.SmsForwarderService
import dev.zophop.worker.ChatSyncWorker
import dev.zophop.worker.ExecutionStepLogSync
import dev.zophop.worker.PendingExecutionContextStore
import dev.zophop.worker.WorkflowQueueManager
import dev.zophop.worker.blob.BlobUrlSecurity
import dev.zophop.worker.blob.P2pMediaTransferEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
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

private data class EffectivePeerDeliveryPolicy(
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
        private val chatSyncMutex = Mutex()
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
        private val inFlightOutgoingMessageIds = ConcurrentHashMap.newKeySet<String>()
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

        @Suppress("LongParameterList", "ReturnCount")
        private suspend fun completeQrScanPairingInternal(
            rawQrText: String,
            targetCredentialId: String?,
            customAlias: String,
            allowOfflineSave: Boolean,
            role: String,
        ): Result<CompanionQrLinkResult> =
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
                val duplicatePeer =
                    P2pIdentityStore.findDuplicatePeer(
                        credentialRepository = credentialRepository,
                        peerId = payload.peerId,
                        targetCredentialId = targetCredentialId,
                    )
                if (duplicatePeer != null) {
                    val displayName =
                        duplicatePeer.name.ifBlank { duplicatePeer.deviceName }.ifBlank { duplicatePeer.peerId }
                    val reason =
                        if (targetCredentialId.isNullOrBlank()) {
                            "'$displayName' is already paired. Use 'Re-pair QR' in Vault if you want to update its keys or endpoints."
                        } else {
                            "'$displayName' is already saved under another credential. Select that credential to re-pair it instead."
                        }
                    return@withContext Result.failure(IllegalStateException(reason))
                }

                val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(localIdentity.listenPort)
                val proposedSecret = P2pCrypto.generateSharedSecret()
                val candidates =
                    listOf(payload.vpnEndpoint, payload.lanEndpoint)
                        .map { it.trim().trimEnd('/') }
                        .filter { it.isNotBlank() }
                        .distinct()

                val localPairProfile = buildProfileSyncPayload(localIdentity)
                var handshakeResponse: dev.zophop.plugin.p2p.P2pPairResponse? = null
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

                val existing =
                    targetCredentialId?.let { P2pIdentityStore.findPeerByCredentialId(credentialRepository, it) }
                        ?: P2pIdentityStore.findPeerByPeerId(credentialRepository, payload.peerId)
                val resolvedVpn =
                    handshakeResponse?.vpnEndpoint?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() }
                        ?: payload.vpnEndpoint.trim().trimEnd('/')
                val resolvedLan =
                    handshakeResponse?.lanEndpoint?.trim()?.trimEnd('/')?.takeIf { it.isNotBlank() }
                        ?: payload.lanEndpoint.trim().trimEnd('/')
                val (primaryEp, fallbackEp) =
                    P2pIdentityStore.mergeEndpoints(
                        existingPrimary = existing?.primaryEndpoint.orEmpty(),
                        existingFallback = existing?.fallbackEndpoint.orEmpty(),
                        incomingVpn = resolvedVpn,
                        incomingLan = resolvedLan,
                    )
                val normalizedPin = P2pCrypto.normalizePin(handshakeResponse?.pinSha256 ?: payload.pinSha256)

                val activeSharedSecret =
                    if (handshakeResponse?.sharedSecretRotated == true) {
                        proposedSecret
                    } else {
                        payload.sharedSecret
                    }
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
                enableListenerAfterPairing()
                if (role != P2pConstants.PAIRING_ROLE_COMPANION) {
                    serviceScope.launch { syncLocalProfileToPeer(savedPeer) }
                }
                Result.success(
                    CompanionQrLinkResult(
                        peer = savedPeer,
                        platform = handshakeResponse?.platform.orEmpty(),
                    ),
                )
            }

        @Suppress("LongParameterList")
        private fun buildQrPairedPeerConfig(
            payload: P2pPairingPayload,
            customAlias: String,
            existing: P2pPeerConfig?,
            handshakeResponse: dev.zophop.plugin.p2p.P2pPairResponse?,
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
            handshakeResponse: dev.zophop.plugin.p2p.P2pPairResponse?,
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
                val duplicatePeer =
                    P2pIdentityStore.findDuplicatePeer(
                        credentialRepository = credentialRepository,
                        peerId = discoveredPeer.peerId,
                        targetCredentialId = targetCredentialId,
                    )
                if (duplicatePeer != null) {
                    val displayName =
                        duplicatePeer.name.ifBlank { duplicatePeer.deviceName }.ifBlank { duplicatePeer.peerId }
                    val reason =
                        if (targetCredentialId.isNullOrBlank()) {
                            "'$displayName' is already paired. Use 'Re-pair QR' in Vault if you want to update its keys or endpoints."
                        } else {
                            "'$displayName' is already saved under another credential. Select that credential to re-pair it instead."
                        }
                    return@withContext Result.failure(IllegalStateException(reason))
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
                var response: dev.zophop.plugin.p2p.P2pPairResponse? = null
                var lastError: Throwable? = null
                for (endpoint in candidates) {
                    val res =
                        p2pClient.sendPairHandshake(
                            targetEndpoint = endpoint,
                            targetPinSha256 = discoveredPeer.pinSha256,
                            hmacSecret = pinHmacSecret,
                            pairingToken = "$PIN_TOKEN_PREFIX$cleanedPin",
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

                val existing =
                    targetCredentialId?.let { P2pIdentityStore.findPeerByCredentialId(credentialRepository, it) }
                        ?: P2pIdentityStore.findPeerByPeerId(credentialRepository, discoveredPeer.peerId)
                val resolvedVpn =
                    pairResp.vpnEndpoint.trim().trimEnd('/').takeIf { it.isNotBlank() }
                        ?: discoveredPeer.vpnEndpoint.trim().trimEnd('/')
                val resolvedLan =
                    pairResp.lanEndpoint.trim().trimEnd('/').takeIf { it.isNotBlank() }
                        ?: discoveredPeer.lanEndpoint.trim().trimEnd('/')
                val (primaryEp, fallbackEp) =
                    P2pIdentityStore.mergeEndpoints(
                        existingPrimary = existing?.primaryEndpoint.orEmpty(),
                        existingFallback = existing?.fallbackEndpoint.orEmpty(),
                        incomingVpn = resolvedVpn,
                        incomingLan = resolvedLan,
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
                        syncedLocalProfileUpdatedAt = maxOf(existing?.syncedLocalProfileUpdatedAt ?: 0L, localPairProfile.profileUpdatedAt),
                    )
                val saved = P2pIdentityStore.upsertPeer(credentialRepository, peerConfig, existing?.credentialId)
                val savedPeer = P2pIdentityStore.credentialToPeer(saved)
                enableListenerAfterPairing()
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

        private fun resolveTrustedMdnsEndpoints(peer: P2pPeerConfig): List<String> {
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
            queued.mapNotNull { msg ->
                val wireBody = encodeWirePayloadForMessage(msg) ?: return@mapNotNull null
                P2pClient.createSignedEncryptedEnvelope(
                    peer = peer,
                    localIdentity = localIdentity,
                    messageId = msg.id,
                    topic = msg.topic.ifBlank { P2pConstants.DIRECT_CHAT_TOPIC },
                    body = wireBody,
                    messageTimestampMs = msg.timestamp.takeIf { it > 0L } ?: currentTimeMsProvider(),
                    localVpnEndpoint = localEndpoints.vpnEndpoint,
                    localLanEndpoint = localEndpoints.lanEndpoint,
                )
            }

        private fun createReactionEnvelopes(
            pendingReactions: List<ChatReactionEntity>,
            peer: P2pPeerConfig,
            localIdentity: P2pIdentity,
            localEndpoints: dev.zophop.plugin.p2p.LocalNetworkEndpoints,
        ): List<P2pEnvelope> =
            pendingReactions.mapNotNull { reaction ->
                val eventId = reaction.lastEventId.trim()
                if (eventId.isBlank()) return@mapNotNull null
                val wireBody =
                    ChatRichContentCodec.encodeReactionWireBody(
                        targetMessageId = reaction.messageId,
                        emoji = reaction.emoji,
                        removed = reaction.isRemoved,
                        updatedAt = reaction.updatedAt,
                    )
                P2pClient.createSignedEncryptedEnvelope(
                    peer = peer,
                    localIdentity = localIdentity,
                    messageId = eventId,
                    topic = ChatRichLimits.REACTION_TOPIC,
                    body = wireBody,
                    messageTimestampMs = reaction.updatedAt.takeIf { it > 0L } ?: currentTimeMsProvider(),
                    localVpnEndpoint = localEndpoints.vpnEndpoint,
                    localLanEndpoint = localEndpoints.lanEndpoint,
                )
            }

        private fun createDeleteEnvelopes(
            pendingDeletes: List<ChatMessageEntity>,
            peer: P2pPeerConfig,
            localIdentity: P2pIdentity,
            localEndpoints: dev.zophop.plugin.p2p.LocalNetworkEndpoints,
        ): List<P2pEnvelope> =
            pendingDeletes.map { deletedMsg ->
                val wireBody =
                    ChatRichContentCodec.encodeDeleteWireBody(
                        targetMessageId = deletedMsg.id,
                        deletedAt = deletedMsg.deletedAt,
                    )
                P2pClient.createSignedEncryptedEnvelope(
                    peer = peer,
                    localIdentity = localIdentity,
                    messageId = "${ChatRichLimits.DELETE_EVENT_ID_PREFIX}${deletedMsg.id}",
                    topic = ChatRichLimits.DELETE_TOPIC,
                    body = wireBody,
                    messageTimestampMs = deletedMsg.deletedAt.takeIf { it > 0L } ?: currentTimeMsProvider(),
                    localVpnEndpoint = localEndpoints.vpnEndpoint,
                    localLanEndpoint = localEndpoints.lanEndpoint,
                )
            }

        private fun createEditEnvelopes(
            pendingEdits: List<ChatMessageEntity>,
            peer: P2pPeerConfig,
            localIdentity: P2pIdentity,
            localEndpoints: dev.zophop.plugin.p2p.LocalNetworkEndpoints,
        ): List<P2pEnvelope> =
            pendingEdits.map { editedMsg ->
                val wireBody =
                    ChatRichContentCodec.encodeEditWireBody(
                        targetMessageId = editedMsg.id,
                        newBody = editedMsg.body,
                        editedAt = editedMsg.editedAt,
                    )
                P2pClient.createSignedEncryptedEnvelope(
                    peer = peer,
                    localIdentity = localIdentity,
                    messageId = "${ChatRichLimits.EDIT_EVENT_ID_PREFIX}${editedMsg.id}_${editedMsg.editedAt}",
                    topic = ChatRichLimits.EDIT_TOPIC,
                    body = wireBody,
                    messageTimestampMs = editedMsg.editedAt.takeIf { it > 0L } ?: currentTimeMsProvider(),
                    localVpnEndpoint = localEndpoints.vpnEndpoint,
                    localLanEndpoint = localEndpoints.lanEndpoint,
                )
            }

        private fun createProfileSyncEnvelope(
            peer: P2pPeerConfig,
            localIdentity: P2pIdentity,
            localEndpoints: dev.zophop.plugin.p2p.LocalNetworkEndpoints,
        ): P2pEnvelope {
            val payload = buildProfileSyncPayload(localIdentity)
            return P2pClient.createSignedEncryptedEnvelope(
                peer = peer,
                localIdentity = localIdentity,
                messageId = "${P2pConstants.PROFILE_EVENT_ID_PREFIX}${localIdentity.profileUpdatedAt}",
                topic = P2pConstants.PROFILE_SYNC_TOPIC,
                body = AppJson.encodeToString(payload),
                messageTimestampMs = localIdentity.profileUpdatedAt,
                localVpnEndpoint = localEndpoints.vpnEndpoint,
                localLanEndpoint = localEndpoints.lanEndpoint,
            )
        }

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

        suspend fun enqueueAndSyncOutgoingMessage(message: ChatMessageEntity) {
            val repo = chatRepository ?: return
            // Instantly save to Room DB so UI Flow emits in ~1-2ms without waiting for queue/settings I/O
            repo.saveMessageIfAbsent(message)
            serviceScope.launch {
                val prepared = prepareMessageForQueue(message)
                if (prepared.queueDeadlineMs != message.queueDeadlineMs || prepared.preconditionIdsJson != message.preconditionIdsJson) {
                    repo.updateMessageQueueMetadata(
                        messageId = prepared.id,
                        queueDeadlineMs = prepared.queueDeadlineMs,
                        preconditionIdsJson = prepared.preconditionIdsJson,
                    )
                }
                syncPendingChatMessages(targetPeerId = prepared.targetPeerId, ignoreBackoff = true)
            }
        }

        private suspend fun prepareMessageForQueue(message: ChatMessageEntity): ChatMessageEntity {
            val settings = settingsRepository.getSettings()
            val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, message.targetPeerId)
            val policy = resolveEffectivePolicy(peer, settings, message.preconditionIdsJson)
            val now = currentTimeMsProvider()
            val deadline =
                if (message.queueDeadlineMs > 0L) {
                    message.queueDeadlineMs
                } else {
                    now + policy.queueTimeoutMinutes * 60_000L
                }
            val idsJson =
                message.preconditionIdsJson.ifBlank {
                    policy.preconditionIds.joinToString(",")
                }
            return message.copy(
                queueDeadlineMs = deadline,
                preconditionIdsJson = idsJson,
            )
        }

        suspend fun retryChatMessage(messageId: String) {
            val repo = chatRepository ?: return
            if (inFlightOutgoingMessageIds.contains(messageId)) return
            val existing = repo.getMessageById(messageId) ?: return
            val payloadObj = ChatRichContentCodec.parsePayload(existing.payloadJson)
            val isResumableLargeFile =
                payloadObj != null &&
                    payloadObj.sizeBytes > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES &&
                    payloadObj.blobId.isBlank()
            if (existing.direction == ChatDirection.INCOMING) {
                retryIncomingMediaTransfer(repo, existing, payloadObj, isResumableLargeFile)
                return
            }
            if (payloadObj != null &&
                ChatTransferState.normalizeStatus(payloadObj.transferStatus) in ChatTransferState.RESUMABLE_STATUSES
            ) {
                val nextStatus =
                    when {
                        isResumableLargeFile -> ChatTransferState.PREPARING
                        payloadObj.transferMode.equals("BLOB_SERVER", ignoreCase = true) -> ChatTransferState.UPLOADING
                        else -> payloadObj.transferStatus
                    }
                if (nextStatus != payloadObj.transferStatus) {
                    repo.updateMessagePayloadJson(
                        messageId = messageId,
                        payloadJson = ChatRichContentCodec.encodePayload(payloadObj.copy(transferStatus = nextStatus)),
                    )
                }
            }
            val settings = settingsRepository.getSettings()
            val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, existing.targetPeerId)
            val policy = resolveEffectivePolicy(peer, settings, existing.preconditionIdsJson)
            val newDeadline = currentTimeMsProvider() + policy.queueTimeoutMinutes * 60_000L
            repo.updateQueueState(
                messageId = messageId,
                status = ChatDeliveryStatus.PENDING,
                errorMessage = "",
                retryAttemptCount = 0,
                nextRetryAtMs = 0L,
                queueDeadlineMs = newDeadline,
            )
            serviceScope.launch {
                syncPendingChatMessages(targetPeerId = existing.targetPeerId, ignoreBackoff = true)
            }
        }

        private suspend fun retryIncomingMediaTransfer(
            repo: ChatRepository,
            existing: ChatMessageEntity,
            payloadObj: ChatRichPayload?,
            isResumableLargeFile: Boolean,
        ) {
            val status = payloadObj?.transferStatus?.let(ChatTransferState::normalizeStatus).orEmpty()
            if (payloadObj == null || status !in ChatTransferState.RESUMABLE_STATUSES) return
            if (payloadObj.blobId.isNotBlank() && payloadObj.mediaId.isNotBlank()) {
                val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, existing.targetPeerId)
                val validBlobUrl = BlobUrlSecurity.normalizeAndValidate(resolveBlobServerUrl(peer))
                if (validBlobUrl != null) {
                    repo.updateMessagePayloadJson(
                        messageId = existing.id,
                        payloadJson =
                            ChatRichContentCodec.encodePayload(
                                payloadObj.copy(transferStatus = ChatTransferState.DOWNLOADING),
                            ),
                    )
                    repo.updateQueueState(
                        messageId = existing.id,
                        status = ChatDeliveryStatus.DELIVERED,
                        errorMessage = "",
                        retryAttemptCount = existing.retryAttemptCount,
                        nextRetryAtMs = 0L,
                        queueDeadlineMs = existing.queueDeadlineMs,
                    )
                    resolvedTransferEngine.enqueueDownload(
                        mediaId = payloadObj.mediaId,
                        blobId = payloadObj.blobId,
                        blobUrl = validBlobUrl,
                        messageId = existing.id,
                        blobEncryptionKey = payloadObj.blobEncryptionKey,
                        expectedSha256 = payloadObj.sha256,
                        replaceExisting = true,
                    )
                }
            } else if (isResumableLargeFile) {
                val handler = p2pFileTransferHandler ?: return
                val tid = payloadObj.transferId.ifBlank { existing.id.ifBlank { payloadObj.mediaId } }
                repo.updateMessagePayloadJson(
                    messageId = existing.id,
                    payloadJson =
                        ChatRichContentCodec.encodePayload(
                            payloadObj.copy(transferId = tid, transferStatus = ChatTransferState.NEGOTIATING),
                        ),
                )
                repo.updateQueueState(
                    messageId = existing.id,
                    status = ChatDeliveryStatus.DELIVERED,
                    errorMessage = "",
                    retryAttemptCount = existing.retryAttemptCount,
                    nextRetryAtMs = 0L,
                    queueDeadlineMs = existing.queueDeadlineMs,
                )
                val res =
                    handler.requestResumeFromPeer(
                        peerId = existing.targetPeerId,
                        transferId = tid,
                        mediaId = payloadObj.mediaId,
                        messageId = existing.id,
                    )
                if (res.isFailure) {
                    val errReason = res.exceptionOrNull()?.message.orEmpty().ifBlank { "Peer unreachable • Tap to resume" }
                    repo.updateMessagePayloadJson(
                        messageId = existing.id,
                        payloadJson = ChatRichContentCodec.encodePayload(payloadObj),
                    )
                    repo.updateQueueState(
                        messageId = existing.id,
                        status =
                            if (status == ChatTransferState.PAUSED) {
                                ChatDeliveryStatus.DELIVERED
                            } else {
                                ChatDeliveryStatus.FAILED
                            },
                        errorMessage = errReason,
                        retryAttemptCount = existing.retryAttemptCount,
                        nextRetryAtMs = 0L,
                        queueDeadlineMs = existing.queueDeadlineMs,
                    )
                }
            }
        }

        suspend fun retryQueuedChatMessages(chatId: String? = null) {
            val repo = chatRepository ?: return
            val retryable = repo.getRetryableOutgoingMessages()
            val targets =
                retryable.filter { msg ->
                    chatId == null || msg.chatId.equals(chatId, ignoreCase = true)
                }
            if (targets.isEmpty()) return
            val settings = settingsRepository.getSettings()
            val now = currentTimeMsProvider()
            for (msg in targets) {
                if (inFlightOutgoingMessageIds.contains(msg.id)) continue
                val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, msg.targetPeerId)
                val policy = resolveEffectivePolicy(peer, settings, msg.preconditionIdsJson)
                repo.updateQueueState(
                    messageId = msg.id,
                    status = ChatDeliveryStatus.PENDING,
                    errorMessage = "",
                    retryAttemptCount = 0,
                    nextRetryAtMs = 0L,
                    queueDeadlineMs = now + policy.queueTimeoutMinutes * 60_000L,
                )
            }
            serviceScope.launch {
                val peerScope = targets.map { it.targetPeerId }.distinct().singleOrNull()
                syncPendingChatMessages(targetPeerId = peerScope, ignoreBackoff = true)
            }
        }

        suspend fun pauseChatTransfer(messageId: String) {
            val repo = chatRepository ?: return
            val msg = repo.getMessageById(messageId) ?: return
            val handledActive = p2pFileTransferHandler?.pauseByMessageId(messageId) == true
            val payloadObj = if (handledActive) null else ChatRichContentCodec.parsePayload(msg.payloadJson)
            if (payloadObj != null &&
                ChatTransferState.isPausableTransfer(payloadObj, msg.direction == ChatDirection.OUTGOING)
            ) {
                if (payloadObj.transferMode.equals("BLOB_SERVER", ignoreCase = true) && payloadObj.mediaId.isNotBlank()) {
                    resolvedTransferEngine.cancelTransfer(payloadObj.mediaId)
                }
                val pausedPayload = payloadObj.copy(transferStatus = ChatTransferState.PAUSED)
                repo.updateMessagePayloadJson(messageId, ChatRichContentCodec.encodePayload(pausedPayload))
                val nextStatus =
                    if (msg.direction == ChatDirection.OUTGOING) {
                        ChatDeliveryStatus.FAILED
                    } else {
                        msg.deliveryStatus
                    }
                repo.updateQueueState(
                    messageId = messageId,
                    status = nextStatus,
                    errorMessage = "Paused • Tap to resume",
                    retryAttemptCount = msg.retryAttemptCount,
                    nextRetryAtMs = 0L,
                    queueDeadlineMs = msg.queueDeadlineMs,
                )
            }
        }

        suspend fun cancelQueuedChatMessage(messageId: String) {
            val repo = chatRepository ?: return
            val msg = repo.getMessageById(messageId) ?: return
            val handler = p2pFileTransferHandler
            val wasActiveWebRtc = handler?.isTransferActiveForMessage(messageId) == true
            handler?.cancelByMessageId(messageId)
            val payloadObj = ChatRichContentCodec.parsePayload(msg.payloadJson)
            val hasMediaTransfer =
                payloadObj != null &&
                    (
                        ChatTransferState.isActiveTransfer(payloadObj) ||
                            ChatTransferState.isPaused(payloadObj) ||
                            payloadObj.sizeBytes > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES ||
                            payloadObj.transferMode.isNotBlank()
                    )
            if (payloadObj != null) {
                cancelMediaPayloadTransfer(
                    repo = repo,
                    msg = msg,
                    payloadObj = payloadObj,
                    hasMediaTransfer = hasMediaTransfer,
                    wasActiveWebRtc = wasActiveWebRtc,
                    handler = handler,
                )
            }
            val shouldMarkFailed =
                hasMediaTransfer ||
                    msg.deliveryStatus == ChatDeliveryStatus.QUEUED ||
                    msg.deliveryStatus == ChatDeliveryStatus.PENDING
            if (shouldMarkFailed) {
                val cancelMsg =
                    when {
                        hasMediaTransfer && msg.direction == ChatDirection.OUTGOING -> "Transfer cancelled • Tap to retry"
                        hasMediaTransfer -> "Transfer cancelled"
                        else -> "Auto-retry cancelled • Tap to retry"
                    }
                repo.updateQueueState(
                    messageId = messageId,
                    status = ChatDeliveryStatus.FAILED,
                    errorMessage = cancelMsg,
                    retryAttemptCount = msg.retryAttemptCount,
                    nextRetryAtMs = 0L,
                    queueDeadlineMs = msg.queueDeadlineMs,
                )
            }
        }

        private suspend fun cancelMediaPayloadTransfer(
            repo: ChatRepository,
            msg: ChatMessageEntity,
            payloadObj: ChatRichPayload,
            hasMediaTransfer: Boolean,
            wasActiveWebRtc: Boolean,
            handler: P2pFileTransferHandler?,
        ) {
            if (payloadObj.mediaId.isNotBlank()) {
                if (payloadObj.transferMode.equals("BLOB_SERVER", ignoreCase = true) || payloadObj.blobId.isNotBlank()) {
                    resolvedTransferEngine.cancelTransfer(payloadObj.mediaId)
                }
                val isCompleted =
                    ChatTransferState.normalizeStatus(payloadObj.transferStatus) in ChatTransferState.COMPLETED_STATUSES &&
                        ChatMediaStore.hasMedia(appContext, payloadObj.mediaId)
                if (msg.direction == ChatDirection.INCOMING && !isCompleted) {
                    ChatMediaStore.deleteMedia(appContext, payloadObj.mediaId)
                } else {
                    ChatMediaStore.deletePartFiles(appContext, payloadObj.mediaId)
                }
            }
            if (!wasActiveWebRtc && hasMediaTransfer) {
                val cancelledPayload =
                    payloadObj.copy(
                        transferStatus = ChatTransferState.CANCELLED,
                        bytesTransferred = 0L,
                        completedChunks = 0,
                    )
                repo.updateMessagePayloadJson(
                    messageId = msg.id,
                    payloadJson = ChatRichContentCodec.encodePayload(cancelledPayload),
                )
                val tid = payloadObj.transferId.ifBlank { payloadObj.mediaId.ifBlank { msg.id } }
                if (handler != null && msg.targetPeerId.isNotBlank() && payloadObj.blobId.isBlank()) {
                    serviceScope.launch {
                        runCatching {
                            handler.sendCancelSignal(
                                peerId = msg.targetPeerId,
                                transferId = tid,
                                mediaId = payloadObj.mediaId,
                                messageId = msg.id,
                                reason = "Cancelled by user",
                            )
                        }
                    }
                }
            }
        }

        suspend fun syncPendingChatMessages(
            targetPeerId: String? = null,
            ignoreBackoff: Boolean = false,
        ): ChatSyncSummary =
            withContext(Dispatchers.IO) {
                chatSyncMutex.withLock {
                    val repo = chatRepository ?: return@withLock ChatSyncSummary()
                    val settings = settingsRepository.getSettings()
                    val now = currentTimeMsProvider()
                    val allRetryable =
                        repo.getRetryableOutgoingMessages().filter { it.id !in inFlightOutgoingMessageIds }
                    val groupedByPeer = allRetryable.groupBy { it.targetPeerId }

                    for ((peerId, peerMessages) in groupedByPeer) {
                        if (targetPeerId != null && !peerId.equals(targetPeerId, ignoreCase = true)) {
                            continue
                        }
                        syncPeerBatch(
                            repo = repo,
                            peerId = peerId,
                            peerMessages = peerMessages,
                            settings = settings,
                            ignoreBackoff = ignoreBackoff,
                            now = now,
                        )
                    }

                    syncPendingReactions(repo = repo, targetPeerId = targetPeerId, settings = settings)
                    syncPendingDeletes(repo = repo, targetPeerId = targetPeerId, settings = settings)
                    syncPendingEdits(repo = repo, targetPeerId = targetPeerId, settings = settings)
                    syncPendingProfiles(targetPeerId = targetPeerId, settings = settings)

                    val remaining =
                        repo.getRetryableOutgoingMessages().filter {
                            it.deliveryStatus == ChatDeliveryStatus.QUEUED ||
                                it.deliveryStatus == ChatDeliveryStatus.PENDING
                        }
                    val earliestNext =
                        remaining.mapNotNull { it.nextRetryAtMs.takeIf { ts -> ts > 0L } }.minOrNull() ?: 0L
                    if (remaining.isNotEmpty()) {
                        val delayMs = if (earliestNext > now) earliestNext - now else settings.p2pChatRetryIntervalSeconds * 1000L
                        scheduleChatSync(delayMs)
                    }
                    ChatSyncSummary(
                        remainingQueuedCount = remaining.size,
                        earliestNextRetryAtMs = earliestNext,
                    )
                }
            }

        @Suppress("LongParameterList")
        private suspend fun syncPeerBatch(
            repo: ChatRepository,
            peerId: String,
            peerMessages: List<ChatMessageEntity>,
            settings: AppSettings,
            ignoreBackoff: Boolean,
            now: Long,
        ) {
            val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId)
            val dueMessages =
                peerMessages.filter { msg ->
                    ignoreBackoff ||
                        msg.deliveryStatus == ChatDeliveryStatus.PENDING ||
                        msg.nextRetryAtMs <= now
                }
            if (peer == null) {
                markBatchFailed(repo, peerMessages, "Paired peer not found")
            } else if (dueMessages.isNotEmpty()) {
                deliverCheckedPeerBatch(repo, peer, dueMessages, settings, now)
            }
        }

        private suspend fun deliverCheckedPeerBatch(
            repo: ChatRepository,
            peer: P2pPeerConfig,
            dueMessages: List<ChatMessageEntity>,
            settings: AppSettings,
            now: Long,
        ) {
            val unionMessagePrecIds =
                dueMessages.flatMap { parsePreconditionIds(it.preconditionIdsJson) }.distinct().joinToString(",")
            val batchPolicy = resolveEffectivePolicy(peer, settings, unionMessagePrecIds)

            val precGate = evaluatePeerPreconditions(batchPolicy)
            if (precGate is PreconditionResult.Failed) {
                applyGateFailure(
                    repo = repo,
                    peer = peer,
                    dueMessages = dueMessages,
                    settings = settings,
                    reason = precGate.reason,
                    isTerminal = !precGate.shouldQueue,
                    now = now,
                )
                return
            }

            if (batchPolicy.requireHealthCheck) {
                val pingRes = pingPeer(peer, pullPending = true)
                if (pingRes.isFailure) {
                    val pingErr = pingRes.exceptionOrNull()?.message ?: "Peer healthcheck unreachable"
                    applyGateFailure(
                        repo = repo,
                        peer = peer,
                        dueMessages = dueMessages,
                        settings = settings,
                        reason = if (isTerminalP2pDeliveryError(pingErr)) pingErr else "Peer offline: $pingErr",
                        isTerminal = isTerminalP2pDeliveryError(pingErr),
                        now = now,
                    )
                    return
                }
            }

            deliverPeerDueMessages(repo, peer, dueMessages, settings, now)
        }

        private suspend fun markBatchFailed(
            repo: ChatRepository,
            messages: List<ChatMessageEntity>,
            errorMessage: String,
        ) {
            messages.forEach { msg ->
                repo.updateQueueState(
                    messageId = msg.id,
                    status = ChatDeliveryStatus.FAILED,
                    errorMessage = errorMessage,
                    retryAttemptCount = msg.retryAttemptCount,
                    nextRetryAtMs = 0L,
                    queueDeadlineMs = msg.queueDeadlineMs,
                )
            }
        }

        @Suppress("LongParameterList")
        private suspend fun applyGateFailure(
            repo: ChatRepository,
            peer: P2pPeerConfig,
            dueMessages: List<ChatMessageEntity>,
            settings: AppSettings,
            reason: String,
            isTerminal: Boolean,
            now: Long,
        ) {
            if (isTerminal) {
                markBatchFailed(repo, dueMessages, "$reason • Tap to retry")
                return
            }
            dueMessages.forEach { msg ->
                val msgPolicy = resolveEffectivePolicy(peer, settings, msg.preconditionIdsJson)
                applyTransientQueueFailure(repo, msg, msgPolicy, reason, now)
            }
        }

        private suspend fun syncBatchOutgoingMessages(
            repo: ChatRepository,
            peer: P2pPeerConfig,
            batchMessages: List<ChatMessageEntity>,
            settings: AppSettings,
        ): Boolean {
            val wireItems = batchMessages.mapNotNull { encodeWirePayloadForMessage(it) }
            if (wireItems.size != batchMessages.size) return false

            val batchPayload = dev.zophop.plugin.p2p.P2pBatchWirePayload(items = wireItems)
            val jsonBody = AppJson.encodeToString(batchPayload)
            val policy = resolveEffectivePolicy(peer, settings)

            val outcome =
                sendDirectChatMessage(
                    peer = peer,
                    body = jsonBody,
                    topic = P2pConstants.DIRECT_CHAT_BATCH_TOPIC,
                    requireVpn = policy.requireVpn,
                )

            val isSuccess = outcome.isSuccess
            if (isSuccess) {
                val ids = batchMessages.map { it.id }
                repo.updateDeliveryStatusForIds(ids, ChatDeliveryStatus.DELIVERED)
            }
            return isSuccess
        }

        private suspend fun deliverPeerDueMessages(
            repo: ChatRepository,
            peer: P2pPeerConfig,
            dueMessages: List<ChatMessageEntity>,
            settings: AppSettings,
            now: Long,
        ) {
            val textOnlyCandidates =
                dueMessages.filter { msg ->
                    msg.messageType == ChatMessageType.TEXT &&
                        msg.body.length < LARGE_PAYLOAD_THRESHOLD_CHARS
                }.take(50)

            if (textOnlyCandidates.size >= 2) {
                val batchSuccess = syncBatchOutgoingMessages(repo, peer, textOnlyCandidates, settings)
                if (batchSuccess) {
                    val batchIds = textOnlyCandidates.mapTo(HashSet()) { it.id }
                    val remainingMessages = dueMessages.filter { it.id !in batchIds }
                    if (remainingMessages.isEmpty()) return
                    deliverPeerDueMessages(repo, peer, remainingMessages, settings, now)
                    return
                }
            }

            for ((idx, msg) in dueMessages.withIndex()) {
                val msgPolicy = resolveEffectivePolicy(peer, settings, msg.preconditionIdsJson)
                val sendOutcome = syncOutgoingMessageInternal(repo, msg, peer, msgPolicy)
                if (sendOutcome.delivered) continue
                val reason = sendOutcome.errorReason
                when {
                    sendOutcome.isWaitingForBackgroundUpload -> {
                        val deadline =
                            if (msg.queueDeadlineMs > 0L) {
                                msg.queueDeadlineMs
                            } else {
                                now + msgPolicy.queueTimeoutMinutes * 60_000L
                            }
                        val nextPollAt =
                            if (deadline > now) {
                                minOf(deadline, now + BLOB_UPLOAD_POLL_DELAY_MS)
                            } else {
                                now + PEER_WAIT_POLL_DELAY_MS
                            }
                        repo.updateQueueState(
                            messageId = msg.id,
                            status = ChatDeliveryStatus.QUEUED,
                            errorMessage = reason,
                            retryAttemptCount = msg.retryAttemptCount,
                            nextRetryAtMs = nextPollAt,
                            queueDeadlineMs = deadline,
                        )
                    }
                    sendOutcome.isTerminal -> markBatchFailed(repo, listOf(msg), reason)
                    else -> {
                        dueMessages.drop(idx).forEach { restMsg ->
                            val restPolicy = resolveEffectivePolicy(peer, settings, restMsg.preconditionIdsJson)
                            applyTransientQueueFailure(repo, restMsg, restPolicy, reason, now)
                        }
                        break
                    }
                }
            }
        }

        private suspend fun evaluatePeerPreconditions(policy: EffectivePeerDeliveryPolicy): PreconditionResult {
            val checks = mutableListOf<Precondition>()
            if (policy.requireVpn) {
                checks +=
                    Precondition.VpnCheck(
                        id = "p2p_chat_auto_vpn",
                        isEnabled = true,
                        onFailureAction = PreconditionFailurePolicy.QUEUE,
                        maxRetries = policy.maxAutoRetries,
                        retryIntervalSeconds = policy.baseIntervalSeconds,
                        retryStrategy = RetryStrategy.EXPONENTIAL,
                        queueTimeoutMinutes = policy.queueTimeoutMinutes,
                    )
            }
            checks += loadAttachedVaultPreconditions(policy.preconditionIds)
            if (checks.isEmpty()) return PreconditionResult.Passed()
            return resolvedEvaluator.evaluateAllWithDeadline(
                preconditions = checks,
                queueDeadlineMs = null,
                singleAttemptQueueProbe = true,
            )
        }

        private suspend fun evaluateAttachedVaultPreconditions(policy: EffectivePeerDeliveryPolicy): PreconditionResult {
            val checks = loadAttachedVaultPreconditions(policy.preconditionIds)
            if (checks.isEmpty()) return PreconditionResult.Passed()
            return resolvedEvaluator.evaluateAllWithDeadline(
                preconditions = checks,
                queueDeadlineMs = null,
                singleAttemptQueueProbe = true,
            )
        }

        private suspend fun loadAttachedVaultPreconditions(preconditionIds: List<String>): List<Precondition> {
            val repo = preconditionRepository ?: return emptyList()
            if (preconditionIds.isEmpty()) return emptyList()
            return preconditionIds.mapNotNull { id ->
                val domain = repo.getPreconditionById(id)?.toDomain()
                if (domain != null && domain.isEnabled) domain.withNonBlockingQueueProbePolicy() else null
            }
        }

        private suspend fun applyTransientQueueFailure(
            repo: ChatRepository,
            msg: ChatMessageEntity,
            policy: EffectivePeerDeliveryPolicy,
            reason: String,
            now: Long,
        ) {
            val nextAttempt = msg.retryAttemptCount + 1
            val effectiveDeadline =
                if (msg.queueDeadlineMs > 0L) {
                    msg.queueDeadlineMs
                } else {
                    now + policy.queueTimeoutMinutes * 60_000L
                }
            val isExhausted =
                policy.maxAutoRetries <= 0 ||
                    nextAttempt > policy.maxAutoRetries ||
                    now >= effectiveDeadline
            if (isExhausted) {
                val failureMessage =
                    when {
                        policy.maxAutoRetries <= 0 -> "$reason • Tap to retry"
                        now >= effectiveDeadline -> "Queue timeout (${policy.queueTimeoutMinutes}m): $reason • Tap to retry"
                        else -> "Not delivered after ${policy.maxAutoRetries} auto retries ($reason) • Tap to retry"
                    }
                repo.updateQueueState(
                    messageId = msg.id,
                    status = ChatDeliveryStatus.FAILED,
                    errorMessage = failureMessage,
                    retryAttemptCount = msg.retryAttemptCount,
                    nextRetryAtMs = 0L,
                    queueDeadlineMs = effectiveDeadline,
                )
            } else {
                val delaySec =
                    calculateRetryDelaySeconds(
                        strategy = RetryStrategy.EXPONENTIAL,
                        baseIntervalSeconds = policy.baseIntervalSeconds,
                        attempt = nextAttempt,
                        maxCapSeconds = MAX_RETRY_CAP_SECONDS,
                    )
                val nextRetryAt = minOf(effectiveDeadline, now + delaySec * 1000L)
                val queuedLabel = "Queued (attempt $nextAttempt/${policy.maxAutoRetries}) • $reason"
                repo.updateQueueState(
                    messageId = msg.id,
                    status = ChatDeliveryStatus.QUEUED,
                    errorMessage = queuedLabel,
                    retryAttemptCount = nextAttempt,
                    nextRetryAtMs = nextRetryAt,
                    queueDeadlineMs = effectiveDeadline,
                )
            }
        }

        private fun resolveEffectivePolicy(
            peer: P2pPeerConfig?,
            settings: AppSettings,
            messagePreconditionIdsJson: String = "",
        ): EffectivePeerDeliveryPolicy {
            val msgIds = parsePreconditionIds(messagePreconditionIdsJson)
            val effectivePrecIds =
                when {
                    peer != null && peer.preconditionIds.isNotEmpty() -> peer.preconditionIds
                    settings.p2pChatPreconditionIds.isNotEmpty() -> settings.p2pChatPreconditionIds
                    else -> msgIds
                }.distinct()
            return EffectivePeerDeliveryPolicy(
                requireVpn = peer?.requireVpnOverride ?: settings.p2pChatRequireVpn,
                requireHealthCheck = peer?.requireHealthCheckOverride ?: settings.p2pChatRequireHealthCheck,
                preconditionIds = effectivePrecIds,
                maxAutoRetries = (peer?.maxAutoRetriesOverride ?: settings.p2pChatMaxAutoRetries).coerceIn(0, 25),
                baseIntervalSeconds = settings.p2pChatRetryIntervalSeconds.coerceIn(5, 3600),
                queueTimeoutMinutes = settings.p2pChatQueueTimeoutMinutes.coerceIn(1, 10080),
            )
        }

        private fun scheduleChatSync(delayMs: Long) {
            val hook = schedulerHook
            if (hook != null) {
                hook(appContext, delayMs)
            } else {
                ChatSyncWorker.schedule(appContext, delayMs = delayMs)
            }
        }

        suspend fun syncOutgoingMessageById(messageId: String): Boolean =
            withContext(Dispatchers.IO) {
                val repo = chatRepository ?: return@withContext false
                val msg = repo.getMessageById(messageId) ?: return@withContext false
                val summary = syncPendingChatMessages(targetPeerId = msg.targetPeerId, ignoreBackoff = true)
                val updated = repo.getMessageById(messageId)
                updated?.deliveryStatus == ChatDeliveryStatus.DELIVERED ||
                    updated?.deliveryStatus == ChatDeliveryStatus.READ ||
                    summary.remainingQueuedCount == 0
            }

        private data class InternalSendResult(
            val delivered: Boolean,
            val isTerminal: Boolean = false,
            val isWaitingForBackgroundUpload: Boolean = false,
            val errorReason: String = "",
        )

        internal var blobServerCapabilityChecker: (suspend (String) -> Boolean)? = null

        private suspend fun isBlobServerSupported(validBlobUrl: String?): Boolean {
            if (validBlobUrl.isNullOrBlank()) return false
            val checker = blobServerCapabilityChecker
            return checker?.invoke(validBlobUrl)
                ?: dev.zophop.worker.blob.BlobServerCapabilities.isBlobSupported(credentialRepository, validBlobUrl)
        }

        private suspend fun resolveBlobServerUrl(peer: P2pPeerConfig?): String {
            val peerUrl = peer?.blobServerUrl?.trim().orEmpty()
            if (peerUrl.isNotBlank()) return peerUrl
            val allCreds = credentialRepository.getAllCredentials()
            val selectedId = settingsRepository.getSettings().p2pBlobCredentialId.trim()
            val selectedCred =
                if (selectedId.isNotBlank()) {
                    allCreds.firstOrNull {
                        it.id == selectedId &&
                            it.type == CredentialType.BLOB_AUTH &&
                            !it.dataMap["serverUrl"].isNullOrBlank()
                    }
                } else {
                    null
                }
            val resolvedCred =
                selectedCred
                    ?: allCreds.firstOrNull {
                        it.type == CredentialType.BLOB_AUTH &&
                            !it.dataMap["serverUrl"].isNullOrBlank()
                    }
            return resolvedCred?.dataMap?.get("serverUrl")?.trim().orEmpty()
        }

        private suspend fun maybeStartLargeTransferNegotiation(
            repo: ChatRepository,
            latestBefore: ChatMessageEntity,
            peer: P2pPeerConfig,
            payloadObj: ChatRichPayload?,
            isMediaInProgress: Boolean,
        ): InternalSendResult? {
            val needsLargeTransfer =
                payloadObj != null &&
                    payloadObj.sizeBytes > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES &&
                    payloadObj.blobId.isBlank()
            if (!needsLargeTransfer) return null

            val handler = p2pFileTransferHandler
            val transferModePref = settingsRepository.getSettings().p2pLargeFileTransferMode
            val resolvedBlobUrl = BlobUrlSecurity.normalizeAndValidate(resolveBlobServerUrl(peer))
            val preferBlobServer =
                transferModePref == AppSettings.FILE_TRANSFER_MODE_SERVER_FIRST &&
                    isBlobServerSupported(resolvedBlobUrl)
            return when {
                payloadObj.transferMode == "BLOB_SERVER" && payloadObj.transferStatus == "UPLOADING" -> {
                    InternalSendResult(
                        delivered = false,
                        isTerminal = false,
                        isWaitingForBackgroundUpload = true,
                        errorReason = "Uploading attachment to Blob Server...",
                    )
                }
                handler != null && handler.isTransferActiveForMessage(latestBefore.id) -> {
                    InternalSendResult(
                        delivered = false,
                        isTerminal = false,
                        isWaitingForBackgroundUpload = true,
                        errorReason = "Streaming P2P file transfer in progress...",
                    )
                }
                preferBlobServer -> {
                    startBlobFallbackOrPause(
                        repo = repo,
                        latestBefore = latestBefore,
                        peer = peer,
                        payloadObj = payloadObj,
                        isMediaInProgress = isMediaInProgress,
                        pauseReason = "Paused • Waiting for peer to come online",
                    )
                }
                handler != null && isPeerReachableForDirectP2p(peer.peerId) -> {
                    val transferId = payloadObj.transferId.ifBlank { latestBefore.id.ifBlank { payloadObj.mediaId } }
                    val negotiatingPayload =
                        payloadObj.copy(
                            transferId = transferId,
                            transferMode = "P2P_WEBRTC",
                            transferStatus = "NEGOTIATING",
                            chunkSize = ChatRichLimits.WEBRTC_BLOCK_SIZE_BYTES,
                        )
                    repo.updateMessagePayloadJson(
                        latestBefore.id,
                        ChatRichContentCodec.encodePayload(negotiatingPayload),
                    )
                    val started =
                        handler.startOutgoingTransfer(
                            peerId = peer.peerId,
                            messageId = latestBefore.id,
                            mediaId = negotiatingPayload.mediaId,
                            fileName = negotiatingPayload.fileName,
                            mimeType = negotiatingPayload.mimeType,
                            messageType = latestBefore.messageType,
                            caption = latestBefore.body,
                            sizeBytes = negotiatingPayload.sizeBytes,
                            sha256 = negotiatingPayload.sha256,
                            transferId = transferId,
                        )
                    if (started) {
                        InternalSendResult(
                            delivered = false,
                            isTerminal = false,
                            isWaitingForBackgroundUpload = true,
                            errorReason = "Connecting P2P DataChannel...",
                        )
                    } else {
                        InternalSendResult(
                            delivered = false,
                            isTerminal = false,
                            isWaitingForBackgroundUpload = false,
                            errorReason = "Transfer session already active; retrying shortly",
                        )
                    }
                }
                else -> {
                    startBlobFallbackOrPause(
                        repo = repo,
                        latestBefore = latestBefore,
                        peer = peer,
                        payloadObj = payloadObj,
                        isMediaInProgress = isMediaInProgress,
                        pauseReason = "Paused • Waiting for peer to come online",
                    )
                }
            }
        }

        private suspend fun startBlobFallbackOrPause(
            repo: ChatRepository,
            latestBefore: ChatMessageEntity,
            peer: P2pPeerConfig?,
            payloadObj: ChatRichPayload,
            isMediaInProgress: Boolean,
            pauseReason: String,
        ): InternalSendResult {
            val transferModePref = settingsRepository.getSettings().p2pLargeFileTransferMode
            val allowBlobServer = transferModePref != AppSettings.FILE_TRANSFER_MODE_P2P_ONLY
            val rawBlobUrl = if (allowBlobServer) resolveBlobServerUrl(peer) else ""
            val normalizedBlobUrl = BlobUrlSecurity.normalizeAndValidate(rawBlobUrl)
            val validBlobUrl =
                if (normalizedBlobUrl != null && isBlobServerSupported(normalizedBlobUrl)) {
                    normalizedBlobUrl
                } else {
                    null
                }
            return when {
                validBlobUrl != null && payloadObj.sizeBytes > ChatRichLimits.MAX_ZMEDIA1_BLOB_BYTES -> {
                    val failedPayload = payloadObj.copy(transferStatus = "FAILED")
                    repo.updateMessagePayloadJson(latestBefore.id, ChatRichContentCodec.encodePayload(failedPayload))
                    InternalSendResult(
                        delivered = false,
                        isTerminal = true,
                        errorReason = "File exceeds 60 GiB Blob Server ZMEDIA1 limit; transfer directly over LAN or WebRTC P2P",
                    )
                }
                validBlobUrl != null -> {
                    if (!isMediaInProgress || payloadObj.transferMode != "BLOB_SERVER") {
                        val transferKeyBase64 =
                            payloadObj.blobEncryptionKey.ifBlank {
                                Base64.getEncoder().encodeToString(DatabaseEncryption.generateTransferKey())
                            }
                        val uploadingPayload =
                            payloadObj.copy(
                                blobEncryptionKey = transferKeyBase64,
                                transferMode = "BLOB_SERVER",
                                transferStatus = "UPLOADING",
                            )
                        repo.updateMessagePayloadJson(latestBefore.id, ChatRichContentCodec.encodePayload(uploadingPayload))
                        resolvedTransferEngine.enqueueUpload(
                            mediaId = uploadingPayload.mediaId,
                            blobUrl = validBlobUrl,
                            messageId = latestBefore.id,
                            targetPeerId = latestBefore.targetPeerId,
                            blobId = P2pMediaTransferEngine.deterministicBlobUuid(uploadingPayload.mediaId),
                            blobEncryptionKey = transferKeyBase64,
                            replaceExisting = payloadObj.transferStatus == "FAILED",
                        )
                    }
                    InternalSendResult(
                        delivered = false,
                        isTerminal = false,
                        isWaitingForBackgroundUpload = true,
                        errorReason = "Uploading attachment to Blob Server...",
                    )
                }
                rawBlobUrl.isNotBlank() && normalizedBlobUrl == null -> {
                    val failedPayload = payloadObj.copy(transferStatus = "FAILED")
                    repo.updateMessagePayloadJson(latestBefore.id, ChatRichContentCodec.encodePayload(failedPayload))
                    InternalSendResult(
                        delivered = false,
                        isTerminal = true,
                        errorReason = "Blob Server URL must use HTTPS (or http://localhost for local testing)",
                    )
                }
                else -> {
                    val transferId = payloadObj.transferId.ifBlank { payloadObj.mediaId.ifBlank { latestBefore.id } }
                    val pausedPayload =
                        payloadObj.copy(
                            transferId = transferId,
                            transferMode = "P2P_WEBRTC",
                            transferStatus = "PAUSED",
                        )
                    repo.updateMessagePayloadJson(latestBefore.id, ChatRichContentCodec.encodePayload(pausedPayload))
                    InternalSendResult(
                        delivered = false,
                        isTerminal = false,
                        isWaitingForBackgroundUpload = true,
                        errorReason = pauseReason,
                    )
                }
            }
        }

        suspend fun handleP2pTransferExhausted(
            messageId: String,
            peerId: String,
            reason: String,
        ) {
            withContext(Dispatchers.IO) {
                val repo = chatRepository ?: return@withContext
                val msg = repo.getMessageById(messageId) ?: return@withContext
                val stillActive =
                    msg.deliveryStatus == ChatDeliveryStatus.PENDING ||
                        msg.deliveryStatus == ChatDeliveryStatus.QUEUED
                if (!stillActive) return@withContext
                val payloadObj = ChatRichContentCodec.parsePayload(msg.payloadJson) ?: return@withContext
                val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId)
                val outcome =
                    startBlobFallbackOrPause(
                        repo = repo,
                        latestBefore = msg,
                        peer = peer,
                        payloadObj = payloadObj,
                        isMediaInProgress = false,
                        pauseReason = "Paused • ${reason.ifBlank { "Waiting for peer to come online" }}",
                    )
                val now = currentTimeMsProvider()
                if (outcome.isTerminal) {
                    repo.updateQueueState(
                        messageId = msg.id,
                        status = ChatDeliveryStatus.FAILED,
                        errorMessage = outcome.errorReason,
                        retryAttemptCount = msg.retryAttemptCount,
                        nextRetryAtMs = 0L,
                        queueDeadlineMs = msg.queueDeadlineMs,
                    )
                } else {
                    repo.updateQueueState(
                        messageId = msg.id,
                        status = ChatDeliveryStatus.QUEUED,
                        errorMessage = outcome.errorReason,
                        retryAttemptCount = msg.retryAttemptCount,
                        nextRetryAtMs = now + PEER_WAIT_POLL_DELAY_MS,
                        queueDeadlineMs = msg.queueDeadlineMs,
                    )
                }
            }
        }

        private suspend fun syncOutgoingMessageInternal(
            repo: ChatRepository,
            msg: ChatMessageEntity,
            peer: P2pPeerConfig,
            policy: EffectivePeerDeliveryPolicy,
        ): InternalSendResult {
            if (!inFlightOutgoingMessageIds.add(msg.id)) return InternalSendResult(delivered = true)
            try {
                val latestBefore = repo.getMessageById(msg.id) ?: return InternalSendResult(delivered = true)
                if (latestBefore.deliveryStatus != ChatDeliveryStatus.PENDING &&
                    latestBefore.deliveryStatus != ChatDeliveryStatus.QUEUED
                ) {
                    return InternalSendResult(delivered = true)
                }

                val payloadObj = ChatRichContentCodec.parsePayload(latestBefore.payloadJson)
                val isMediaInProgress =
                    payloadObj?.transferStatus == "IN_PROGRESS" ||
                        payloadObj?.transferStatus == "UPLOADING" ||
                        payloadObj?.transferStatus == "NEGOTIATING" ||
                        payloadObj?.transferStatus == "TRANSFERRING"
                val largeTransferResult =
                    maybeStartLargeTransferNegotiation(
                        repo = repo,
                        latestBefore = latestBefore,
                        peer = peer,
                        payloadObj = payloadObj,
                        isMediaInProgress = isMediaInProgress,
                    )
                if (largeTransferResult != null) {
                    return largeTransferResult
                }

                val wireBody =
                    encodeWirePayloadForMessage(latestBefore)
                        ?: return InternalSendResult(
                            delivered = false,
                            isTerminal = !isMediaInProgress,
                            errorReason = if (isMediaInProgress) "Media processing in progress" else "Attachment data no longer available on device",
                        )

                var sentJob: kotlinx.coroutines.Job? = null
                val sendResult =
                    sendDirectChatMessage(
                        peer = peer,
                        body = wireBody,
                        topic = latestBefore.topic.ifBlank { P2pConstants.DIRECT_CHAT_TOPIC },
                        messageId = latestBefore.id,
                        requireVpn = policy.requireVpn,
                        onTransportSent = {
                            sentJob =
                                serviceScope.launch {
                                    val latest = repo.getMessageById(latestBefore.id)
                                    if (latest?.deliveryStatus == ChatDeliveryStatus.PENDING ||
                                        latest?.deliveryStatus == ChatDeliveryStatus.QUEUED
                                    ) {
                                        repo.updateDeliveryStatus(latestBefore.id, ChatDeliveryStatus.SENT)
                                    }
                                }
                        },
                    )
                sentJob?.join()
                return if (sendResult.isSuccess) {
                    val latest = repo.getMessageById(latestBefore.id)
                    if (latest?.deliveryStatus != ChatDeliveryStatus.READ) {
                        repo.updateQueueState(
                            messageId = latestBefore.id,
                            status = ChatDeliveryStatus.DELIVERED,
                            errorMessage = "",
                            retryAttemptCount = latestBefore.retryAttemptCount,
                            nextRetryAtMs = 0L,
                            queueDeadlineMs = latestBefore.queueDeadlineMs,
                        )
                    }
                    InternalSendResult(delivered = true)
                } else {
                    val reason = sendResult.exceptionOrNull()?.message ?: "Delivery failed"
                    InternalSendResult(
                        delivered = false,
                        isTerminal = isTerminalP2pDeliveryError(reason),
                        errorReason = reason,
                    )
                }
            } finally {
                inFlightOutgoingMessageIds.remove(msg.id)
            }
        }

        suspend fun sendReadReceiptsForChat(chatId: String) {
            withContext(Dispatchers.IO) {
                val repo = chatRepository ?: return@withContext
                val unreadP2p = repo.getUnreadIncomingP2pMessagesForChat(chatId)
                repo.markChatAsRead(chatId)
                if (unreadP2p.isEmpty()) return@withContext
                val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                unreadP2p
                    .groupBy { it.targetPeerId }
                    .forEach { (peerId, messages) ->
                        val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return@forEach
                        p2pClient.sendReadReceipt(
                            peer = peer,
                            localIdentity = localIdentity,
                            messageIds = messages.map { it.id },
                            status = "READ",
                            extraEndpoints = resolveTrustedMdnsEndpoints(peer),
                            requireVpn = resolveEffectiveRequireVpn(peer),
                        )
                    }
            }
        }

        suspend fun sendReplyFromNotification(
            chatId: String,
            chatTitle: String,
            peerId: String,
            body: String,
        ): ChatMessageEntity? {
            val trimmed = body.trim()
            if (trimmed.isBlank()) return null
            sendReadReceiptsForChat(chatId)
            val resolvedPeer = resolvePeerForNotificationReply(chatId, chatTitle, peerId)
            val resolvedPeerId = resolvedPeer?.peerId ?: peerId
            val message =
                if (resolvedPeerId.isBlank()) {
                    null
                } else {
                    val resolvedTitle =
                        chatTitle.ifBlank {
                            resolvedPeer?.name?.ifBlank { resolvedPeer.deviceName } ?: chatId
                        }
                    val draft =
                        ChatMessageEntity(
                            id = java.util.UUID.randomUUID().toString(),
                            chatId = chatId,
                            chatTitle = resolvedTitle,
                            sender = "You",
                            body = trimmed,
                            topic = P2pConstants.DIRECT_CHAT_TOPIC,
                            sourceType = "P2P",
                            direction = ChatDirection.OUTGOING,
                            isRead = true,
                            timestamp = currentTimeMsProvider(),
                            targetPeerId = resolvedPeerId,
                            deliveryStatus = ChatDeliveryStatus.PENDING,
                        )
                    val prepared = prepareMessageForQueue(draft)
                    val repo = chatRepository
                    if (repo != null && repo.saveMessageIfAbsent(prepared)) {
                        ChatNotificationHelper.publishConversationShortcut(appContext, chatId, resolvedTitle, resolvedPeerId)
                        syncPendingChatMessages(targetPeerId = prepared.targetPeerId, ignoreBackoff = true)
                    }
                    repo?.getMessageById(prepared.id) ?: prepared
                }
            return message
        }

        private suspend fun resolvePeerForNotificationReply(
            chatId: String,
            chatTitle: String,
            peerId: String,
        ): P2pPeerConfig? =
            peerId
                .takeIf { it.isNotBlank() }
                ?.let { P2pIdentityStore.findPeerByPeerId(credentialRepository, it) }
                ?: run {
                    val normalizedChat = ChatNotificationHelper.normalizeChatKey(chatId)
                    val normalizedTitle = ChatNotificationHelper.normalizeChatKey(chatTitle)
                    P2pIdentityStore.getAllPeers(credentialRepository).firstOrNull { peer ->
                        val keys =
                            listOf(peer.name, peer.deviceName, peer.peerId)
                                .filter { it.isNotBlank() }
                                .map(ChatNotificationHelper::normalizeChatKey)
                        normalizedChat in keys || (normalizedTitle.isNotBlank() && normalizedTitle in keys)
                    }
                }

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

        @Suppress("CyclomaticComplexMethod", "ReturnCount")
        @androidx.annotation.VisibleForTesting
        internal suspend fun handleInboundMessage(inbound: P2pInboundMessage): Int {
            if (CompanionTopicHelper.isCompanionTopic(inbound.topic)) {
                companionInboundListener?.invoke(inbound)
                return 0
            }
            if (inbound.topic.equals(P2pConstants.CHUNK_SIGNAL_TOPIC, ignoreCase = true)) {
                val chunkPayload = runCatching { AppJson.decodeFromString<dev.zophop.plugin.p2p.P2pChunkPayload>(inbound.body) }.getOrNull()
                if (chunkPayload != null) {
                    handleInboundChunk(inbound, chunkPayload)
                }
                return 0
            }
            if (inbound.topic.equals(P2pConstants.CHUNK_RESUME_TOPIC, ignoreCase = true)) {
                val resumeReq = runCatching { AppJson.decodeFromString<dev.zophop.plugin.p2p.P2pChunkResumeRequest>(inbound.body) }.getOrNull()
                if (resumeReq != null) {
                    handleInboundChunkResume(inbound, resumeReq)
                }
                return 0
            }
            if (inbound.topic.equals(P2pConstants.TYPING_SIGNAL_TOPIC, ignoreCase = true)) {
                val typingPayload = runCatching { AppJson.decodeFromString<dev.zophop.plugin.p2p.P2pTypingSignalPayload>(inbound.body) }.getOrNull()
                val isTyping = typingPayload?.isTyping ?: true
                updateTypingState(inbound.peerId, isTyping)
                return 0
            }
            if (inbound.topic.equals(P2pConstants.PROFILE_SYNC_TOPIC, ignoreCase = true)) {
                handleInboundProfileSync(inbound)
                return 0
            }
            if (inbound.topic.equals(P2pConstants.DIRECT_CHAT_BATCH_TOPIC, ignoreCase = true)) {
                return handleInboundBatchChatMessage(inbound)
            }
            if (inbound.topic.equals(P2pConstants.CALL_SIGNAL_TOPIC, ignoreCase = true)) {
                val powerManager = context.getSystemService(PowerManager::class.java)
                val wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ZopHop:P2pCallWakeLock")
                wakeLock?.acquire(30_000L)
                try {
                    val listener = inboundCallSignalListener
                    if (listener != null) {
                        listener(inbound)
                    }
                } finally {
                    runCatching {
                        if (wakeLock?.isHeld == true) {
                            wakeLock.release()
                        }
                    }
                }
                return 0
            }
            val liveLocationTopics =
                setOf(
                    P2pConstants.LIVE_LOCATION_UPDATE_TOPIC,
                    P2pConstants.LIVE_LOCATION_REQUEST_TOPIC,
                    P2pConstants.LIVE_LOCATION_WATCH_TOPIC,
                    P2pConstants.LIVE_LOCATION_STOP_TOPIC,
                )
            if (liveLocationTopics.any { inbound.topic.equals(it, ignoreCase = true) }) {
                inboundLiveLocationListener?.invoke(inbound.peerId, inbound.topic, inbound.body)
                return 0
            }
            if (inbound.topic.equals(P2pConstants.FILE_TRANSFER_SIGNAL_TOPIC, ignoreCase = true)) {
                val powerManager = context.getSystemService(PowerManager::class.java)
                val wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ZopHop:P2pFileTransferWakeLock")
                wakeLock?.acquire(30_000L)
                try {
                    val listener = inboundFileTransferSignalListener
                    if (listener != null) {
                        listener(inbound)
                    }
                } finally {
                    runCatching {
                        if (wakeLock?.isHeld == true) {
                            wakeLock.release()
                        }
                    }
                }
                return 0
            }
            val decoded = ChatRichContentCodec.decodeWireBody(inbound.body)
            val messageDecoded =
                when {
                    decoded is DecodedChatWire.Invalid -> {
                        Log.w(TAG, "Dropped invalid rich P2P payload from ${inbound.peerId}: ${decoded.reason}")
                        null
                    }
                    decoded is DecodedChatWire.Reaction -> {
                        handleInboundReaction(inbound, decoded)
                        null
                    }
                    decoded is DecodedChatWire.Delete -> {
                        handleInboundDelete(inbound, decoded)
                        null
                    }
                    decoded is DecodedChatWire.Edit -> {
                        handleInboundEdit(inbound, decoded)
                        null
                    }
                    inbound.topic.equals(ChatRichLimits.REACTION_TOPIC, ignoreCase = true) ||
                        inbound.topic.equals(ChatRichLimits.DELETE_TOPIC, ignoreCase = true) ||
                        inbound.topic.equals(ChatRichLimits.EDIT_TOPIC, ignoreCase = true) -> null
                    else -> decoded as? DecodedChatWire.Message
                } ?: return 0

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

        private suspend fun handleInboundReaction(
            inbound: P2pInboundMessage,
            reaction: DecodedChatWire.Reaction,
        ) {
            val repo = chatRepository ?: return
            val targetMessage = repo.getMessageById(reaction.targetMessageId) ?: return
            val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, inbound.peerId)
            val reactorName =
                peer?.name?.ifBlank { peer.deviceName }
                    ?: inbound.peerName.ifBlank { "Peer ${inbound.peerId.take(6)}" }
            val updatedAt = sanitizeInboundTimestamp(reaction.updatedAt.takeIf { it > 0L } ?: inbound.timestamp)
            repo.upsertReactionIfNewer(
                ChatReactionEntity(
                    messageId = targetMessage.id,
                    chatId = targetMessage.chatId,
                    reactorPeerId = inbound.peerId,
                    reactorName = reactorName,
                    emoji = if (reaction.removed) "" else reaction.emoji,
                    isRemoved = reaction.removed,
                    updatedAt = updatedAt,
                    pendingSync = false,
                    lastEventId = inbound.messageId,
                    targetPeerId = inbound.peerId,
                ),
            )
        }

        suspend fun toggleMessageReaction(
            message: ChatMessageEntity,
            emoji: String,
            targetPeerId: String,
        ) {
            val repo = chatRepository ?: return
            val cleanEmoji = emoji.trim().take(32)
            if (cleanEmoji.isBlank()) return
            val existing = repo.getReaction(message.id, ChatRichLimits.LOCAL_SELF_REACTOR_ID)
            val isRemoving = existing != null && !existing.isRemoved && existing.emoji == cleanEmoji
            val now = currentTimeMsProvider()
            val eventId = "react_${java.util.UUID.randomUUID()}"
            val effectivePeerId = targetPeerId.ifBlank { message.targetPeerId }
            repo.upsertReactionIfNewer(
                ChatReactionEntity(
                    messageId = message.id,
                    chatId = message.chatId,
                    reactorPeerId = ChatRichLimits.LOCAL_SELF_REACTOR_ID,
                    reactorName = "You",
                    emoji = if (isRemoving) "" else cleanEmoji,
                    isRemoved = isRemoving,
                    updatedAt = now,
                    pendingSync = effectivePeerId.isNotBlank(),
                    lastEventId = eventId,
                    targetPeerId = effectivePeerId,
                ),
            )
            if (effectivePeerId.isNotBlank()) {
                serviceScope.launch {
                    syncPendingChatMessages(targetPeerId = effectivePeerId, ignoreBackoff = true)
                }
            }
        }

        private suspend fun syncPendingReactions(
            repo: ChatRepository,
            targetPeerId: String?,
            settings: AppSettings,
        ) {
            val pending =
                if (targetPeerId.isNullOrBlank()) {
                    repo.getAllPendingOutgoingReactions()
                } else {
                    repo.getPendingOutgoingReactionsForPeer(targetPeerId)
                }
            if (pending.isEmpty()) return
            pending
                .groupBy { it.targetPeerId }
                .forEach { (peerId, reactions) ->
                    val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return@forEach
                    val policy = resolveEffectivePolicy(peer, settings)
                    val precGate = evaluatePeerPreconditions(policy)
                    if (precGate is PreconditionResult.Failed) return@forEach
                    val syncedIds = mutableListOf<String>()
                    for (reaction in reactions) {
                        val eventId = reaction.lastEventId.trim()
                        if (eventId.isBlank()) continue
                        val wireBody =
                            ChatRichContentCodec.encodeReactionWireBody(
                                targetMessageId = reaction.messageId,
                                emoji = reaction.emoji,
                                removed = reaction.isRemoved,
                                updatedAt = reaction.updatedAt,
                            )
                        val res =
                            sendDirectChatMessage(
                                peer = peer,
                                body = wireBody,
                                topic = ChatRichLimits.REACTION_TOPIC,
                                messageId = eventId,
                                requireVpn = policy.requireVpn,
                            )
                        if (res.isSuccess) {
                            syncedIds += eventId
                        } else {
                            break
                        }
                    }
                    if (syncedIds.isNotEmpty()) {
                        repo.markReactionsSyncedByEventIds(peerId, syncedIds)
                    }
                }
        }

        private suspend fun handleInboundDelete(
            inbound: P2pInboundMessage,
            delete: DecodedChatWire.Delete,
        ) {
            val repo = chatRepository ?: return
            val targetMessage = repo.getMessageById(delete.targetMessageId) ?: return
            if (targetMessage.direction != ChatDirection.INCOMING) return
            if (targetMessage.targetPeerId.isNotBlank() &&
                !targetMessage.targetPeerId.equals(inbound.peerId, ignoreCase = true)
            ) {
                return
            }
            if (targetMessage.isDeleted) return
            val mediaId = ChatRichContentCodec.parsePayload(targetMessage.payloadJson)?.mediaId.orEmpty()
            if (mediaId.isNotBlank()) {
                ChatMediaStore.deleteMedia(appContext, mediaId)
            }
            val deletedAt = sanitizeInboundTimestamp(delete.deletedAt.takeIf { it > 0L } ?: inbound.timestamp)
            repo.markMessageDeleted(
                messageId = targetMessage.id,
                deletedAt = deletedAt,
                deletedBy = inbound.peerId,
                pendingDeleteSync = false,
            )
            val remainingUnread = runCatching { repo.getUnreadMessagesForChat(targetMessage.chatId, limit = 1) }.getOrNull().orEmpty()
            if (remainingUnread.isEmpty()) {
                ChatNotificationHelper.cancelChatNotifications(
                    context = appContext,
                    identifiers =
                        setOfNotNull(
                            targetMessage.chatId,
                            targetMessage.chatTitle.takeIf { it.isNotBlank() },
                            targetMessage.targetPeerId.takeIf { it.isNotBlank() },
                        ),
                    preserveActiveBubbles = true,
                )
            }
        }

        suspend fun deleteMessageForEveryone(
            messageId: String,
            deleteMedia: Boolean = true,
        ): Boolean {
            val repo = chatRepository ?: return false
            val msg = repo.getMessageById(messageId) ?: return false
            if (msg.direction != ChatDirection.OUTGOING) return false
            if (deleteMedia) {
                val mediaId = ChatRichContentCodec.parsePayload(msg.payloadJson)?.mediaId.orEmpty()
                if (mediaId.isNotBlank()) {
                    ChatMediaStore.deleteMedia(appContext, mediaId)
                }
            }
            if (msg.isDeleted) return true
            val wasUnsentLocally =
                msg.deliveryStatus == ChatDeliveryStatus.PENDING ||
                    msg.deliveryStatus == ChatDeliveryStatus.QUEUED
            val shouldSyncToPeer = !wasUnsentLocally && msg.targetPeerId.isNotBlank()
            val now = currentTimeMsProvider()
            repo.markMessageDeleted(
                messageId = msg.id,
                deletedAt = now,
                deletedBy = ChatRichLimits.LOCAL_SELF_REACTOR_ID,
                pendingDeleteSync = shouldSyncToPeer,
            )
            if (shouldSyncToPeer) {
                serviceScope.launch {
                    syncPendingChatMessages(targetPeerId = msg.targetPeerId, ignoreBackoff = true)
                }
            }
            return true
        }

        private suspend fun syncPendingDeletes(
            repo: ChatRepository,
            targetPeerId: String?,
            settings: AppSettings,
        ) {
            val pending =
                if (targetPeerId.isNullOrBlank()) {
                    repo.getAllPendingDeleteMessages()
                } else {
                    repo.getPendingDeleteMessagesForPeer(targetPeerId)
                }
            if (pending.isEmpty()) return
            pending
                .groupBy { it.targetPeerId }
                .forEach { (peerId, deletedMsgs) ->
                    if (peerId.isBlank()) return@forEach
                    val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return@forEach
                    val policy = resolveEffectivePolicy(peer, settings)
                    val precGate = evaluatePeerPreconditions(policy)
                    if (precGate is PreconditionResult.Failed) return@forEach
                    val syncedMessageIds = mutableListOf<String>()
                    for (deletedMsg in deletedMsgs) {
                        val wireBody =
                            ChatRichContentCodec.encodeDeleteWireBody(
                                targetMessageId = deletedMsg.id,
                                deletedAt = deletedMsg.deletedAt,
                            )
                        val res =
                            sendDirectChatMessage(
                                peer = peer,
                                body = wireBody,
                                topic = ChatRichLimits.DELETE_TOPIC,
                                messageId = "${ChatRichLimits.DELETE_EVENT_ID_PREFIX}${deletedMsg.id}",
                                requireVpn = policy.requireVpn,
                            )
                        if (res.isSuccess) {
                            syncedMessageIds += deletedMsg.id
                        } else {
                            break
                        }
                    }
                    if (syncedMessageIds.isNotEmpty()) {
                        repo.markDeletesSynced(syncedMessageIds)
                    }
                }
        }

        private suspend fun handleInboundEdit(
            inbound: P2pInboundMessage,
            edit: DecodedChatWire.Edit,
        ) {
            val repo = chatRepository
            val targetMessage = repo?.getMessageById(edit.targetMessageId)
            val peerMatches =
                targetMessage != null &&
                    (
                        targetMessage.targetPeerId.isBlank() ||
                            targetMessage.targetPeerId.equals(inbound.peerId, ignoreCase = true)
                    )
            val allowByDirection =
                targetMessage != null &&
                    (
                        targetMessage.direction == ChatDirection.INCOMING ||
                            ChatMarkdownParser.isChecklistOnlyToggle(targetMessage.body, edit.newBody)
                    )
            val editedAt = sanitizeInboundTimestamp(edit.editedAt.takeIf { it > 0L } ?: inbound.timestamp)
            val canApply =
                repo != null &&
                    targetMessage != null &&
                    peerMatches &&
                    allowByDirection &&
                    !targetMessage.isDeleted &&
                    targetMessage.messageType.equals(ChatMessageType.TEXT, ignoreCase = true) &&
                    (!targetMessage.isEdited || editedAt >= targetMessage.editedAt)
            if (canApply) {
                repo.markMessageEdited(
                    messageId = targetMessage.id,
                    newBody = edit.newBody,
                    editedAt = editedAt,
                    pendingEditSync = false,
                )
            }
        }

        suspend fun editMessage(
            messageId: String,
            newBody: String,
        ): Boolean {
            val repo = chatRepository
            val trimmed = newBody.trim().take(ChatRichLimits.MAX_CAPTION_LENGTH)
            val msg = if (repo != null && trimmed.isNotBlank()) repo.getMessageById(messageId) else null
            val isEditable =
                msg != null &&
                    (
                        msg.direction == ChatDirection.OUTGOING ||
                            ChatMarkdownParser.isChecklistOnlyToggle(msg.body, trimmed)
                    ) &&
                    !msg.isDeleted &&
                    msg.messageType.equals(ChatMessageType.TEXT, ignoreCase = true)
            return when {
                repo == null || msg == null || !isEditable -> false
                msg.body == trimmed -> true
                else -> {
                    val wasUnsentLocally =
                        msg.deliveryStatus == ChatDeliveryStatus.PENDING ||
                            msg.deliveryStatus == ChatDeliveryStatus.QUEUED ||
                            msg.deliveryStatus == ChatDeliveryStatus.FAILED
                    val shouldSyncToPeer = !wasUnsentLocally && msg.targetPeerId.isNotBlank()
                    val now = currentTimeMsProvider()
                    repo.markMessageEdited(
                        messageId = msg.id,
                        newBody = trimmed,
                        editedAt = now,
                        pendingEditSync = shouldSyncToPeer,
                    )
                    if (shouldSyncToPeer) {
                        serviceScope.launch {
                            syncPendingChatMessages(targetPeerId = msg.targetPeerId, ignoreBackoff = true)
                        }
                    }
                    true
                }
            }
        }

        private suspend fun syncPendingEdits(
            repo: ChatRepository,
            targetPeerId: String?,
            settings: AppSettings,
        ) {
            val pending =
                if (targetPeerId.isNullOrBlank()) {
                    repo.getAllPendingEditMessages()
                } else {
                    repo.getPendingEditMessagesForPeer(targetPeerId)
                }
            if (pending.isEmpty()) return
            pending
                .groupBy { it.targetPeerId }
                .forEach { (peerId, editedMsgs) ->
                    if (peerId.isBlank()) return@forEach
                    val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId) ?: return@forEach
                    val policy = resolveEffectivePolicy(peer, settings)
                    val precGate = evaluatePeerPreconditions(policy)
                    if (precGate is PreconditionResult.Failed) return@forEach
                    val syncedMessageIds = mutableListOf<String>()
                    for (editedMsg in editedMsgs) {
                        val wireBody =
                            ChatRichContentCodec.encodeEditWireBody(
                                targetMessageId = editedMsg.id,
                                newBody = editedMsg.body,
                                editedAt = editedMsg.editedAt,
                            )
                        val res =
                            sendDirectChatMessage(
                                peer = peer,
                                body = wireBody,
                                topic = ChatRichLimits.EDIT_TOPIC,
                                messageId = "${ChatRichLimits.EDIT_EVENT_ID_PREFIX}${editedMsg.id}_${editedMsg.editedAt}",
                                requireVpn = policy.requireVpn,
                            )
                        if (res.isSuccess) {
                            syncedMessageIds += editedMsg.id
                        } else {
                            break
                        }
                    }
                    if (syncedMessageIds.isNotEmpty()) {
                        repo.markEditsSynced(syncedMessageIds)
                    }
                }
        }

        private fun buildProfileSyncPayload(localIdentity: P2pIdentity): P2pProfileSyncPayload =
            profileSyncHelper.buildProfileSyncPayload(localIdentity)

        suspend fun syncLocalProfileToAllPeers() {
            withContext(Dispatchers.IO) {
                runCatching { companionLocalProfileUpdatedListener?.invoke() }
                syncPendingProfiles()
            }
        }

        suspend fun syncLocalProfileToPeer(peer: P2pPeerConfig) {
            withContext(Dispatchers.IO) {
                syncPendingProfiles(targetPeerId = peer.peerId)
            }
        }

        private suspend fun syncPendingProfiles(
            targetPeerId: String? = null,
            settings: AppSettings = settingsRepository.getSettings(),
        ) {
            val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
            if (localIdentity.profileUpdatedAt <= 0L) return
            val peers =
                if (targetPeerId.isNullOrBlank()) {
                    P2pIdentityStore.getAllPeers(credentialRepository)
                } else {
                    listOfNotNull(P2pIdentityStore.findPeerByPeerId(credentialRepository, targetPeerId))
                }
            val unsynced = peers.filter { localIdentity.profileUpdatedAt > it.syncedLocalProfileUpdatedAt }
            if (unsynced.isEmpty()) return
            val payloadJson = AppJson.encodeToString(buildProfileSyncPayload(localIdentity))
            val messageId = "${P2pConstants.PROFILE_EVENT_ID_PREFIX}${localIdentity.profileUpdatedAt}"
            for (peer in unsynced) {
                val policy = resolveEffectivePolicy(peer, settings)
                val precGate = evaluatePeerPreconditions(policy)
                if (precGate is PreconditionResult.Failed) continue
                val res =
                    sendDirectChatMessage(
                        peer = peer,
                        body = payloadJson,
                        topic = P2pConstants.PROFILE_SYNC_TOPIC,
                        messageId = messageId,
                        requireVpn = policy.requireVpn,
                        timeoutSecondsOverride = 12L,
                    )
                if (res.isSuccess) {
                    P2pIdentityStore.markPeerLocalProfileSynced(
                        credentialRepository = credentialRepository,
                        peerId = peer.peerId,
                        profileUpdatedAt = localIdentity.profileUpdatedAt,
                    )
                }
            }
        }

        private suspend fun handleInboundProfileSync(inbound: P2pInboundMessage) {
            profileSyncHelper.handleInboundProfileSync(inbound)
        }

        private fun encodeWirePayloadForMessage(message: ChatMessageEntity): String? {
            val type = message.messageType.ifBlank { ChatMessageType.TEXT }
            val needsMedia =
                type == ChatMessageType.PHOTO ||
                    type == ChatMessageType.FILE ||
                    type == ChatMessageType.AUDIO ||
                    type == ChatMessageType.VIDEO
            val payloadObj = if (needsMedia) ChatRichContentCodec.parsePayload(message.payloadJson) else null
            val hasBlobId = payloadObj != null && payloadObj.blobId.isNotBlank()
            val canReadLocalMedia = needsMedia && payloadObj != null && !hasBlobId

            val declaredTooLarge =
                canReadLocalMedia && payloadObj.sizeBytes > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES
            val storedFileSize =
                if (canReadLocalMedia && !declaredTooLarge && payloadObj.mediaId.isNotBlank()) {
                    ChatMediaStore.getMediaFile(appContext, payloadObj.mediaId)?.length() ?: 0L
                } else {
                    0L
                }
            val fileTooLarge =
                storedFileSize > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES + 4096L

            if (declaredTooLarge || fileTooLarge) {
                return null
            }

            val mediaBytes =
                if (canReadLocalMedia && payloadObj.mediaId.isNotBlank()) {
                    ChatMediaStore.readDecryptedMedia(appContext, payloadObj.mediaId)
                } else {
                    null
                }

            val isMissingMedia = needsMedia && mediaBytes == null && !hasBlobId
            val isTooLargeForInline =
                needsMedia &&
                    mediaBytes != null &&
                    mediaBytes.size > ChatRichLimits.MAX_INLINE_TRANSFER_BYTES

            return if (isMissingMedia || isTooLargeForInline) {
                null
            } else {
                runCatching {
                    ChatRichContentCodec.encodeOutgoingMessageWireBody(message, if (hasBlobId) null else mediaBytes)
                }.getOrNull()
            }
        }

        private suspend fun hasMatchingP2pTriggerWithReachableSink(
            workflow: Workflow,
            inbound: P2pInboundMessage,
            resolvedPeerName: String,
        ): Boolean {
            val triggerExecutor = P2pTriggerExecutor(credentialRepository)
            val enabledTriggers =
                workflow.nodes.filter { node ->
                    node.isEnabled && node.type.contains("P2P_MESSAGE_TRIGGER", ignoreCase = true)
                }
            return enabledTriggers.any { triggerNode ->
                val matches =
                    triggerExecutor.matchesInbound(
                        node = triggerNode,
                        peerId = inbound.peerId,
                        peerName = resolvedPeerName,
                        topic = inbound.topic,
                        body = inbound.body,
                    )
                matches &&
                    WorkflowEngine.computeReachableNodeIds(workflow, triggerNode.id).let { reachableIds ->
                        workflow.nodes.any { candidate ->
                            candidate.id in reachableIds &&
                                candidate.isEnabled &&
                                candidate.type.contains("MESSAGE_SINK_ACTION", ignoreCase = true)
                        }
                    }
            }
        }

        private fun hasExplicitChatTopicFilter(configJson: String): Boolean {
            val topicFilter =
                parseJsonObjectSafe(configJson)
                    .optString("topicFilter", ".*")
                    .trim()
            if (topicFilter.isBlank() || topicFilter == ".*" || topicFilter == ".+") {
                return false
            }
            return topicFilter.contains(P2pConstants.DIRECT_CHAT_TOPIC, ignoreCase = true)
        }

        private suspend fun storeDirectInboundChatMessage(
            inbound: P2pInboundMessage,
            decoded: DecodedChatWire.Message,
        ) {
            storeDirectInboundChatMessages(inbound, listOf(decoded))
        }

        private suspend fun storeDirectInboundChatMessages(
            inbound: P2pInboundMessage,
            decodedMessages: List<DecodedChatWire.Message>,
        ) {
            if (decodedMessages.isEmpty()) return
            updateTypingState(inbound.peerId, false)
            val repo = chatRepository ?: return
            val allPeers = P2pIdentityStore.getAllPeers(credentialRepository)
            val peer = allPeers.firstOrNull { it.peerId.equals(inbound.peerId, ignoreCase = true) }
            val activePeerIds = allPeers.map { it.peerId }
            val activePeerSet = activePeerIds.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
            val displayName =
                peer?.deviceName?.ifBlank { peer.name }
                    ?: inbound.peerName.ifBlank { "Peer ${inbound.peerId.take(6)}" }
            val chatId = "p2p:${inbound.peerId.trim()}"
            val candidateAliasKeys =
                listOfNotNull(
                    peer?.name,
                    peer?.deviceName,
                    peer?.peerId,
                    inbound.peerName,
                    inbound.peerId,
                ).filter { it.isNotBlank() }
                    .map(ChatNotificationHelper::normalizeChatKey)
                    .distinct()
            val staleChatIds =
                (repo.getDistinctChatIdsForPeer(inbound.peerId) + repo.findExistingChatIds(candidateAliasKeys))
                    .filter { it.isNotBlank() && it != chatId }
                    .distinct()
            val hasOrphanedPeersInCanonical =
                chatId.isNotBlank() &&
                    repo.getDistinctPeerIdsInChats(listOf(chatId)).any { candidatePeerId ->
                        val normalized = candidatePeerId.trim().lowercase()
                        normalized.isNotBlank() &&
                            !normalized.equals(inbound.peerId.trim(), ignoreCase = true) &&
                            normalized !in activePeerSet
                    }
            if (staleChatIds.isNotEmpty() || hasOrphanedPeersInCanonical) {
                repo.renamePeerChatThread(
                    peerId = inbound.peerId,
                    oldChatIds = staleChatIds,
                    newChatId = chatId,
                    newChatTitle = displayName,
                    activePeerIds = activePeerIds,
                )
                staleChatIds.forEach { staleId ->
                    ChatNotificationHelper.removeConversationShortcut(appContext, staleId)
                }
                ChatNotificationHelper.publishConversationShortcut(
                    appContext,
                    chatId,
                    displayName,
                    inbound.peerId,
                )
            }

            val prepared = buildInboundEntitiesAndDownloads(inbound, decodedMessages, chatId, displayName)
            val insertedEntities =
                if (prepared.entities.isEmpty()) {
                    emptyList()
                } else {
                    repo.saveMessagesIfAbsent(prepared.entities)
                }
            val lastInsertedEntity = insertedEntities.lastOrNull() ?: return
            companionMessageStoredListener?.let { listener ->
                runCatching { listener(insertedEntities) }
            }

            enqueueInboundBlobDownloads(insertedEntities, prepared.pendingDownloads, peer)
            val unread = runCatching { repo.getUnreadMessagesForChat(chatId, limit = 10) }.getOrNull().orEmpty()
            ChatNotificationHelper.dispatchChatNotification(
                context = appContext,
                mode = ChatNotifyMode.HIGH,
                chatId = chatId,
                displayTitle = displayName,
                latestMessage = lastInsertedEntity,
                unreadMessages = unread,
            )
        }

        private data class PreparedInboundBatch(
            val entities: List<ChatMessageEntity>,
            val pendingDownloads: List<Pair<ChatMessageEntity, ChatRichPayload>>,
        )

        private fun buildInboundEntitiesAndDownloads(
            inbound: P2pInboundMessage,
            decodedMessages: List<DecodedChatWire.Message>,
            chatId: String,
            displayName: String,
        ): PreparedInboundBatch {
            val entitiesToSave = mutableListOf<ChatMessageEntity>()
            val pendingBlobDownloads = mutableListOf<Pair<ChatMessageEntity, ChatRichPayload>>()

            for ((idx, decoded) in decodedMessages.withIndex()) {
                val payload = decoded.payload
                val mediaBytes = decoded.mediaBytes
                if (mediaBytes != null && payload != null && payload.mediaId.isNotBlank()) {
                    val saved = ChatMediaStore.saveEncryptedMedia(appContext, payload.mediaId, mediaBytes)
                    if (saved) {
                        runCatching {
                            dev.zophop.worker.immich.ImmichUploadScheduler.enqueueAutoSaveIfEnabled(
                                context = appContext,
                                settingsRepository = settingsRepository,
                                mediaId = payload.mediaId,
                                fileName = payload.fileName,
                                mimeType = payload.mimeType,
                                messageType = decoded.messageType,
                                createdAtMillis = inbound.timestamp.takeIf { it > 0L } ?: System.currentTimeMillis(),
                            )
                        }
                    } else {
                        Log.w(TAG, "Failed saving inbound encrypted media ${payload.mediaId}")
                    }
                }
                val msgId =
                    if (inbound.messageId.isNotBlank()) {
                        if (decodedMessages.size > 1) "${inbound.messageId}_$idx" else inbound.messageId
                    } else {
                        generateShortWorkflowId(12)
                    }
                val hasPendingBlob = payload != null && payload.blobId.isNotBlank() && payload.mediaId.isNotBlank()
                val effectivePayload =
                    if (hasPendingBlob && mediaBytes == null) {
                        payload.copy(transferStatus = "DOWNLOADING")
                    } else {
                        payload
                    }
                val entity =
                    ChatMessageEntity(
                        id = msgId,
                        chatId = chatId,
                        chatTitle = displayName,
                        sender = displayName,
                        body = decoded.body,
                        topic = inbound.topic,
                        sourceType = "P2P",
                        direction = ChatDirection.INCOMING,
                        isRead = false,
                        timestamp = sanitizeInboundTimestamp(inbound.timestamp + idx),
                        targetPeerId = inbound.peerId,
                        deliveryStatus = ChatDeliveryStatus.DELIVERED,
                        messageType = decoded.messageType,
                        payloadJson = ChatRichContentCodec.encodePayload(effectivePayload),
                        replyToMessageId = decoded.replyTo?.messageId.orEmpty(),
                        replyToSender = decoded.replyTo?.sender.orEmpty(),
                        replyToPreview = decoded.replyTo?.preview.orEmpty(),
                        replyToType = decoded.replyTo?.messageType.orEmpty(),
                    )
                entitiesToSave.add(entity)
                if (effectivePayload != null && hasPendingBlob && mediaBytes == null) {
                    pendingBlobDownloads.add(entity to effectivePayload)
                }
            }
            return PreparedInboundBatch(entitiesToSave, pendingBlobDownloads)
        }

        private suspend fun enqueueInboundBlobDownloads(
            insertedEntities: List<ChatMessageEntity>,
            pendingBlobDownloads: List<Pair<ChatMessageEntity, ChatRichPayload>>,
            peer: P2pPeerConfig?,
        ) {
            if (pendingBlobDownloads.isEmpty()) return
            val insertedIds = insertedEntities.mapTo(HashSet()) { it.id }
            val resolvedBlobUrl = resolveBlobServerUrl(peer)
            for ((entity, payload) in pendingBlobDownloads) {
                if (entity.id in insertedIds) {
                    resolvedTransferEngine.enqueueDownload(
                        mediaId = payload.mediaId,
                        blobId = payload.blobId,
                        blobUrl = resolvedBlobUrl,
                        messageId = entity.id,
                        blobEncryptionKey = payload.blobEncryptionKey,
                        expectedSha256 = payload.sha256,
                    )
                }
            }
        }

        private fun dispatchInboundWorkflows(
            p2pWorkflows: List<Workflow>,
            inbound: P2pInboundMessage,
            settings: dev.zophop.data.AppSettings,
            resolvedPeerName: String,
        ): List<Workflow> {
            val contextStore = PendingExecutionContextStore(appContext)
            val showNotif = settings.showWorkflowNotifications
            val maxParallel = settings.maxParallelExecutions.coerceIn(1, 10)
            val maxQueueSize = settings.maxExecutionQueueSize.coerceIn(5, 100)
            val resolvedPeerChatId = "p2p:${inbound.peerId.trim()}"
            val baseContext =
                buildInboundBaseContext(
                    inbound = inbound,
                    resolvedPeerName = resolvedPeerName,
                    resolvedPeerChatId = resolvedPeerChatId,
                    showNotif = showNotif,
                )

            val launchedWorkflows = mutableListOf<Workflow>()
            for (workflow in p2pWorkflows) {
                if (ExecutionJobRegistry.activeExecutionCount() >= maxParallel + maxQueueSize) {
                    continue
                }
                launchInboundWorkflow(workflow, baseContext, contextStore, showNotif, maxQueueSize)
                launchedWorkflows += workflow
            }
            return launchedWorkflows
        }

        private fun buildInboundBaseContext(
            inbound: P2pInboundMessage,
            resolvedPeerName: String,
            resolvedPeerChatId: String,
            showNotif: Boolean,
        ): Map<String, Any> =
            mapOf(
                "body" to inbound.body,
                "text" to inbound.body,
                "sender" to resolvedPeerName,
                "topic" to inbound.topic,
                "peer_id" to inbound.peerId,
                "peer_name" to resolvedPeerName,
                "peer_device_name" to inbound.peerName,
                "peer_chat_id" to resolvedPeerChatId,
                "peer_ip" to inbound.peerIp,
                "vpn_interface" to inbound.vpnInterface,
                "timestamp" to inbound.timestamp.toString(),
                "key_version" to inbound.keyVersion.toString(),
                "message_id" to inbound.messageId,
                "received_at" to System.currentTimeMillis(),
                "show_workflow_notifications" to showNotif,
                "_defer_failure_notification" to true,
            )

        private fun launchInboundWorkflow(
            workflow: Workflow,
            baseContext: Map<String, Any>,
            contextStore: PendingExecutionContextStore,
            showWorkflowNotifications: Boolean,
            maxQueueSize: Int,
        ) {
            val executionId = generateShortWorkflowId()
            val originTimestampMs = System.currentTimeMillis()
            val workflowContext =
                ExecutionContext(baseContext).apply {
                    set("execution_id", executionId)
                }
            val stepLogSync =
                ExecutionStepLogSync(
                    executionId = executionId,
                    workflowId = workflow.id,
                    workflowRepository = workflowRepository,
                    scope = serviceScope,
                    originTimestampMs = originTimestampMs,
                    onQueuedWithRetryAt = { nextRetryAtMs ->
                        val nowMs = System.currentTimeMillis()
                        val delayMs =
                            if (nextRetryAtMs != null && nextRetryAtMs > nowMs) {
                                nextRetryAtMs - nowMs
                            } else {
                                10_000L
                            }
                        WorkflowQueueManager.scheduleRetryWakeup(
                            context = appContext,
                            delayMs = delayMs,
                            requiresNetwork = WorkflowQueueManager.requiresNetworkConstraint(workflow),
                            replaceExistingWorkManager = true,
                        )
                    },
                    contextStore = contextStore,
                    executionContext = workflowContext,
                    maxQueueSize = maxQueueSize,
                )

            val job =
                serviceScope.launch(start = CoroutineStart.LAZY) {
                    ExecutionConcurrencyGate.withPermit(
                        maxParallel = { settingsRepository.getSettings().maxParallelExecutions.coerceIn(1, 10) },
                    ) {
                        val initialQueueDeadlineMs = WorkflowQueueManager.resolveInitialQueueDeadlineMs(workflow)
                        if (initialQueueDeadlineMs != null) {
                            workflowContext.set("_queue_deadline_ms", initialQueueDeadlineMs)
                        }
                        contextStore.saveContext(
                            executionId = executionId,
                            workflowId = workflow.id,
                            context = workflowContext,
                            queueDeadlineMs = initialQueueDeadlineMs,
                        )
                        val initialLog =
                            WorkflowExecutionLogEntity(
                                id = executionId,
                                workflowId = workflow.id,
                                status = "RUNNING",
                                timestamp = originTimestampMs,
                                messageId = null,
                                logs = emptyList<NodeExecutionStep>().toJsonString(),
                                errorReason = null,
                            )
                        workflowRepository.saveExecutionLog(initialLog)

                        val result =
                            workflowEngine.executeWorkflowWithProgress(
                                workflow = workflow,
                                context = workflowContext,
                                appContext = appContext,
                                startNodeId = null,
                                onStepUpdate = { steps -> stepLogSync.onStepUpdate(steps) },
                            )

                        if (result is WorkflowExecutionResult.Ignored) {
                            stepLogSync.finalize(finalLog = null, deleteOnIgnored = true)
                            return@withPermit
                        }

                        val logEntity =
                            WorkflowQueueManager.resolvePostTriggerExecutionLog(
                                workflow = workflow,
                                executionId = executionId,
                                originTimestampMs = originTimestampMs,
                                initialLog = initialLog,
                                result = result,
                                workflowRepository = workflowRepository,
                                contextStore = contextStore,
                                maxQueueSize = maxQueueSize,
                            )

                        stepLogSync.finalize(finalLog = logEntity)
                        val savedSteps = logEntity.logs.toNodeExecutionSteps() ?: result.steps
                        postWorkflowResultNotification(
                            workflow = workflow,
                            executionId = executionId,
                            logEntity = logEntity,
                            savedSteps = savedSteps,
                            showWorkflowNotifications = showWorkflowNotifications,
                            contextStore = contextStore,
                        )
                    }
                }
            ExecutionJobRegistry.registerExecutionJob(workflow.id, executionId, job)
            job.start()
        }

        @Suppress("LongParameterList")
        private suspend fun postWorkflowResultNotification(
            workflow: Workflow,
            executionId: String,
            logEntity: WorkflowExecutionLogEntity,
            savedSteps: List<NodeExecutionStep>,
            showWorkflowNotifications: Boolean,
            contextStore: PendingExecutionContextStore,
        ) {
            if (logEntity.status == "QUEUED") {
                val nowMs = System.currentTimeMillis()
                val savedRecord = contextStore.getRecord(executionId)
                val stepNext = savedSteps.mapNotNull { it.nextRetryAtMs?.takeIf { t -> t > nowMs } }.firstOrNull()
                val nextRetryAtMs = savedRecord?.nextRetryAtMs?.takeIf { it > nowMs } ?: stepNext ?: (nowMs + 10_000L)
                WorkflowQueueManager.postQueuedRetryCountdownNotification(
                    context = appContext,
                    workflowId = workflow.id,
                    executionId = executionId,
                    workflowName = workflow.name,
                    nextRetryAtMs = nextRetryAtMs,
                    attemptNumber = savedRecord?.retryAttemptCount ?: 0,
                    reason = logEntity.errorReason,
                    showNotifications = showWorkflowNotifications,
                )
                WorkflowQueueManager.scheduleRetryWakeup(
                    context = appContext,
                    delayMs = nextRetryAtMs - nowMs,
                    requiresNetwork = WorkflowQueueManager.requiresNetworkConstraint(workflow),
                    replaceExistingWorkManager = true,
                )
            } else {
                val hasPendingQueue = workflowRepository.getQueuedWorkflowLogs().any { it.workflowId == workflow.id }
                WorkflowQueueManager.postTerminalFailureNotificationIfNeeded(
                    context = appContext,
                    workflowId = workflow.id,
                    executionId = executionId,
                    workflowName = workflow.name,
                    status = logEntity.status,
                    errorReason = logEntity.errorReason,
                    steps = savedSteps,
                    showNotifications = showWorkflowNotifications,
                    reachableNodeIds = WorkflowEngine.computeReachableNodeIds(workflow),
                    hasPendingQueue = hasPendingQueue,
                )
            }
        }

        companion object {
            private const val TAG = "P2pServiceManager"
            private const val P2P_PREFS_NAME = "zophop_p2p_prefs"
            private const val KEY_EXPLICITLY_DISABLED = "p2p_explicitly_disabled"
            private const val DEFAULT_PAIRING_TTL_MS = 180_000L
            private const val MAX_PIN_ATTEMPTS = 5
            private const val PIN_TOKEN_PREFIX = "pin:"
            private const val MAX_RETRY_CAP_SECONDS = 1800
            private const val MAX_PULL_PAGES = 10
            private const val DEFAULT_PULL_LIMIT = 50
            private const val OPPORTUNISTIC_SYNC_DEBOUNCE_MS = 5_000L
            private const val HELLO_ANNOUNCE_COOLDOWN_MS = 15_000L
            private const val MAX_FUTURE_TIMESTAMP_SKEW_MS = 300_000L
            private const val LARGE_PAYLOAD_THRESHOLD_CHARS = 128 * 1024
            private const val TYPING_STATE_TTL_MS = 4000L
            private const val BLOB_UPLOAD_POLL_DELAY_MS = 30_000L
            private const val PEER_WAIT_POLL_DELAY_MS = 60_000L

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
