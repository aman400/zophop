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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import kotlinx.coroutines.launch
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
import dev.zophop.data.ChatMessageType
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.AttachmentPrepResult
import dev.zophop.ui.chats.ChatAttachmentHelper
import dev.zophop.ui.chats.PreparedMediaAttachment
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.core.ui.AppTimeFormat
import dev.zophop.core.ui.LocalAppTimeFormat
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
import dev.zophop.feature.calls.domain.CallCoordinator
import dev.zophop.feature.calls.domain.CallSessionState
import dev.zophop.feature.calls.domain.P2pCallMediaType
import dev.zophop.feature.calls.ui.ActiveCallBanner
import dev.zophop.feature.calls.ui.rememberCallPermissionController
import dev.zophop.feature.chat.domain.ChatsViewModel
import dev.zophop.feature.chat.ui.ChatDetailRoute
import dev.zophop.feature.chat.ui.ChatsRoute
import dev.zophop.feature.chat.ui.NewChatDevicesRoute
import dev.zophop.ui.chats.ChatSortDropdownMenu
import dev.zophop.ui.chats.ChatSortOption
import dev.zophop.ui.chats.ChatThreadFilter
import dev.zophop.ui.chats.ConnectedChatDevice
import dev.zophop.ui.chats.findConnectedDeviceForChat
import dev.zophop.ui.credentials.CredentialSortDropdownMenu
import dev.zophop.ui.credentials.CredentialSortOption
import dev.zophop.ui.credentials.CredentialsScreen
import dev.zophop.ui.p2p.P2pPairingBottomSheet
import dev.zophop.ui.p2p.P2pPeerDeliveryPolicyBottomSheet
import dev.zophop.ui.preconditions.PreconditionCategoryFilter
import dev.zophop.ui.preconditions.PreconditionEditorScreen
import dev.zophop.ui.preconditions.PreconditionSortDropdownMenu
import dev.zophop.ui.preconditions.PreconditionSortOption
import dev.zophop.ui.preconditions.PreconditionsScreen
import dev.zophop.ui.workflows.TestRunLogBottomSheet
import dev.zophop.ui.workflows.WorkflowEditorScreen
import dev.zophop.ui.workflows.WorkflowLogsBottomSheet
import dev.zophop.ui.workflows.WorkflowSortDropdownMenu
import dev.zophop.ui.workflows.WorkflowSortOption
import dev.zophop.ui.workflows.WorkflowStatusFilter
import dev.zophop.ui.workflows.WorkflowsListScreen
import dev.zophop.ui.workflows.formatCountdownDuration
import dev.zophop.ui.workflows.rememberCountdownSeconds
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

enum class AppTab {
    CHATS,
    WORKFLOWS,
    PRECONDITIONS,
    CREDENTIALS,
    SETTINGS,
}

private data class WorkflowControlsState(
    val isSearchActive: Boolean,
    val searchQuery: String,
    val statusFilter: WorkflowStatusFilter,
    val triggerFilter: String?,
    val sortOption: WorkflowSortOption,
    val onOpenSearch: () -> Unit,
    val onCloseSearch: () -> Unit,
    val onSearchQueryChange: (String) -> Unit,
    val onStatusFilterChange: (WorkflowStatusFilter) -> Unit,
    val onTriggerFilterChange: (String?) -> Unit,
    val onSortOptionChange: (WorkflowSortOption) -> Unit,
    val onResetFilters: () -> Unit,
)

private data class PreconditionControlsState(
    val isSearchActive: Boolean,
    val searchQuery: String,
    val categoryFilter: PreconditionCategoryFilter,
    val sortOption: PreconditionSortOption,
    val onOpenSearch: () -> Unit,
    val onCloseSearch: () -> Unit,
    val onSearchQueryChange: (String) -> Unit,
    val onCategoryFilterChange: (PreconditionCategoryFilter) -> Unit,
    val onSortOptionChange: (PreconditionSortOption) -> Unit,
    val onResetFilters: () -> Unit,
)

private data class CredentialControlsState(
    val isSearchActive: Boolean,
    val searchQuery: String,
    val inUseOnly: Boolean,
    val typeFilter: String?,
    val sortOption: CredentialSortOption,
    val onOpenSearch: () -> Unit,
    val onCloseSearch: () -> Unit,
    val onSearchQueryChange: (String) -> Unit,
    val onInUseOnlyChange: (Boolean) -> Unit,
    val onTypeFilterChange: (String?) -> Unit,
    val onSortOptionChange: (CredentialSortOption) -> Unit,
    val onResetFilters: () -> Unit,
)

private data class ChatControlsState(
    val isSearchActive: Boolean,
    val searchQuery: String,
    val threadFilter: ChatThreadFilter,
    val sortOption: ChatSortOption,
    val onOpenSearch: () -> Unit,
    val onCloseSearch: () -> Unit,
    val onSearchQueryChange: (String) -> Unit,
    val onThreadFilterChange: (ChatThreadFilter) -> Unit,
    val onSortOptionChange: (ChatSortOption) -> Unit,
    val onResetFilters: () -> Unit,
)

private data class SettingsControlsState(
    val isSearchActive: Boolean,
    val searchQuery: String,
    val onOpenSearch: () -> Unit,
    val onCloseSearch: () -> Unit,
    val onSearchQueryChange: (String) -> Unit,
)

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

