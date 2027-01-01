package dev.zophop.ui

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.zophop.ZopHopApplication
import dev.zophop.bridge.AppChatTransportBridge
import dev.zophop.core.ui.AppThemeMode
import dev.zophop.core.ui.AppThemePalette
import dev.zophop.core.ui.AppTimeFormat
import dev.zophop.data.AppDatabase
import dev.zophop.data.AppSettings
import dev.zophop.data.ChatRepository
import dev.zophop.data.CredentialRepository
import dev.zophop.data.DefaultWorkflowInitializer
import dev.zophop.data.DeliveryNode
import dev.zophop.data.EncryptedSettingsRepository
import dev.zophop.data.MessageEntity
import dev.zophop.data.PreconditionEntity
import dev.zophop.data.PreconditionRepository
import dev.zophop.data.RoomChatRepository
import dev.zophop.data.RoomCredentialRepository
import dev.zophop.data.RoomPreconditionRepository
import dev.zophop.data.RoomWorkflowRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.data.WorkflowExecutionLogEntity
import dev.zophop.data.WorkflowRepository
import dev.zophop.data.getInstance
import dev.zophop.data.toDomain
import dev.zophop.domain.engine.ActiveExecutionTracker
import dev.zophop.domain.engine.ActiveWorkflowExecution
import dev.zophop.domain.engine.ExecutionJobRegistry
import dev.zophop.domain.engine.NodeExecutionStep
import dev.zophop.domain.engine.NodeStepState
import dev.zophop.domain.engine.PreconditionEvaluator
import dev.zophop.domain.engine.PreconditionResult
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.engine.WorkflowExecutionResult
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.domain.engine.markStepsAsCancelled
import dev.zophop.domain.engine.plugin.ExternalPluginRegistry
import dev.zophop.domain.engine.toJsonString
import dev.zophop.domain.engine.toNodeExecutionSteps
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.domain.model.generateShortWorkflowId
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.feature.chat.domain.ChatTransportBridge
import dev.zophop.feature.chat.domain.ChatsViewModel
import dev.zophop.feature.chat.domain.reconcilePeerChatThreads
import dev.zophop.filter.SmsFilter
import dev.zophop.p2p.ActivePairingSession
import dev.zophop.p2p.P2pServerStatus
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pHealthResponse
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pMdnsDiscoveryState
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.service.SmsForwarderService
import dev.zophop.worker.ForwardingManager
import dev.zophop.worker.WorkflowQueueManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

private const val PRECONDITION_TEST_CANCELLED_REASON = "Precondition test cancelled by user"
private const val PLUGIN_DISCOVERY_DEBOUNCE_NANOS = 1_500_000_000L

typealias ActiveExecutionState = ActiveWorkflowExecution

data class MainUiState(
    val nodes: List<DeliveryNode> = emptyList(),
    val allowlist: String = ".*",
    val keywordRegex: String = ".*",
    val senderRegex: String = ".*",
    val bodyParseRegex: String = "\\b\\d{4,8}\\b",
    val customMessageTemplate: String = "\${body}",
    val expiryMinutes: String = "10",
    val isEnabled: Boolean = false,
    val allowInsecureHttp: Boolean = false,
    val forwardNotifications: Boolean = false,
    val showWorkflowNotifications: Boolean = true,
    val maxParallelExecutions: Int = 3,
    val maxExecutionQueueSize: Int = 20,
    val autoClearEnabled: Boolean = false,
    val autoClearMinutes: String = "1440",
    val lockCredentialsWithBiometric: Boolean = false,
    val dismissedBiometricBanner: Boolean = false,
    val themeMode: String = AppThemeMode.SYSTEM.id,
    val themePalette: String = AppThemePalette.EMERALD_AMBER.id,
    val timeFormat: String = AppTimeFormat.HOUR_12.id,
    val p2pServerEnabled: Boolean = false,
    val p2pListenPort: Int = P2pConstants.DEFAULT_PORT,
    val p2pNetworkMode: String = P2pConstants.MODE_VPN_AND_LAN,
    val enableSmartChatActions: Boolean = true,
    val enableInChatSounds: Boolean = true,
    val enterToSend: Boolean = false,
    val p2pChatRequireVpn: Boolean = false,
    val p2pChatRequireHealthCheck: Boolean = false,
    val p2pChatPreconditionIds: List<String> = emptyList(),
    val p2pChatMaxAutoRetries: Int = 5,
    val p2pChatRetryIntervalSeconds: Int = 15,
    val p2pChatQueueTimeoutMinutes: Int = 60,
    val p2pCallIceEnabled: Boolean = false,
    val p2pCallStunUrls: String = AppSettings.DEFAULT_P2P_CALL_STUN_URLS,
    val p2pCallTurnUrl: String = "",
    val p2pCallTurnUsername: String = "",
    val p2pCallTurnPassword: String = "",
    val p2pCallForceRelay: Boolean = false,
    val p2pCallWakeNodeId: String = "",
    val p2pCallTurnCredentialId: String = "",
    val p2pCallVideoQuality: String = AppSettings.CALL_VIDEO_QUALITY_HD,
    val p2pCallAudioQuality: String = AppSettings.CALL_AUDIO_QUALITY_STANDARD,
    val p2pCallAutoPipOnScreenShare: Boolean = false,
    val immichCredentialId: String = "",
    val immichAutoSaveImages: Boolean = false,
    val immichAutoSaveVideos: Boolean = false,
    val immichAutoSaveWifiOnly: Boolean = true,
    val p2pRelayEnabled: Boolean = false,
    val p2pRelayUrl: String = "",
    val p2pRelayToken: String = "",
    val p2pRelayCredentialId: String = "",
    val p2pBlobCredentialId: String = "",
    val p2pLargeFileTransferMode: String = AppSettings.FILE_TRANSFER_MODE_P2P_FIRST,
    val isBlobServerSupported: Boolean? = null,
    val mapLibreStyleCredentialId: String = "",
    val mapLibreStyleUrl: String = "",
    val longTermLocationIdleMode: String = AppSettings.LONG_TERM_IDLE_ON_DEMAND,
    val longTermLocationPeriodicMinutes: Int = 30,
    val longTermLocationMinDistanceMeters: Int = 200,
    val isRegexValid: Boolean = true,
    val isUrlValid: Boolean = true,
    val retryingMessageId: String? = null,
    val isBatteryOptimized: Boolean = true,
    val hasNotificationListenerPermission: Boolean = false,
    val selectedWorkflowForLogs: Workflow? = null,
    val selectedWorkflowLogsInitialTab: Int = 0,
) {
    val activeNodes: List<DeliveryNode>
        get() = nodes.filter { it.isEnabled && it.serverUrl.isNotBlank() }
}

@androidx.compose.runtime.Immutable
data class MainAppShellState(
    val isEnabled: Boolean = false,
    val timeFormat: String = AppTimeFormat.SYSTEM.id,
    val lockCredentialsWithBiometric: Boolean = false,
    val hasNotificationListenerPermission: Boolean = false,
    val enableSmartChatActions: Boolean = true,
    val enterToSend: Boolean = false,
    val p2pChatRequireVpn: Boolean = false,
    val p2pChatRequireHealthCheck: Boolean = false,
    val p2pChatPreconditionIds: List<String> = emptyList(),
    val p2pChatMaxAutoRetries: Int = 5,
    val selectedWorkflowForLogs: Workflow? = null,
    val selectedWorkflowLogsInitialTab: Int = 0,
)

internal fun MainUiState.toMainAppShellState(): MainAppShellState =
    MainAppShellState(
        isEnabled = isEnabled,
        timeFormat = timeFormat,
        lockCredentialsWithBiometric = lockCredentialsWithBiometric,
        hasNotificationListenerPermission = hasNotificationListenerPermission,
        enableSmartChatActions = enableSmartChatActions,
        enterToSend = enterToSend,
        p2pChatRequireVpn = p2pChatRequireVpn,
        p2pChatRequireHealthCheck = p2pChatRequireHealthCheck,
        p2pChatPreconditionIds = p2pChatPreconditionIds,
        p2pChatMaxAutoRetries = p2pChatMaxAutoRetries,
        selectedWorkflowForLogs = selectedWorkflowForLogs,
        selectedWorkflowLogsInitialTab = selectedWorkflowLogsInitialTab,
    )

@androidx.compose.runtime.Immutable
data class SettingsUiState(
    val showWorkflowNotifications: Boolean = true,
    val maxParallelExecutions: Int = 3,
    val maxExecutionQueueSize: Int = 20,
    val expiryMinutes: String = "10",
    val themeMode: String = AppThemeMode.SYSTEM.id,
    val themePalette: String = AppThemePalette.EMERALD_AMBER.id,
    val timeFormat: String = AppTimeFormat.HOUR_12.id,
    val lockCredentialsWithBiometric: Boolean = false,
    val hasNotificationListenerPermission: Boolean = false,
    val isBatteryOptimized: Boolean = false,
    val p2pRelayUrl: String = "",
    val p2pRelayToken: String = "",
)

internal fun MainUiState.toSettingsUiState(): SettingsUiState =
    SettingsUiState(
        showWorkflowNotifications = showWorkflowNotifications,
        maxParallelExecutions = maxParallelExecutions,
        maxExecutionQueueSize = maxExecutionQueueSize,
        expiryMinutes = expiryMinutes,
        themeMode = themeMode,
        themePalette = themePalette,
        timeFormat = timeFormat,
        lockCredentialsWithBiometric = lockCredentialsWithBiometric,
        hasNotificationListenerPermission = hasNotificationListenerPermission,
        isBatteryOptimized = isBatteryOptimized,
        p2pRelayUrl = p2pRelayUrl,
        p2pRelayToken = p2pRelayToken,
    )

@androidx.compose.runtime.Immutable
data class ChatSettingsUiState(
    val enableSmartChatActions: Boolean = true,
    val enableInChatSounds: Boolean = true,
    val enterToSend: Boolean = false,
    val p2pServerEnabled: Boolean = false,
    val p2pListenPort: Int = P2pConstants.DEFAULT_PORT,
    val p2pNetworkMode: String = P2pConstants.MODE_VPN_AND_LAN,
    val p2pChatRequireVpn: Boolean = false,
    val p2pChatRequireHealthCheck: Boolean = false,
    val p2pChatPreconditionIds: List<String> = emptyList(),
    val p2pChatMaxAutoRetries: Int = 5,
    val p2pChatRetryIntervalSeconds: Int = 15,
    val p2pChatQueueTimeoutMinutes: Int = 60,
    val p2pRelayEnabled: Boolean = false,
    val p2pRelayUrl: String = "",
    val p2pRelayToken: String = "",
    val p2pRelayCredentialId: String = "",
    val lockCredentialsWithBiometric: Boolean = false,
    val p2pLargeFileTransferMode: String = AppSettings.FILE_TRANSFER_MODE_P2P_FIRST,
    val p2pBlobCredentialId: String = "",
    val isBlobServerSupported: Boolean? = null,
    val p2pCallIceEnabled: Boolean = false,
    val p2pCallStunUrls: String = AppSettings.DEFAULT_P2P_CALL_STUN_URLS,
    val p2pCallTurnUrl: String = "",
    val p2pCallTurnUsername: String = "",
    val p2pCallTurnPassword: String = "",
    val p2pCallForceRelay: Boolean = false,
    val p2pCallWakeNodeId: String = "",
    val p2pCallTurnCredentialId: String = "",
    val p2pCallVideoQuality: String = AppSettings.CALL_VIDEO_QUALITY_HD,
    val p2pCallAudioQuality: String = AppSettings.CALL_AUDIO_QUALITY_STANDARD,
    val p2pCallAutoPipOnScreenShare: Boolean = false,
    val immichCredentialId: String = "",
    val immichAutoSaveImages: Boolean = false,
    val immichAutoSaveVideos: Boolean = false,
    val immichAutoSaveWifiOnly: Boolean = true,
    val longTermLocationIdleMode: String = AppSettings.LONG_TERM_IDLE_ON_DEMAND,
    val longTermLocationPeriodicMinutes: Int = 30,
    val longTermLocationMinDistanceMeters: Int = 200,
)

