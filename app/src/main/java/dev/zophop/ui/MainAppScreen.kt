package dev.zophop.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.core.ui.components.BiometricAuthHelper
import dev.zophop.core.ui.components.CancelExecutionConfirmDialog
import dev.zophop.core.ui.components.ZopHopSpriteBackdrop
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatThreadSummary
import dev.zophop.data.MessageEntity
import dev.zophop.data.PreconditionEntity
import dev.zophop.domain.engine.NodeStepState
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Workflow
import dev.zophop.feature.backup.ExportBackupDialog
import dev.zophop.feature.backup.ImportBackupDialog
import dev.zophop.ui.chats.ChatDetailScreen
import dev.zophop.ui.chats.ChatsScreen
import dev.zophop.ui.chats.ConnectedChatDevice
import dev.zophop.ui.chats.NewChatDevicesScreen
import dev.zophop.ui.chats.buildConnectedChatDevices
import dev.zophop.ui.chats.findConnectedDeviceForChat
import dev.zophop.ui.credentials.CredentialsScreen
import dev.zophop.ui.p2p.P2pPeerDeliveryPolicyDialog
import dev.zophop.ui.preconditions.PreconditionEditorScreen
import dev.zophop.ui.preconditions.PreconditionsScreen
import dev.zophop.ui.workflows.TestRunLogBottomSheet
import dev.zophop.ui.workflows.WorkflowEditorScreen
import dev.zophop.ui.workflows.WorkflowLogsBottomSheet
import dev.zophop.ui.workflows.WorkflowsListScreen
import dev.zophop.ui.workflows.formatCountdownDuration
import dev.zophop.ui.workflows.rememberCountdownSeconds
import kotlinx.coroutines.flow.flowOf

enum class AppTab {
    WORKFLOWS,
    CHATS,
    PRECONDITIONS,
    CREDENTIALS,
    SETTINGS,
}

data class ChatOpenTarget(
    val chatId: String,
    val chatTitle: String,
    val targetMessageId: String? = null,
    val highlightQuery: String = "",
)

sealed class MainScreenDestination {
    object MainTabs : MainScreenDestination()

    object NewChat : MainScreenDestination()

    data class EditWorkflow(
        val workflow: Workflow,
    ) : MainScreenDestination()

    data class ViewLogs(
        val workflow: Workflow,
        val initialTab: Int = 0,
    ) : MainScreenDestination()

    data class EditPrecondition(
        val precondition: PreconditionEntity?,
    ) : MainScreenDestination()

    data class ViewChat(
        val chatId: String,
        val chatTitle: String,
        val targetMessageId: String? = null,
        val highlightQuery: String = "",
    ) : MainScreenDestination()
}