@Suppress("CyclomaticComplexMethod", "LongMethod")
@Composable
fun MainAppScreen(
    viewModel: MainViewModel,
    hasSmsPermission: Boolean,
    onRequestSmsPermission: () -> Unit,
    hasNotificationPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    chatsViewModel: ChatsViewModel? = null,
    callCoordinator: CallCoordinator? = null,
) {
    val resolvedChatsViewModel = chatsViewModel ?: remember(viewModel) { viewModel.createChatsViewModel() }
    if (chatsViewModel == null) {
        DisposableEffect(resolvedChatsViewModel) {
            onDispose { resolvedChatsViewModel.dispose() }
        }
    }
    var selectedTab by rememberSaveable { mutableStateOf(AppTab.CHATS) }
    var activeEditingWorkflow by remember { mutableStateOf<Workflow?>(null) }
    var activeLogsWorkflow by remember { mutableStateOf<Workflow?>(null) }
    var activeLogsInitialTab by rememberSaveable { mutableIntStateOf(0) }
    var activeEditingPrecondition by remember { mutableStateOf<PreconditionEntity?>(null) }
    var showAddPreconditionScreen by remember { mutableStateOf(false) }
    var activeCreatePreconditionCallback by remember { mutableStateOf<((PreconditionEntity) -> Unit)?>(null) }
    var showNewChatScreen by remember { mutableStateOf(false) }
    var showP2pPairingSheet by remember { mutableStateOf(false) }
    var activeChatThread by remember { mutableStateOf<ChatOpenTarget?>(null) }
    var isChatSearchActive by rememberSaveable { mutableStateOf(false) }
    var chatSearchQuery by rememberSaveable { mutableStateOf("") }
    var chatThreadFilter by rememberSaveable { mutableStateOf(ChatThreadFilter.ALL) }
    var chatSortOption by rememberSaveable { mutableStateOf(ChatSortOption.RECENT_DESC) }
    var showClearAllChatsDialog by remember { mutableStateOf(false) }
    var isWorkflowSearchActive by rememberSaveable { mutableStateOf(false) }
    var workflowSearchQuery by rememberSaveable { mutableStateOf("") }
    var workflowStatusFilter by rememberSaveable { mutableStateOf(WorkflowStatusFilter.ALL) }
    var workflowTriggerFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var workflowSortOption by rememberSaveable { mutableStateOf(WorkflowSortOption.CREATED_DESC) }
    var isPreconditionSearchActive by rememberSaveable { mutableStateOf(false) }
    var preconditionSearchQuery by rememberSaveable { mutableStateOf("") }
    var preconditionCategoryFilter by rememberSaveable { mutableStateOf(PreconditionCategoryFilter.ALL) }
    var preconditionSortOption by rememberSaveable { mutableStateOf(PreconditionSortOption.UPDATED_DESC) }
    var isCredentialSearchActive by rememberSaveable { mutableStateOf(false) }
    var credentialSearchQuery by rememberSaveable { mutableStateOf("") }
    var credentialInUseOnly by rememberSaveable { mutableStateOf(false) }
    var credentialTypeFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var credentialSortOption by rememberSaveable { mutableStateOf(CredentialSortOption.NAME_ASC) }
    var isSettingsSearchActive by rememberSaveable { mutableStateOf(false) }
    var settingsSearchQuery by rememberSaveable { mutableStateOf("") }

    val pendingIncomingShare by viewModel.pendingIncomingShare.collectAsState()

    val workflowControls =
        WorkflowControlsState(
            isSearchActive = isWorkflowSearchActive,
            searchQuery = workflowSearchQuery,
            statusFilter = workflowStatusFilter,
            triggerFilter = workflowTriggerFilter,
            sortOption = workflowSortOption,
            onOpenSearch = { isWorkflowSearchActive = true },
            onCloseSearch = {
                isWorkflowSearchActive = false
                workflowSearchQuery = ""
            },
            onSearchQueryChange = { workflowSearchQuery = it },
            onStatusFilterChange = { workflowStatusFilter = it },
            onTriggerFilterChange = { workflowTriggerFilter = it },
            onSortOptionChange = { workflowSortOption = it },
            onResetFilters = {
                isWorkflowSearchActive = false
                workflowSearchQuery = ""
                workflowStatusFilter = WorkflowStatusFilter.ALL
                workflowTriggerFilter = null
                workflowSortOption = WorkflowSortOption.CREATED_DESC
            },
        )

    val preconditionControls =
        PreconditionControlsState(
            isSearchActive = isPreconditionSearchActive,
            searchQuery = preconditionSearchQuery,
            categoryFilter = preconditionCategoryFilter,
            sortOption = preconditionSortOption,
            onOpenSearch = { isPreconditionSearchActive = true },
            onCloseSearch = {
                isPreconditionSearchActive = false
                preconditionSearchQuery = ""
            },
            onSearchQueryChange = { preconditionSearchQuery = it },
            onCategoryFilterChange = { preconditionCategoryFilter = it },
            onSortOptionChange = { preconditionSortOption = it },
            onResetFilters = {
                isPreconditionSearchActive = false
                preconditionSearchQuery = ""
                preconditionCategoryFilter = PreconditionCategoryFilter.ALL
                preconditionSortOption = PreconditionSortOption.UPDATED_DESC
            },
        )

    val credentialControls =
        CredentialControlsState(
            isSearchActive = isCredentialSearchActive,
            searchQuery = credentialSearchQuery,
            inUseOnly = credentialInUseOnly,
            typeFilter = credentialTypeFilter,
            sortOption = credentialSortOption,
            onOpenSearch = { isCredentialSearchActive = true },
            onCloseSearch = {
                isCredentialSearchActive = false
                credentialSearchQuery = ""
            },
            onSearchQueryChange = { credentialSearchQuery = it },
            onInUseOnlyChange = { credentialInUseOnly = it },
            onTypeFilterChange = { credentialTypeFilter = it },
            onSortOptionChange = { credentialSortOption = it },
            onResetFilters = {
                isCredentialSearchActive = false
                credentialSearchQuery = ""
                credentialInUseOnly = false
                credentialTypeFilter = null
                credentialSortOption = CredentialSortOption.NAME_ASC
            },
        )

    val chatControls =
        ChatControlsState(
            isSearchActive = isChatSearchActive,
            searchQuery = chatSearchQuery,
            threadFilter = chatThreadFilter,
            sortOption = chatSortOption,
            onOpenSearch = { isChatSearchActive = true },
            onCloseSearch = {
                isChatSearchActive = false
                chatSearchQuery = ""
            },
            onSearchQueryChange = { chatSearchQuery = it },
            onThreadFilterChange = { chatThreadFilter = it },
            onSortOptionChange = { chatSortOption = it },
            onResetFilters = {
                chatThreadFilter = ChatThreadFilter.ALL
                chatSortOption = ChatSortOption.RECENT_DESC
            },
        )

    val settingsControls =
        SettingsControlsState(
            isSearchActive = isSettingsSearchActive,
            searchQuery = settingsSearchQuery,
            onOpenSearch = { isSettingsSearchActive = true },
            onCloseSearch = {
                isSettingsSearchActive = false
                settingsSearchQuery = ""
            },
            onSearchQueryChange = { settingsSearchQuery = it },
        )

    val uiState by viewModel.uiState.collectAsState()
    val workflowsNullable by viewModel.workflows.collectAsState(initial = null)
    val credentialsNullable by viewModel.credentials.collectAsState(initial = null)
    val preconditionsNullable by viewModel.preconditions.collectAsState(initial = null)
    val chatThreadsNullable by resolvedChatsViewModel.chatThreads.collectAsState(initial = null)

    val isWorkflowsLoading = workflowsNullable == null
    val isCredentialsLoading = credentialsNullable == null
    val isPreconditionsLoading = preconditionsNullable == null

    val workflows = workflowsNullable.orEmpty()
    val credentials = credentialsNullable.orEmpty()
    val preconditions = preconditionsNullable.orEmpty()
    val chatThreads = chatThreadsNullable.orEmpty()
    val unreadChatCount by resolvedChatsViewModel.unreadChatCount.collectAsState()
    val connectedChatDevices by resolvedChatsViewModel.connectedChatDevices.collectAsState()

    if (showP2pPairingSheet) {
        P2pPairingBottomSheet(
            viewModel = viewModel,
            onDismiss = { showP2pPairingSheet = false },
        )
    }

    if (pendingIncomingShare != null) {
        val shareContent = pendingIncomingShare!!
        val chatContext = LocalContext.current
        val coroutineScope = rememberCoroutineScope()
        ShareTargetPickerSheet(
            shareContent = shareContent,
            chatThreads = chatThreads,
            connectedDevices = connectedChatDevices,
            isLoading = chatThreadsNullable == null,
            onSelectTargets = { selectedTargets ->
                val (uris, text) = shareContent
                coroutineScope.launch {
                    val preparedAttachments = mutableListOf<PreparedMediaAttachment>()
                    for (uri in uris) {
                        val mime = chatContext.contentResolver.getType(uri).orEmpty()
                        when {
                            mime.startsWith("image/", ignoreCase = true) -> {
                                when (val res = ChatAttachmentHelper.preparePhotoFromUri(chatContext, uri)) {
                                    is AttachmentPrepResult.Success -> preparedAttachments += res.value
                                    else -> {}
                                }
                            }
                            mime.startsWith("video/", ignoreCase = true) -> {
                                when (val res = ChatAttachmentHelper.prepareVideoFromUri(chatContext, uri)) {
                                    is AttachmentPrepResult.Success -> preparedAttachments += res.value
                                    else -> {}
                                }
                            }
                            else -> {
                                when (val res = ChatAttachmentHelper.prepareFileFromUri(chatContext, uri)) {
                                    is AttachmentPrepResult.Success -> preparedAttachments += res.value
                                    else -> {}
                                }
                            }
                        }
                    }

                    selectedTargets.forEach { (chatId, chatTitle) ->
                        preparedAttachments.forEach { attachment ->
                            val msgType = when {
                                attachment.payload.mimeType.startsWith("image/", ignoreCase = true) -> ChatMessageType.PHOTO
                                attachment.payload.mimeType.startsWith("video/", ignoreCase = true) -> ChatMessageType.VIDEO
                                else -> ChatMessageType.FILE
                            }
                            resolvedChatsViewModel.sendRichChatMessageToPeer(
                                peer = P2pPeerConfig(peerId = chatId, name = chatTitle),
                                chatId = chatId,
                                chatTitle = chatTitle,
                                messageType = msgType,
                                body = "",
                                payload = attachment.payload,
                                mediaBytes = attachment.mediaBytes,
                            )
                        }
                        if (text.isNotBlank()) {
                            resolvedChatsViewModel.sendDirectChatMessageToPeer(
                                peer = P2pPeerConfig(peerId = chatId, name = chatTitle),
                                chatId = chatId,
                                chatTitle = chatTitle,
                                body = text,
                            )
                        }
                    }

                    val first = selectedTargets.firstOrNull()
                    if (first != null) {
                        viewModel.openChatThread(first.first, first.second)
                    }
                    viewModel.clearIncomingShare()
                    Toast.makeText(
                        chatContext,
                        "Shared content sent to ${selectedTargets.size} chat(s)",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
            onDismiss = { viewModel.clearIncomingShare() },
        )
    }
    val activeExecutionState by viewModel.activeExecutionState.collectAsState()
    val targetExecutingWorkflowId by viewModel.targetExecutingWorkflowId.collectAsState()
    val selectedChatToOpen by viewModel.selectedChatToOpen.collectAsState()
    val queuedMessages by viewModel.queuedMessages.collectAsState()
    val queuedWorkflowLogs by viewModel.queuedWorkflowLogs.collectAsState()
    val queuedChatMessageCount by resolvedChatsViewModel.queuedChatMessageCount.collectAsState()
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
            resolvedChatsViewModel.refreshConnectedDevicesStatus()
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
        isPreconditionSearchActive = false
        preconditionSearchQuery = ""
        isCredentialSearchActive = false
        credentialSearchQuery = ""
        isSettingsSearchActive = false
        settingsSearchQuery = ""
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
    BackHandler(
        enabled =
            currentDestination is MainScreenDestination.MainTabs &&
                selectedTab == AppTab.WORKFLOWS &&
                isWorkflowSearchActive,
    ) {
        isWorkflowSearchActive = false
        workflowSearchQuery = ""
    }
    BackHandler(
        enabled =
            currentDestination is MainScreenDestination.MainTabs &&
                selectedTab == AppTab.PRECONDITIONS &&
                isPreconditionSearchActive,
    ) {
        isPreconditionSearchActive = false
        preconditionSearchQuery = ""
    }
    BackHandler(
        enabled =
            currentDestination is MainScreenDestination.MainTabs &&
                selectedTab == AppTab.CREDENTIALS &&
                isCredentialSearchActive,
    ) {
        isCredentialSearchActive = false
        credentialSearchQuery = ""
    }
    BackHandler(
        enabled =
            currentDestination is MainScreenDestination.MainTabs &&
                selectedTab == AppTab.SETTINGS &&
                isSettingsSearchActive,
    ) {
        isSettingsSearchActive = false
        settingsSearchQuery = ""
    }

    val activeCallState by
        (callCoordinator?.sessionState ?: remember { MutableStateFlow(CallSessionState()) }).collectAsState()
    val callPermissionController = rememberCallPermissionController()

    CompositionLocalProvider(
        LocalAppTimeFormat provides AppTimeFormat.fromId(uiState.timeFormat),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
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
                        NewChatDevicesRoute(
                            chatsViewModel = resolvedChatsViewModel,
                            onSelectDevice = { device ->
                                showNewChatScreen = false
                                activeChatThread = ChatOpenTarget(device.chatId, device.displayName)
                            },
                            onOpenPairing = { showP2pPairingSheet = true },
                            onBack = { showNewChatScreen = false },
                        )
                    }
                    is MainScreenDestination.ViewChat -> {
                        var policyTargetDevice by remember { mutableStateOf<ConnectedChatDevice?>(null) }
                        val chatContext = LocalContext.current
                        ChatDetailRoute(
                            chatsViewModel = resolvedChatsViewModel,
                            chatId = destination.chatId,
                            chatTitle = destination.chatTitle,
                            targetMessageId = destination.targetMessageId,
                            searchHighlightQuery = destination.highlightQuery,
                            enableContextualActions = uiState.enableSmartChatActions,
                            onOpenDeliveryPolicy = { device ->
                                if (uiState.lockCredentialsWithBiometric) {
                                    BiometricAuthHelper.requestBiometricUnlock(
                                        context = chatContext,
                                        title = "Unlock Queue & Precondition Rules",
                                        subtitle = "Authenticate to view or modify queue & precondition rules for ${device.displayName}.",
                                        onSuccess = { policyTargetDevice = device },
                                        onError = { message ->
                                            Toast.makeText(chatContext, message, Toast.LENGTH_SHORT).show()
                                        },
                                    )
                                } else {
                                    policyTargetDevice = device
                                }
                            },
                            onStartVoiceCall =
                                if (callCoordinator != null) {
                                    { device ->
                                        callPermissionController.requestMicrophoneAndOptionalBluetooth {
                                            callCoordinator.startOutgoingCall(
                                                peerId = device.peer.peerId,
                                                peerName = device.displayName,
                                                chatId = device.chatId,
                                            )
                                        }
                                    }
                                } else {
                                    null
                                },
                            onStartVideoCall =
                                if (callCoordinator != null) {
                                    { device ->
                                        callPermissionController.requestAudioAndCameraAndOptionalBluetooth {
                                            callCoordinator.startOutgoingCall(
                                                peerId = device.peer.peerId,
                                                peerName = device.displayName,
                                                chatId = device.chatId,
                                                mediaType = P2pCallMediaType.VIDEO,
                                            )
                                        }
                                    }
                                } else {
                                    null
                                },
                            onBack = { activeChatThread = null },
                        )
                        policyTargetDevice?.let { device ->
                            P2pPeerDeliveryPolicyBottomSheet(
                                peer = device.peer,
                                globalRequireVpn = uiState.p2pChatRequireVpn,
                                globalRequireHealthCheck = uiState.p2pChatRequireHealthCheck,
                                globalPreconditionIds = uiState.p2pChatPreconditionIds,
                                globalMaxAutoRetries = uiState.p2pChatMaxAutoRetries,
                                availablePreconditions = preconditions,
                                onDismiss = { policyTargetDevice = null },
                                onSave = { reqVpn, reqHealth, precIds, maxRetries ->
                                    resolvedChatsViewModel.updatePeerDeliveryPolicy(
                                        peerId = device.peer.peerId,
                                        requireVpnOverride = reqVpn,
                                        requireHealthCheckOverride = reqHealth,
                                        preconditionIds = precIds,
                                        maxAutoRetriesOverride = maxRetries,
                                    )
                                    policyTargetDevice = null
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
                                        workflowControls = workflowControls,
                                        chatControls = chatControls,
                                        preconditionControls = preconditionControls,
                                        credentialControls = credentialControls,
                                        settingsControls = settingsControls,
                                        unreadChatCount = unreadChatCount,
                                        hasAnyChats = chatThreads.isNotEmpty(),
                                        onMarkAllChatsRead = { resolvedChatsViewModel.markAllChatsAsRead() },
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
                                            if (newTab != AppTab.WORKFLOWS) {
                                                isWorkflowSearchActive = false
                                                workflowSearchQuery = ""
                                            }
                                            if (newTab != AppTab.PRECONDITIONS) {
                                                isPreconditionSearchActive = false
                                                preconditionSearchQuery = ""
                                            }
                                            if (newTab != AppTab.CREDENTIALS) {
                                                isCredentialSearchActive = false
                                                credentialSearchQuery = ""
                                            }
                                            if (newTab != AppTab.SETTINGS) {
                                                isSettingsSearchActive = false
                                                settingsSearchQuery = ""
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
                                            chatsViewModel = resolvedChatsViewModel,
                                            workflows = workflows,
                                            isWorkflowsLoading = isWorkflowsLoading,
                                            workflowControls = workflowControls,
                                            chatControls = chatControls,
                                            preconditionControls = preconditionControls,
                                            credentialControls = credentialControls,
                                            settingsControls = settingsControls,
                                            preconditions = preconditions,
                                            isPreconditionsLoading = isPreconditionsLoading,
                                            credentials = credentials,
                                            isCredentialsLoading = isCredentialsLoading,
                                            queuedMessages = queuedMessages,
                                            queuedWorkflowIds = queuedWorkflowIds,
                                            hasSmsPermission = hasSmsPermission,
                                            onRequestSmsPermission = onRequestSmsPermission,
                                            hasNotificationPermission = hasNotificationPermission,
                                            onRequestNotificationPermission = onRequestNotificationPermission,
                                            onEditWorkflow = { activeEditingWorkflow = it },
                                            onOpenChat = { thread ->
                                                resolvedChatsViewModel.markChatAsRead(thread.chatId)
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
                                                resolvedChatsViewModel.markChatAsRead(effectiveChatId)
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
                                resolvedChatsViewModel.clearAllChats()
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
            if (activeCallState.isCallInProgress && callCoordinator != null) {
                ActiveCallBanner(
                    state = activeCallState,
                    onOpenCall = { callCoordinator.openCallUiIfActive() },
                    onEndCall = { callCoordinator.endCall() },
                    modifier =
                        Modifier
                            .align(Alignment.TopCenter)
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(16.dp)),
                )
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun MainTopAppBar(
    selectedTab: AppTab,
    workflows: List<Workflow>,
    workflowControls: WorkflowControlsState,
    chatControls: ChatControlsState,
    preconditionControls: PreconditionControlsState,
    credentialControls: CredentialControlsState,
    settingsControls: SettingsControlsState,
    unreadChatCount: Int,
    hasAnyChats: Boolean,
    onMarkAllChatsRead: () -> Unit,
    onRequestClearAllChats: () -> Unit,
    preconditions: List<PreconditionEntity>,
    credentials: List<Credential>,
    isEngineEnabled: Boolean,
    queuedCount: Int = 0,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
) {
    when {
        selectedTab == AppTab.WORKFLOWS && workflowControls.isSearchActive -> {
            NavbarSearchTopAppBar(
                query = workflowControls.searchQuery,
                placeholder = "Search workflows, triggers, or nodes",
                closeContentDescription = "Close workflow search",
                onClose = workflowControls.onCloseSearch,
                onQueryChange = workflowControls.onSearchQueryChange,
                extraActions = {
                    WorkflowNavbarSortButton(
                        sortOption = workflowControls.sortOption,
                        onSelectSort = workflowControls.onSortOptionChange,
                    )
                },
            )
        }
        selectedTab == AppTab.CHATS && chatControls.isSearchActive -> {
            NavbarSearchTopAppBar(
                query = chatControls.searchQuery,
                placeholder = "Search chats or messages",
                closeContentDescription = "Close chat search",
                onClose = chatControls.onCloseSearch,
                onQueryChange = chatControls.onSearchQueryChange,
                extraActions = {
                    ChatNavbarSortButton(
                        sortOption = chatControls.sortOption,
                        onSelectSort = chatControls.onSortOptionChange,
                    )
                },
            )
        }
        selectedTab == AppTab.PRECONDITIONS && preconditionControls.isSearchActive -> {
            NavbarSearchTopAppBar(
                query = preconditionControls.searchQuery,
                placeholder = "Search preconditions or checks",
                closeContentDescription = "Close precondition search",
                onClose = preconditionControls.onCloseSearch,
                onQueryChange = preconditionControls.onSearchQueryChange,
                extraActions = {
                    PreconditionNavbarSortButton(
                        sortOption = preconditionControls.sortOption,
                        onSelectSort = preconditionControls.onSortOptionChange,
                    )
                },
            )
        }
        selectedTab == AppTab.CREDENTIALS && credentialControls.isSearchActive -> {
            NavbarSearchTopAppBar(
                query = credentialControls.searchQuery,
                placeholder = "Search credentials or types",
                closeContentDescription = "Close credential search",
                onClose = credentialControls.onCloseSearch,
                onQueryChange = credentialControls.onSearchQueryChange,
                extraActions = {
                    CredentialNavbarSortButton(
                        sortOption = credentialControls.sortOption,
                        onSelectSort = credentialControls.onSortOptionChange,
                    )
                },
            )
        }
        selectedTab == AppTab.SETTINGS && settingsControls.isSearchActive -> {
            NavbarSearchTopAppBar(
                query = settingsControls.searchQuery,
                placeholder = "Search settings or permissions",
                closeContentDescription = "Close settings search",
                onClose = settingsControls.onCloseSearch,
                onQueryChange = settingsControls.onSearchQueryChange,
            )
        }
        else -> {
            MainDefaultTopAppBar(
                selectedTab = selectedTab,
                workflows = workflows,
                workflowControls = workflowControls,
                chatControls = chatControls,
                preconditionControls = preconditionControls,
                credentialControls = credentialControls,
                settingsControls = settingsControls,
                unreadChatCount = unreadChatCount,
                hasAnyChats = hasAnyChats,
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NavbarSearchTopAppBar(
    query: String,
    placeholder: String,
    closeContentDescription: String,
    onClose: () -> Unit,
    onQueryChange: (String) -> Unit,
    extraActions: @Composable RowScope.() -> Unit = {},
) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val windowInfo = LocalWindowInfo.current
    LaunchedEffect(Unit) {
        withFrameNanos { }
        focusRequester.requestFocus()
        keyboardController?.show()
        if (!windowInfo.isWindowFocused) {
            withTimeoutOrNull(250.milliseconds) {
                snapshotFlow { windowInfo.isWindowFocused }.first { it }
            }
            withFrameNanos { }
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }
    TopAppBar(
        title = {
            TextField(
                value = query,
                onValueChange = { updated ->
                    onQueryChange(updated.replace('\n', ' ').replace('\r', ' '))
                },
                placeholder = {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                textStyle = MaterialTheme.typography.bodyLarge,
                singleLine = true,
                maxLines = 1,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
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
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = closeContentDescription,
                )
            }
        },
        actions = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Default.Clear,
                        contentDescription = "Clear search",
                    )
                }
            }
            extraActions()
        },
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
    )
}

@Composable
private fun NavbarSortIconButton(
    isCustomSort: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick) {
        Box {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Sort,
                contentDescription = contentDescription,
                tint =
                    if (isCustomSort) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
            )
            if (isCustomSort) {
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 2.dp, y = (-2).dp)
                            .size(7.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape),
                )
            }
        }
    }
}

@Composable
private fun WorkflowNavbarSortButton(
    sortOption: WorkflowSortOption,
    onSelectSort: (WorkflowSortOption) -> Unit,
) {
    var showSortMenu by remember { mutableStateOf(false) }
    Box {
        NavbarSortIconButton(
            isCustomSort = sortOption != WorkflowSortOption.CREATED_DESC,
            contentDescription = "Sort workflows",
            onClick = { showSortMenu = true },
        )
        WorkflowSortDropdownMenu(
            expanded = showSortMenu,
            selectedOption = sortOption,
            onSelect = { option ->
                showSortMenu = false
                onSelectSort(option)
            },
            onDismiss = { showSortMenu = false },
        )
    }
}

@Composable
private fun ChatNavbarSortButton(
    sortOption: ChatSortOption,
    onSelectSort: (ChatSortOption) -> Unit,
) {
    var showSortMenu by remember { mutableStateOf(false) }
    Box {
        NavbarSortIconButton(
            isCustomSort = sortOption != ChatSortOption.RECENT_DESC,
            contentDescription = "Sort chats",
            onClick = { showSortMenu = true },
        )
        ChatSortDropdownMenu(
            expanded = showSortMenu,
            selectedOption = sortOption,
            onSelect = { option ->
                showSortMenu = false
                onSelectSort(option)
            },
            onDismiss = { showSortMenu = false },
        )
    }
}

@Composable
private fun PreconditionNavbarSortButton(
    sortOption: PreconditionSortOption,
    onSelectSort: (PreconditionSortOption) -> Unit,
) {
    var showSortMenu by remember { mutableStateOf(false) }
    Box {
        NavbarSortIconButton(
            isCustomSort = sortOption != PreconditionSortOption.UPDATED_DESC,
            contentDescription = "Sort preconditions",
            onClick = { showSortMenu = true },
        )
        PreconditionSortDropdownMenu(
            expanded = showSortMenu,
            selectedOption = sortOption,
            onSelect = { option ->
                showSortMenu = false
                onSelectSort(option)
            },
            onDismiss = { showSortMenu = false },
        )
    }
}

@Composable
private fun CredentialNavbarSortButton(
    sortOption: CredentialSortOption,
    onSelectSort: (CredentialSortOption) -> Unit,
) {
    var showSortMenu by remember { mutableStateOf(false) }
    Box {
        NavbarSortIconButton(
            isCustomSort = sortOption != CredentialSortOption.NAME_ASC,
            contentDescription = "Sort credentials",
            onClick = { showSortMenu = true },
        )
        CredentialSortDropdownMenu(
            expanded = showSortMenu,
            selectedOption = sortOption,
            onSelect = { option ->
                showSortMenu = false
                onSelectSort(option)
            },
            onDismiss = { showSortMenu = false },
        )
    }
}

@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainDefaultTopAppBar(
    selectedTab: AppTab,
    workflows: List<Workflow>,
    workflowControls: WorkflowControlsState,
    chatControls: ChatControlsState,
    preconditionControls: PreconditionControlsState,
    credentialControls: CredentialControlsState,
    settingsControls: SettingsControlsState,
    unreadChatCount: Int,
    hasAnyChats: Boolean,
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
            when (selectedTab) {
                AppTab.WORKFLOWS -> {
                    IconButton(onClick = workflowControls.onOpenSearch) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search workflows",
                        )
                    }
                    WorkflowNavbarSortButton(
                        sortOption = workflowControls.sortOption,
                        onSelectSort = workflowControls.onSortOptionChange,
                    )
                }
                AppTab.CHATS -> {
                    IconButton(onClick = chatControls.onOpenSearch) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search chats",
                        )
                    }
                    ChatNavbarSortButton(
                        sortOption = chatControls.sortOption,
                        onSelectSort = chatControls.onSortOptionChange,
                    )
                }
                AppTab.PRECONDITIONS -> {
                    IconButton(onClick = preconditionControls.onOpenSearch) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search preconditions",
                        )
                    }
                    PreconditionNavbarSortButton(
                        sortOption = preconditionControls.sortOption,
                        onSelectSort = preconditionControls.onSortOptionChange,
                    )
                }
                AppTab.CREDENTIALS -> {
                    IconButton(onClick = credentialControls.onOpenSearch) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search credentials",
                        )
                    }
                    CredentialNavbarSortButton(
                        sortOption = credentialControls.sortOption,
                        onSelectSort = credentialControls.onSortOptionChange,
                    )
                }
                AppTab.SETTINGS -> {
                    IconButton(onClick = settingsControls.onOpenSearch) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search settings",
                        )
                    }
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
                    text = "${workflows.size} Total • $autoActiveCount Auto • $manualCount Manual$queuedSuffix",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AppTab.PRECONDITIONS -> {
                val activeCount = preconditions.count { it.isEnabled }
                val engineSuffix = if (isEngineEnabled) "Engine on" else "Engine off"
                Text(
                    text = "${preconditions.size} Total • $activeCount Active • $engineSuffix",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AppTab.CREDENTIALS -> {
                Text(
                    text = "$visibleCredentialCount Stored",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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

@Suppress("LongParameterList")
@Composable
private fun MainTabContent(
    selectedTab: AppTab,
    viewModel: MainViewModel,
    chatsViewModel: ChatsViewModel,
    workflows: List<Workflow>,
    isWorkflowsLoading: Boolean = false,
    workflowControls: WorkflowControlsState,
    chatControls: ChatControlsState,
    preconditionControls: PreconditionControlsState,
    credentialControls: CredentialControlsState,
    settingsControls: SettingsControlsState,
    preconditions: List<PreconditionEntity>,
    isPreconditionsLoading: Boolean = false,
    credentials: List<Credential>,
    isCredentialsLoading: Boolean = false,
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
                isLoading = isWorkflowsLoading,
                queuedMessages = queuedMessages,
                queuedWorkflowIds = queuedWorkflowIds,
                searchQuery = if (workflowControls.isSearchActive) workflowControls.searchQuery else "",
                statusFilter = workflowControls.statusFilter,
                onStatusFilterChange = workflowControls.onStatusFilterChange,
                triggerFilter = workflowControls.triggerFilter,
                onTriggerFilterChange = workflowControls.onTriggerFilterChange,
                sortOption = workflowControls.sortOption,
                onSortOptionChange = workflowControls.onSortOptionChange,
                onResetFilters = workflowControls.onResetFilters,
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
            ChatsRoute(
                chatsViewModel = chatsViewModel,
                searchQuery = if (chatControls.isSearchActive) chatControls.searchQuery else "",
                threadFilter = chatControls.threadFilter,
                onThreadFilterChange = chatControls.onThreadFilterChange,
                sortOption = chatControls.sortOption,
                onSortOptionChange = chatControls.onSortOptionChange,
                onResetFilters = chatControls.onResetFilters,
                hasNotificationPermission = hasNotificationPermission,
                onRequestNotificationPermission = onRequestNotificationPermission,
                onOpenChat = onOpenChat,
                onOpenSearchedMessage = onOpenSearchedMessage,
            )
        }
        AppTab.PRECONDITIONS -> {
            PreconditionsScreen(
                preconditions = preconditions,
                isLoading = isPreconditionsLoading,
                credentials = credentials,
                workflows = workflows,
                isLockEnabled = isLockEnabled,
                searchQuery = if (preconditionControls.isSearchActive) preconditionControls.searchQuery else "",
                categoryFilter = preconditionControls.categoryFilter,
                onCategoryFilterChange = preconditionControls.onCategoryFilterChange,
                sortOption = preconditionControls.sortOption,
                onSortOptionChange = preconditionControls.onSortOptionChange,
                onResetFilters = preconditionControls.onResetFilters,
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
                isLoading = isCredentialsLoading,
                searchQuery = if (credentialControls.isSearchActive) credentialControls.searchQuery else "",
                inUseOnly = credentialControls.inUseOnly,
                onInUseOnlyChange = credentialControls.onInUseOnlyChange,
                typeFilter = credentialControls.typeFilter,
                onTypeFilterChange = credentialControls.onTypeFilterChange,
                sortOption = credentialControls.sortOption,
                onSortOptionChange = credentialControls.onSortOptionChange,
                onResetFilters = credentialControls.onResetFilters,
            )
        }
        AppTab.SETTINGS -> {
            SettingsScreen(
                viewModel = viewModel,
                hasSmsPermission = hasSmsPermission,
                onRequestSmsPermission = onRequestSmsPermission,
                hasNotificationPermission = hasNotificationPermission,
                onRequestNotificationPermission = onRequestNotificationPermission,
                searchQuery = if (settingsControls.isSearchActive) settingsControls.searchQuery else "",
                onClearSearch = settingsControls.onCloseSearch,
            )
        }
    }
}

private data class ShareRecipientTarget(
    val chatId: String,
    val displayName: String,
    val subtitle: String,
    val isP2pDevice: Boolean,
    val isOnline: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareTargetPickerSheet(
    shareContent: IncomingShareContent,
    chatThreads: List<ChatThreadSummary>,
    connectedDevices: List<ConnectedChatDevice>,
    isLoading: Boolean = false,
    onSelectTargets: (selectedTargets: List<Pair<String, String>>) -> Unit,
    onDismiss: () -> Unit,
) {
    val selectedTargets = remember { mutableStateListOf<Pair<String, String>>() }
    val totalItems = shareContent.uris.size
    val titleText = if (totalItems > 0) "Share $totalItems item(s) to ZopHop Chat" else "Share text to ZopHop Chat"

    val recipients = remember(connectedDevices, chatThreads) {
        val map = LinkedHashMap<String, ShareRecipientTarget>()
        for (device in connectedDevices) {
            val key = device.chatId.lowercase().trim()
            if (key.isNotBlank()) {
                map[key] = ShareRecipientTarget(
                    chatId = device.chatId,
                    displayName = device.displayName,
                    subtitle = "Paired P2P Device • ${if (device.isOnline) "Online" else "Offline"}",
                    isP2pDevice = true,
                    isOnline = device.isOnline,
                )
            }
        }
        for (thread in chatThreads) {
            val key = thread.chatId.lowercase().trim()
            if (key.isNotBlank() && !map.containsKey(key)) {
                map[key] = ShareRecipientTarget(
                    chatId = thread.chatId,
                    displayName = thread.chatTitle,
                    subtitle = thread.lastBody.ifBlank { thread.chatTitle },
                    isP2pDevice = false,
                )
            }
        }
        map.values.toList()
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "Send to...",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (selectedTargets.isNotEmpty()) {
                                Text(
                                    text = "${selectedTargets.size} selected",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close share picker")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    )
                )
            },
            floatingActionButton = {
                if (selectedTargets.isNotEmpty()) {
                    FloatingActionButton(
                        onClick = { onSelectTargets(selectedTargets.toList()) },
                        containerColor = Color(0xFF00A884),
                        contentColor = Color.White,
                        shape = CircleShape,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                    }
                }
            },
            containerColor = MaterialTheme.colorScheme.surface
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (shareContent.text.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = shareContent.text.take(120),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
                }

                if (isLoading && recipients.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(32.dp))
                            Text(
                                text = "Loading recipients...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else if (recipients.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "No active chats or paired P2P devices found",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(bottom = 80.dp)
                    ) {
                        items(recipients, key = { it.chatId }) { target ->
                            val isSelected = (target.chatId to target.displayName) in selectedTargets
                            Surface(
                                onClick = {
                                    val pair = target.chatId to target.displayName
                                    if (isSelected) selectedTargets.remove(pair) else selectedTargets.add(pair)
                                },
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.15f) else Color.Transparent,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    Box(modifier = Modifier.size(48.dp)) {
                                        Surface(
                                            shape = CircleShape,
                                            color = if (target.isP2pDevice) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                                            modifier = Modifier.fillMaxSize(),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = if (target.isP2pDevice) Icons.Default.Devices else Icons.Default.ChatBubble,
                                                    contentDescription = null,
                                                    tint = if (target.isP2pDevice) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                                                    modifier = Modifier.size(24.dp),
                                                )
                                            }
                                        }
                                        if (isSelected) {
                                            Surface(
                                                shape = CircleShape,
                                                color = Color(0xFF00A884),
                                                border = BorderStroke(2.dp, MaterialTheme.colorScheme.surface),
                                                modifier = Modifier
                                                    .size(20.dp)
                                                    .align(Alignment.BottomEnd)
                                                    .offset(x = 2.dp, y = 2.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.padding(2.dp)
                                                )
                                            }
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = target.displayName,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Text(
                                            text = target.subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