internal fun MainUiState.toChatSettingsUiState(): ChatSettingsUiState =
    ChatSettingsUiState(
        enableSmartChatActions = enableSmartChatActions,
        enableInChatSounds = enableInChatSounds,
        enterToSend = enterToSend,
        p2pServerEnabled = p2pServerEnabled,
        p2pListenPort = p2pListenPort,
        p2pNetworkMode = p2pNetworkMode,
        p2pChatRequireVpn = p2pChatRequireVpn,
        p2pChatRequireHealthCheck = p2pChatRequireHealthCheck,
        p2pChatPreconditionIds = p2pChatPreconditionIds,
        p2pChatMaxAutoRetries = p2pChatMaxAutoRetries,
        p2pChatRetryIntervalSeconds = p2pChatRetryIntervalSeconds,
        p2pChatQueueTimeoutMinutes = p2pChatQueueTimeoutMinutes,
        p2pRelayEnabled = p2pRelayEnabled,
        p2pRelayUrl = p2pRelayUrl,
        p2pRelayToken = p2pRelayToken,
        p2pRelayCredentialId = p2pRelayCredentialId,
        lockCredentialsWithBiometric = lockCredentialsWithBiometric,
        p2pLargeFileTransferMode = p2pLargeFileTransferMode,
        p2pBlobCredentialId = p2pBlobCredentialId,
        isBlobServerSupported = isBlobServerSupported,
        p2pCallIceEnabled = p2pCallIceEnabled,
        p2pCallStunUrls = p2pCallStunUrls,
        p2pCallTurnUrl = p2pCallTurnUrl,
        p2pCallTurnUsername = p2pCallTurnUsername,
        p2pCallTurnPassword = p2pCallTurnPassword,
        p2pCallForceRelay = p2pCallForceRelay,
        p2pCallWakeNodeId = p2pCallWakeNodeId,
        p2pCallTurnCredentialId = p2pCallTurnCredentialId,
        p2pCallVideoQuality = p2pCallVideoQuality,
        p2pCallAudioQuality = p2pCallAudioQuality,
        p2pCallAutoPipOnScreenShare = p2pCallAutoPipOnScreenShare,
        immichCredentialId = immichCredentialId,
        immichAutoSaveImages = immichAutoSaveImages,
        immichAutoSaveVideos = immichAutoSaveVideos,
        immichAutoSaveWifiOnly = immichAutoSaveWifiOnly,
        longTermLocationIdleMode = longTermLocationIdleMode,
        longTermLocationPeriodicMinutes = longTermLocationPeriodicMinutes,
        longTermLocationMinDistanceMeters = longTermLocationMinDistanceMeters,
    )

data class IncomingShareContent(
    val uris: List<android.net.Uri> = emptyList(),
    val text: String = "",
)

