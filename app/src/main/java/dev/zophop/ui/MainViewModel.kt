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
import dev.zophop.core.ui.AppThemeMode
import dev.zophop.core.ui.AppThemePalette
import dev.zophop.data.AppDatabase
import dev.zophop.data.AppSettings
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatThreadSummary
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
import dev.zophop.domain.engine.executors.ExternalNotificationReplyRegistry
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
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.service.SmsForwarderService
import dev.zophop.ui.chats.PreparedMediaAttachment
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
import kotlinx.coroutines.flow.firstOrNull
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
    val globalWorkflowsEnabled: Boolean = true,
    val dismissedBiometricBanner: Boolean = false,
    val themeMode: String = AppThemeMode.SYSTEM.id,
    val themePalette: String = AppThemePalette.EMERALD_AMBER.id,
    val p2pServerEnabled: Boolean = false,
    val p2pListenPort: Int = P2pConstants.DEFAULT_PORT,
    val p2pNetworkMode: String = P2pConstants.MODE_VPN_AND_LAN,
    val enableSmartChatActions: Boolean = true,
    val p2pChatRequireVpn: Boolean = false,
    val p2pChatRequireHealthCheck: Boolean = false,
    val p2pChatPreconditionIds: List<String> = emptyList(),
    val p2pChatMaxAutoRetries: Int = 5,
    val p2pChatRetryIntervalSeconds: Int = 15,
    val p2pChatQueueTimeoutMinutes: Int = 60,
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
) : AndroidViewModel(application) {
    constructor(application: Application) : this(
        application = application,
        settingsRepo = EncryptedSettingsRepository(application),
        db = AppDatabase.getInstance(application),
        forwardingManager = ForwardingManager.getInstance(application),
        workflowRepository =
            RoomWorkflowRepository(
                AppDatabase.getInstance(application).workflowDao(),
                AppDatabase.getInstance(application).preconditionDao(),
            ),
        credentialRepository =
            RoomCredentialRepository(AppDatabase.getInstance(application).credentialDao()),
        preconditionRepository =
            RoomPreconditionRepository(AppDatabase.getInstance(application).preconditionDao()),
        chatRepository =
            RoomChatRepository(AppDatabase.getInstance(application).chatDao()),
        workflowInitializer =
            DefaultWorkflowInitializer(
                RoomWorkflowRepository(
                    AppDatabase.getInstance(application).workflowDao(),
                    AppDatabase.getInstance(application).preconditionDao(),
                ),
                application,
            ),
        externalPluginRegistry = ExternalPluginRegistry(application),
        preconditionEvaluator =
            PreconditionEvaluator(
                application,
                credentialRepository =
                    RoomCredentialRepository(AppDatabase.getInstance(application).credentialDao()),
            ),
        workflowEngine =
            WorkflowEngine(
                PreconditionEvaluator(
                    application,
                    credentialRepository =
                        RoomCredentialRepository(AppDatabase.getInstance(application).credentialDao()),
                ),
                RoomCredentialRepository(AppDatabase.getInstance(application).credentialDao()),
            ),
        workflowQueueManager =
            WorkflowQueueManager(
                db = AppDatabase.getInstance(application),
                workflowRepository =
                    RoomWorkflowRepository(
                        AppDatabase.getInstance(application).workflowDao(),
                        AppDatabase.getInstance(application).preconditionDao(),
                    ),
                settingsRepository = EncryptedSettingsRepository(application),
                workflowEngine =
                    WorkflowEngine(
                        PreconditionEvaluator(
                            application,
                            credentialRepository =
                                RoomCredentialRepository(AppDatabase.getInstance(application).credentialDao()),
                        ),
                        RoomCredentialRepository(AppDatabase.getInstance(application).credentialDao()),
                    ),
                appContext = application,
            ),
        backupBridge =
            dev.zophop.bridge.AppBackupBridge(
                workflowRepository =
                    RoomWorkflowRepository(
                        AppDatabase.getInstance(application).workflowDao(),
                        AppDatabase.getInstance(application).preconditionDao(),
                    ),
                credentialRepository =
                    RoomCredentialRepository(AppDatabase.getInstance(application).credentialDao()),
                preconditionRepository =
                    RoomPreconditionRepository(AppDatabase.getInstance(application).preconditionDao()),
                currentWorkflows = { emptyList() },
                currentCredentials = { emptyList() },
                currentPreconditions = { emptyList() },
                isBiometricEnabled = { EncryptedSettingsRepository(application).getSettings().lockCredentialsWithBiometric },
                externalPluginRegistry = ExternalPluginRegistry(application),
            ),
        backupService =
            dev.zophop.feature.backup.DefaultBackupService(
                dev.zophop.bridge.AppBackupBridge(
                    workflowRepository =
                        RoomWorkflowRepository(
                            AppDatabase.getInstance(application).workflowDao(),
                            AppDatabase.getInstance(application).preconditionDao(),
                        ),
                    credentialRepository =
                        RoomCredentialRepository(AppDatabase.getInstance(application).credentialDao()),
                    preconditionRepository =
                        RoomPreconditionRepository(AppDatabase.getInstance(application).preconditionDao()),
                    currentWorkflows = { emptyList() },
                    currentCredentials = { emptyList() },
                    currentPreconditions = { emptyList() },
                    isBiometricEnabled = { EncryptedSettingsRepository(application).getSettings().lockCredentialsWithBiometric },
                    externalPluginRegistry = ExternalPluginRegistry(application),
                ),
            ),
        p2pServiceManager =
            P2pServiceManager(
                context = application,
                settingsRepository = EncryptedSettingsRepository(application),
                credentialRepository = RoomCredentialRepository(AppDatabase.getInstance(application).credentialDao()),
                workflowRepository =
                    RoomWorkflowRepository(
                        AppDatabase.getInstance(application).workflowDao(),
                        AppDatabase.getInstance(application).preconditionDao(),
                    ),
                workflowEngine =
                    WorkflowEngine(
                        PreconditionEvaluator(
                            application,
                            credentialRepository = RoomCredentialRepository(AppDatabase.getInstance(application).credentialDao()),
                        ),
                        RoomCredentialRepository(AppDatabase.getInstance(application).credentialDao()),
                    ),
                chatRepository = RoomChatRepository(AppDatabase.getInstance(application).chatDao()),
                preconditionRepository =
                    RoomPreconditionRepository(AppDatabase.getInstance(application).preconditionDao()),
                preconditionEvaluator =
                    PreconditionEvaluator(
                        application,
                        credentialRepository = RoomCredentialRepository(AppDatabase.getInstance(application).credentialDao()),
                    ),
            ),
    )

    val p2pServerStatus: StateFlow<P2pServerStatus> = p2pServiceManager.serverStatus
    val discoveredMdnsPeers: StateFlow<List<DiscoveredMdnsPeer>> = p2pServiceManager.discoveredMdnsPeers
    val p2pPairingEvents: SharedFlow<P2pPeerConfig> = p2pServiceManager.pairingEvents
    val queuedChatMessageCount: StateFlow<Int> =
        chatRepository
            .getQueuedOutgoingCountFlow()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _peerReachability = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val peerReachability: StateFlow<Map<String, Boolean>> = _peerReachability.asStateFlow()

    private val _isRefreshingConnectedDevices = MutableStateFlow(false)
    val isRefreshingConnectedDevices: StateFlow<Boolean> = _isRefreshingConnectedDevices.asStateFlow()

    private val _discoveredPlugins = MutableStateFlow<List<dev.zophop.domain.engine.plugin.ExternalPluginServiceInfo>>(emptyList())
    val discoveredPlugins: StateFlow<List<dev.zophop.domain.engine.plugin.ExternalPluginServiceInfo>> = _discoveredPlugins.asStateFlow()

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
                    peers to threads.map { it.chatId }.toSet()
                }.distinctUntilChanged()
                .collect { (peers, _) ->
                    reconcilePeerChatThreads(peers)
                }
        }
    }

    private suspend fun reconcilePeerChatThreads(peers: List<P2pPeerConfig>) {
        val activePeerIds = peers.map { it.peerId }
        val activePeerSet = activePeerIds.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
        for (peer in peers) {
            val displayName =
                peer.name
                    .ifBlank { peer.deviceName }
                    .ifBlank { "Peer ${peer.peerId.take(6)}" }
            val canonicalChatId = ChatNotificationHelper.normalizeChatKey(displayName)
            val aliasKeys =
                listOf(displayName, peer.name, peer.deviceName, peer.peerId)
                    .filter { it.isNotBlank() }
                    .map(ChatNotificationHelper::normalizeChatKey)
                    .distinct()
            val peerChatIds = chatRepository.getDistinctChatIdsForPeer(peer.peerId)
            val matchingAliasIds = chatRepository.findExistingChatIds(aliasKeys)
            val staleChatIds =
                (peerChatIds + matchingAliasIds)
                    .filter { it.isNotBlank() && it != canonicalChatId }
                    .distinct()
            val hasOrphanedPeersInCanonical =
                canonicalChatId.isNotBlank() &&
                    chatRepository.getDistinctPeerIdsInChats(listOf(canonicalChatId)).any { candidatePeerId ->
                        val normalized = candidatePeerId.trim().lowercase()
                        normalized.isNotBlank() &&
                            !normalized.equals(peer.peerId.trim(), ignoreCase = true) &&
                            normalized !in activePeerSet
                    }
            if (staleChatIds.isNotEmpty() || hasOrphanedPeersInCanonical) {
                chatRepository.renamePeerChatThread(
                    peerId = peer.peerId,
                    oldChatIds = staleChatIds,
                    newChatId = canonicalChatId,
                    newChatTitle = displayName,
                    activePeerIds = activePeerIds,
                )
            }
        }
    }

    fun discoverInstalledPlugins() {
        viewModelScope.launch(Dispatchers.IO + backgroundExceptionHandler) {
            try {
                val plugins = externalPluginRegistry.discoverPlugins()
                _discoveredPlugins.value = plugins
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _activeExecutionState = MutableStateFlow<ActiveExecutionState?>(null)
    val activeExecutionState: StateFlow<ActiveExecutionState?> = _activeExecutionState.asStateFlow()

    private val _targetExecutingWorkflowId = MutableStateFlow<String?>(null)
    val targetExecutingWorkflowId: StateFlow<String?> = _targetExecutingWorkflowId.asStateFlow()

    private val _selectedChatToOpen = MutableStateFlow<Pair<String, String>?>(null)
    val selectedChatToOpen: StateFlow<Pair<String, String>?> = _selectedChatToOpen.asStateFlow()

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

    val workflows: StateFlow<List<Workflow>> =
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
                initialValue = emptyList(),
            )

    val credentials: StateFlow<List<Credential>> =
        credentialRepository
            .getAllCredentialsFlow()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList(),
            )

    val preconditions: StateFlow<List<PreconditionEntity>> =
        preconditionRepository
            .getAllPreconditionsFlow()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList(),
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

    val chatThreads: StateFlow<List<ChatThreadSummary>> =
        chatRepository
            .getChatThreadsFlow()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList(),
            )

    val unreadChatCount: StateFlow<Int> =
        chatRepository
            .getUnreadCountFlow()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = 0,
            )

    fun getChatMessages(chatId: String): Flow<List<ChatMessageEntity>> =
        chatRepository.getMessagesForChatFlow(chatId)

    fun getChatReactions(chatId: String): Flow<List<ChatReactionEntity>> =
        chatRepository.getReactionsForChatFlow(chatId)

    fun searchChatMessages(query: String): Flow<List<ChatMessageEntity>> =
        if (query.isBlank()) {
            kotlinx.coroutines.flow.flowOf(emptyList())
        } else {
            chatRepository.searchMessages(query)
        }

    val externalReplyTargetsVersion: StateFlow<Long> = ExternalNotificationReplyRegistry.changes

    fun hasExternalReplyTarget(
        chatId: String,
        chatTitle: String,
        messages: List<ChatMessageEntity>,
        explicitKey: String = "",
    ): Boolean =
        ExternalNotificationReplyRegistry.findTarget(
            explicitKey = explicitKey,
            chatId = chatId,
            chatTitle = chatTitle,
            messages = messages,
        ) != null

    fun sendExternalNotificationReply(
        chatId: String,
        chatTitle: String,
        messages: List<ChatMessageEntity>,
        body: String,
        explicitKey: String = "",
    ) {
        val trimmed = body.trim()
        if (trimmed.isBlank()) return
        val target =
            ExternalNotificationReplyRegistry.findTarget(
                explicitKey = explicitKey,
                chatId = chatId,
                chatTitle = chatTitle,
                messages = messages,
            ) ?: return
        val appContext = getApplication<Application>()
        val result = ExternalNotificationReplyRegistry.sendReply(appContext, target.key, trimmed)
        val resolvedTitle = chatTitle.ifBlank { target.conversationTitle.ifBlank { chatId } }
        val message =
            ChatMessageEntity(
                id = java.util.UUID.randomUUID().toString(),
                chatId = chatId,
                chatTitle = resolvedTitle,
                sender = "You",
                body = trimmed,
                topic = target.packageName,
                sourceType = "NOTIFICATION",
                direction = ChatDirection.OUTGOING,
                isRead = true,
                timestamp = System.currentTimeMillis(),
                deliveryStatus =
                    if (result.isSuccess) ChatDeliveryStatus.SENT else ChatDeliveryStatus.FAILED,
                errorMessage = result.exceptionOrNull()?.message.orEmpty(),
            )
        ChatNotificationHelper.publishConversationShortcut(appContext, chatId, resolvedTitle)
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                chatRepository.saveMessageIfAbsent(message)
                chatRepository.markChatAsRead(chatId)
            }
        }
    }

    fun markChatAsRead(chatId: String) {
        ChatNotificationHelper.cancelChatNotifications(
            context = getApplication(),
            identifiers = collectChatNotificationAliases(chatId),
            preserveActiveBubbles = true,
        )
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                p2pServiceManager.sendReadReceiptsForChat(chatId)
            }
        }
    }

    fun markAllChatsAsRead() {
        ChatNotificationHelper.cancelAllChatNotifications(getApplication())
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                chatRepository.markAllChatsAsRead()
            }
        }
    }

    fun deleteChatMessage(messageId: String) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                val msg = chatRepository.getMessageById(messageId)
                val mediaId = msg?.payloadJson?.let { ChatRichContentCodec.parsePayload(it)?.mediaId }.orEmpty()
                if (mediaId.isNotBlank()) {
                    ChatMediaStore.deleteMedia(getApplication(), mediaId)
                }
                chatRepository.deleteMessage(messageId)
            }
        }
    }

    fun deleteChatMessageForEveryone(messageId: String) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                p2pServiceManager.deleteMessageForEveryone(messageId)
            }
        }
    }

    fun deleteChatThread(chatId: String) {
        ChatNotificationHelper.cancelChatNotifications(
            getApplication(),
            collectChatNotificationAliases(chatId),
        )
        ChatNotificationHelper.removeConversationShortcut(getApplication(), chatId)
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                val msgs = chatRepository.getMessagesForChatFlow(chatId).firstOrNull().orEmpty()
                msgs.forEach { msg ->
                    val mediaId = ChatRichContentCodec.parsePayload(msg.payloadJson)?.mediaId.orEmpty()
                    if (mediaId.isNotBlank()) {
                        ChatMediaStore.deleteMedia(getApplication(), mediaId)
                    }
                }
                chatRepository.deleteChatThread(chatId)
            }
        }
    }

    fun clearAllChats() {
        ChatNotificationHelper.cancelAllChatNotifications(getApplication())
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                ChatMediaStore.clearAllMedia(getApplication())
                chatRepository.clearAllChats()
            }
        }
    }

    private fun collectChatNotificationAliases(
        chatId: String,
        extraTitle: String = "",
    ): Set<String> {
        val normalizedId = ChatNotificationHelper.normalizeChatKey(chatId)
        val normalizedExtra = ChatNotificationHelper.normalizeChatKey(extraTitle)
        return buildSet {
            add(chatId)
            if (extraTitle.isNotBlank()) add(extraTitle)
            chatThreads.value
                .firstOrNull { it.chatId == normalizedId }
                ?.let { thread ->
                    add(thread.chatId)
                    if (thread.chatTitle.isNotBlank()) add(thread.chatTitle)
                }
            credentials.value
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

    fun refreshConnectedDevicesStatus() {
        viewModelScope.launch(Dispatchers.IO + backgroundExceptionHandler) {
            if (_isRefreshingConnectedDevices.value) return@launch
            _isRefreshingConnectedDevices.value = true
            try {
                p2pServiceManager.startMdnsDiscovery()
                val peers = P2pIdentityStore.getAllPeers(credentialRepository)
                val updates = mutableMapOf<String, Boolean>()
                for (peer in peers) {
                    val reachable = p2pServiceManager.pingPeer(peer).isSuccess
                    updates[peer.peerId] = reachable
                    if (reachable) {
                        p2pServiceManager.syncPendingChatMessages(targetPeerId = peer.peerId, ignoreBackoff = true)
                    }
                }
                if (updates.isNotEmpty()) {
                    _peerReachability.value = _peerReachability.value + updates
                }
            } finally {
                _isRefreshingConnectedDevices.value = false
            }
        }
    }

    fun sendDirectChatMessageToPeer(
        peer: P2pPeerConfig,
        chatId: String,
        chatTitle: String,
        body: String,
        replyTo: ChatMessageEntity? = null,
    ) {
        val trimmed = body.trim()
        if (trimmed.isBlank()) return
        val message =
            ChatMessageEntity(
                id = java.util.UUID.randomUUID().toString(),
                chatId = chatId,
                chatTitle = chatTitle,
                sender = "You",
                body = trimmed,
                topic = P2pConstants.DIRECT_CHAT_TOPIC,
                sourceType = "P2P",
                direction = ChatDirection.OUTGOING,
                isRead = true,
                timestamp = System.currentTimeMillis(),
                targetPeerId = peer.peerId,
                deliveryStatus = ChatDeliveryStatus.PENDING,
                replyToMessageId = replyTo?.id.orEmpty(),
                replyToSender = replyTo?.sender?.ifBlank { chatTitle }.orEmpty(),
                replyToPreview = replyTo?.let(ChatRichContentFormatter::formatReplyPreview).orEmpty(),
                replyToType = replyTo?.messageType.orEmpty(),
            )
        ChatNotificationHelper.publishConversationShortcut(getApplication(), chatId, chatTitle)
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                p2pServiceManager.enqueueAndSyncOutgoingMessage(message)
            }
        }
    }

    @Suppress("LongParameterList")
    fun sendRichChatMessageToPeer(
        peer: P2pPeerConfig,
        chatId: String,
        chatTitle: String,
        messageType: String,
        body: String,
        payload: ChatRichPayload,
        mediaBytes: ByteArray? = null,
        replyTo: ChatMessageEntity? = null,
    ) {
        val appContext = getApplication<Application>()
        ChatNotificationHelper.publishConversationShortcut(appContext, chatId, chatTitle)
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                if (mediaBytes != null && payload.mediaId.isNotBlank()) {
                    val saved = ChatMediaStore.saveEncryptedMedia(appContext, payload.mediaId, mediaBytes)
                    if (!saved) return@withContext
                }
                val message =
                    ChatMessageEntity(
                        id = java.util.UUID.randomUUID().toString(),
                        chatId = chatId,
                        chatTitle = chatTitle,
                        sender = "You",
                        body = body.trim(),
                        topic = P2pConstants.DIRECT_CHAT_TOPIC,
                        sourceType = "P2P",
                        direction = ChatDirection.OUTGOING,
                        isRead = true,
                        timestamp = System.currentTimeMillis(),
                        targetPeerId = peer.peerId,
                        deliveryStatus = ChatDeliveryStatus.PENDING,
                        messageType = messageType,
                        payloadJson = ChatRichContentCodec.encodePayload(payload),
                        replyToMessageId = replyTo?.id.orEmpty(),
                        replyToSender = replyTo?.sender?.ifBlank { chatTitle }.orEmpty(),
                        replyToPreview = replyTo?.let(ChatRichContentFormatter::formatReplyPreview).orEmpty(),
                        replyToType = replyTo?.messageType.orEmpty(),
                    )
                p2pServiceManager.enqueueAndSyncOutgoingMessage(message)
            }
        }
    }

    @Suppress("LongParameterList")
    fun sendPhotoAlbumToPeer(
        peer: P2pPeerConfig,
        chatId: String,
        chatTitle: String,
        attachments: List<PreparedMediaAttachment>,
        caption: String,
        replyTo: ChatMessageEntity? = null,
    ) {
        if (attachments.isEmpty()) return
        val appContext = getApplication<Application>()
        val albumId = if (attachments.size > 1) java.util.UUID.randomUUID().toString() else ""
        val cleanCaption = caption.trim()
        val baseTimestamp = System.currentTimeMillis()
        ChatNotificationHelper.publishConversationShortcut(appContext, chatId, chatTitle)
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                attachments.forEachIndexed { idx, item ->
                    val payloadWithAlbum =
                        item.payload.copy(
                            albumId = albumId,
                            albumIndex = idx,
                            albumTotal = attachments.size,
                        )
                    if (payloadWithAlbum.mediaId.isNotBlank()) {
                        val saved =
                            ChatMediaStore.saveEncryptedMedia(
                                appContext,
                                payloadWithAlbum.mediaId,
                                item.mediaBytes,
                            )
                        if (!saved) return@forEachIndexed
                    }
                    val activeReply = if (idx == 0) replyTo else null
                    val message =
                        ChatMessageEntity(
                            id = java.util.UUID.randomUUID().toString(),
                            chatId = chatId,
                            chatTitle = chatTitle,
                            sender = "You",
                            body = if (idx == 0) cleanCaption else "",
                            topic = P2pConstants.DIRECT_CHAT_TOPIC,
                            sourceType = "P2P",
                            direction = ChatDirection.OUTGOING,
                            isRead = true,
                            timestamp = baseTimestamp + idx,
                            targetPeerId = peer.peerId,
                            deliveryStatus = ChatDeliveryStatus.PENDING,
                            messageType = ChatMessageType.PHOTO,
                            payloadJson = ChatRichContentCodec.encodePayload(payloadWithAlbum),
                            replyToMessageId = activeReply?.id.orEmpty(),
                            replyToSender = activeReply?.sender?.ifBlank { chatTitle }.orEmpty(),
                            replyToPreview = activeReply?.let(ChatRichContentFormatter::formatReplyPreview).orEmpty(),
                            replyToType = activeReply?.messageType.orEmpty(),
                        )
                    p2pServiceManager.enqueueAndSyncOutgoingMessage(message)
                }
            }
        }
    }

    fun toggleChatMessageReaction(
        message: ChatMessageEntity,
        emoji: String,
        targetPeerId: String,
    ) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                p2pServiceManager.toggleMessageReaction(
                    message = message,
                    emoji = emoji,
                    targetPeerId = targetPeerId,
                )
            }
        }
    }

    fun retryChatMessage(messageId: String) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                p2pServiceManager.retryChatMessage(messageId)
            }
        }
    }

    fun retryQueuedChatMessages(chatId: String? = null) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                p2pServiceManager.retryQueuedChatMessages(chatId)
            }
        }
    }

    fun cancelQueuedChatMessage(messageId: String) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                p2pServiceManager.cancelQueuedChatMessage(messageId)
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
                p2pServiceManager.updatePeerDeliveryPolicy(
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
                globalWorkflowsEnabled = s.globalWorkflowsEnabled,
                dismissedBiometricBanner = s.dismissedBiometricBanner,
                themeMode = AppThemeMode.fromId(s.themeMode).id,
                themePalette = AppThemePalette.fromId(s.themePalette).id,
                p2pServerEnabled = s.p2pServerEnabled,
                p2pListenPort = s.p2pListenPort,
                p2pNetworkMode = s.p2pNetworkMode,
                enableSmartChatActions = s.enableSmartChatActions,
                p2pChatRequireVpn = s.p2pChatRequireVpn,
                p2pChatRequireHealthCheck = s.p2pChatRequireHealthCheck,
                p2pChatPreconditionIds = s.p2pChatPreconditionIds,
                p2pChatMaxAutoRetries = s.p2pChatMaxAutoRetries,
                p2pChatRetryIntervalSeconds = s.p2pChatRetryIntervalSeconds,
                p2pChatQueueTimeoutMinutes = s.p2pChatQueueTimeoutMinutes,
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

    fun toggleGlobalWorkflowsEnabled(enable: Boolean) {
        _uiState.value = _uiState.value.copy(globalWorkflowsEnabled = enable)
        saveCurrentSettings()
        syncP2pListenerAndService()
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

    fun startP2pMdnsDiscovery(forceRestart: Boolean = false) {
        p2pServiceManager.startMdnsDiscovery(forceRestart = forceRestart)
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
                workflowRepository.deleteExecutionLogById(logId)
                dev.zophop.worker.PendingExecutionContextStore(getApplication()).remove(logId)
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
                }
            }
        }
    }

    private suspend fun syncRenamedPeerChatThread(
        previous: Credential?,
        updated: Credential,
    ) {
        val updatedPeer = P2pIdentityStore.credentialToPeer(updated)
        if (updatedPeer.peerId.isBlank()) return
        val newDisplayName =
            updatedPeer.name
                .ifBlank { updatedPeer.deviceName }
                .ifBlank { "Peer ${updatedPeer.peerId.take(6)}" }
        val newChatId = ChatNotificationHelper.normalizeChatKey(newDisplayName)
        val previousChatId =
            previous?.let { prevCred ->
                val prevPeer = P2pIdentityStore.credentialToPeer(prevCred)
                val prevDisplayName = prevPeer.name.ifBlank { prevPeer.deviceName }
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
        chatRepository.renamePeerChatThread(
            peerId = updatedPeer.peerId,
            oldChatIds = oldChatIds,
            newChatId = newChatId,
            newChatTitle = newDisplayName,
            activePeerIds = activePeerIds,
        )

        if (oldChatIds.isNotEmpty()) {
            ChatNotificationHelper.cancelChatNotifications(
                getApplication(),
                oldChatIds + listOfNotNull(previous?.name),
            )
        }
    }

    fun deleteCredential(
        id: String,
        deletePeerChatHistory: Boolean = false,
    ) {
        persistentMutationScope.launch {
            withContext(NonCancellable) {
                val existing =
                    if (deletePeerChatHistory) {
                        credentialRepository.getCredentialById(id)
                    } else {
                        null
                    }
                credentialRepository.deleteCredential(id)
                if (existing != null && existing.type.equals(CredentialType.P2P_PEER, ignoreCase = true)) {
                    val peer = P2pIdentityStore.credentialToPeer(existing)
                    if (peer.peerId.isNotBlank()) {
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
                        }
                    }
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
        } catch (_: Exception) {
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
                globalWorkflowsEnabled = current.globalWorkflowsEnabled,
                dismissedBiometricBanner = current.dismissedBiometricBanner,
                themeMode = current.themeMode,
                themePalette = current.themePalette,
                p2pServerEnabled = current.p2pServerEnabled,
                p2pListenPort = current.p2pListenPort,
                p2pNetworkMode = current.p2pNetworkMode,
                enableSmartChatActions = current.enableSmartChatActions,
                p2pChatRequireVpn = current.p2pChatRequireVpn,
                p2pChatRequireHealthCheck = current.p2pChatRequireHealthCheck,
                p2pChatPreconditionIds = current.p2pChatPreconditionIds,
                p2pChatMaxAutoRetries = current.p2pChatMaxAutoRetries,
                p2pChatRetryIntervalSeconds = current.p2pChatRetryIntervalSeconds,
                p2pChatQueueTimeoutMinutes = current.p2pChatQueueTimeoutMinutes,
            )
        settingsRepo.saveSettings(settings)
    }

    @androidx.annotation.VisibleForTesting
    internal fun cancelViewModelScopeForTest() {
        viewModelScope.coroutineContext.cancelChildren()
    }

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

        @androidx.annotation.VisibleForTesting
        internal suspend fun awaitPendingMutationsForTest() {
            val children = persistentMutationScope.coroutineContext[Job]?.children?.toList().orEmpty()
            children.joinAll()
        }

        @androidx.annotation.VisibleForTesting
        internal suspend fun cancelPendingMutationsForTest() {
            val children = persistentMutationScope.coroutineContext[Job]?.children?.toList().orEmpty()
            children.forEach { it.cancel() }
            children.joinAll()
        }
    }
}
