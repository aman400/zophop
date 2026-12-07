package dev.zophop.p2p

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.CredentialRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.data.WorkflowExecutionLogEntity
import dev.zophop.data.WorkflowRepository
import dev.zophop.domain.engine.ExecutionConcurrencyGate
import dev.zophop.domain.engine.ExecutionJobRegistry
import dev.zophop.domain.engine.NodeExecutionStep
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.engine.WorkflowExecutionResult
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.domain.engine.executors.ChatNotifyMode
import dev.zophop.domain.engine.plugin.BuiltInPluginRegistry
import dev.zophop.domain.engine.toJsonString
import dev.zophop.domain.engine.toNodeExecutionSteps
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.generateShortWorkflowId
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.p2p.ActivePairingValidationResult
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.LocalNetworkEndpoints
import dev.zophop.plugin.p2p.P2pClient
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pCrypto
import dev.zophop.plugin.p2p.P2pDeliveryOutcome
import dev.zophop.plugin.p2p.P2pHealthResponse
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pMdnsManager
import dev.zophop.plugin.p2p.P2pMessageSendRequest
import dev.zophop.plugin.p2p.P2pNetworkUtils
import dev.zophop.plugin.p2p.P2pPairingPayload
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pPingPacketResult
import dev.zophop.plugin.p2p.P2pTlsServer
import dev.zophop.plugin.p2p.P2pTriggerExecutor
import dev.zophop.service.SmsForwarderService
import dev.zophop.worker.ChatSyncWorker
import dev.zophop.worker.ExecutionStepLogSync
import dev.zophop.worker.PendingExecutionContextStore
import dev.zophop.worker.WorkflowQueueManager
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
import java.io.IOException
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
)

data class ActivePairingSession(
    val payload: P2pPairingPayload,
    val shortPinCode: String,
    val expiresAtMs: Long,
)