@Suppress("ktlint:standard:annotation", "LongParameterList")
@HiltViewModel
class MainViewModel @Inject constructor(
    application: Application,
    private val settingsRepo: SettingsRepository,
    private val db: AppDatabase,
    private val forwardingManager: ForwardingManager,
    val workflowRepository: WorkflowRepository,
    val credentialRepository: CredentialRepository,
    val preconditionRepository: PreconditionRepository,
    val chatRepository: ChatRepository,
    private val workflowInitializer: DefaultWorkflowInitializer,
    private val externalPluginRegistry: ExternalPluginRegistry,
    private val preconditionEvaluator: PreconditionEvaluator,
    private val workflowEngine: WorkflowEngine,
    private val workflowQueueManager: WorkflowQueueManager,
    val backupBridge: dev.zophop.feature.backup.BackupBridge,
    val backupService: dev.zophop.feature.backup.BackupService,
    private val p2pServiceManager: P2pServiceManager,
    val chatTransportBridge: ChatTransportBridge,
) : AndroidViewModel(application) {
    private constructor(
        application: Application,
        standalone: StandaloneDependencies,
    ) : this(
        application = application,
        settingsRepo = standalone.settingsRepo,
        db = standalone.db,
        forwardingManager = standalone.forwardingManager,
        workflowRepository = standalone.workflowRepository,
        credentialRepository = standalone.credentialRepository,
        preconditionRepository = standalone.preconditionRepository,
        chatRepository = standalone.chatRepository,
        workflowInitializer = standalone.workflowInitializer,
        externalPluginRegistry = standalone.externalPluginRegistry,
        preconditionEvaluator = standalone.preconditionEvaluator,
        workflowEngine = standalone.workflowEngine,
        workflowQueueManager = standalone.workflowQueueManager,
        backupBridge = standalone.backupBridge,
        backupService = standalone.backupService,
        p2pServiceManager = standalone.p2pServiceManager,
        chatTransportBridge = standalone.chatTransportBridge,
    )

    constructor(application: Application) : this(
        application = application,
        standalone = createStandaloneDependencies(application),
    )

    fun createChatsViewModel(): ChatsViewModel =
        ChatsViewModel(
            application = getApplication(),
            chatRepository = chatRepository,
            credentialRepository = credentialRepository,
            settingsRepo = settingsRepo,
            chatTransportBridge = chatTransportBridge,
        )

    val p2pServerStatus: StateFlow<P2pServerStatus> = p2pServiceManager.serverStatus
    val discoveredMdnsPeers: StateFlow<List<DiscoveredMdnsPeer>> = p2pServiceManager.discoveredMdnsPeers
    val mdnsDiscoveryState: StateFlow<P2pMdnsDiscoveryState> = p2pServiceManager.mdnsDiscoveryState
    val p2pPairingEvents: SharedFlow<P2pPeerConfig> = p2pServiceManager.pairingEvents

    private val _discoveredPlugins = MutableStateFlow<List<dev.zophop.domain.engine.plugin.ExternalPluginServiceInfo>>(emptyList())
    val discoveredPlugins: StateFlow<List<dev.zophop.domain.engine.plugin.ExternalPluginServiceInfo>> = _discoveredPlugins.asStateFlow()

    private val isPluginDiscoveryInFlight = java.util.concurrent.atomic.AtomicBoolean(false)

    @Volatile
    private var lastPluginDiscoveryNanos: Long = 0L

    init {
        discoverInstalledPlugins()
        observeAndReconcilePeerChatThreads()
    }

    private fun observeAndReconcilePeerChatThreads() {
        viewModelScope.launch(Dispatchers.IO + backgroundExceptionHandler) {
            kotlinx.coroutines.flow
                .combine(
                    credentialRepository.getAllCredentialsFlow(),
                    chatRepository.getChatThreadsFlow(),
                ) { creds, threads ->
                    val peers =
                        creds
                            .asSequence()
                            .filter { it.type.equals(CredentialType.P2P_PEER, ignoreCase = true) }
                            .map(P2pIdentityStore::credentialToPeer)
                            .filter { it.peerId.isNotBlank() }
                            .toList()
                    peers to threads.associate { it.chatId to it.chatTitle }
                }.distinctUntilChanged()
                .collect { (peers, existingTitles) ->
                    reconcilePeerChatThreads(
                        chatRepository = chatRepository,
                        peers = peers,
                        context = getApplication(),
                        existingThreadTitles = existingTitles,
                    )
                }
        }
    }

    fun discoverInstalledPlugins(force: Boolean = false) {
        val nowNanos = System.nanoTime()
        if (!force && lastPluginDiscoveryNanos > 0L && nowNanos - lastPluginDiscoveryNanos < PLUGIN_DISCOVERY_DEBOUNCE_NANOS) {
            return
        }
        if (!isPluginDiscoveryInFlight.compareAndSet(false, true)) return
        viewModelScope.launch(Dispatchers.IO + backgroundExceptionHandler) {
            try {
                val plugins = externalPluginRegistry.discoverPlugins()
                _discoveredPlugins.value = plugins
                lastPluginDiscoveryNanos = System.nanoTime()
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                Log.w("MainViewModel", "Failed to discover external plugins", e)
            } catch (e: IllegalStateException) {
                Log.w("MainViewModel", "Failed to discover external plugins", e)
            } finally {
                isPluginDiscoveryInFlight.set(false)
            }
        }
    }

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    val mainAppShellState: StateFlow<MainAppShellState> =
        _uiState
            .map { it.toMainAppShellState() }
            .distinctUntilChanged()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000L),
                initialValue = _uiState.value.toMainAppShellState(),
            )

    val settingsUiState: StateFlow<SettingsUiState> =
        _uiState
            .map { it.toSettingsUiState() }
            .distinctUntilChanged()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000L),
                initialValue = _uiState.value.toSettingsUiState(),
            )

    val chatSettingsUiState: StateFlow<ChatSettingsUiState> =
        _uiState
            .map { it.toChatSettingsUiState() }
            .distinctUntilChanged()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000L),
                initialValue = _uiState.value.toChatSettingsUiState(),
            )

    private val _activeExecutionState = MutableStateFlow<ActiveExecutionState?>(null)
    val activeExecutionState: StateFlow<ActiveExecutionState?> = _activeExecutionState.asStateFlow()

    private val _targetExecutingWorkflowId = MutableStateFlow<String?>(null)
    val targetExecutingWorkflowId: StateFlow<String?> = _targetExecutingWorkflowId.asStateFlow()

    private val _selectedChatToOpen = MutableStateFlow<Pair<String, String>?>(null)
    val selectedChatToOpen: StateFlow<Pair<String, String>?> = _selectedChatToOpen.asStateFlow()

    private val _pendingPairingUri = MutableStateFlow<String?>(null)
    val pendingPairingUri: StateFlow<String?> = _pendingPairingUri.asStateFlow()

    fun openPairingUri(uri: String) {
        val trimmed = uri.trim()
        if (trimmed.isNotBlank()) {
            _pendingPairingUri.value = trimmed
        }
    }

    fun clearPendingPairingUri() {
        _pendingPairingUri.value = null
    }

    data class MiniAppLaunchRequest(
        val appId: String,
        val openPeriodLog: Boolean = false,
    )

    private val _pendingMiniAppLaunch = MutableStateFlow<MiniAppLaunchRequest?>(null)
    val pendingMiniAppLaunch: StateFlow<MiniAppLaunchRequest?> = _pendingMiniAppLaunch.asStateFlow()

    fun openMiniApp(appId: String, openPeriodLog: Boolean = false) {
        val trimmed = appId.trim()
        if (trimmed.isNotBlank()) {
            _pendingMiniAppLaunch.value = MiniAppLaunchRequest(trimmed, openPeriodLog)
        }
    }

    fun clearPendingMiniAppLaunch() {
        _pendingMiniAppLaunch.value = null
    }

    private val _pendingIncomingShare = MutableStateFlow<IncomingShareContent?>(null)
    val pendingIncomingShare: StateFlow<IncomingShareContent?> = _pendingIncomingShare.asStateFlow()

    fun handleIncomingShare(uris: List<android.net.Uri>, text: String) {
        if (uris.isNotEmpty() || text.isNotBlank()) {
            _pendingIncomingShare.value = IncomingShareContent(uris, text)
        }
    }

    fun clearIncomingShare() {
        _pendingIncomingShare.value = null
    }

    fun clearTargetExecutingWorkflowId() {
        _targetExecutingWorkflowId.value = null
    }

    fun openChatThread(
        chatId: String,
        chatTitle: String,
    ) {
        if (chatId.isBlank()) return
        ChatNotificationHelper.cancelChatNotifications(
            context = getApplication(),
            identifiers = collectChatNotificationAliases(chatId, chatTitle),
            preserveActiveBubbles = true,
        )
        _selectedChatToOpen.value = chatId to chatTitle.ifBlank { chatId }
    }

    fun clearSelectedChatToOpen() {
        _selectedChatToOpen.value = null
    }

    fun navigateToExecutingWorkflow(workflowId: String) {
        val execution = ActiveExecutionTracker.getExecution(workflowId)
        if (execution != null) {
            _activeExecutionState.value = execution
            _targetExecutingWorkflowId.value = workflowId
        } else {
            openWorkflowLogsById(workflowId)
        }
    }

    val workflows: StateFlow<List<Workflow>?> =
        kotlinx.coroutines.flow
            .combine(
                workflowRepository.getAllWorkflowsFlow(),
                preconditionRepository.getAllPreconditionsFlow(),
            ) { workflowList, preconditionEntities ->
                val precMap = preconditionEntities.associateBy { it.id }
                workflowList.map { workflow ->
                    workflow.copy(
                        nodes =
                            workflow.nodes.map { node ->
                                if (node.preconditions.isEmpty()) {
                                    node
                                } else {
                                    node.copy(
                                        preconditions =
                                            node.preconditions.map { prec ->
                                                val latestEntity = precMap[prec.id]
                                                latestEntity?.toDomain() ?: prec
                                            },
                                    )
                                }
                            },
                    )
                }
            }.stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = null,
            )

    val credentials: StateFlow<List<Credential>?> =
        credentialRepository
            .getAllCredentialsFlow()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = null,
            )

    val preconditions: StateFlow<List<PreconditionEntity>?> =
        preconditionRepository
            .getAllPreconditionsFlow()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = null,
            )

    val queuedMessages: StateFlow<List<MessageEntity>> =
        db
            .messageDao()
            .getQueuedMessagesFlow()
            .map { list -> list.map { it.withDecryptedBody() } }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList(),
            )

    val queuedWorkflowLogs: StateFlow<List<WorkflowExecutionLogEntity>> =
        workflowRepository
            .getQueuedWorkflowLogsFlow()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList(),
            )

    private fun collectChatNotificationAliases(
        chatId: String,
        extraTitle: String = "",
    ): Set<String> {
        val normalizedId = ChatNotificationHelper.normalizeChatKey(chatId)
        val normalizedExtra = ChatNotificationHelper.normalizeChatKey(extraTitle)
        return buildSet {
            add(chatId)
            if (extraTitle.isNotBlank()) add(extraTitle)
            credentials.value
                .orEmpty()
                .asSequence()
                .filter { it.type.equals(CredentialType.P2P_PEER, ignoreCase = true) }
                .map(P2pIdentityStore::credentialToPeer)
                .filter { peer ->
                    val peerKeys =
                        listOf(peer.name, peer.deviceName, peer.peerId)
                            .filter { it.isNotBlank() }
                            .map(ChatNotificationHelper::normalizeChatKey)
                    normalizedId in peerKeys || (normalizedExtra.isNotBlank() && normalizedExtra in peerKeys)
                }.forEach { peer ->
                    if (peer.name.isNotBlank()) add(peer.name)
                    if (peer.deviceName.isNotBlank()) add(peer.deviceName)
                    if (peer.peerId.isNotBlank()) add(peer.peerId)
                }
        }
    }

    fun updatePeerDeliveryPolicy(
        peerId: String,
        requireVpnOverride: Boolean?,
        requireHealthCheckOverride: Boolean?,
        preconditionIds: List<String>,
        maxAutoRetriesOverride: Int?,
    ) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                chatTransportBridge.updatePeerDeliveryPolicy(
                    peerId = peerId,
                    requireVpnOverride = requireVpnOverride,
                    requireHealthCheckOverride = requireHealthCheckOverride,
                    preconditionIds = preconditionIds,
                    maxAutoRetriesOverride = maxAutoRetriesOverride,
                )
            }
        }
    }

    fun resumePendingQueue() {
        persistentMutationScope.launch {
            workflowQueueManager.processQueuedWorkflows()
        }
    }

    fun processQueueNow() {
        persistentMutationScope.launch {
            forwardingManager.processPendingQueue()
            workflowQueueManager.processQueuedWorkflows(ignoreBackoff = true)
        }
    }

    fun retryQueuedWorkflow(log: WorkflowExecutionLogEntity) {
        persistentMutationScope.launch {
            if (ExecutionJobRegistry.cancelExecutionJob(log.id, fallbackWorkflowId = log.workflowId)) {
                kotlinx.coroutines.delay(150.milliseconds)
            }
            val workflow = workflowRepository.getWorkflowById(log.workflowId) ?: return@launch
            val steps =
                try {
                    log.logs.toNodeExecutionSteps()
                } catch (_: Exception) {
                    null
                }
            val contextStore = dev.zophop.worker.PendingExecutionContextStore(getApplication())
            val savedDeadlineMs = contextStore.getRecord(log.id)?.queueDeadlineMs
            val timeoutMinutes = WorkflowQueueManager.resolveEffectiveQueueTimeoutMinutes(workflow, log, steps)
            val deadlineMs =
                WorkflowQueueManager.resolveQueueDeadlineMs(
                    log = log,
                    steps = steps,
                    timeoutMinutes = timeoutMinutes,
                    savedDeadlineMs = savedDeadlineMs,
                )
            if (System.currentTimeMillis() >= deadlineMs) {
                WorkflowQueueManager.expireTimedOutQueuedLogs(
                    workflowRepository = workflowRepository,
                    context = getApplication(),
                    contextStore = contextStore,
                )
                return@launch
            }
            val failedNodeId = WorkflowQueueManager.resolveRetryStartNodeId(workflow, steps)
            retryWorkflowFromFailedNode(
                workflow = workflow,
                failedNodeId = failedNodeId,
                originalLogId = null,
                onProgressUpdate = {},
                onResult = {},
                requeueDeadlineMs = deadlineMs,
                existingQueuedLog = log,
            )
        }
    }

    fun cancelQueuedWorkflowExecution(logId: String) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                val app = getApplication<Application>()
                val contextStore = dev.zophop.worker.PendingExecutionContextStore(app)
                val log = workflowRepository.getExecutionLogById(logId)
                if (log != null) {
                    val jobCancelled =
                        ExecutionJobRegistry.cancelExecutionJob(logId, fallbackWorkflowId = log.workflowId)
                    val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    nm?.cancel("${log.workflowId}:$logId".hashCode())
                    if (!ExecutionJobRegistry.isJobRunning(log.workflowId)) {
                        nm?.cancel(log.workflowId.hashCode())
                    }
                    if (jobCancelled) {
                        kotlinx.coroutines.delay(150.milliseconds)
                    }
                    val latestLog = workflowRepository.getExecutionLogById(logId) ?: log
                    if (latestLog.status == "QUEUED" || latestLog.status == "RUNNING") {
                        val cancelReason =
                            if (latestLog.status == "QUEUED") {
                                "Execution cancelled from queue by user"
                            } else {
                                "Execution cancelled by user"
                            }
                        WorkflowQueueManager.cancelPendingLogById(
                            workflowRepository = workflowRepository,
                            executionId = logId,
                            reason = cancelReason,
                        )
                    }
                    val currentActive = _activeExecutionState.value
                    val shouldClearActive =
                        !jobCancelled && !ExecutionJobRegistry.isJobRunning(log.workflowId)
                    if (shouldClearActive && currentActive?.workflowId == log.workflowId && currentActive.isExecuting) {
                        ActiveExecutionTracker.removeExecution(log.workflowId)
                        _activeExecutionState.value = null
                    }
                } else {
                    workflowRepository.deleteExecutionLogById(logId)
                    contextStore.remove(logId)
                }
            }
        }
    }

    fun deleteQueuedMessage(id: String) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                db.messageDao().deleteMessage(id)
            }
        }
    }

    init {
        loadSettings()
        checkPermissionsAndStatus()
        persistentMutationScope.launch {
            workflowInitializer.checkAndInitialize()
            workflowQueueManager.processQueuedWorkflows()
            p2pServiceManager.syncPendingChatMessages()
        }
        viewModelScope.launch(backgroundExceptionHandler) {
            ActiveExecutionTracker.executions.collect { executions ->
                val active = executions.values.firstOrNull { it.isExecuting }
                if (active != null) {
                    _activeExecutionState.value = active
                } else {
                    val currentId = _activeExecutionState.value?.workflowId
                    if (currentId != null && executions.containsKey(currentId)) {
                        _activeExecutionState.value = executions[currentId]
                    }
                }
            }
        }
        viewModelScope.launch(backgroundExceptionHandler) {
            p2pServiceManager.p2pAutoEnabledEvents.collect { enabled ->
                _uiState.update { it.copy(p2pServerEnabled = enabled) }
            }
        }
    }

    fun loadSettings() {
        val s = settingsRepo.getSettings()
        _uiState.value =
            _uiState.value.copy(
                nodes = s.nodes,
                allowlist = s.allowlist,
                keywordRegex = s.keywordRegex,
                senderRegex = s.senderRegex,
                bodyParseRegex = s.bodyParseRegex,
                customMessageTemplate = s.customMessageTemplate,
                expiryMinutes = s.expiryMinutes.toString(),
                isEnabled = s.isEnabled,
                allowInsecureHttp = s.allowInsecureHttp,
                forwardNotifications = s.forwardNotifications,
                showWorkflowNotifications = s.showWorkflowNotifications,
                maxParallelExecutions = s.maxParallelExecutions,
                maxExecutionQueueSize = s.maxExecutionQueueSize,
                autoClearEnabled = s.autoClearEnabled,
                autoClearMinutes = s.autoClearMinutes.toString(),
                lockCredentialsWithBiometric = s.lockCredentialsWithBiometric,
                dismissedBiometricBanner = s.dismissedBiometricBanner,
                themeMode = AppThemeMode.fromId(s.themeMode).id,
                themePalette = AppThemePalette.fromId(s.themePalette).id,
                timeFormat = AppTimeFormat.fromId(s.timeFormat).id,
                p2pServerEnabled = s.p2pServerEnabled,
                p2pListenPort = s.p2pListenPort,
                p2pNetworkMode = s.p2pNetworkMode,
                enableSmartChatActions = s.enableSmartChatActions,
                enableInChatSounds = s.enableInChatSounds,
                enterToSend = s.enterToSend,
                p2pChatRequireVpn = s.p2pChatRequireVpn,
                p2pChatRequireHealthCheck = s.p2pChatRequireHealthCheck,
                p2pChatPreconditionIds = s.p2pChatPreconditionIds,
                p2pChatMaxAutoRetries = s.p2pChatMaxAutoRetries,
                p2pChatRetryIntervalSeconds = s.p2pChatRetryIntervalSeconds,
                p2pChatQueueTimeoutMinutes = s.p2pChatQueueTimeoutMinutes,
                p2pCallIceEnabled = s.p2pCallIceEnabled,
                p2pCallStunUrls = s.p2pCallStunUrls,
                p2pCallTurnUrl = s.p2pCallTurnUrl,
                p2pCallTurnUsername = s.p2pCallTurnUsername,
                p2pCallTurnPassword = s.p2pCallTurnPassword,
                p2pCallForceRelay = s.p2pCallForceRelay,
                p2pCallWakeNodeId = s.p2pCallWakeNodeId,
                p2pCallTurnCredentialId = s.p2pCallTurnCredentialId,
                p2pCallVideoQuality = s.p2pCallVideoQuality,
                p2pCallAudioQuality = s.p2pCallAudioQuality,
                p2pCallAutoPipOnScreenShare = s.p2pCallAutoPipOnScreenShare,
                immichCredentialId = s.immichCredentialId,
                immichAutoSaveImages = s.immichAutoSaveImages,
                immichAutoSaveVideos = s.immichAutoSaveVideos,
                immichAutoSaveWifiOnly = s.immichAutoSaveWifiOnly,
                p2pRelayEnabled = s.p2pRelayEnabled,
                p2pRelayUrl = s.p2pRelayUrl,
                p2pRelayToken = s.p2pRelayToken,
                p2pRelayCredentialId = s.p2pRelayCredentialId,
                p2pBlobCredentialId = s.p2pBlobCredentialId,
                p2pLargeFileTransferMode = s.p2pLargeFileTransferMode,
                mapLibreStyleCredentialId = s.mapLibreStyleCredentialId,
                mapLibreStyleUrl = s.mapLibreStyleUrl,
                longTermLocationIdleMode = s.longTermLocationIdleMode,
                longTermLocationPeriodicMinutes = s.longTermLocationPeriodicMinutes,
                longTermLocationMinDistanceMeters = s.longTermLocationMinDistanceMeters,
                isRegexValid = SmsFilter.isValidRegex(s.keywordRegex),
                isUrlValid = true,
                isBatteryOptimized = checkBatteryOptimizedInternal(),
                hasNotificationListenerPermission = checkNotificationListenerPermissionInternal(),
            )
    }

    fun addNode(node: DeliveryNode) {
        val updated = _uiState.value.nodes + node
        _uiState.value = _uiState.value.copy(nodes = updated)
        saveCurrentSettings()
    }

    fun updateNode(node: DeliveryNode) {
        val updated = _uiState.value.nodes.map { if (it.id == node.id) node else it }
        _uiState.value = _uiState.value.copy(nodes = updated)
        saveCurrentSettings()
    }

    fun deleteNode(nodeId: String) {
        val updated = _uiState.value.nodes.filterNot { it.id == nodeId }
        _uiState.value = _uiState.value.copy(nodes = updated)
        saveCurrentSettings()
    }

    fun openWorkflowLogsById(
        workflowId: String,
        initialTab: Int? = null,
    ) {
        viewModelScope.launch(Dispatchers.IO + backgroundExceptionHandler) {
            val wf = workflowRepository.getWorkflowById(workflowId)
            if (wf != null) {
                val resolvedTab =
                    initialTab
                        ?: if (workflowRepository.getQueuedWorkflowLogs().any { it.workflowId == workflowId }) {
                            1
                        } else {
                            0
                        }
                _uiState.update {
                    it.copy(
                        selectedWorkflowForLogs = wf,
                        selectedWorkflowLogsInitialTab = resolvedTab,
                    )
                }
            }
        }
    }

    fun clearSelectedWorkflowForLogs() {
        _uiState.value =
            _uiState.value.copy(
                selectedWorkflowForLogs = null,
                selectedWorkflowLogsInitialTab = 0,
            )
    }

    fun updateKeywordRegex(regex: String) {
        val isValid = SmsFilter.isValidRegex(regex)
        _uiState.value =
            _uiState.value.copy(
                keywordRegex = regex,
                isRegexValid = isValid,
            )
        if (isValid) {
            saveCurrentSettings()
        }
    }

    fun updateExpiryMinutes(expiry: String) {
        _uiState.value = _uiState.value.copy(expiryMinutes = expiry)
        saveCurrentSettings()
    }

    fun updateAutoClearMinutes(minutes: String) {
        _uiState.value = _uiState.value.copy(autoClearMinutes = minutes)
        saveCurrentSettings()
    }

    fun toggleAllowInsecureHttp(allow: Boolean) {
        _uiState.value = _uiState.value.copy(allowInsecureHttp = allow)
        saveCurrentSettings()
    }

    fun toggleForwardNotifications(enable: Boolean) {
        _uiState.value =
            _uiState.value.copy(
                forwardNotifications = enable,
                hasNotificationListenerPermission = checkNotificationListenerPermissionInternal(),
            )
        saveCurrentSettings()
    }

    fun toggleShowWorkflowNotifications(enable: Boolean) {
        _uiState.value = _uiState.value.copy(showWorkflowNotifications = enable)
        saveCurrentSettings()
    }

    fun toggleLockCredentialsWithBiometric(enable: Boolean) {
        _uiState.value = _uiState.value.copy(lockCredentialsWithBiometric = enable)
        saveCurrentSettings()
    }

    fun toggleP2pServerEnabled(enabled: Boolean) {
        p2pServiceManager.markP2pExplicitlyDisabled(!enabled)
        _uiState.value = _uiState.value.copy(p2pServerEnabled = enabled)
        saveCurrentSettings()
        syncP2pListenerAndService()
    }

    fun toggleSmartChatActions(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(enableSmartChatActions = enabled)
        saveCurrentSettings()
    }

    fun toggleInChatSounds(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(enableInChatSounds = enabled)
        saveCurrentSettings()
    }

    fun toggleEnterToSend(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(enterToSend = enabled)
        saveCurrentSettings()
    }

    fun updateP2pListenPort(port: Int) {
        val validPort = port.coerceIn(P2pConstants.MIN_PORT, P2pConstants.MAX_PORT)
        _uiState.value = _uiState.value.copy(p2pListenPort = validPort)
        saveCurrentSettings()
        syncP2pListenerAndService(forceRestart = true)
    }

    fun updateP2pNetworkMode(mode: String) {
        val normalized =
            if (mode.equals(P2pConstants.MODE_VPN_ONLY, ignoreCase = true)) {
                P2pConstants.MODE_VPN_ONLY
            } else {
                P2pConstants.MODE_VPN_AND_LAN
            }
        _uiState.value = _uiState.value.copy(p2pNetworkMode = normalized)
        saveCurrentSettings()
        syncP2pListenerAndService(forceRestart = true)
    }

    fun updateP2pChatRequireVpn(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(p2pChatRequireVpn = enabled)
        saveCurrentSettings()
        triggerQueuedP2pSync()
    }

    fun updateP2pChatRequireHealthCheck(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(p2pChatRequireHealthCheck = enabled)
        saveCurrentSettings()
        triggerQueuedP2pSync()
    }

    fun updateP2pChatPreconditionIds(ids: List<String>) {
        _uiState.value =
            _uiState.value.copy(
                p2pChatPreconditionIds = ids.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            )
        saveCurrentSettings()
        triggerQueuedP2pSync()
    }

    fun updateP2pChatRetryConfig(
        maxAutoRetries: Int,
        retryIntervalSeconds: Int,
        queueTimeoutMinutes: Int,
    ) {
        _uiState.value =
            _uiState.value.copy(
                p2pChatMaxAutoRetries = maxAutoRetries.coerceIn(0, 25),
                p2pChatRetryIntervalSeconds = retryIntervalSeconds.coerceIn(5, 3600),
                p2pChatQueueTimeoutMinutes = queueTimeoutMinutes.coerceIn(1, 10080),
            )
        saveCurrentSettings()
    }

    fun updateP2pCallIceEnabled(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(p2pCallIceEnabled = enabled)
        saveCurrentSettings()
        notifyCompanionConfigChanged()
    }

    fun updateP2pCallIceServers(
        stunUrls: String,
        turnUrl: String,
        turnUsername: String,
        turnPassword: String,
        forceRelay: Boolean,
    ) {
        _uiState.value =
            _uiState.value.copy(
                p2pCallStunUrls = stunUrls.trim(),
                p2pCallTurnUrl = turnUrl.trim(),
                p2pCallTurnUsername = turnUsername.trim(),
                p2pCallTurnPassword = turnPassword,
                p2pCallForceRelay = forceRelay && turnUrl.isNotBlank(),
            )
        saveCurrentSettings()
        notifyCompanionConfigChanged()
    }

    fun updateP2pCallWakeNodeId(nodeId: String) {
        _uiState.value = _uiState.value.copy(p2pCallWakeNodeId = nodeId.trim())
        saveCurrentSettings()
    }

    fun updateP2pCallTurnCredentialId(credentialId: String) {
        _uiState.value = _uiState.value.copy(p2pCallTurnCredentialId = credentialId.trim())
        saveCurrentSettings()
        notifyCompanionConfigChanged()
    }

    fun updateImmichSettings(
        credentialId: String? = null,
        autoSaveImages: Boolean? = null,
        autoSaveVideos: Boolean? = null,
        wifiOnly: Boolean? = null,
    ) {
        val current = _uiState.value
        _uiState.value =
            current.copy(
                immichCredentialId = credentialId?.trim() ?: current.immichCredentialId,
                immichAutoSaveImages = autoSaveImages ?: current.immichAutoSaveImages,
                immichAutoSaveVideos = autoSaveVideos ?: current.immichAutoSaveVideos,
                immichAutoSaveWifiOnly = wifiOnly ?: current.immichAutoSaveWifiOnly,
            )
        saveCurrentSettings()
        notifyCompanionConfigChanged()
    }

    fun updateP2pCallQuality(
        videoQuality: String? = null,
        audioQuality: String? = null,
    ) {
        val current = _uiState.value
        _uiState.value =
            current.copy(
                p2pCallVideoQuality = videoQuality ?: current.p2pCallVideoQuality,
                p2pCallAudioQuality = audioQuality ?: current.p2pCallAudioQuality,
            )
        saveCurrentSettings()
    }

    fun updateP2pCallAutoPipOnScreenShare(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(p2pCallAutoPipOnScreenShare = enabled)
        saveCurrentSettings()
    }

    fun updateP2pRelayEnabled(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(p2pRelayEnabled = enabled)
        saveCurrentSettings()
        syncP2pListenerAndService()
        notifyCompanionConfigChanged()
    }

    fun updateP2pRelayCredentialId(credentialId: String) {
        _uiState.value = _uiState.value.copy(p2pRelayCredentialId = credentialId.trim())
        saveCurrentSettings()
        syncP2pListenerAndService()
        notifyCompanionConfigChanged()
    }

    fun updateP2pBlobCredentialId(credentialId: String) {
        _uiState.value = _uiState.value.copy(p2pBlobCredentialId = credentialId.trim())
        saveCurrentSettings()
        refreshBlobServerCapability(forceRefresh = true)
        notifyCompanionConfigChanged()
    }

    fun updateP2pLargeFileTransferMode(mode: String) {
        val normalized =
            when (mode) {
                AppSettings.FILE_TRANSFER_MODE_SERVER_FIRST -> AppSettings.FILE_TRANSFER_MODE_SERVER_FIRST
                AppSettings.FILE_TRANSFER_MODE_P2P_ONLY -> AppSettings.FILE_TRANSFER_MODE_P2P_ONLY
                else -> AppSettings.FILE_TRANSFER_MODE_P2P_FIRST
            }
        _uiState.value = _uiState.value.copy(p2pLargeFileTransferMode = normalized)
        saveCurrentSettings()
    }

    fun refreshBlobServerCapability(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            val allCreds = credentialRepository.getAllCredentials()
            val selectedId = _uiState.value.p2pBlobCredentialId.trim()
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
            val serverUrl =
                (selectedCred ?: allCreds.firstOrNull {
                    it.type == CredentialType.BLOB_AUTH &&
                        !it.dataMap["serverUrl"].isNullOrBlank()
                })?.dataMap?.get("serverUrl")?.trim().orEmpty()
            if (serverUrl.isBlank()) {
                _uiState.value = _uiState.value.copy(isBlobServerSupported = false)
                return@launch
            }
            _uiState.value = _uiState.value.copy(isBlobServerSupported = null)
            val supported =
                dev.zophop.worker.blob.BlobServerCapabilities.isBlobSupported(
                    credentialRepository = credentialRepository,
                    rawServerUrl = serverUrl,
                    forceRefresh = forceRefresh,
                )
            _uiState.value = _uiState.value.copy(isBlobServerSupported = supported)
        }
    }

    fun updateP2pRelayConfig(
        relayUrl: String,
        relayToken: String,
    ) {
        _uiState.value =
            _uiState.value.copy(
                p2pRelayUrl = relayUrl.trim(),
                p2pRelayToken = relayToken.trim(),
            )
        saveCurrentSettings()
        syncP2pListenerAndService()
        notifyCompanionConfigChanged()
    }

    fun updateMapLibreStyleCredentialId(credentialId: String) {
        _uiState.value = _uiState.value.copy(mapLibreStyleCredentialId = credentialId.trim())
        saveCurrentSettings()
        notifyCompanionConfigChanged()
    }

    fun updateMapLibreStyleUrl(styleUrl: String) {
        _uiState.value = _uiState.value.copy(mapLibreStyleUrl = styleUrl.trim())
        saveCurrentSettings()
        notifyCompanionConfigChanged()
    }

    fun updateLongTermLocationConfig(
        idleMode: String,
        periodicMinutes: Int,
        minDistanceMeters: Int,
    ) {
        _uiState.value =
            _uiState.value.copy(
                longTermLocationIdleMode = idleMode,
                longTermLocationPeriodicMinutes = periodicMinutes.coerceIn(15, 120),
                longTermLocationMinDistanceMeters = minDistanceMeters.coerceIn(50, 2000),
            )
        saveCurrentSettings()
    }

    fun triggerQueuedP2pSync() {
        persistentMutationScope.launch {
            p2pServiceManager.syncPendingChatMessages(ignoreBackoff = true)
        }
    }

    fun syncP2pListenerAndService(forceRestart: Boolean = false) {
        persistentMutationScope.launch {
            val context = getApplication<Application>()
            val shouldRun = p2pServiceManager.shouldRunForegroundService()
            if (shouldRun) {
                SmsForwarderService.startService(context)
                p2pServiceManager.syncListenerState(forceRestart = forceRestart)
            } else {
                p2pServiceManager.syncListenerState(forceRestart = false)
                SmsForwarderService.stopService(context)
            }
        }
    }

    fun refreshLocalP2pEndpoints() {
        viewModelScope.launch(Dispatchers.IO + backgroundExceptionHandler) {
            p2pServiceManager.refreshLocalEndpoints()
        }
    }

    suspend fun createP2pPairingSession(customVpnEndpointOverride: String = ""): ActivePairingSession =
        p2pServiceManager.createPairingSession(customVpnEndpointOverride = customVpnEndpointOverride)

    fun closeP2pPairingSession(expectedToken: String? = null) {
        p2pServiceManager.closePairingSession(expectedToken)
    }

    fun startP2pMdnsDiscovery(
        forceRestart: Boolean = false,
        clearExistingPeers: Boolean = false,
    ) {
        p2pServiceManager.startMdnsDiscovery(
            forceRestart = forceRestart,
            clearExistingPeers = clearExistingPeers,
        )
    }

    suspend fun retryP2pListener(): P2pServerStatus {
        p2pServiceManager.syncListenerState(forceRestart = true)
        return p2pServiceManager.serverStatus.value
    }

    fun switchToFreeP2pPort(suggestedPort: Int? = null) {
        val currentPort = _uiState.value.p2pListenPort
        val targetPort = suggestedPort ?: p2pServiceManager.findAvailableP2pPort(currentPort) ?: return
        updateP2pListenPort(targetPort)
    }

    fun stopP2pMdnsDiscovery() {
        p2pServiceManager.stopMdnsDiscovery()
    }

    suspend fun completeP2pQrScanPairing(
        rawQrText: String,
        targetCredentialId: String? = null,
        customAlias: String = "",
        allowOfflineSave: Boolean = false,
    ): Result<P2pPeerConfig> =
        p2pServiceManager.completeQrScanPairing(
            rawQrText = rawQrText,
            targetCredentialId = targetCredentialId,
            customAlias = customAlias,
            allowOfflineSave = allowOfflineSave,
        )

    suspend fun completeP2pMdnsPinPairing(
        discoveredPeer: DiscoveredMdnsPeer,
        shortPinCode: String,
        targetCredentialId: String? = null,
        customAlias: String = "",
    ): Result<P2pPeerConfig> =
        p2pServiceManager.completeMdnsPinPairing(
            discoveredPeer = discoveredPeer,
            shortPinCode = shortPinCode,
            targetCredentialId = targetCredentialId,
            customAlias = customAlias,
        )

    suspend fun refreshP2pPeerFromMdns(discoveredPeer: DiscoveredMdnsPeer): Result<P2pPeerConfig> =
        p2pServiceManager.refreshPeerFromMdns(discoveredPeer)

    suspend fun pingP2pPeer(peer: P2pPeerConfig): Result<Pair<P2pHealthResponse, Long>> =
        p2pServiceManager.pingPeer(peer)

    fun createP2pPingClient(peer: P2pPeerConfig): okhttp3.OkHttpClient =
        p2pServiceManager.createPingClient(peer)

    suspend fun pingP2pPeerPacket(
        peer: P2pPeerConfig,
        sequence: Int,
        existingClient: okhttp3.OkHttpClient? = null,
    ): dev.zophop.plugin.p2p.P2pPingPacketResult =
        p2pServiceManager.pingPeerPacket(peer, sequence, existingClient)

    suspend fun sendP2pHello(peer: P2pPeerConfig): Result<P2pPeerConfig> =
        p2pServiceManager.sendPeerHello(peer)

    suspend fun rotateP2pPeerSecret(peer: P2pPeerConfig): Result<P2pPeerConfig> =
        p2pServiceManager.rotatePeerSecret(peer)

    suspend fun rotateLocalP2pIdentity(): Pair<P2pIdentity, Int> =
        p2pServiceManager.rotateLocalIdentityAndNotifyPeers()

    fun dismissBiometricBanner() {
        _uiState.value = _uiState.value.copy(dismissedBiometricBanner = true)
        saveCurrentSettings()
    }

    fun updateThemeMode(mode: String) {
        val normalized = AppThemeMode.fromId(mode).id
        _uiState.value = _uiState.value.copy(themeMode = normalized)
        saveCurrentSettings()
    }

    fun updateThemePalette(palette: String) {
        val normalized = AppThemePalette.fromId(palette).id
        _uiState.value = _uiState.value.copy(themePalette = normalized)
        saveCurrentSettings()
    }

    fun updateTimeFormat(format: String) {
        val normalized = AppTimeFormat.fromId(format).id
        _uiState.value = _uiState.value.copy(timeFormat = normalized)
        saveCurrentSettings()
    }

    fun updateMaxParallelExecutions(count: Int) {
        _uiState.value = _uiState.value.copy(maxParallelExecutions = count.coerceIn(1, 10))
        saveCurrentSettings()
    }

    fun updateMaxExecutionQueueSize(size: Int) {
        _uiState.value = _uiState.value.copy(maxExecutionQueueSize = size.coerceIn(5, 100))
        saveCurrentSettings()
    }

    fun toggleMasterSwitch(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(isEnabled = enabled)
        saveCurrentSettings()
        syncP2pListenerAndService()
    }

    fun retryMessage(
        messageId: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        viewModelScope.launch(backgroundExceptionHandler) {
            _uiState.value = _uiState.value.copy(retryingMessageId = messageId)
            val result =
                try {
                    forwardingManager.retryMessage(messageId)
                } catch (e: android.database.SQLException) {
                    Result.failure(e)
                } catch (e: java.io.IOException) {
                    Result.failure(e)
                } catch (e: IllegalStateException) {
                    Result.failure(e)
                } catch (e: IllegalArgumentException) {
                    Result.failure(e)
                }
            _uiState.value = _uiState.value.copy(retryingMessageId = null)
            if (result.isSuccess) {
                onResult(true, "Message retried successfully!")
            } else {
                onResult(false, result.exceptionOrNull()?.message ?: "Retry failed")
            }
        }
    }

    fun clearAllEvents() {
        viewModelScope.launch(backgroundExceptionHandler) {
            forwardingManager.clearAllEvents()
        }
    }

    fun saveWorkflow(workflow: Workflow) {
        workflowInitializer.markInitialized()
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                workflowRepository.saveWorkflow(workflow)
            }
            syncP2pListenerAndService()
        }
    }

    fun setWorkflowEnabled(
        id: String,
        enabled: Boolean,
    ) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                val workflow = workflowRepository.getWorkflowById(id)
                if (workflow != null && enabled) {
                    val hasNotifTrigger = workflow.nodes.any { it.type == NodeType.NOTIFICATION_TRIGGER }
                    val hasNotifPerm = checkNotificationListenerPermissionInternal()
                    if (hasNotifTrigger && !hasNotifPerm) {
                        workflowRepository.setWorkflowEnabled(id, false)
                        return@withContext
                    }
                }
                workflowRepository.setWorkflowEnabled(id, enabled)
            }
            syncP2pListenerAndService()
        }
    }

    fun deleteWorkflow(id: String) {
        workflowInitializer.markInitialized()
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                workflowRepository.deleteWorkflow(id)
                dev.zophop.worker.PendingExecutionContextStore(getApplication()).removeForWorkflow(id)
            }
            syncP2pListenerAndService()
        }
    }

    fun getLogsForWorkflow(workflowId: String): Flow<List<WorkflowExecutionLogEntity>> =
        workflowRepository.getLogsForWorkflowFlow(workflowId)

    fun clearLogsForWorkflow(workflowId: String) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                workflowRepository.clearLogsForWorkflow(workflowId)
                val queuedIds =
                    workflowRepository
                        .getQueuedWorkflowLogs()
                        .filter { it.workflowId == workflowId }
                        .map { it.id }
                        .toSet()
                dev.zophop.worker.PendingExecutionContextStore(getApplication())
                    .removeNonQueuedForWorkflow(workflowId, queuedIds)
            }
        }
    }

    fun deleteExecutionLog(logId: String) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                dev.zophop.worker.PendingExecutionContextStore(getApplication()).remove(logId)
                workflowRepository.deleteExecutionLogById(logId)
            }
        }
    }

    fun cancelWorkflowExecution(workflowId: String) {
        val activeExecutionIds = ExecutionJobRegistry.getActiveExecutionIds(workflowId)
        val jobCancelled = ExecutionJobRegistry.cancelJob(workflowId)
        val app = getApplication<Application>()
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(workflowId.hashCode())
        activeExecutionIds.forEach { execId ->
            nm?.cancel("$workflowId:$execId".hashCode())
        }
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                if (jobCancelled) {
                    kotlinx.coroutines.delay(150.milliseconds)
                } else {
                    val currentActive = _activeExecutionState.value
                    if (currentActive?.workflowId == workflowId && currentActive.isExecuting) {
                        ActiveExecutionTracker.removeExecution(workflowId)
                        _activeExecutionState.value = null
                    }
                }
                WorkflowQueueManager.cancelPendingLogsForWorkflow(
                    workflowRepository = workflowRepository,
                    workflowId = workflowId,
                    reason = "Execution cancelled by user",
                )
            }
        }
    }

    fun clearActiveExecutionState() {
        val currentWfId = _activeExecutionState.value?.workflowId
        if (currentWfId != null) {
            ActiveExecutionTracker.removeExecution(currentWfId)
        }
        _activeExecutionState.value = null
    }

    fun saveCredential(credential: Credential) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                val previous = credentialRepository.getCredentialById(credential.id)
                credentialRepository.saveCredential(credential)
                if (credential.type.equals(CredentialType.P2P_PEER, ignoreCase = true)) {
                    syncRenamedPeerChatThread(previous = previous, updated = credential)
                } else if (isCompanionSyncedCredentialType(credential.type)) {
                    notifyCompanionConfigChanged()
                }
            }
        }
    }

    private fun isCompanionSyncedCredentialType(type: String): Boolean =
        type.equals(CredentialType.IMMICH_AUTH, ignoreCase = true) ||
            type.equals(CredentialType.RELAY_AUTH, ignoreCase = true) ||
            type.equals(CredentialType.BLOB_AUTH, ignoreCase = true)

    private fun notifyCompanionConfigChanged() {
        (getApplication<Application>() as? ZopHopApplication)?.notifyCompanionConfigChanged()
    }

    private suspend fun syncRenamedPeerChatThread(
        previous: Credential?,
        updated: Credential,
    ) {
        val updatedPeer = P2pIdentityStore.credentialToPeer(updated)
        if (updatedPeer.peerId.isBlank()) return
        val newDisplayName =
            updatedPeer.deviceName
                .ifBlank { updatedPeer.name }
                .ifBlank { "Peer ${updatedPeer.peerId.take(6)}" }
        val newChatId = "p2p:${updatedPeer.peerId.trim()}"
        val previousChatId =
            previous?.let { prevCred ->
                val prevPeer = P2pIdentityStore.credentialToPeer(prevCred)
                val prevDisplayName = prevPeer.deviceName.ifBlank { prevPeer.name }
                prevDisplayName.takeIf { it.isNotBlank() }?.let(ChatNotificationHelper::normalizeChatKey)
            }
        val peerAliasIds =
            listOf(updatedPeer.name, updatedPeer.deviceName, updatedPeer.peerId)
                .filter { it.isNotBlank() }
                .map(ChatNotificationHelper::normalizeChatKey)
        val dbPeerChatIds = chatRepository.getDistinctChatIdsForPeer(updatedPeer.peerId)
        val oldChatIds =
            (listOfNotNull(previousChatId) + peerAliasIds + dbPeerChatIds)
                .filter { it.isNotBlank() && it != newChatId }
                .distinct()

        val activePeerIds = P2pIdentityStore.getAllPeers(credentialRepository).map { it.peerId }
        val prevDeviceName = previous?.let { P2pIdentityStore.credentialToPeer(it).deviceName }.orEmpty()
        if (oldChatIds.isNotEmpty() || updatedPeer.deviceName != prevDeviceName) {
            chatRepository.renamePeerChatThread(
                peerId = updatedPeer.peerId,
                oldChatIds = oldChatIds,
                newChatId = newChatId,
                newChatTitle = newDisplayName,
                activePeerIds = activePeerIds,
            )
        }

        if (oldChatIds.isNotEmpty()) {
            ChatNotificationHelper.cancelChatNotifications(
                getApplication(),
                oldChatIds + listOfNotNull(previous?.name),
            )
            oldChatIds.forEach { oldId ->
                ChatNotificationHelper.removeConversationShortcut(getApplication(), oldId)
            }
        }
        ChatNotificationHelper.publishConversationShortcut(
            getApplication(),
            newChatId,
            newDisplayName,
            updatedPeer.peerId,
        )
    }

    fun deleteCredential(
        id: String,
        deletePeerChatHistory: Boolean = false,
    ) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                val existing = credentialRepository.getCredentialById(id)
                credentialRepository.deleteCredential(id)
                if (existing != null && existing.type.equals(CredentialType.P2P_PEER, ignoreCase = true)) {
                    val peer = P2pIdentityStore.credentialToPeer(existing)
                    if (peer.peerId.isNotBlank()) {
                        p2pServiceManager.notifyCompanionPeerRemoved(peer.peerId)
                        if (deletePeerChatHistory) {
                            val peerChatIds = chatRepository.getDistinctChatIdsForPeer(peer.peerId)
                            chatRepository.deleteMessagesForPeer(peer.peerId)
                            val aliases =
                                (
                                    peerChatIds +
                                        listOf(peer.name, peer.deviceName, peer.peerId, existing.name)
                                            .filter { it.isNotBlank() }
                                            .map(ChatNotificationHelper::normalizeChatKey)
                                ).filter { it.isNotBlank() }
                                    .distinct()
                            if (aliases.isNotEmpty()) {
                                ChatNotificationHelper.cancelChatNotifications(getApplication(), aliases)
                                aliases.forEach { alias ->
                                    ChatNotificationHelper.removeConversationShortcut(getApplication(), alias)
                                }
                            }
                            ChatNotificationHelper.removeConversationShortcut(getApplication(), peer.peerId)
                        }
                    }
                } else if (existing != null && isCompanionSyncedCredentialType(existing.type)) {
                    notifyCompanionConfigChanged()
                }
            }
        }
    }

    fun savePrecondition(precondition: PreconditionEntity) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                preconditionRepository.savePrecondition(precondition)
            }
        }
    }

    fun deletePrecondition(id: String) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                preconditionRepository.deletePrecondition(id)
            }
        }
    }

    private fun preconditionTestJobKey(preconditionId: String): String = "precondition_test:$preconditionId"

    fun cancelPreconditionTest(preconditionId: String): Boolean =
        ExecutionJobRegistry.cancelJob(preconditionTestJobKey(preconditionId))

    fun testPreconditionWithProgress(
        entity: PreconditionEntity,
        onStepUpdate: (List<NodeExecutionStep>) -> Unit,
        onResult: (PreconditionResult) -> Unit,
    ) {
        val jobKey = preconditionTestJobKey(entity.id)
        ExecutionJobRegistry.cancelJob(jobKey)
        lateinit var job: Job
        job =
            viewModelScope.launch(Dispatchers.IO + backgroundExceptionHandler) {
                var latestSteps: List<NodeExecutionStep> = emptyList()
                try {
                    val domainPrecondition = entity.toDomain()
                    val result =
                        preconditionEvaluator.evaluate(domainPrecondition) { steps ->
                            if (!isActive) return@evaluate
                            latestSteps = steps
                            viewModelScope.launch(Dispatchers.Main + backgroundExceptionHandler) {
                                if (job.isActive) {
                                    onStepUpdate(steps)
                                }
                            }
                        }
                    withContext(Dispatchers.Main) {
                        onResult(result)
                    }
                } catch (e: CancellationException) {
                    val cancelledSteps =
                        buildCancelledPreconditionSteps(
                            steps = latestSteps,
                            precondition = entity,
                        )
                    withContext(NonCancellable + Dispatchers.Main) {
                        onStepUpdate(cancelledSteps)
                        onResult(
                            PreconditionResult.Failed(
                                reason = PRECONDITION_TEST_CANCELLED_REASON,
                                steps = cancelledSteps,
                            ),
                        )
                    }
                    throw e
                }
            }
        ExecutionJobRegistry.registerJob(jobKey, job)
    }

    private fun buildCancelledPreconditionSteps(
        steps: List<NodeExecutionStep>,
        precondition: PreconditionEntity,
    ): List<NodeExecutionStep> {
        if (steps.isNotEmpty()) return steps.markStepsAsCancelled(PRECONDITION_TEST_CANCELLED_REASON)
        return listOf(
            NodeExecutionStep(
                nodeId = precondition.id.ifBlank { "precondition_cancelled" },
                nodeName = precondition.name.ifBlank { "Precondition Check" },
                nodeType = precondition.type,
                state = NodeStepState.FAILED,
                logMessage = PRECONDITION_TEST_CANCELLED_REASON,
                errorReason = "Cancelled",
                executedAt = System.currentTimeMillis(),
                durationMs = 0L,
            ),
        )
    }

    fun testRunWorkflowWithProgress(
        workflow: Workflow,
        onProgressUpdate: (List<NodeExecutionStep>) -> Unit,
        onResult: (WorkflowExecutionResult) -> Unit,
    ): kotlinx.coroutines.Job = retryWorkflowFromFailedNode(workflow, null, null, onProgressUpdate, onResult)

    @Suppress("LongParameterList")
    fun retryWorkflowFromFailedNode(
        workflow: Workflow,
        failedNodeId: String?,
        originalLogId: String? = null,
        onProgressUpdate: (List<NodeExecutionStep>) -> Unit,
        onResult: (WorkflowExecutionResult) -> Unit,
        requeueDeadlineMs: Long? = null,
        existingQueuedLog: WorkflowExecutionLogEntity? = null,
    ): kotlinx.coroutines.Job {
        val executionId = existingQueuedLog?.id ?: generateShortWorkflowId()
        val originTimestampMs = existingQueuedLog?.timestamp ?: System.currentTimeMillis()
        val effectiveDeadlineMs =
            requeueDeadlineMs ?: WorkflowQueueManager.resolveInitialQueueDeadlineMs(workflow, failedNodeId)
        val job =
            persistentMutationScope.launch(
                context = Dispatchers.IO,
                start = kotlinx.coroutines.CoroutineStart.LAZY,
            ) {
                if (originalLogId != null && failedNodeId != null) {
                    markNodeAsRetriedInOriginalLog(originalLogId, failedNodeId, executionId)
                }

                val context = getApplication<Application>()
                val appContext = context.applicationContext ?: context
                val contextStore = dev.zophop.worker.PendingExecutionContextStore(appContext)
                val (execContext, attemptNumber) =
                    buildRetryExecutionContext(
                        workflow = workflow,
                        executionId = executionId,
                        contextStore = contextStore,
                        requeueDeadlineMs = effectiveDeadlineMs,
                        inPlaceQueuedId = existingQueuedLog?.id,
                        originalLogId = originalLogId,
                    )
                execContext.set("execution_id", executionId)

                _activeExecutionState.value =
                    ActiveExecutionState(
                        workflowId = workflow.id,
                        workflowName = workflow.name,
                        steps = emptyList(),
                        isExecuting = true,
                    )

                val initialSteps =
                    existingQueuedLog
                        ?.logs
                        ?.toNodeExecutionSteps()
                        ?.map { step ->
                            if (step.nodeId == failedNodeId || step.isQueueWaiting) {
                                step.copy(
                                    state = NodeStepState.EXECUTING,
                                    isQueueWaiting = true,
                                    queueDeadlineMs = step.queueDeadlineMs ?: effectiveDeadlineMs,
                                    nextRetryAtMs = null,
                                )
                            } else {
                                step
                            }
                        }.orEmpty()
                val initialLog =
                    WorkflowExecutionLogEntity(
                        id = executionId,
                        workflowId = workflow.id,
                        status = "RUNNING",
                        timestamp = originTimestampMs,
                        messageId = null,
                        logs = initialSteps.toJsonString(),
                        errorReason = null,
                    )
                workflowRepository.saveExecutionLog(initialLog)

                val stepLogSync =
                    dev.zophop.worker.ExecutionStepLogSync(
                        executionId = executionId,
                        workflowId = workflow.id,
                        workflowRepository = workflowRepository,
                        scope = persistentMutationScope,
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
                                requiresNetwork = WorkflowQueueManager.requiresNetworkConstraint(workflow, failedNodeId),
                                replaceExistingWorkManager = true,
                            )
                        },
                        contextStore = contextStore,
                        executionContext = execContext,
                        isAlreadyQueued = existingQueuedLog != null,
                    )

                val result =
                    workflowEngine.executeWorkflowWithProgress(
                        workflow = workflow,
                        context = execContext,
                        appContext = context,
                        startNodeId = failedNodeId,
                        onStepUpdate = { steps ->
                            _activeExecutionState.value =
                                ActiveExecutionState(
                                    workflowId = workflow.id,
                                    workflowName = workflow.name,
                                    steps = steps,
                                    isExecuting = true,
                                )
                            viewModelScope.launch(Dispatchers.Main + backgroundExceptionHandler) {
                                runCatching { onProgressUpdate(steps) }
                            }
                            stepLogSync.onStepUpdate(steps)
                        },
                    )

                val currentSteps = _activeExecutionState.value?.steps ?: emptyList()
                _activeExecutionState.value =
                    ActiveExecutionState(
                        workflowId = workflow.id,
                        workflowName = workflow.name,
                        steps = currentSteps,
                        isExecuting = false,
                        result = result,
                    )

                finalizeRetryExecutionLog(
                    appContext = appContext,
                    workflow = workflow,
                    executionId = executionId,
                    originTimestampMs = originTimestampMs,
                    failedNodeId = failedNodeId,
                    priorSteps = existingQueuedLog?.logs?.toNodeExecutionSteps(),
                    result = result,
                    attemptNumber = attemptNumber,
                    requeueDeadlineMs = effectiveDeadlineMs,
                    execContext = execContext,
                    contextStore = contextStore,
                    stepLogSync = stepLogSync,
                )

                withContext(Dispatchers.Main) {
                    if (viewModelScope.isActive) {
                        runCatching { onResult(result) }
                    }
                }
            }

        ExecutionJobRegistry.registerExecutionJob(workflow.id, executionId, job)
        job.start()
        return job
    }

    @Suppress("LongParameterList")
    private fun buildRetryExecutionContext(
        workflow: Workflow,
        executionId: String,
        contextStore: dev.zophop.worker.PendingExecutionContextStore,
        requeueDeadlineMs: Long?,
        inPlaceQueuedId: String?,
        originalLogId: String? = null,
    ): Pair<ExecutionContext, Int> {
        val restoreId = inPlaceQueuedId ?: originalLogId
        val savedRecord = restoreId?.let { contextStore.getRecord(it) }
        val attemptNumber = (savedRecord?.retryAttemptCount ?: 0) + 1
        val execContext =
            if (restoreId != null && savedRecord != null) {
                contextStore.restoreExecutionContext(restoreId).also { ctx ->
                    ctx.set("show_workflow_notifications", _uiState.value.showWorkflowNotifications)
                }
            } else {
                val triggerNode =
                    workflow.nodes.firstOrNull { node ->
                        val manifest =
                            dev.zophop.domain.engine.plugin.BuiltInPluginRegistry
                                .getBuiltInManifestByTypeId(node.type)
                        manifest?.category == dev.zophop.plugin.api.NodeCategory.TRIGGER ||
                            node.type.contains("TRIGGER", ignoreCase = true) ||
                            workflow.connections.none { it.toNodeId == node.id }
                    }
                val triggerConfig = parseJsonObjectSafe(triggerNode?.configJson ?: "{}")
                val testContextMap = buildBaseTriggerTestContextMap(triggerConfig)
                populateTriggerTestContext(triggerNode, triggerConfig, testContextMap)
                ExecutionContext(testContextMap)
            }
        if (requeueDeadlineMs != null) {
            execContext.set("_queue_deadline_ms", requeueDeadlineMs)
        }
        execContext.set("_defer_failure_notification", true)
        when {
            inPlaceQueuedId != null ->
                if (savedRecord != null) {
                    contextStore.updateRetrySchedule(
                        executionId = executionId,
                        queueDeadlineMs = requeueDeadlineMs,
                        retryAttemptCount = attemptNumber,
                        nextRetryAtMs = System.currentTimeMillis(),
                    )
                } else {
                    contextStore.saveContext(
                        executionId = executionId,
                        workflowId = workflow.id,
                        context = execContext,
                        queueDeadlineMs = requeueDeadlineMs,
                        retryAttemptCount = attemptNumber,
                        nextRetryAtMs = System.currentTimeMillis(),
                    )
                }
            originalLogId != null ->
                contextStore.copyContext(
                    sourceExecutionId = originalLogId,
                    targetExecutionId = executionId,
                    workflowId = workflow.id,
                    fallbackContext = execContext,
                    queueDeadlineMs = requeueDeadlineMs,
                )
            else ->
                contextStore.saveContext(
                    executionId = executionId,
                    workflowId = workflow.id,
                    context = execContext,
                    queueDeadlineMs = requeueDeadlineMs,
                )
        }
        return execContext to attemptNumber
    }

    private fun buildBaseTriggerTestContextMap(triggerConfig: JsonObject): MutableMap<String, Any> {
        val testContextMap = mutableMapOf<String, Any>()
        for ((key, value) in triggerConfig) {
            if (!key.startsWith("test", ignoreCase = true) || key.length <= 4) continue
            val contextKey = key.substring(4).replaceFirstChar { it.lowercase() }
            val valStr = value.optString()
            if (valStr.isBlank()) continue
            testContextMap[contextKey] = valStr
            when (contextKey) {
                "body", "text" -> {
                    testContextMap["body"] = valStr
                    testContextMap["text"] = valStr
                    testContextMap["message"] = valStr
                    testContextMap["http_response"] = valStr
                }
                "sender" -> {
                    testContextMap["sender"] = valStr
                    testContextMap["header"] = valStr
                    testContextMap["address"] = valStr
                }
                "packageName" -> {
                    testContextMap["package_name"] = valStr
                    testContextMap["package"] = valStr
                }
            }
        }
        return testContextMap
    }

    @Suppress("LongParameterList")
    private suspend fun finalizeRetryExecutionLog(
        appContext: Context,
        workflow: Workflow,
        executionId: String,
        originTimestampMs: Long,
        failedNodeId: String?,
        priorSteps: List<NodeExecutionStep>?,
        result: WorkflowExecutionResult,
        attemptNumber: Int,
        requeueDeadlineMs: Long?,
        execContext: ExecutionContext,
        contextStore: dev.zophop.worker.PendingExecutionContextStore,
        stepLogSync: dev.zophop.worker.ExecutionStepLogSync,
    ) {
        if (result is WorkflowExecutionResult.Ignored) {
            stepLogSync.finalize(finalLog = null, deleteOnIgnored = true)
            return
        }

        val mergedSteps = WorkflowQueueManager.mergePriorCompletedSteps(workflow, failedNodeId, priorSteps, result.steps)
        val mergedResult =
            when (result) {
                is WorkflowExecutionResult.Success -> result.copy(steps = mergedSteps)
                is WorkflowExecutionResult.PreconditionFailed -> result.copy(steps = mergedSteps)
                is WorkflowExecutionResult.Failed -> result.copy(steps = mergedSteps)
                is WorkflowExecutionResult.Cancelled -> result.copy(steps = mergedSteps)
            }

        val postNow = System.currentTimeMillis()
        val backoffMs = WorkflowQueueManager.computeRetryBackoffMs(attemptNumber)
        val canRetryFailed =
            mergedResult is WorkflowExecutionResult.Failed &&
                WorkflowQueueManager.isRetryableFailureReason(mergedResult.reason)
        val hasQueueWindow = requeueDeadlineMs != null && postNow < requeueDeadlineMs
        val shouldRequeueFailure = canRetryFailed && hasQueueWindow

        val logEntity =
            if (shouldRequeueFailure) {
                val boundedNextRetry = minOf(postNow + backoffMs, requeueDeadlineMs)
                contextStore.updateRetrySchedule(executionId, requeueDeadlineMs, attemptNumber, boundedNextRetry)
                WorkflowQueueManager.buildRequeuedLogFromFailure(
                    executionId = executionId,
                    workflow = workflow,
                    result = mergedResult,
                    deadlineMs = requeueDeadlineMs,
                    attemptNumber = attemptNumber,
                    backoffMs = backoffMs,
                    timestampMs = originTimestampMs,
                    nextRetryAtMs = boundedNextRetry,
                )
            } else {
                finalizeTerminalOrQueuedPreconditionLog(
                    executionId = executionId,
                    workflowId = workflow.id,
                    originTimestampMs = originTimestampMs,
                    failedNodeId = failedNodeId,
                    mergedResult = mergedResult,
                    mergedSteps = mergedSteps,
                    postNow = postNow,
                    attemptNumber = attemptNumber,
                    requeueDeadlineMs = requeueDeadlineMs,
                    contextStore = contextStore,
                )
            }
        stepLogSync.finalize(finalLog = logEntity)
        val showNotif = execContext.get("show_workflow_notifications") as? Boolean == true
        val finalSteps = logEntity.logs.toNodeExecutionSteps() ?: mergedSteps
        if (logEntity.status == "QUEUED") {
            val nextRetryAtMs =
                finalSteps.firstOrNull { it.nextRetryAtMs != null }?.nextRetryAtMs
                    ?: (postNow + (if (shouldRequeueFailure) backoffMs else 10_000L))
            WorkflowQueueManager.postQueuedRetryCountdownNotification(
                context = appContext,
                workflowId = workflow.id,
                executionId = executionId,
                workflowName = workflow.name,
                nextRetryAtMs = nextRetryAtMs,
                attemptNumber = attemptNumber,
                reason = logEntity.errorReason,
                showNotifications = showNotif,
            )
            WorkflowQueueManager.scheduleRetryWakeup(
                context = appContext,
                delayMs = nextRetryAtMs - postNow,
                requiresNetwork = WorkflowQueueManager.requiresNetworkConstraint(workflow, failedNodeId),
                replaceExistingWorkManager = true,
            )
        } else {
            val hasPendingQueue =
                workflowRepository.getQueuedWorkflowLogs().any { it.workflowId == workflow.id }
            WorkflowQueueManager.postTerminalFailureNotificationIfNeeded(
                context = appContext,
                workflowId = workflow.id,
                executionId = executionId,
                workflowName = workflow.name,
                status = logEntity.status,
                errorReason = logEntity.errorReason,
                steps = finalSteps,
                showNotifications = showNotif,
                reachableNodeIds = WorkflowEngine.computeReachableNodeIds(workflow),
                hasPendingQueue = hasPendingQueue,
            )
        }
    }

    @Suppress("LongParameterList")
    private fun finalizeTerminalOrQueuedPreconditionLog(
        executionId: String,
        workflowId: String,
        originTimestampMs: Long,
        failedNodeId: String?,
        mergedResult: WorkflowExecutionResult,
        mergedSteps: List<NodeExecutionStep>,
        postNow: Long,
        attemptNumber: Int,
        requeueDeadlineMs: Long?,
        contextStore: dev.zophop.worker.PendingExecutionContextStore,
    ): WorkflowExecutionLogEntity {
        val entity = buildTerminalRetryLogEntity(executionId, workflowId, originTimestampMs, mergedResult, postNow)
        if (entity.status != "QUEUED") return entity
        val nextRetryAt =
            if (requeueDeadlineMs != null) minOf(postNow + 10_000L, requeueDeadlineMs) else postNow + 10_000L
        contextStore.updateRetrySchedule(
            executionId = executionId,
            queueDeadlineMs = requeueDeadlineMs,
            retryAttemptCount = attemptNumber,
            nextRetryAtMs = nextRetryAt,
        )
        val updatedSteps =
            mergedSteps.map { step ->
                if (step.isQueueWaiting || step.nodeId == failedNodeId || step.state == NodeStepState.FAILED) {
                    step.copy(
                        isQueueWaiting = true,
                        queueDeadlineMs = step.queueDeadlineMs ?: requeueDeadlineMs,
                        nextRetryAtMs = nextRetryAt,
                    )
                } else {
                    step.copy(nextRetryAtMs = null)
                }
            }
        return entity.copy(logs = updatedSteps.toJsonString())
    }

    private fun buildTerminalRetryLogEntity(
        executionId: String,
        workflowId: String,
        originTimestampMs: Long,
        result: WorkflowExecutionResult,
        timestampMs: Long,
    ): WorkflowExecutionLogEntity {
        val stayQueued =
            result is WorkflowExecutionResult.PreconditionFailed &&
                result.shouldQueue &&
                !result.isQueueTimeout
        return WorkflowExecutionLogEntity(
            id = executionId,
            workflowId = workflowId,
            status =
                when (result) {
                    is WorkflowExecutionResult.Success -> "SUCCESS"
                    is WorkflowExecutionResult.PreconditionFailed ->
                        if (stayQueued) "QUEUED" else "PRECONDITION_FAILED"
                    is WorkflowExecutionResult.Failed -> "FAILED"
                    is WorkflowExecutionResult.Cancelled -> "CANCELLED"
                    is WorkflowExecutionResult.Ignored -> "IGNORED"
                },
            timestamp = if (stayQueued) originTimestampMs else timestampMs,
            messageId = null,
            logs = result.steps.toJsonString(),
            errorReason =
                when (result) {
                    is WorkflowExecutionResult.Success -> null
                    is WorkflowExecutionResult.PreconditionFailed -> result.reason
                    is WorkflowExecutionResult.Failed -> result.reason
                    is WorkflowExecutionResult.Cancelled -> "Manually cancelled by user"
                    is WorkflowExecutionResult.Ignored -> result.reason
                },
        )
    }

    internal suspend fun markNodeAsRetriedInOriginalLog(
        originalLogId: String,
        failedNodeId: String,
        newExecutionId: String,
    ) {
        val originalLog = workflowRepository.getExecutionLogById(originalLogId) ?: return
        val steps = originalLog.logs.toNodeExecutionSteps() ?: return
        val updatedSteps =
            steps.map { step ->
                if (step.nodeId == failedNodeId) {
                    step.copy(retriedInExecutionId = newExecutionId)
                } else {
                    step
                }
            }
        workflowRepository.saveExecutionLog(originalLog.copy(logs = updatedSteps.toJsonString()))
    }

    private fun populateTriggerTestContext(
        triggerNode: WorkflowNode?,
        triggerConfig: JsonObject,
        testContextMap: MutableMap<String, Any>,
    ) {
        val triggerType = triggerNode?.type ?: ""
        when {
            triggerType.contains("MANUAL_TRIGGER", ignoreCase = true) ->
                populateManualTestContext(triggerConfig, testContextMap)
            triggerType.contains("SMS", ignoreCase = true) ->
                populateSmsTestContext(triggerConfig, testContextMap)
            triggerType.contains("NOTIFICATION", ignoreCase = true) ->
                populateNotificationTestContext(triggerConfig, testContextMap)
            triggerType.contains("CALL", ignoreCase = true) ->
                populateCallTestContext(triggerConfig, testContextMap)
            triggerType.contains("CRON", ignoreCase = true) ->
                populateCronTestContext(triggerConfig, testContextMap)
            triggerType.contains("P2P", ignoreCase = true) ->
                populateP2pTestContext(triggerConfig, testContextMap)
            else ->
                populateGenericTestContext(triggerConfig, testContextMap)
        }
        val nowStr = System.currentTimeMillis().toString()
        if (!testContextMap.containsKey("timestamp")) {
            testContextMap["timestamp"] = nowStr
        }
        testContextMap["received_at"] = System.currentTimeMillis()
        testContextMap["show_workflow_notifications"] = _uiState.value.showWorkflowNotifications
    }

    private fun populateManualTestContext(config: JsonObject, map: MutableMap<String, Any>) {
        if (!map.containsKey("body") && !map.containsKey("text")) {
            val defaultBody = config.optString("testBody", "Manual test execution").ifBlank { "Manual test execution" }
            map["body"] = defaultBody
            map["text"] = defaultBody
        }
    }

    private fun populateSmsTestContext(config: JsonObject, map: MutableMap<String, Any>) {
        if (!map.containsKey("body") && !map.containsKey("text")) {
            val defaultBody = config.optString("testBody", "Your OTP verification code is 849201")
                .ifBlank { "Your OTP verification code is 849201" }
            map["body"] = defaultBody
            map["text"] = defaultBody
            map["message"] = defaultBody
            map["sms_body"] = defaultBody
        }
        if (!map.containsKey("sender")) {
            val defaultSender = config.optString("testSender", "+15551234567").ifBlank { "+15551234567" }
            map["sender"] = defaultSender
            map["header"] = defaultSender
            map["sms_header"] = defaultSender
            map["address"] = defaultSender
        }
    }

    private fun populateNotificationTestContext(config: JsonObject, map: MutableMap<String, Any>) {
        if (!map.containsKey("body") && !map.containsKey("text")) {
            val defaultBody = config.optString("testText", "Bank Alert: OTP Code 849201")
                .ifBlank { "Bank Alert: OTP Code 849201" }
            map["body"] = defaultBody
            map["text"] = defaultBody
        }
        if (!map.containsKey("packageName") && !map.containsKey("package_name")) {
            map["package_name"] = config.optString("testPackageName", "com.example.bankapp").ifBlank { "com.example.bankapp" }
        }
        if (!map.containsKey("title")) {
            map["title"] = config.optString("testTitle", "Bank Alert: OTP Code").ifBlank { "Bank Alert: OTP Code" }
        }
        if (!map.containsKey("sender")) {
            map["sender"] = config.optString("testSender", "NotificationService").ifBlank { "NotificationService" }
        }
    }

    private fun populateCallTestContext(config: JsonObject, map: MutableMap<String, Any>) {
        if (!map.containsKey("caller_number") && !map.containsKey("sender")) {
            val caller = config.optString("testCaller", "+15559876543").ifBlank { "+15559876543" }
            map["caller_number"] = caller
            map["sender"] = caller
            map["header"] = caller
        }
    }

    private fun populateCronTestContext(config: JsonObject, map: MutableMap<String, Any>) {
        if (!map.containsKey("body") && !map.containsKey("text")) {
            val defaultBody = config.optString("testPayload", "Scheduled cron trigger executed")
                .ifBlank { "Scheduled cron trigger executed" }
            map["body"] = defaultBody
            map["text"] = defaultBody
        }
        if (!map.containsKey("sender")) {
            map["sender"] = "CronScheduler"
        }
    }

    private fun populateP2pTestContext(config: JsonObject, map: MutableMap<String, Any>) {
        if (!map.containsKey("body") && !map.containsKey("text")) {
            val defaultBody = config.optString("testBody", "Test P2P OTP payload: 482910")
                .ifBlank { "Test P2P OTP payload: 482910" }
            map["body"] = defaultBody
            map["text"] = defaultBody
        }
        if (!map.containsKey("topic")) {
            map["topic"] = config.optString("testTopic", "otp").ifBlank { "otp" }
        }
        if (!map.containsKey("peer_id")) {
            map["peer_id"] = config.optString("testPeerId", "test-peer-01").ifBlank { "test-peer-01" }
        }
        if (!map.containsKey("peer_name")) {
            val peerName = config.optString("testPeerName", "Test Peer").ifBlank { "Test Peer" }
            map["peer_name"] = peerName
            map["sender"] = peerName
        }
    }

    private fun populateGenericTestContext(config: JsonObject, map: MutableMap<String, Any>) {
        if (!map.containsKey("body") && !map.containsKey("text")) {
            val defaultBody = config.optString("testBody", "Test execution payload").ifBlank { "Test execution payload" }
            map["body"] = defaultBody
            map["text"] = defaultBody
        }
    }

    fun testRunWorkflow(
        workflow: Workflow,
        onResult: (String) -> Unit,
    ) {
        testRunWorkflowWithProgress(
            workflow = workflow,
            onProgressUpdate = {},
            onResult = { result ->
                val logMsg =
                    when (result) {
                        is WorkflowExecutionResult.Success -> "✅ Success!\n" + result.logs.joinToString("\n")
                        is WorkflowExecutionResult.PreconditionFailed ->
                            "⏳ Precondition Failed: ${result.reason}\n" +
                                result.logs.joinToString("\n")
                        is WorkflowExecutionResult.Failed -> "❌ Failed: ${result.reason}\n" + result.logs.joinToString("\n")
                        is WorkflowExecutionResult.Cancelled ->
                            "🛑 Cancelled: Workflow manually cancelled by user\n" +
                                result.logs.joinToString("\n")
                        is WorkflowExecutionResult.Ignored ->
                            "⏭️ Skipped: Trigger filter did not match — ${result.reason}"
                    }
                onResult(logMsg)
            },
        )
    }

    fun checkPermissionsAndStatus() {
        val context = getApplication<Application>()
        val hasNotifPerm = checkNotificationListenerPermissionInternal()
        _uiState.value =
            _uiState.value.copy(
                isBatteryOptimized = checkBatteryOptimizedInternal(),
                hasNotificationListenerPermission = hasNotifPerm,
            )
        discoverInstalledPlugins()
        viewModelScope.launch(Dispatchers.IO + backgroundExceptionHandler) {
            val currentWorkflows = workflowRepository.getActiveWorkflows()
            currentWorkflows.forEach { wf ->
                val notifTrigger = wf.nodes.find { it.type == NodeType.NOTIFICATION_TRIGGER }
                if (notifTrigger != null && wf.isEnabled) {
                    val config = parseJsonObjectSafe(notifTrigger.configJson)
                    val pkgFilter = config.optString("packageFilter", ".*")
                    val isInstalled =
                        dev.zophop.ui.workflows.AppListHelper
                            .isAppInstalled(context, pkgFilter)

                    if (!hasNotifPerm || !isInstalled) {
                        workflowRepository.setWorkflowEnabled(wf.id, false)
                        if (!isInstalled && pkgFilter != ".*" && !pkgFilter.contains("*")) {
                            postUninstalledAppNotification(context, wf.name, pkgFilter)
                        }
                    }
                }
            }
        }
    }

    private fun postUninstalledAppNotification(
        context: Context,
        workflowName: String,
        packageName: String,
    ) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channelId = "zophop_system_alerts"
            val channel = NotificationChannel(channelId, "System & Security Alerts", NotificationManager.IMPORTANCE_HIGH)
            nm.createNotificationChannel(channel)

            val appLabel =
                dev.zophop.ui.workflows.AppListHelper
                    .getAppNameForPackage(context, packageName)
            val notification =
                androidx.core.app.NotificationCompat
                    .Builder(context, channelId)
                    .setSmallIcon(dev.zophop.R.drawable.ic_notification)
                    .setContentTitle("Workflow paused")
                    .setContentText("'$workflowName' was turned off because $appLabel is no longer installed.")
                    .setStyle(
                        androidx.core.app.NotificationCompat.BigTextStyle().bigText(
                            "'$workflowName' was turned off because $appLabel isn't installed on this device anymore.",
                        ),
                    ).setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true)
                    .build()

            nm.notify(workflowName.hashCode(), notification)
        } catch (e: SecurityException) {
            Log.w("MainViewModel", "Failed to post workflow paused notification for $workflowName", e)
        } catch (e: IllegalStateException) {
            Log.w("MainViewModel", "Failed to post workflow paused notification for $workflowName", e)
        }
    }

    suspend fun exportBackupJson(options: dev.zophop.feature.backup.ExportOptions): String =
        backupService.exportBackup(options)

    suspend fun parseImportJson(jsonText: String): dev.zophop.feature.backup.ParsedBackupData =
        backupService.parseImport(jsonText)

    suspend fun executeImport(
        data: dev.zophop.feature.backup.ParsedBackupData,
        strategy: dev.zophop.feature.backup.ImportConflictStrategy,
    ): dev.zophop.feature.backup.ImportResult {
        val result = backupService.executeImport(data, strategy)
        if (workflowRepository.getWorkflowCount() > 0) {
            workflowInitializer.markInitialized()
        }
        syncP2pListenerAndService(forceRestart = true)
        return result
    }

    private fun checkBatteryOptimizedInternal(): Boolean {
        val context = getApplication<Application>()
        val powerManager = context.getSystemService(PowerManager::class.java)
        return powerManager?.isIgnoringBatteryOptimizations(context.packageName) == false
    }

    private fun checkNotificationListenerPermissionInternal(): Boolean {
        val context = getApplication<Application>()
        val packageName = context.packageName
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
        if (flat.isNullOrBlank()) return false
        return flat.split(":").any { entry ->
            ComponentName.unflattenFromString(entry.trim())?.packageName == packageName
        }
    }

    private fun saveCurrentSettings() {
        val current = _uiState.value
        val settings =
            AppSettings(
                nodes = current.nodes,
                allowlist = current.allowlist,
                keywordRegex = current.keywordRegex,
                senderRegex = current.senderRegex,
                bodyParseRegex = current.bodyParseRegex,
                customMessageTemplate = current.customMessageTemplate,
                expiryMinutes = current.expiryMinutes.toIntOrNull() ?: 10,
                maxRetries = 5,
                isEnabled = current.isEnabled,
                allowInsecureHttp = current.allowInsecureHttp,
                forwardNotifications = current.forwardNotifications,
                showWorkflowNotifications = current.showWorkflowNotifications,
                maxParallelExecutions = current.maxParallelExecutions,
                maxExecutionQueueSize = current.maxExecutionQueueSize,
                autoClearEnabled = current.autoClearEnabled,
                autoClearMinutes = current.autoClearMinutes.toIntOrNull() ?: 1440,
                lockCredentialsWithBiometric = current.lockCredentialsWithBiometric,
                dismissedBiometricBanner = current.dismissedBiometricBanner,
                themeMode = current.themeMode,
                themePalette = current.themePalette,
                timeFormat = current.timeFormat,
                p2pServerEnabled = current.p2pServerEnabled,
                p2pListenPort = current.p2pListenPort,
                p2pNetworkMode = current.p2pNetworkMode,
                enableSmartChatActions = current.enableSmartChatActions,
                enableInChatSounds = current.enableInChatSounds,
                enterToSend = current.enterToSend,
                p2pChatRequireVpn = current.p2pChatRequireVpn,
                p2pChatRequireHealthCheck = current.p2pChatRequireHealthCheck,
                p2pChatPreconditionIds = current.p2pChatPreconditionIds,
                p2pChatMaxAutoRetries = current.p2pChatMaxAutoRetries,
                p2pChatRetryIntervalSeconds = current.p2pChatRetryIntervalSeconds,
                p2pChatQueueTimeoutMinutes = current.p2pChatQueueTimeoutMinutes,
                p2pCallIceEnabled = current.p2pCallIceEnabled,
                p2pCallStunUrls = current.p2pCallStunUrls,
                p2pCallTurnUrl = current.p2pCallTurnUrl,
                p2pCallTurnUsername = current.p2pCallTurnUsername,
                p2pCallTurnPassword = current.p2pCallTurnPassword,
                p2pCallForceRelay = current.p2pCallForceRelay,
                p2pCallWakeNodeId = current.p2pCallWakeNodeId,
                p2pCallTurnCredentialId = current.p2pCallTurnCredentialId,
                p2pCallVideoQuality = current.p2pCallVideoQuality,
                p2pCallAudioQuality = current.p2pCallAudioQuality,
                p2pCallAutoPipOnScreenShare = current.p2pCallAutoPipOnScreenShare,
                immichCredentialId = current.immichCredentialId,
                immichAutoSaveImages = current.immichAutoSaveImages,
                immichAutoSaveVideos = current.immichAutoSaveVideos,
                immichAutoSaveWifiOnly = current.immichAutoSaveWifiOnly,
                p2pRelayEnabled = current.p2pRelayEnabled,
                p2pRelayUrl = current.p2pRelayUrl,
                p2pRelayToken = current.p2pRelayToken,
                p2pRelayCredentialId = current.p2pRelayCredentialId,
                p2pBlobCredentialId = current.p2pBlobCredentialId,
                p2pLargeFileTransferMode = current.p2pLargeFileTransferMode,
                mapLibreStyleCredentialId = current.mapLibreStyleCredentialId,
                mapLibreStyleUrl = current.mapLibreStyleUrl,
                longTermLocationIdleMode = current.longTermLocationIdleMode,
                longTermLocationPeriodicMinutes = current.longTermLocationPeriodicMinutes,
                longTermLocationMinDistanceMeters = current.longTermLocationMinDistanceMeters,
            )
        settingsRepo.saveSettings(settings)
    }

    @androidx.annotation.VisibleForTesting
    internal fun cancelViewModelScopeForTest() {
        viewModelScope.coroutineContext.cancelChildren()
    }

    private data class StandaloneDependencies(
        val settingsRepo: SettingsRepository,
        val db: AppDatabase,
        val forwardingManager: ForwardingManager,
        val workflowRepository: WorkflowRepository,
        val credentialRepository: CredentialRepository,
        val preconditionRepository: PreconditionRepository,
        val chatRepository: ChatRepository,
        val workflowInitializer: DefaultWorkflowInitializer,
        val externalPluginRegistry: ExternalPluginRegistry,
        val preconditionEvaluator: PreconditionEvaluator,
        val workflowEngine: WorkflowEngine,
        val workflowQueueManager: WorkflowQueueManager,
        val backupBridge: dev.zophop.feature.backup.BackupBridge,
        val backupService: dev.zophop.feature.backup.BackupService,
        val p2pServiceManager: P2pServiceManager,
        val chatTransportBridge: ChatTransportBridge,
    )

    companion object {
        private const val TAG = "MainViewModel"
        private val backgroundExceptionHandler =
            CoroutineExceptionHandler { _, throwable ->
                if (throwable !is CancellationException) {
                    Log.e(TAG, "Unhandled background coroutine exception", throwable)
                }
            }
        private val persistentMutationScope =
            CoroutineScope(SupervisorJob() + Dispatchers.IO + backgroundExceptionHandler)

        private fun createStandaloneDependencies(application: Application): StandaloneDependencies {
            val settingsRepo = EncryptedSettingsRepository(application)
            val db = AppDatabase.getInstance(application)
            val workflowRepository = RoomWorkflowRepository(db.workflowDao(), db.preconditionDao())
            val credentialRepository = RoomCredentialRepository(db.credentialDao())
            val preconditionRepository = RoomPreconditionRepository(db.preconditionDao())
            val chatRepository = RoomChatRepository(db.chatDao())
            val externalPluginRegistry = ExternalPluginRegistry(application)
            val preconditionEvaluator = PreconditionEvaluator(application, credentialRepository = credentialRepository)
            val workflowEngine = WorkflowEngine(preconditionEvaluator, credentialRepository)
            val backupBridge =
                dev.zophop.bridge.AppBackupBridge(
                    workflowRepository = workflowRepository,
                    credentialRepository = credentialRepository,
                    preconditionRepository = preconditionRepository,
                    currentWorkflows = { emptyList() },
                    currentCredentials = { emptyList() },
                    currentPreconditions = { emptyList() },
                    isBiometricEnabled = { settingsRepo.getSettings().lockCredentialsWithBiometric },
                    externalPluginRegistry = externalPluginRegistry,
                )
            val p2pServiceManager =
                P2pServiceManager(
                    context = application,
                    settingsRepository = settingsRepo,
                    credentialRepository = credentialRepository,
                    workflowRepository = workflowRepository,
                    workflowEngine = workflowEngine,
                    chatRepository = chatRepository,
                    preconditionRepository = preconditionRepository,
                    preconditionEvaluator = preconditionEvaluator,
                )
            return StandaloneDependencies(
                settingsRepo = settingsRepo,
                db = db,
                forwardingManager = ForwardingManager.getInstance(application),
                workflowRepository = workflowRepository,
                credentialRepository = credentialRepository,
                preconditionRepository = preconditionRepository,
                chatRepository = chatRepository,
                workflowInitializer = DefaultWorkflowInitializer(workflowRepository, application),
                externalPluginRegistry = externalPluginRegistry,
                preconditionEvaluator = preconditionEvaluator,
                workflowEngine = workflowEngine,
                workflowQueueManager =
                    WorkflowQueueManager(
                        db = db,
                        workflowRepository = workflowRepository,
                        settingsRepository = settingsRepo,
                        workflowEngine = workflowEngine,
                        appContext = application,
                    ),
                backupBridge = backupBridge,
                backupService = dev.zophop.feature.backup.DefaultBackupService(backupBridge),
                p2pServiceManager = p2pServiceManager,
                chatTransportBridge =
                    AppChatTransportBridge(
                        context = application,
                        credentialRepository = credentialRepository,
                        chatRepository = chatRepository,
                        p2pServiceManager = p2pServiceManager,
                        liveLocationCoordinator =
                            dev.zophop.feature.location.engine.LiveLocationCoordinator(
                                context = application,
                                settingsRepository = settingsRepo,
                                policyRepository = dev.zophop.data.EncryptedPeerLocationPolicyRepository(application),
                                stateStore = dev.zophop.feature.location.state.LiveLocationStateStore(chatRepository, application),
                                transport =
                                    dev.zophop.bridge.AppLiveLocationTransport(
                                        credentialRepository = credentialRepository,
                                        chatRepository = chatRepository,
                                        p2pServiceManager = p2pServiceManager,
                                    ),
                            ),
                    ),
            )
        }

        @androidx.annotation.VisibleForTesting
        internal suspend fun awaitPendingMutationsForTest() {
            val children = persistentMutationScope.coroutineContext[Job]?.children?.toList().orEmpty()
            children.joinAll()
            ChatsViewModel.awaitPendingMutationsForTest()
        }

        @androidx.annotation.VisibleForTesting
        internal suspend fun cancelPendingMutationsForTest() {
            val children = persistentMutationScope.coroutineContext[Job]?.children?.toList().orEmpty()
            children.forEach { it.cancel() }
            children.joinAll()
            ChatsViewModel.cancelPendingMutationsForTest()
        }
    }
}