@Suppress("CyclomaticComplexMethod")
@Composable
fun MainAppScreen(
    viewModel: MainViewModel,
    hasSmsPermission: Boolean,
    onRequestSmsPermission: () -> Unit,
    hasNotificationPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
) {
    var selectedTab by rememberSaveable { mutableStateOf(AppTab.WORKFLOWS) }
    var activeEditingWorkflow by remember { mutableStateOf<Workflow?>(null) }
    var activeLogsWorkflow by remember { mutableStateOf<Workflow?>(null) }
    var activeLogsInitialTab by rememberSaveable { mutableIntStateOf(0) }
    var activeEditingPrecondition by remember { mutableStateOf<PreconditionEntity?>(null) }
    var showAddPreconditionScreen by remember { mutableStateOf(false) }
    var activeCreatePreconditionCallback by remember { mutableStateOf<((PreconditionEntity) -> Unit)?>(null) }
    var showNewChatScreen by remember { mutableStateOf(false) }
    var activeChatThread by remember { mutableStateOf<ChatOpenTarget?>(null) }
    var isChatSearchActive by rememberSaveable { mutableStateOf(false) }
    var chatSearchQuery by rememberSaveable { mutableStateOf("") }
    var showClearAllChatsDialog by remember { mutableStateOf(false) }

    val uiState by viewModel.uiState.collectAsState()
    val workflows by viewModel.workflows.collectAsState()
    val credentials by viewModel.credentials.collectAsState()
    val preconditions by viewModel.preconditions.collectAsState()
    val chatThreads by viewModel.chatThreads.collectAsState()
    val unreadChatCount by viewModel.unreadChatCount.collectAsState()
    val searchedChatMessages by
        remember(isChatSearchActive, chatSearchQuery) {
            if (isChatSearchActive && chatSearchQuery.isNotBlank()) {
                viewModel.searchChatMessages(chatSearchQuery)
            } else {
                flowOf(emptyList())
            }
        }.collectAsState(initial = emptyList())
    val discoveredMdnsPeers by viewModel.discoveredMdnsPeers.collectAsState()
    val peerReachability by viewModel.peerReachability.collectAsState()
    val isRefreshingConnectedDevices by viewModel.isRefreshingConnectedDevices.collectAsState()
    val connectedChatDevices =
        remember(credentials, discoveredMdnsPeers, peerReachability, chatThreads) {
            buildConnectedChatDevices(
                credentials = credentials,
                discoveredMdnsPeers = discoveredMdnsPeers,
                peerReachability = peerReachability,
                chatThreads = chatThreads,
            )
        }
    val activeExecutionState by viewModel.activeExecutionState.collectAsState()
    val targetExecutingWorkflowId by viewModel.targetExecutingWorkflowId.collectAsState()
    val selectedChatToOpen by viewModel.selectedChatToOpen.collectAsState()
    val queuedMessages by viewModel.queuedMessages.collectAsState()
    val queuedWorkflowLogs by viewModel.queuedWorkflowLogs.collectAsState()
    val queuedChatMessageCount by viewModel.queuedChatMessageCount.collectAsState()
    val totalQueuedCount = queuedMessages.size + queuedWorkflowLogs.size + queuedChatMessageCount
    val queuedWorkflowIds = remember(queuedWorkflowLogs) { queuedWorkflowLogs.map { it.workflowId }.toSet() }
    var showActiveExecutionSheet by remember { mutableStateOf(false) }
    var showExportBackupDialog by remember { mutableStateOf(false) }
    var showImportBackupDialog by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(uiState.selectedWorkflowForLogs) {
        if (uiState.selectedWorkflowForLogs != null) {
            activeLogsInitialTab = uiState.selectedWorkflowLogsInitialTab
            activeLogsWorkflow = uiState.selectedWorkflowForLogs
            viewModel.clearSelectedWorkflowForLogs()
        }
    }

    androidx.compose.runtime.LaunchedEffect(targetExecutingWorkflowId) {
        if (!targetExecutingWorkflowId.isNullOrBlank()) {
            activeEditingWorkflow = null
            activeLogsWorkflow = null
            showAddPreconditionScreen = false
            activeEditingPrecondition = null
            showNewChatScreen = false
            activeChatThread = null
            selectedTab = AppTab.WORKFLOWS
            showActiveExecutionSheet = true
            viewModel.clearTargetExecutingWorkflowId()
        }
    }

    androidx.compose.runtime.LaunchedEffect(selectedChatToOpen) {
        val targetChat = selectedChatToOpen
        if (targetChat != null) {
            activeEditingWorkflow = null
            activeLogsWorkflow = null
            showAddPreconditionScreen = false
            activeEditingPrecondition = null
            showActiveExecutionSheet = false
            showNewChatScreen = false
            selectedTab = AppTab.CHATS
            activeChatThread = ChatOpenTarget(targetChat.first, targetChat.second)
            viewModel.clearSelectedChatToOpen()
        }
    }

    LaunchedEffect(selectedTab, showNewChatScreen, connectedChatDevices.size) {
        if ((selectedTab == AppTab.CHATS || showNewChatScreen) && connectedChatDevices.isNotEmpty()) {
            viewModel.refreshConnectedDevicesStatus()
        }
    }

    val currentDestination: MainScreenDestination =
        remember(
            activeEditingWorkflow,
            activeLogsWorkflow,
            showAddPreconditionScreen,
            activeEditingPrecondition,
            showNewChatScreen,
            activeChatThread,
        ) {
            when {
                activeEditingWorkflow != null -> MainScreenDestination.EditWorkflow(activeEditingWorkflow!!)
                activeLogsWorkflow != null -> MainScreenDestination.ViewLogs(activeLogsWorkflow!!, activeLogsInitialTab)
                showAddPreconditionScreen || activeEditingPrecondition != null ->
                    MainScreenDestination.EditPrecondition(
                        activeEditingPrecondition,
                    )
                activeChatThread != null ->
                    MainScreenDestination.ViewChat(
                        chatId = activeChatThread!!.chatId,
                        chatTitle = activeChatThread!!.chatTitle,
                        targetMessageId = activeChatThread!!.targetMessageId,
                        highlightQuery = activeChatThread!!.highlightQuery,
                    )
                showNewChatScreen -> MainScreenDestination.NewChat
                else -> MainScreenDestination.MainTabs
            }
        }

    // Only intercept back navigation at root when on a secondary tab
    BackHandler(enabled = currentDestination is MainScreenDestination.MainTabs && selectedTab != AppTab.WORKFLOWS) {
        isChatSearchActive = false
        chatSearchQuery = ""
        selectedTab = AppTab.WORKFLOWS
    }
    BackHandler(
        enabled =
            currentDestination is MainScreenDestination.MainTabs &&
                selectedTab == AppTab.CHATS &&
                isChatSearchActive,
    ) {
        isChatSearchActive = false
        chatSearchQuery = ""
    }

    AnimatedContent(
        targetState = currentDestination,
        transitionSpec = {
            if (targetState is MainScreenDestination.MainTabs) {
                // Popping back to tabs: Slide out to right
                (fadeIn(animationSpec = tween(220)) + slideInHorizontally(animationSpec = tween(220)) { -it / 3 }) togetherWith
                    (fadeOut(animationSpec = tween(180)) + slideOutHorizontally(animationSpec = tween(180)) { it })
            } else {
                // Pushing new screen: Slide in from right
                (fadeIn(animationSpec = tween(220)) + slideInHorizontally(animationSpec = tween(220)) { it }) togetherWith
                    (fadeOut(animationSpec = tween(180)) + slideOutHorizontally(animationSpec = tween(180)) { -it / 3 })
            }
        },
        label = "ScreenDestinationTransition",
    ) { destination ->
        when (destination) {
            is MainScreenDestination.EditWorkflow -> {
                WorkflowEditorScreen(
                    workflow = destination.workflow,
                    credentials = credentials,
                    vaultPreconditions = preconditions,
                    hasNotificationListenerPermission = uiState.hasNotificationListenerPermission,
                    hasPostNotificationsPermission = hasNotificationPermission,
                    hasSmsPermission = hasSmsPermission,
                    isLockEnabled = uiState.lockCredentialsWithBiometric,
                    onBack = { activeEditingWorkflow = null },
                    onSaveWorkflow = { updated ->
                        viewModel.saveWorkflow(updated)
                        activeEditingWorkflow = null
                    },
                    onTestRunWorkflow = { wf, callback ->
                        viewModel.testRunWorkflow(wf, callback)
                    },
                    onTestRunWorkflowWithProgress = { wf, onProgress, onResult ->
                        viewModel.testRunWorkflowWithProgress(wf, onProgress, onResult)
                    },
                    onCancelWorkflowExecution = { id ->
                        viewModel.cancelWorkflowExecution(id)
                    },
                    onSaveCredential = { newCred ->
                        viewModel.saveCredential(newCred)
                    },
                    onRequestCreatePrecondition = { onCreated ->
                        activeCreatePreconditionCallback = onCreated
                    },
                )
            }
            is MainScreenDestination.ViewLogs -> {
                WorkflowLogsBottomSheet(
                    workflow = destination.workflow,
                    logsFlow = viewModel.getLogsForWorkflow(destination.workflow.id),
                    onClearLogs = { viewModel.clearLogsForWorkflow(destination.workflow.id) },
                    onDeleteExecutionLog = { id -> viewModel.deleteExecutionLog(id) },
                    onRetryWorkflowFromFailedNode = { wf, failedNodeId, originalLogId, onProgress, onResult ->
                        viewModel.retryWorkflowFromFailedNode(wf, failedNodeId, originalLogId, onProgress, onResult)
                    },
                    queuedMessages = queuedMessages,
                    onRetryQueuedWorkflow = { log -> viewModel.retryQueuedWorkflow(log) },
                    onCancelQueuedWorkflowLog = { id -> viewModel.cancelQueuedWorkflowExecution(id) },
                    onRetryQueuedMessage = { id -> viewModel.retryMessage(id) { _, _ -> } },
                    onCancelQueuedMessage = { id -> viewModel.deleteQueuedMessage(id) },
                    onProcessQueueNow = { viewModel.processQueueNow() },
                    initialTab = destination.initialTab,
                    onDismiss = { activeLogsWorkflow = null },
                )
            }
            is MainScreenDestination.EditPrecondition -> {
                PreconditionEditorScreen(
                    precondition = destination.precondition,
                    credentials = credentials,
                    isLockEnabled = uiState.lockCredentialsWithBiometric,
                    onTestPreconditionWithProgress = { entity, onProgress, onResult ->
                        viewModel.testPreconditionWithProgress(entity, onProgress, onResult)
                    },
                    onCancelTestPrecondition = { id ->
                        viewModel.cancelPreconditionTest(id)
                    },
                    onDismiss = {
                        showAddPreconditionScreen = false
                        activeEditingPrecondition = null
                    },
                    onSave = { entity ->
                        viewModel.savePrecondition(entity)
                        showAddPreconditionScreen = false
                        activeEditingPrecondition = null
                    },
                )
            }
            is MainScreenDestination.NewChat -> {
                NewChatDevicesScreen(
                    devices = connectedChatDevices,
                    isRefreshing = isRefreshingConnectedDevices,
                    onRefresh = { viewModel.refreshConnectedDevicesStatus() },
                    onSelectDevice = { device ->
                        showNewChatScreen = false
                        viewModel.markChatAsRead(device.chatId)
                        activeChatThread = ChatOpenTarget(device.chatId, device.displayName)
                    },
                    onBack = { showNewChatScreen = false },
                )
            }
            is MainScreenDestination.ViewChat -> {
                val connectedDevice =
                    remember(destination.chatId, destination.chatTitle, connectedChatDevices) {
                        findConnectedDeviceForChat(destination.chatId, destination.chatTitle, connectedChatDevices)
                    }
                val effectiveChatId = connectedDevice?.chatId ?: destination.chatId
                val effectiveChatTitle =
                    connectedDevice?.displayName?.ifBlank { destination.chatTitle } ?: destination.chatTitle
                val chatMessages by
                    remember(effectiveChatId) {
                        viewModel.getChatMessages(effectiveChatId)
                    }.collectAsState(initial = emptyList())
                val externalReplyVersion by viewModel.externalReplyTargetsVersion.collectAsState()
                val canReplyExternal =
                    remember(effectiveChatId, effectiveChatTitle, chatMessages, externalReplyVersion, connectedDevice) {
                        connectedDevice == null &&
                            viewModel.hasExternalReplyTarget(
                                chatId = effectiveChatId,
                                chatTitle = effectiveChatTitle,
                                messages = chatMessages,
                            )
                    }
                val rawAliases =
                    remember(destination.chatId, destination.chatTitle) {
                        setOf(destination.chatId, destination.chatTitle)
                            .filter { it.isNotBlank() }
                            .toSet()
                    }
                var showPeerPolicyDialog by remember { mutableStateOf(false) }
                val chatContext = LocalContext.current
                ChatDetailScreen(
                    chatId = effectiveChatId,
                    chatTitle = effectiveChatTitle,
                    messages = chatMessages,
                    connectedDevice = connectedDevice,
                    extraAliases = rawAliases,
                    targetMessageId = destination.targetMessageId,
                    searchHighlightQuery = destination.highlightQuery,
                    isRefreshingDevice = isRefreshingConnectedDevices,
                    enableContextualActions = uiState.enableSmartChatActions,
                    onRefreshDeviceStatus = { viewModel.refreshConnectedDevicesStatus() },
                    onSendMessage =
                        when {
                            connectedDevice != null -> { text ->
                                viewModel.sendDirectChatMessageToPeer(
                                    peer = connectedDevice.peer,
                                    chatId = effectiveChatId,
                                    chatTitle = effectiveChatTitle,
                                    body = text,
                                )
                            }
                            canReplyExternal -> { text ->
                                viewModel.sendExternalNotificationReply(
                                    chatId = effectiveChatId,
                                    chatTitle = effectiveChatTitle,
                                    messages = chatMessages,
                                    body = text,
                                )
                            }
                            else -> null
                        },
                    onRetryMessage = { msgId -> viewModel.retryChatMessage(msgId) },
                    onRetryAllQueued = { viewModel.retryQueuedChatMessages(effectiveChatId) },
                    onCancelQueuedMessage = { msgId -> viewModel.cancelQueuedChatMessage(msgId) },
                    onOpenDeliveryPolicy =
                        if (connectedDevice != null) {
                            {
                                if (uiState.lockCredentialsWithBiometric) {
                                    BiometricAuthHelper.requestBiometricUnlock(
                                        context = chatContext,
                                        title = "Unlock Queue & Precondition Rules",
                                        subtitle = "Authenticate to view or modify queue & precondition rules for ${connectedDevice.displayName}.",
                                        onSuccess = { showPeerPolicyDialog = true },
                                        onError = { message ->
                                            Toast.makeText(chatContext, message, Toast.LENGTH_SHORT).show()
                                        },
                                    )
                                } else {
                                    showPeerPolicyDialog = true
                                }
                            }
                        } else {
                            null
                        },
                    onBack = { activeChatThread = null },
                    onMarkAsRead = { viewModel.markChatAsRead(effectiveChatId) },
                    onDeleteMessage = { msgId -> viewModel.deleteChatMessage(msgId) },
                    onDeleteChat = { viewModel.deleteChatThread(effectiveChatId) },
                )
                if (showPeerPolicyDialog && connectedDevice != null) {
                    P2pPeerDeliveryPolicyDialog(
                        peer = connectedDevice.peer,
                        globalRequireVpn = uiState.p2pChatRequireVpn,
                        globalRequireHealthCheck = uiState.p2pChatRequireHealthCheck,
                        globalPreconditionIds = uiState.p2pChatPreconditionIds,
                        globalMaxAutoRetries = uiState.p2pChatMaxAutoRetries,
                        availablePreconditions = preconditions,
                        onDismiss = { showPeerPolicyDialog = false },
                        onSave = { reqVpn, reqHealth, precIds, maxRetries ->
                            viewModel.updatePeerDeliveryPolicy(
                                peerId = connectedDevice.peer.peerId,
                                requireVpnOverride = reqVpn,
                                requireHealthCheckOverride = reqHealth,
                                preconditionIds = precIds,
                                maxAutoRetriesOverride = maxRetries,
                            )
                            showPeerPolicyDialog = false
                        },
                    )
                }
            }
            is MainScreenDestination.MainTabs -> {
                ZopHopSpriteBackdrop(seedKey = "tab_${selectedTab.name}") {
                    Scaffold(
                        containerColor = Color.Transparent,
                        topBar = {
                            MainTopAppBar(
                                selectedTab = selectedTab,
                                workflows = workflows,
                                unreadChatCount = unreadChatCount,
                                hasAnyChats = chatThreads.isNotEmpty(),
                                isChatSearchActive = isChatSearchActive,
                                chatSearchQuery = chatSearchQuery,
                                onOpenChatSearch = { isChatSearchActive = true },
                                onCloseChatSearch = {
                                    isChatSearchActive = false
                                    chatSearchQuery = ""
                                },
                                onChatSearchQueryChange = { chatSearchQuery = it },
                                onMarkAllChatsRead = { viewModel.markAllChatsAsRead() },
                                onRequestClearAllChats = { showClearAllChatsDialog = true },
                                preconditions = preconditions,
                                credentials = credentials,
                                isEngineEnabled = uiState.isEnabled,
                                queuedCount = totalQueuedCount,
                                onExportBackup = { showExportBackupDialog = true },
                                onImportBackup = { showImportBackupDialog = true },
                            )
                        },
                        bottomBar = {
                            MainBottomNavigationBar(
                                selectedTab = selectedTab,
                                unreadChatCount = unreadChatCount,
                                onTabSelected = { newTab ->
                                    if (newTab != AppTab.CHATS) {
                                        isChatSearchActive = false
                                        chatSearchQuery = ""
                                    }
                                    selectedTab = newTab
                                },
                            )
                        },
                        floatingActionButton = {
                            if (selectedTab == AppTab.CHATS && !isChatSearchActive) {
                                FloatingActionButton(
                                    onClick = { showNewChatScreen = true },
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Chat,
                                        contentDescription = "New chat",
                                    )
                                }
                            }
                        },
                    ) { innerPadding ->
                        Column(
                            modifier =
                                Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                                    .consumeWindowInsets(innerPadding),
                        ) {
                            activeExecutionState?.let { activeState ->
                                ActiveExecutionBanner(
                                    activeState = activeState,
                                    onViewSheet = { showActiveExecutionSheet = true },
                                    onCancelExecution = { viewModel.cancelWorkflowExecution(activeState.workflowId) },
                                )
                            }

                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .weight(1f),
                            ) {
                                MainTabContent(
                                    selectedTab = selectedTab,
                                    viewModel = viewModel,
                                    workflows = workflows,
                                    chatThreads = chatThreads,
                                    connectedChatDevices = connectedChatDevices,
                                    chatSearchQuery = if (isChatSearchActive) chatSearchQuery else "",
                                    searchedChatMessages = searchedChatMessages,
                                    preconditions = preconditions,
                                    credentials = credentials,
                                    queuedMessages = queuedMessages,
                                    queuedWorkflowIds = queuedWorkflowIds,
                                    hasSmsPermission = hasSmsPermission,
                                    onRequestSmsPermission = onRequestSmsPermission,
                                    hasNotificationPermission = hasNotificationPermission,
                                    onRequestNotificationPermission = onRequestNotificationPermission,
                                    onEditWorkflow = { activeEditingWorkflow = it },
                                    onOpenChat = { thread ->
                                        viewModel.markChatAsRead(thread.chatId)
                                        activeChatThread = ChatOpenTarget(thread.chatId, thread.chatTitle)
                                    },
                                    onOpenSearchedMessage = { msg ->
                                        val linkedDevice =
                                            findConnectedDeviceForChat(
                                                msg.chatId,
                                                msg.chatTitle,
                                                connectedChatDevices,
                                            )
                                        val effectiveChatId = linkedDevice?.chatId ?: msg.chatId
                                        val effectiveTitle =
                                            linkedDevice?.displayName?.ifBlank { msg.chatTitle } ?: msg.chatTitle
                                        viewModel.markChatAsRead(effectiveChatId)
                                        activeChatThread =
                                            ChatOpenTarget(
                                                chatId = effectiveChatId,
                                                chatTitle = effectiveTitle,
                                                targetMessageId = msg.id,
                                                highlightQuery = chatSearchQuery.trim(),
                                            )
                                    },
                                    onViewLogs = {
                                        activeLogsInitialTab = 0
                                        activeLogsWorkflow = it
                                    },
                                    onViewQueue = {
                                        activeLogsInitialTab = 1
                                        activeLogsWorkflow = it
                                    },
                                    onEditPrecondition = { activeEditingPrecondition = it },
                                    onProcessQueueNow = { viewModel.processQueueNow() },
                                    isLockEnabled = uiState.lockCredentialsWithBiometric,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showActiveExecutionSheet && activeExecutionState != null) {
        val activeState = activeExecutionState!!
        val wf = workflows.find { it.id == activeState.workflowId }
        TestRunLogBottomSheet(
            workflowName = wf?.name ?: activeState.workflowName,
            steps = activeState.steps,
            isTesting = activeState.isExecuting,
            onCancelExecution = { viewModel.cancelWorkflowExecution(activeState.workflowId) },
            onDismiss = { showActiveExecutionSheet = false },
        )
    }

    if (activeCreatePreconditionCallback != null) {
        PreconditionEditorScreen(
            precondition = null,
            credentials = credentials,
            isLockEnabled = uiState.lockCredentialsWithBiometric,
            onTestPreconditionWithProgress = { entity, onProgress, onResult ->
                viewModel.testPreconditionWithProgress(entity, onProgress, onResult)
            },
            onCancelTestPrecondition = { id ->
                viewModel.cancelPreconditionTest(id)
            },
            onDismiss = { activeCreatePreconditionCallback = null },
            onSave = { newPrec ->
                viewModel.savePrecondition(newPrec)
                activeCreatePreconditionCallback?.invoke(newPrec)
                activeCreatePreconditionCallback = null
            },
        )
    }

    if (showExportBackupDialog) {
        ExportBackupDialog(
            backupService = viewModel.backupService,
            isBiometricLockEnabled = uiState.lockCredentialsWithBiometric,
            workflowsCount = workflows.size,
            credentialsCount = credentials.size,
            preconditionsCount = preconditions.size,
            onDismiss = { showExportBackupDialog = false },
        )
    }

    if (showImportBackupDialog) {
        ImportBackupDialog(
            backupService = viewModel.backupService,
            isBiometricLockEnabled = uiState.lockCredentialsWithBiometric,
            onDismiss = { showImportBackupDialog = false },
        )
    }

    if (showClearAllChatsDialog) {
        AlertDialog(
            onDismissRequest = { showClearAllChatsDialog = false },
            title = { Text("Clear All Chats?") },
            text = {
                Text(
                    "This will permanently delete all stored chat threads and messages.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearAllChats()
                        isChatSearchActive = false
                        chatSearchQuery = ""
                        showClearAllChatsDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Clear All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllChatsDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun MainTopAppBar(
    selectedTab: AppTab,
    workflows: List<Workflow>,
    unreadChatCount: Int,
    hasAnyChats: Boolean,
    isChatSearchActive: Boolean,
    chatSearchQuery: String,
    onOpenChatSearch: () -> Unit,
    onCloseChatSearch: () -> Unit,
    onChatSearchQueryChange: (String) -> Unit,
    onMarkAllChatsRead: () -> Unit,
    onRequestClearAllChats: () -> Unit,
    preconditions: List<PreconditionEntity>,
    credentials: List<Credential>,
    isEngineEnabled: Boolean,
    queuedCount: Int = 0,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
) {
    if (selectedTab == AppTab.CHATS && isChatSearchActive) {
        ChatSearchTopAppBar(
            chatSearchQuery = chatSearchQuery,
            onCloseChatSearch = onCloseChatSearch,
            onChatSearchQueryChange = onChatSearchQueryChange,
        )
    } else {
        MainDefaultTopAppBar(
            selectedTab = selectedTab,
            workflows = workflows,
            unreadChatCount = unreadChatCount,
            hasAnyChats = hasAnyChats,
            onOpenChatSearch = onOpenChatSearch,
            onMarkAllChatsRead = onMarkAllChatsRead,
            onRequestClearAllChats = onRequestClearAllChats,
            preconditions = preconditions,
            credentials = credentials,
            isEngineEnabled = isEngineEnabled,
            queuedCount = queuedCount,
            onExportBackup = onExportBackup,
            onImportBackup = onImportBackup,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatSearchTopAppBar(
    chatSearchQuery: String,
    onCloseChatSearch: () -> Unit,
    onChatSearchQueryChange: (String) -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }
    TopAppBar(
        title = {
            TextField(
                value = chatSearchQuery,
                onValueChange = onChatSearchQueryChange,
                placeholder = { Text("Search chats or messages") },
                singleLine = true,
                colors =
                    TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
            )
        },
        navigationIcon = {
            IconButton(onClick = onCloseChatSearch) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Close chat search",
                )
            }
        },
        actions = {
            if (chatSearchQuery.isNotEmpty()) {
                IconButton(onClick = { onChatSearchQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Default.Clear,
                        contentDescription = "Clear search",
                    )
                }
            }
        },
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainDefaultTopAppBar(
    selectedTab: AppTab,
    workflows: List<Workflow>,
    unreadChatCount: Int,
    hasAnyChats: Boolean,
    onOpenChatSearch: () -> Unit,
    onMarkAllChatsRead: () -> Unit,
    onRequestClearAllChats: () -> Unit,
    preconditions: List<PreconditionEntity>,
    credentials: List<Credential>,
    isEngineEnabled: Boolean,
    queuedCount: Int,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
) {
    val visibleCredentialCount =
        remember(credentials) {
            credentials.count { !it.type.equals(CredentialType.P2P_IDENTITY, ignoreCase = true) }
        }

    TopAppBar(
        title = {
            MainTopBarTitle(
                selectedTab = selectedTab,
                workflows = workflows,
                preconditions = preconditions,
                visibleCredentialCount = visibleCredentialCount,
                isEngineEnabled = isEngineEnabled,
                queuedCount = queuedCount,
            )
        },
        actions = {
            val chipText =
                when (selectedTab) {
                    AppTab.WORKFLOWS -> "${workflows.size} Workflows"
                    AppTab.PRECONDITIONS -> "${preconditions.size} Rules"
                    AppTab.CREDENTIALS -> "$visibleCredentialCount Keys"
                    else -> null
                }
            if (chipText != null) {
                SuggestionChip(
                    onClick = {},
                    label = {
                        Text(
                            text = chipText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    colors =
                        SuggestionChipDefaults.suggestionChipColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    modifier = Modifier.padding(end = 4.dp),
                )
            }

            if (selectedTab == AppTab.CHATS) {
                IconButton(onClick = onOpenChatSearch) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search chats",
                    )
                }
            }

            MainTopBarOverflowMenu(
                selectedTab = selectedTab,
                unreadChatCount = unreadChatCount,
                hasAnyChats = hasAnyChats,
                onMarkAllChatsRead = onMarkAllChatsRead,
                onRequestClearAllChats = onRequestClearAllChats,
                onExportBackup = onExportBackup,
                onImportBackup = onImportBackup,
            )
        },
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
    )
}

@Composable
private fun MainTopBarTitle(
    selectedTab: AppTab,
    workflows: List<Workflow>,
    preconditions: List<PreconditionEntity>,
    visibleCredentialCount: Int,
    isEngineEnabled: Boolean,
    queuedCount: Int,
) {
    Column {
        Text(
            text =
                when (selectedTab) {
                    AppTab.WORKFLOWS -> "Workflows"
                    AppTab.CHATS -> "Chats"
                    AppTab.PRECONDITIONS -> "Preconditions"
                    AppTab.CREDENTIALS -> "Credentials"
                    AppTab.SETTINGS -> "Settings & Permissions"
                },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        when (selectedTab) {
            AppTab.WORKFLOWS -> {
                val autoActiveCount =
                    workflows.count {
                        it.isEnabled && it.nodes.firstOrNull()?.type != NodeType.MANUAL_TRIGGER
                    }
                val manualCount = workflows.count { it.nodes.firstOrNull()?.type == NodeType.MANUAL_TRIGGER }
                val queuedSuffix = if (queuedCount > 0) " • ⏳ $queuedCount Queued" else ""
                Text(
                    text = "$autoActiveCount Auto Active • $manualCount Manual$queuedSuffix",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AppTab.PRECONDITIONS -> {
                val activeCount = preconditions.count { it.isEnabled }
                Text(
                    text = "$activeCount Active • ${if (isEngineEnabled) "Engine enabled" else "Engine disabled"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AppTab.CREDENTIALS -> {
                Text(
                    text = "$visibleCredentialCount Credentials Stored",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> {}
        }
    }
}

@Composable
private fun MainTopBarOverflowMenu(
    selectedTab: AppTab,
    unreadChatCount: Int,
    hasAnyChats: Boolean,
    onMarkAllChatsRead: () -> Unit,
    onRequestClearAllChats: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }

    Box {
        IconButton(onClick = { showMenu = true }) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = if (selectedTab == AppTab.CHATS) "More options" else "Backup and Data Options",
            )
        }
        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
        ) {
            if (selectedTab == AppTab.CHATS && unreadChatCount > 0) {
                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("Mark all read")
                        }
                    },
                    onClick = {
                        showMenu = false
                        onMarkAllChatsRead()
                    },
                )
            }
            if (selectedTab == AppTab.CHATS && hasAnyChats) {
                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Default.DeleteSweep,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Clear all chats",
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    },
                    onClick = {
                        showMenu = false
                        onRequestClearAllChats()
                    },
                )
            }
            DropdownMenuItem(
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("Export Backup")
                    }
                },
                onClick = {
                    showMenu = false
                    onExportBackup()
                },
            )
            DropdownMenuItem(
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("Import Backup")
                    }
                },
                onClick = {
                    showMenu = false
                    onImportBackup()
                },
            )
        }
    }
}

@Composable
private fun MainBottomNavigationBar(
    selectedTab: AppTab,
    unreadChatCount: Int,
    onTabSelected: (AppTab) -> Unit,
) {
    val itemColors =
        NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
        )
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        NavigationBarItem(
            selected = selectedTab == AppTab.WORKFLOWS,
            onClick = { onTabSelected(AppTab.WORKFLOWS) },
            label = { Text("Workflows", fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
            icon = {
                Icon(
                    imageVector = Icons.Default.AccountTree,
                    contentDescription = "Workflows",
                )
            },
            colors = itemColors,
        )
        NavigationBarItem(
            selected = selectedTab == AppTab.CHATS,
            onClick = { onTabSelected(AppTab.CHATS) },
            label = { Text("Chats", fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
            icon = {
                BadgedBox(
                    badge = {
                        if (unreadChatCount > 0) {
                            Badge {
                                Text(
                                    text = if (unreadChatCount > 99) "99+" else unreadChatCount.toString(),
                                    fontSize = 9.sp,
                                )
                            }
                        }
                    },
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Chat,
                        contentDescription = "Chats",
                    )
                }
            },
            colors = itemColors,
        )
        NavigationBarItem(
            selected = selectedTab == AppTab.PRECONDITIONS,
            onClick = { onTabSelected(AppTab.PRECONDITIONS) },
            label = { Text("Preconditions", fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
            icon = {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = "Preconditions",
                )
            },
            colors = itemColors,
        )
        NavigationBarItem(
            selected = selectedTab == AppTab.CREDENTIALS,
            onClick = { onTabSelected(AppTab.CREDENTIALS) },
            label = { Text("Vault", fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
            icon = {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = "Credentials",
                )
            },
            colors = itemColors,
        )
        NavigationBarItem(
            selected = selectedTab == AppTab.SETTINGS,
            onClick = { onTabSelected(AppTab.SETTINGS) },
            label = { Text("Settings", fontSize = 10.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
            icon = {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Settings",
                )
            },
            colors = itemColors,
        )
    }
}

@Composable
internal fun ActiveExecutionBanner(
    activeState: ActiveExecutionState,
    onViewSheet: () -> Unit,
    onCancelExecution: (() -> Unit)? = null,
) {
    if (!activeState.isExecuting) return
    var showCancelConfirmDialog by remember { mutableStateOf(false) }
    LaunchedEffect(activeState.workflowId, activeState.isExecuting) {
        if (!activeState.isExecuting) {
            showCancelConfirmDialog = false
        }
    }
    val activeStep =
        activeState.steps.lastOrNull { it.state == NodeStepState.EXECUTING }
            ?: activeState.steps.lastOrNull()
    val isQueuedState =
        activeStep?.isQueueWaiting == true ||
            activeStep?.nodeId?.startsWith("queue_waiting") == true
    val countdownSec =
        rememberCountdownSeconds(
            targetAtMs =
                activeStep?.nextRetryAtMs?.takeIf {
                    isQueuedState || activeStep.state == NodeStepState.EXECUTING
                },
        )
    val subtitleText =
        when {
            countdownSec != null && countdownSec > 0L ->
                "Next retry in ${formatCountdownDuration(countdownSec)} • ${activeStep?.logMessage.orEmpty()}"
            countdownSec != null ->
                "Retrying now... • ${activeStep?.logMessage.orEmpty()}"
            else ->
                activeStep?.logMessage ?: "Running..."
        }

    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(12.dp),
        color = if (isQueuedState) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
        tonalElevation = 8.dp,
        shadowElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
            ) {
                if (isQueuedState) {
                    Icon(
                        imageVector = Icons.Default.HourglassTop,
                        contentDescription = "Queued",
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
                Column {
                    Text(
                        text = if (isQueuedState) "⏳ Queued: ${activeState.workflowName}" else "Executing: ${activeState.workflowName}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (isQueuedState) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = (if (isQueuedState) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onTertiaryContainer).copy(alpha = 0.8f),
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onCancelExecution != null) {
                    TextButton(onClick = { showCancelConfirmDialog = true }) {
                        Text(
                            text = "Cancel",
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                TextButton(
                    onClick = onViewSheet,
                ) {
                    Text(
                        text = "View",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        color = if (isQueuedState) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
        }
    }

    if (showCancelConfirmDialog && onCancelExecution != null) {
        CancelExecutionConfirmDialog(
            targetName = activeState.workflowName,
            title = if (isQueuedState) "Cancel Queued Execution?" else "Cancel Running Execution?",
            message =
                if (isQueuedState) {
                    "Are you sure you want to stop this queued execution of '${activeState.workflowName}'?"
                } else {
                    "Are you sure you want to stop this running execution of '${activeState.workflowName}'?"
                },
            onConfirm = onCancelExecution,
            onDismiss = { showCancelConfirmDialog = false },
        )
    }
}

@Composable
private fun MainTabContent(
    selectedTab: AppTab,
    viewModel: MainViewModel,
    workflows: List<Workflow>,
    chatThreads: List<ChatThreadSummary>,
    connectedChatDevices: List<ConnectedChatDevice>,
    chatSearchQuery: String,
    searchedChatMessages: List<ChatMessageEntity>,
    preconditions: List<PreconditionEntity>,
    credentials: List<Credential>,
    queuedMessages: List<MessageEntity> = emptyList(),
    queuedWorkflowIds: Set<String> = emptySet(),
    hasSmsPermission: Boolean,
    onRequestSmsPermission: () -> Unit,
    hasNotificationPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    onEditWorkflow: (Workflow) -> Unit,
    onOpenChat: (ChatThreadSummary) -> Unit,
    onOpenSearchedMessage: (ChatMessageEntity) -> Unit,
    onViewLogs: (Workflow) -> Unit,
    onViewQueue: (Workflow) -> Unit,
    onEditPrecondition: (PreconditionEntity) -> Unit,
    onProcessQueueNow: (() -> Unit)? = null,
    isLockEnabled: Boolean = false,
) {
    when (selectedTab) {
        AppTab.WORKFLOWS -> {
            WorkflowsListScreen(
                workflows = workflows,
                queuedMessages = queuedMessages,
                queuedWorkflowIds = queuedWorkflowIds,
                onToggleWorkflow = { id, enabled ->
                    viewModel.setWorkflowEnabled(id, enabled)
                },
                onDeleteWorkflow = { id ->
                    viewModel.deleteWorkflow(id)
                },
                onEditWorkflow = onEditWorkflow,
                onViewLogs = onViewLogs,
                onViewQueue = onViewQueue,
                onGetLogsForWorkflowFlow = { id -> viewModel.getLogsForWorkflow(id) },
                onClearLogsForWorkflow = { id -> viewModel.clearLogsForWorkflow(id) },
                onDeleteExecutionLog = { id -> viewModel.deleteExecutionLog(id) },
                onProcessQueueNow = onProcessQueueNow,
                onRetryQueuedWorkflow = { log -> viewModel.retryQueuedWorkflow(log) },
                onCancelQueuedWorkflowLog = { id -> viewModel.cancelQueuedWorkflowExecution(id) },
                onRetryQueuedMessage = { id -> viewModel.retryMessage(id) { _, _ -> } },
                onCancelQueuedMessage = { id -> viewModel.deleteQueuedMessage(id) },
                onRetryWorkflowFromFailedNode = { wf, failedNodeId, originalLogId, onProgress, onResult ->
                    viewModel.retryWorkflowFromFailedNode(wf, failedNodeId, originalLogId, onProgress, onResult)
                },
            )
        }
        AppTab.CHATS -> {
            ChatsScreen(
                threads = chatThreads,
                connectedDevices = connectedChatDevices,
                searchQuery = chatSearchQuery,
                matchingMessages = searchedChatMessages,
                hasNotificationPermission = hasNotificationPermission,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onOpenChat = onOpenChat,
                onOpenSearchedMessage = onOpenSearchedMessage,
                onDeleteChat = { chatId -> viewModel.deleteChatThread(chatId) },
            )
        }
        AppTab.PRECONDITIONS -> {
            PreconditionsScreen(
                preconditions = preconditions,
                credentials = credentials,
                workflows = workflows,
                isLockEnabled = isLockEnabled,
                onSavePrecondition = { prec -> viewModel.savePrecondition(prec) },
                onDeletePrecondition = { id -> viewModel.deletePrecondition(id) },
                onTestPreconditionWithProgress = { entity, onProgress, onResult ->
                    viewModel.testPreconditionWithProgress(entity, onProgress, onResult)
                },
                onCancelTestPrecondition = { id ->
                    viewModel.cancelPreconditionTest(id)
                },
                onEditPrecondition = onEditPrecondition,
            )
        }
        AppTab.CREDENTIALS -> {
            CredentialsScreen(
                viewModel = viewModel,
            )
        }
        AppTab.SETTINGS -> {
            SettingsScreen(
                viewModel = viewModel,
                hasSmsPermission = hasSmsPermission,
                onRequestSmsPermission = onRequestSmsPermission,
                hasNotificationPermission = hasNotificationPermission,
                onRequestNotificationPermission = onRequestNotificationPermission,
            )
        }
    }
}