@Suppress("TooManyFunctions")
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
        private val p2pClient = P2pClient()

        @Volatile
        private var activePairingSession: ActivePairingSession? = null
        private val failedPinAttempts = AtomicInteger(0)
        private val inFlightOutgoingMessageIds = ConcurrentHashMap.newKeySet<String>()

        private val _serverStatus = MutableStateFlow(P2pServerStatus())
        val serverStatus: StateFlow<P2pServerStatus> = _serverStatus.asStateFlow()

        private val _pairingEvents = MutableSharedFlow<P2pPeerConfig>(extraBufferCapacity = 8)
        val pairingEvents: SharedFlow<P2pPeerConfig> = _pairingEvents.asSharedFlow()

        private val _p2pAutoEnabledEvents = MutableSharedFlow<Boolean>(extraBufferCapacity = 4)
        val p2pAutoEnabledEvents: SharedFlow<Boolean> = _p2pAutoEnabledEvents.asSharedFlow()

        val discoveredMdnsPeers: StateFlow<List<DiscoveredMdnsPeer>> = mdnsManager.discoveredPeers

        private var activeServerIdentity: P2pIdentity? = null

        private val tlsServer =
            P2pTlsServer(
                credentialRepository = credentialRepository,
                onMessageReceived = { inbound -> handleInboundMessage(inbound) },
                pairingValidator = { token -> validatePairingToken(token) },
                onPeerPaired = { peer ->
                    serviceScope.launch {
                        enableListenerAfterPairing()
                        _pairingEvents.emit(peer)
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
            )

        fun markP2pExplicitlyDisabled(disabled: Boolean) {
            p2pPrefs.edit { putBoolean(KEY_EXPLICITLY_DISABLED, disabled) }
        }

        private suspend fun maybeAutoEnableForExistingPeers(settings: dev.zophop.data.AppSettings): dev.zophop.data.AppSettings {
            val eligibleSettings = !settings.p2pServerEnabled && settings.globalWorkflowsEnabled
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

        suspend fun shouldRunForegroundService(): Boolean {
            val settings = maybeAutoEnableForExistingPeers(settingsRepository.getSettings())
            return settings.isEnabled ||
                (
                    settings.globalWorkflowsEnabled &&
                        (settings.p2pServerEnabled || hasActiveP2pTriggerWorkflow())
                )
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
                val hasPairing = activePairingSession?.let { System.currentTimeMillis() < it.expiresAtMs } == true
                val shouldRun =
                    hasPairing ||
                        (settings.globalWorkflowsEnabled && (settings.p2pServerEnabled || hasActiveP2pTriggerWorkflow()))

                if (!shouldRun) {
                    stopInternal(identity, endpoints)
                    return
                }

                val needsRestart =
                    forceRestart ||
                        !tlsServer.isServerRunning() ||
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
                            )
                    } catch (e: IOException) {
                        Log.w(TAG, "Failed to start P2P TLS server: ${e.message}")
                        _serverStatus.value =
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
                }
            }
        }

        fun stopServer() {
            serviceScope.launch {
                syncMutex.withLock {
                    mdnsManager.stopDiscovery()
                    mdnsManager.unregister()
                    tlsServer.stop()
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

        suspend fun createPairingSession(
            customVpnEndpointOverride: String = "",
            ttlMs: Long = DEFAULT_PAIRING_TTL_MS,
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
                    generatedAtMs = System.currentTimeMillis(),
                )
            val session =
                ActivePairingSession(
                    payload = payload,
                    shortPinCode = P2pCrypto.generateShortPairingCode(),
                    expiresAtMs = System.currentTimeMillis() + ttlMs,
                )
            activePairingSession = session
            failedPinAttempts.set(0)
            syncListenerState()
            return session
        }

        fun closePairingSession() {
            activePairingSession = null
            failedPinAttempts.set(0)
            serviceScope.launch { syncListenerState() }
        }

        fun startMdnsDiscovery() {
            serviceScope.launch {
                val local = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                mdnsManager.ensureDiscoveryStarted(local.peerId)
            }
        }

        fun stopMdnsDiscovery() {
            if (!tlsServer.isServerRunning() && activePairingSession == null) {
                mdnsManager.stopDiscovery()
            }
        }

        suspend fun completeQrScanPairing(
            rawQrText: String,
            targetCredentialId: String? = null,
            customAlias: String = "",
            allowOfflineSave: Boolean = false,
        ): Result<P2pPeerConfig> =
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

                val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(localIdentity.listenPort)
                val candidates =
                    listOf(payload.vpnEndpoint, payload.lanEndpoint)
                        .map { it.trim().trimEnd('/') }
                        .filter { it.isNotBlank() }
                        .distinct()

                var handshakeResponse: dev.zophop.plugin.p2p.P2pPairResponse? = null
                var lastError: Throwable? = null
                for (endpoint in candidates) {
                    val res =
                        p2pClient.sendPairHandshake(
                            targetEndpoint = endpoint,
                            targetPinSha256 = payload.pinSha256,
                            hmacSecret = payload.sharedSecret,
                            pairingToken = payload.pairingToken,
                            localIdentity = localIdentity,
                            localVpnEndpoint = localEndpoints.vpnEndpoint,
                            localLanEndpoint = localEndpoints.lanEndpoint,
                        )
                    if (res.isSuccess) {
                        handshakeResponse = res.getOrNull()
                        break
                    }
                    lastError = res.exceptionOrNull()
                }

                if (handshakeResponse == null && !allowOfflineSave) {
                    val reason = lastError?.message ?: "Peer did not respond to live pairing handshake"
                    return@withContext Result.failure(IOException(reason))
                }

                val existing =
                    targetCredentialId?.let { P2pIdentityStore.findPeerByCredentialId(credentialRepository, it) }
                        ?: P2pIdentityStore.findPeerByPeerId(credentialRepository, payload.peerId)
                val primaryEp =
                    handshakeResponse?.vpnEndpoint?.ifBlank { handshakeResponse.lanEndpoint }
                        ?: payload.vpnEndpoint.ifBlank { payload.lanEndpoint }
                val fallbackEp =
                    handshakeResponse?.lanEndpoint?.takeIf { it.isNotBlank() && it != primaryEp }
                        ?: payload.lanEndpoint.takeIf { it.isNotBlank() && it != primaryEp }.orEmpty()
                val normalizedPin = P2pCrypto.normalizePin(handshakeResponse?.pinSha256 ?: payload.pinSha256)

                val peerConfig =
                    P2pPeerConfig(
                        credentialId = existing?.credentialId.orEmpty(),
                        name =
                            customAlias.trim().ifBlank {
                                existing?.name?.ifBlank { payload.deviceName } ?: payload.deviceName
                            },
                        peerId = payload.peerId,
                        deviceName = handshakeResponse?.deviceName ?: payload.deviceName,
                        primaryEndpoint = primaryEp,
                        fallbackEndpoint = fallbackEp,
                        pinSha256 = normalizedPin,
                        previousPinSha256 = existing?.pinSha256?.takeIf { it != normalizedPin }.orEmpty(),
                        sharedSecret = payload.sharedSecret,
                        previousSharedSecret = existing?.sharedSecret?.takeIf { it != payload.sharedSecret }.orEmpty(),
                        keyVersion = maxOf(existing?.keyVersion ?: 1, handshakeResponse?.keyVersion ?: payload.keyVersion),
                        lastSeenAt = if (handshakeResponse != null) System.currentTimeMillis() else 0L,
                    )
                val saved = P2pIdentityStore.upsertPeer(credentialRepository, peerConfig, existing?.credentialId)
                enableListenerAfterPairing()
                Result.success(P2pIdentityStore.credentialToPeer(saved))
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
                        )
                    if (res.isSuccess) {
                        response = res.getOrNull()
                        break
                    }
                    lastError = res.exceptionOrNull()
                }
                val pairResp = response ?: return@withContext Result.failure(lastError ?: IOException("mDNS pairing failed"))

                val existing =
                    targetCredentialId?.let { P2pIdentityStore.findPeerByCredentialId(credentialRepository, it) }
                        ?: P2pIdentityStore.findPeerByPeerId(credentialRepository, discoveredPeer.peerId)
                val primaryEp = pairResp.vpnEndpoint.ifBlank { discoveredPeer.vpnEndpoint.ifBlank { discoveredPeer.lanEndpoint } }
                val fallbackEp =
                    pairResp.lanEndpoint.ifBlank { discoveredPeer.lanEndpoint }
                        .takeIf { it.isNotBlank() && it != primaryEp }
                        .orEmpty()
                val normalizedPin = P2pCrypto.normalizePin(pairResp.pinSha256)

                val peerConfig =
                    P2pPeerConfig(
                        credentialId = existing?.credentialId.orEmpty(),
                        name = customAlias.trim().ifBlank { existing?.name?.ifBlank { pairResp.deviceName } ?: pairResp.deviceName },
                        peerId = discoveredPeer.peerId,
                        deviceName = pairResp.deviceName,
                        primaryEndpoint = primaryEp,
                        fallbackEndpoint = fallbackEp,
                        pinSha256 = normalizedPin,
                        previousPinSha256 = existing?.pinSha256?.takeIf { it != normalizedPin }.orEmpty(),
                        sharedSecret = proposedSecret,
                        previousSharedSecret = existing?.sharedSecret?.takeIf { it != proposedSecret }.orEmpty(),
                        keyVersion = maxOf(existing?.keyVersion ?: 1, pairResp.keyVersion),
                        lastSeenAt = System.currentTimeMillis(),
                    )
                val saved = P2pIdentityStore.upsertPeer(credentialRepository, peerConfig, existing?.credentialId)
                enableListenerAfterPairing()
                Result.success(P2pIdentityStore.credentialToPeer(saved))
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
                val primary = discoveredPeer.vpnEndpoint.ifBlank { discoveredPeer.lanEndpoint }
                val fallback =
                    discoveredPeer.lanEndpoint
                        .takeIf { it.isNotBlank() && it != primary }
                        ?: existing.fallbackEndpoint
                val updated =
                    P2pIdentityStore.updatePeerEndpoints(
                        credentialRepository = credentialRepository,
                        peerId = existing.peerId,
                        primaryEndpoint = primary,
                        fallbackEndpoint = fallback,
                        deviceName = discoveredPeer.deviceName,
                    ) ?: return@withContext Result.failure(IllegalStateException("Failed to update peer"))
                val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(localIdentity.listenPort)
                p2pClient.sendHello(updated, localIdentity, localEndpoints.vpnEndpoint, localEndpoints.lanEndpoint)
                Result.success(updated)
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

        suspend fun pingPeer(peer: P2pPeerConfig): Result<Pair<P2pHealthResponse, Long>> =
            withContext(Dispatchers.IO) {
                val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                p2pClient.pingPeer(
                    peer = peer,
                    localIdentity = localIdentity,
                    extraEndpoints = resolveTrustedMdnsEndpoints(peer),
                )
            }

        suspend fun sendDirectChatMessage(
            peer: P2pPeerConfig,
            body: String,
            topic: String = P2pConstants.DIRECT_CHAT_TOPIC,
            messageId: String = "",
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
                            requireVpn = false,
                            extraEndpoints = liveExtras,
                            localVpnEndpoint = localEndpoints.vpnEndpoint,
                            localLanEndpoint = localEndpoints.lanEndpoint,
                            timeoutSeconds = 10L,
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
                    Result.success(outcome)
                } else {
                    Result.failure(IOException(outcome.errorReason.ifBlank { "Failed to send P2P message" }))
                }
            }

        suspend fun enqueueAndSyncOutgoingMessage(message: ChatMessageEntity) {
            val repo = chatRepository ?: return
            if (!repo.saveMessageIfAbsent(message)) return
            serviceScope.launch {
                syncOutgoingMessageById(message.id)
            }
            ChatSyncWorker.schedule(appContext)
        }

        suspend fun retryChatMessage(messageId: String) {
            val repo = chatRepository ?: return
            if (inFlightOutgoingMessageIds.contains(messageId)) return
            repo.updateDeliveryStatus(messageId, ChatDeliveryStatus.PENDING, "")
            serviceScope.launch {
                syncOutgoingMessageById(messageId)
            }
            ChatSyncWorker.schedule(appContext)
        }

        suspend fun syncPendingChatMessages(): Int =
            withContext(Dispatchers.IO) {
                val repo = chatRepository ?: return@withContext 0
                val pending = repo.getPendingOutgoingMessages()
                for (msg in pending) {
                    syncOutgoingMessageById(msg.id)
                }
                repo.getPendingOutgoingMessages().count { it.id !in inFlightOutgoingMessageIds }
            }

        suspend fun syncOutgoingMessageById(messageId: String): Boolean =
            withContext(Dispatchers.IO) {
                if (!inFlightOutgoingMessageIds.add(messageId)) return@withContext true
                try {
                    val repo = chatRepository ?: return@withContext false
                    val msg = repo.getMessageById(messageId) ?: return@withContext false
                    if (msg.deliveryStatus != ChatDeliveryStatus.PENDING) return@withContext true

                    val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, msg.targetPeerId)
                    if (peer == null) {
                        repo.updateDeliveryStatus(msg.id, ChatDeliveryStatus.FAILED, "Paired peer not found")
                        return@withContext false
                    }

                    var sentJob: kotlinx.coroutines.Job? = null
                    val sendResult =
                        sendDirectChatMessage(
                            peer = peer,
                            body = msg.body,
                            topic = msg.topic.ifBlank { P2pConstants.DIRECT_CHAT_TOPIC },
                            messageId = msg.id,
                            onTransportSent = {
                                sentJob =
                                    serviceScope.launch {
                                        val latest = repo.getMessageById(msg.id)
                                        if (latest?.deliveryStatus == ChatDeliveryStatus.PENDING) {
                                            repo.updateDeliveryStatus(msg.id, ChatDeliveryStatus.SENT)
                                        }
                                    }
                            },
                        )
                    sentJob?.join()
                    if (sendResult.isSuccess) {
                        val latest = repo.getMessageById(msg.id)
                        if (latest?.deliveryStatus != ChatDeliveryStatus.READ) {
                            repo.updateDeliveryStatus(msg.id, ChatDeliveryStatus.DELIVERED, "")
                        }
                        true
                    } else {
                        val reason = sendResult.exceptionOrNull()?.message ?: "Delivery failed"
                        repo.updateDeliveryStatus(msg.id, ChatDeliveryStatus.FAILED, reason)
                        false
                    }
                } finally {
                    inFlightOutgoingMessageIds.remove(messageId)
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
                        timestamp = System.currentTimeMillis(),
                        targetPeerId = resolvedPeerId,
                        deliveryStatus = ChatDeliveryStatus.PENDING,
                    ).also { entity ->
                        val repo = chatRepository
                        if (repo != null && repo.saveMessageIfAbsent(entity)) {
                            ChatNotificationHelper.publishConversationShortcut(appContext, chatId, resolvedTitle)
                            val delivered = syncOutgoingMessageById(entity.id)
                            if (!delivered) {
                                ChatSyncWorker.schedule(appContext)
                            }
                        }
                    }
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
                p2pClient.pingSinglePacket(
                    peer = peer,
                    localIdentity = localIdentity,
                    sequence = sequence,
                    existingClient = existingClient,
                    extraEndpoints = resolveTrustedMdnsEndpoints(peer),
                )
            }

        suspend fun sendPeerHello(peer: P2pPeerConfig): Result<P2pPeerConfig> =
            withContext(Dispatchers.IO) {
                val localIdentity = P2pIdentityStore.ensureLocalIdentity(credentialRepository)
                val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(localIdentity.listenPort)
                p2pClient.sendHello(
                    peer = peer,
                    localIdentity = localIdentity,
                    localVpnEndpoint = localEndpoints.vpnEndpoint,
                    localLanEndpoint = localEndpoints.lanEndpoint,
                    extraEndpoints = resolveTrustedMdnsEndpoints(peer),
                ).map { resp ->
                    val primary = resp.receiverVpnEndpoint.ifBlank { resp.receiverLanEndpoint }
                    val fallback = resp.receiverLanEndpoint.takeIf { it.isNotBlank() && it != primary }.orEmpty()
                    P2pIdentityStore.updatePeerEndpoints(
                        credentialRepository = credentialRepository,
                        peerId = peer.peerId,
                        primaryEndpoint = primary,
                        fallbackEndpoint = fallback,
                        deviceName = resp.receiverDeviceName,
                    ) ?: peer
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
                        )
                    if (res.isSuccess) {
                        notified++
                    }
                }
                rotatedIdentity to notified
            }

        private fun validatePairingToken(token: String): ActivePairingValidationResult {
            val session = activePairingSession
            val nowMs = System.currentTimeMillis()
            val expired = session != null && nowMs > session.expiresAtMs
            if (expired) {
                activePairingSession = null
            }

            return when {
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

        @androidx.annotation.VisibleForTesting
        internal suspend fun handleInboundMessage(inbound: P2pInboundMessage): Int {
            val settings = settingsRepository.getSettings()
            val isDirectChatTopic = inbound.topic.equals(P2pConstants.DIRECT_CHAT_TOPIC, ignoreCase = true)
            val isDirectUserMessage = isDirectChatTopic && !inbound.messageId.startsWith("p2p_")
            if (isDirectUserMessage) {
                storeDirectInboundChatMessage(inbound)
            }

            var launched = 0
            var handledByMessageSinkWorkflow = false
            if (settings.globalWorkflowsEnabled) {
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
                    val launchedWorkflows = dispatchInboundWorkflows(p2pWorkflows, inbound, settings, resolvedPeerName)
                    launched = launchedWorkflows.size
                    handledByMessageSinkWorkflow =
                        launchedWorkflows.any { wf ->
                            hasMatchingP2pTriggerWithReachableSink(
                                workflow = wf,
                                inbound = inbound,
                                resolvedPeerName = resolvedPeerName,
                            )
                        }
                }
            }
            if (!isDirectUserMessage && !handledByMessageSinkWorkflow) {
                storeDirectInboundChatMessage(inbound)
            }
            return launched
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

        private suspend fun storeDirectInboundChatMessage(inbound: P2pInboundMessage) {
            val repo = chatRepository ?: return
            val allPeers = P2pIdentityStore.getAllPeers(credentialRepository)
            val peer = allPeers.firstOrNull { it.peerId.equals(inbound.peerId, ignoreCase = true) }
            val activePeerIds = allPeers.map { it.peerId }
            val activePeerSet = activePeerIds.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
            val displayName =
                peer?.name?.ifBlank { peer.deviceName }
                    ?: inbound.peerName.ifBlank { "Peer ${inbound.peerId.take(6)}" }
            val chatId = ChatNotificationHelper.normalizeChatKey(displayName)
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
            }
            val entity =
                ChatMessageEntity(
                    id = inbound.messageId.ifBlank { generateShortWorkflowId(12) },
                    chatId = chatId,
                    chatTitle = displayName,
                    sender = displayName,
                    body = inbound.body,
                    topic = inbound.topic,
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = false,
                    timestamp = inbound.timestamp.takeIf { it > 0L } ?: System.currentTimeMillis(),
                    targetPeerId = inbound.peerId,
                    deliveryStatus = ChatDeliveryStatus.DELIVERED,
                )
            val inserted =
                if (inbound.messageId.isNotBlank()) {
                    repo.saveMessageIfAbsent(entity)
                } else {
                    repo.saveMessage(entity)
                    true
                }
            if (!inserted) return
            val unread = runCatching { repo.getUnreadMessagesForChat(chatId, limit = 10) }.getOrNull().orEmpty()
            ChatNotificationHelper.dispatchChatNotification(
                context = appContext,
                mode = ChatNotifyMode.HIGH,
                chatId = chatId,
                displayTitle = displayName,
                latestMessage = entity,
                unreadMessages = unread,
            )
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
            val resolvedPeerChatId = ChatNotificationHelper.normalizeChatKey(resolvedPeerName)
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
        }
    }
