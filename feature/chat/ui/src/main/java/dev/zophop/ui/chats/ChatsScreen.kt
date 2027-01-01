package dev.zophop.ui.chats

import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import dev.zophop.core.ui.LocalAppIsDark
import dev.zophop.core.ui.components.KEY_NOTIF_PERMISSION_REQUESTED
import dev.zophop.core.ui.components.NotificationPermissionRationaleDialog
import dev.zophop.core.ui.components.UI_PREFS_NAME
import dev.zophop.core.ui.components.openAppNotificationSettings
import dev.zophop.core.ui.components.shouldShowNotificationPermissionRationale
import dev.zophop.core.ui.formatClockTime
import dev.zophop.core.ui.rememberUse24HourTime
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatThreadSummary
import dev.zophop.data.LiveLocationPolicyStatus
import dev.zophop.data.PeerLocationSharePolicy
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.feature.chat.domain.ChatLiveLocationSession
import dev.zophop.feature.location.map.MapLibreStyleConfig
import dev.zophop.feature.location.map.MapLibreStyleResolver
import dev.zophop.feature.location.ui.FullScreenLiveMapViewer
import dev.zophop.feature.location.ui.LiveLocationFreshnessIcon
import dev.zophop.ui.chats.detail.PeerProfileSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val P2P_WORKFLOW_ACCENT = Color(0xFF059669)
private val DEFAULT_SEARCH_HIGHLIGHT = Color(0xFF059669)
private const val SNIPPET_LOOKBACK_CHARS = 24
private const val SNIPPET_TRIGGER_INDEX = 40

internal data class WorkflowSourceVisual(
    val label: String,
    val icon: ImageVector,
    val accentColor: Color,
)

internal fun resolveWorkflowSourceVisual(sourceType: String): WorkflowSourceVisual =
    when (sourceType.trim().uppercase(Locale.ROOT)) {
        "SMS" -> WorkflowSourceVisual("SMS", Icons.Default.Sms, Color(0xFF0284C7))
        "NOTIFICATION" -> WorkflowSourceVisual("Notification", Icons.Default.NotificationsActive, Color(0xFF7C3AED))
        "CALL" -> WorkflowSourceVisual("Call", Icons.Default.Call, Color(0xFFEA580C))
        "HTTP" -> WorkflowSourceVisual("HTTP", Icons.Default.Public, Color(0xFF0D9488))
        "P2P" -> WorkflowSourceVisual("Workflow", Icons.Default.AccountTree, P2P_WORKFLOW_ACCENT)
        else -> WorkflowSourceVisual("Workflow", Icons.Default.AccountTree, Color(0xFF2563EB))
    }

private val DEDICATED_WORKFLOW_SOURCES = setOf("SMS", "NOTIFICATION", "CALL", "HTTP", "WEBHOOK")

internal fun isWorkflowThread(
    thread: ChatThreadSummary,
    linkedDevice: ConnectedChatDevice?,
): Boolean {
    if (linkedDevice != null) return false
    val hasWorkflowMeta =
        thread.lastExecutionId.isNotBlank() || thread.lastWorkflowName.isNotBlank()
    val isDedicatedSource =
        thread.lastSourceType.trim().uppercase(Locale.ROOT) in DEDICATED_WORKFLOW_SOURCES
    return hasWorkflowMeta || isDedicatedSource
}

internal fun isWorkflowMessage(message: ChatMessageEntity): Boolean =
    message.executionId.isNotBlank() ||
        message.workflowId.isNotBlank() ||
        message.workflowName.isNotBlank()

private fun threadMatchesSearchQuery(
    thread: ChatThreadSummary,
    connectedDevices: List<ConnectedChatDevice>,
    allThreadIds: Set<String>,
    normalizedQuery: String,
): Boolean {
    val linkedDevice =
        findConnectedDeviceForChat(
            thread.chatId,
            thread.chatTitle,
            connectedDevices,
            allThreadIds,
        )
    val displayTitle =
        linkedDevice?.displayName?.ifBlank { thread.chatTitle } ?: thread.chatTitle
    val hasVisibleSender =
        thread.lastDirection != ChatDirection.OUTGOING &&
            thread.lastSender.isNotBlank() &&
            !thread.lastSender.equals(displayTitle, ignoreCase = true)
    val hasVisibleTopic =
        thread.lastTopic.isNotBlank() &&
            !thread.lastTopic.equals("chat", ignoreCase = true)
    return displayTitle.contains(normalizedQuery, ignoreCase = true) ||
        (hasVisibleSender && thread.lastSender.contains(normalizedQuery, ignoreCase = true)) ||
        (hasVisibleTopic && thread.lastTopic.contains(normalizedQuery, ignoreCase = true)) ||
        thread.lastWorkflowName.contains(normalizedQuery, ignoreCase = true)
}

@Composable
fun ChatDeliveryStatusIcon(
    status: String,
    tintDefault: Color,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalAppIsDark.current ?: isSystemInDarkTheme()
    val readTint = if (isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)
    AnimatedContent(
        targetState = status,
        transitionSpec = {
            (fadeIn(tween(180)) + scaleIn(initialScale = 0.72f, animationSpec = tween(180))) togetherWith
                (fadeOut(tween(120)) + scaleOut(targetScale = 0.72f, animationSpec = tween(120)))
        },
        label = "DeliveryStatusIcon",
        modifier = modifier,
    ) { targetStatus ->
        when (targetStatus) {
            ChatDeliveryStatus.PENDING ->
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = "Pending",
                    tint = tintDefault,
                    modifier = Modifier.size(14.dp),
                )
            ChatDeliveryStatus.QUEUED ->
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = "Queued for retry",
                    tint = if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706),
                    modifier = Modifier.size(14.dp),
                )
            ChatDeliveryStatus.SENT ->
                Icon(
                    imageVector = Icons.Default.Done,
                    contentDescription = "Sent",
                    tint = tintDefault,
                    modifier = Modifier.size(15.dp),
                )
            ChatDeliveryStatus.DELIVERED ->
                Icon(
                    imageVector = Icons.Default.DoneAll,
                    contentDescription = "Delivered",
                    tint = tintDefault,
                    modifier = Modifier.size(15.dp),
                )
            ChatDeliveryStatus.READ ->
                Icon(
                    imageVector = Icons.Default.DoneAll,
                    contentDescription = "Read",
                    tint = readTint,
                    modifier = Modifier.size(15.dp),
                )
            ChatDeliveryStatus.FAILED ->
                Icon(
                    imageVector = Icons.Default.Error,
                    contentDescription = "Delivery failed",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(15.dp),
                )
        }
    }
}

@Suppress("LongParameterList", "CyclomaticComplexMethod")
@Composable
fun ChatsScreen(
    threads: List<ChatThreadSummary>,
    isLoading: Boolean = false,
    connectedDevices: List<ConnectedChatDevice> = emptyList(),
    remoteTypingState: Map<String, Boolean> = emptyMap(),
    liveLocationSessions: Map<String, ChatLiveLocationSession> = emptyMap(),
    peerLocationPolicies: Map<String, PeerLocationSharePolicy> = emptyMap(),
    mapLibreStyleConfig: MapLibreStyleConfig = MapLibreStyleConfig(MapLibreStyleResolver.DEFAULT_STYLE_URL),
    onSetAlwaysLiveLocation: ((peerId: String, chatId: String, enabled: Boolean, isApproximate: Boolean) -> Unit)? = null,
    onRequestPeerLiveLocation: ((peerId: String, chatId: String, sessionId: String) -> Unit)? = null,
    onSendWatchHeartbeat: ((peerId: String, chatId: String, sessionId: String, isStart: Boolean) -> Unit)? = null,
    onSendWatchStop: ((peerId: String, chatId: String, sessionId: String) -> Unit)? = null,
    onOpenPairingSettings: ((ConnectedChatDevice) -> Unit)? = null,
    onOpenDeliveryPolicy: ((ConnectedChatDevice) -> Unit)? = null,
    searchQuery: String = "",
    matchingMessages: List<ChatMessageEntity> = emptyList(),
    threadFilter: ChatThreadFilter? = null,
    onThreadFilterChange: ((ChatThreadFilter) -> Unit)? = null,
    sortOption: ChatSortOption? = null,
    onSortOptionChange: ((ChatSortOption) -> Unit)? = null,
    onResetFilters: (() -> Unit)? = null,
    hasNotificationPermission: Boolean = true,
    onRequestNotificationPermission: () -> Unit = {},
    hasFullScreenIntentPermission: Boolean = true,
    onRequestFullScreenIntentPermission: () -> Unit = {},
    onOpenChat: (ChatThreadSummary) -> Unit,
    onOpenSearchedMessage: (ChatMessageEntity) -> Unit = { msg ->
        onOpenChat(
            ChatThreadSummary(
                chatId = msg.chatId,
                chatTitle = msg.chatTitle,
                lastSender = msg.sender,
                lastBody = msg.body,
                lastTopic = msg.topic,
                lastSourceType = msg.sourceType,
                lastWorkflowName = msg.workflowName,
                lastTimestamp = msg.timestamp,
                messageCount = 1,
                unreadCount = 0,
                lastDirection = msg.direction,
                lastDeliveryStatus = msg.deliveryStatus,
            ),
        )
    },
    onDeleteChat: (String) -> Unit,
) {
    val context = LocalContext.current
    if (isLoading) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp),
            )
        }
        return
    }
    val activity = LocalActivity.current
    val use24Hour = rememberUse24HourTime()
    var dismissedNotificationBanner by rememberSaveable { mutableStateOf(false) }
    var dismissedFullScreenBanner by rememberSaveable { mutableStateOf(false) }
    var showNotificationPermissionRationaleDialog by remember { mutableStateOf(false) }
    var profileTargetDevice by remember { mutableStateOf<ConnectedChatDevice?>(null) }
    var liveMapViewerTarget by remember { mutableStateOf<Pair<ChatLiveLocationSession, ConnectedChatDevice?>?>(null) }

    var localThreadFilter by rememberSaveable { mutableStateOf(ChatThreadFilter.ALL) }
    var localSortOption by rememberSaveable { mutableStateOf(ChatSortOption.RECENT_DESC) }

    val activeThreadFilter = threadFilter ?: localThreadFilter
    val activeSortOption = sortOption ?: localSortOption

    val applyThreadFilter: (ChatThreadFilter) -> Unit = { next ->
        if (onThreadFilterChange != null) onThreadFilterChange(next) else localThreadFilter = next
    }
    val applySortOption: (ChatSortOption) -> Unit = { next ->
        if (onSortOptionChange != null) onSortOptionChange(next) else localSortOption = next
    }
    val resetAllControls: () -> Unit = {
        localThreadFilter = ChatThreadFilter.ALL
        localSortOption = ChatSortOption.RECENT_DESC
        onResetFilters?.invoke()
    }

    LaunchedEffect(hasNotificationPermission) {
        if (hasNotificationPermission) {
            withContext(Dispatchers.IO) {
                context
                    .getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
                    .edit { putBoolean(KEY_NOTIF_PERMISSION_REQUESTED, false) }
            }
            dismissedNotificationBanner = false
            showNotificationPermissionRationaleDialog = false
        }
    }

    LaunchedEffect(hasFullScreenIntentPermission) {
        if (hasFullScreenIntentPermission) {
            dismissedFullScreenBanner = false
        }
    }

    val requestEnableNotifications = {
        val uiPrefs = context.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE)
        if (shouldShowNotificationPermissionRationale(context, activity, uiPrefs)) {
            showNotificationPermissionRationaleDialog = true
        } else {
            uiPrefs.edit { putBoolean(KEY_NOTIF_PERMISSION_REQUESTED, true) }
            onRequestNotificationPermission()
        }
    }

    var pendingDeleteThread by remember { mutableStateOf<ChatThreadSummary?>(null) }
    val normalizedQuery = searchQuery.trim()
    val isSearching = normalizedQuery.isNotEmpty()
    val showNotificationBanner = !hasNotificationPermission && !dismissedNotificationBanner
    val showFullScreenCallBanner =
        hasNotificationPermission &&
            connectedDevices.isNotEmpty() &&
            !hasFullScreenIntentPermission &&
            !dismissedFullScreenBanner
    val allThreadIds =
        remember(threads) {
            threads.map { normalizeChatThreadKey(it.chatId) }.toSet()
        }

    val linkedDeviceByChatId =
        remember(threads, connectedDevices, allThreadIds) {
            threads.associate { thread ->
                thread.chatId to
                    findConnectedDeviceForChat(
                        thread.chatId,
                        thread.chatTitle,
                        connectedDevices,
                        allThreadIds,
                    )
            }
        }

    val unreadThreadCount = remember(threads) { threads.count { it.unreadCount > 0 } }
    val hasPeerThreads =
        remember(threads, linkedDeviceByChatId) {
            threads.any { thread -> !isWorkflowThread(thread, linkedDeviceByChatId[thread.chatId]) }
        }
    val hasWorkflowThreads =
        remember(threads, linkedDeviceByChatId) {
            threads.any { thread -> isWorkflowThread(thread, linkedDeviceByChatId[thread.chatId]) }
        }
    val hasQueuedThreads =
        remember(threads) {
            threads.any { it.lastDeliveryStatus == ChatDeliveryStatus.QUEUED }
        }
    val filteredThreads =
        remember(threads, connectedDevices, allThreadIds, activeThreadFilter, activeSortOption) {
            filterAndSortChatThreads(
                threads = threads,
                connectedDevices = connectedDevices,
                allThreadIds = allThreadIds,
                threadFilter = activeThreadFilter,
                sortOption = activeSortOption,
            )
        }
    val hasActiveControls =
        activeThreadFilter != ChatThreadFilter.ALL ||
            activeSortOption != ChatSortOption.RECENT_DESC

    val matchingThreads =
        remember(threads, connectedDevices, normalizedQuery, allThreadIds) {
            if (normalizedQuery.isBlank()) {
                threads
            } else {
                threads.filter { thread ->
                    threadMatchesSearchQuery(
                        thread = thread,
                        connectedDevices = connectedDevices,
                        allThreadIds = allThreadIds,
                        normalizedQuery = normalizedQuery,
                    )
                }
            }
        }

    when {
        isSearching ->
            ChatsSearchResultsContent(
                query = normalizedQuery,
                matchingThreads = matchingThreads,
                matchingMessages = matchingMessages,
                connectedDevices = connectedDevices,
                linkedDeviceByChatId = linkedDeviceByChatId,
                allThreadIds = allThreadIds,
                context = context,
                use24Hour = use24Hour,
                onOpenChat = onOpenChat,
                onLongClickThread = { pendingDeleteThread = it },
                onOpenSearchedMessage = onOpenSearchedMessage,
            )
        threads.isEmpty() ->
            Column(modifier = Modifier.fillMaxSize()) {
                if (showNotificationBanner) {
                    ChatsNotificationPermissionBanner(
                        onEnableClick = requestEnableNotifications,
                        onDismissClick = { dismissedNotificationBanner = true },
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp),
                    )
                } else if (showFullScreenCallBanner) {
                    ChatsFullScreenCallPermissionBanner(
                        onEnableClick = onRequestFullScreenIntentPermission,
                        onDismissClick = { dismissedFullScreenBanner = true },
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp),
                    )
                }
                ChatsEmptyState(
                    hasConnectedDevices = connectedDevices.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                )
            }
        else ->
            Column(modifier = Modifier.fillMaxSize()) {
                ChatFilterStrip(
                    unreadThreadCount = unreadThreadCount,
                    hasPeerThreads = hasPeerThreads,
                    hasWorkflowThreads = hasWorkflowThreads,
                    hasQueuedThreads = hasQueuedThreads,
                    threadFilter = activeThreadFilter,
                    onThreadFilterChange = applyThreadFilter,
                    sortOption = activeSortOption,
                    onSortOptionChange = applySortOption,
                    hasActiveControls = hasActiveControls,
                    onResetFilters = resetAllControls,
                    modifier = Modifier.padding(top = 4.dp),
                )
                if (filteredThreads.isEmpty()) {
                    if (showNotificationBanner) {
                        ChatsNotificationPermissionBanner(
                            onEnableClick = requestEnableNotifications,
                            onDismissClick = { dismissedNotificationBanner = true },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    } else if (showFullScreenCallBanner) {
                        ChatsFullScreenCallPermissionBanner(
                            onEnableClick = onRequestFullScreenIntentPermission,
                            onDismissClick = { dismissedFullScreenBanner = true },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                    ChatFilteredEmptyCard(
                        onResetFilters = resetAllControls,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    ChatsThreadListContent(
                        threads = filteredThreads,
                        connectedDevices = connectedDevices,
                        linkedDeviceByChatId = linkedDeviceByChatId,
                        remoteTypingState = remoteTypingState,
                        liveLocationSessions = liveLocationSessions,
                        peerLocationPolicies = peerLocationPolicies,
                        allThreadIds = allThreadIds,
                        context = context,
                        use24Hour = use24Hour,
                        showNotificationBanner = showNotificationBanner,
                        onEnableNotifications = requestEnableNotifications,
                        onDismissNotificationBanner = { dismissedNotificationBanner = true },
                        showFullScreenCallBanner = showFullScreenCallBanner,
                        onEnableFullScreenCallAlerts = onRequestFullScreenIntentPermission,
                        onDismissFullScreenCallBanner = { dismissedFullScreenBanner = true },
                        onOpenChat = onOpenChat,
                        onLongClickThread = { pendingDeleteThread = it },
                        onOpenPeerProfile = { device -> profileTargetDevice = device },
                        onViewIncomingLiveLocation = { session, device ->
                            liveMapViewerTarget = session to device
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
    }

    profileTargetDevice?.let { device ->
        val freshDevice =
            connectedDevices.firstOrNull { it.peer.peerId == device.peer.peerId } ?: device
        val peerId = freshDevice.peer.peerId
        val policy = peerLocationPolicies[peerId]
        val incomingSession =
            liveLocationSessions.values.firstOrNull {
                !it.isOutgoing && it.peerId == peerId && it.isEffectivelyActive()
            }
        PeerProfileSheet(
            connectedDevice = freshDevice,
            onDismiss = { profileTargetDevice = null },
            peerLocationPolicy = policy,
            incomingLiveSession = incomingSession,
            onToggleAlwaysLocation =
                onSetAlwaysLiveLocation?.let { fn ->
                    { enabled, approx -> fn(peerId, freshDevice.chatId, enabled, approx) }
                },
            onViewIncomingLocationOnMap =
                incomingSession?.let { session ->
                    {
                        profileTargetDevice = null
                        liveMapViewerTarget = session to freshDevice
                    }
                },
            onOpenPairingSettings = onOpenPairingSettings?.let { fn -> { fn(freshDevice) } },
            onOpenDeliveryPolicy = onOpenDeliveryPolicy?.let { fn -> { fn(freshDevice) } },
        )
    }

    liveMapViewerTarget?.let { (initialSession, linkedDevice) ->
        val candidateById = initialSession.sessionId.takeIf { it.isNotBlank() }?.let { liveLocationSessions[it] }
        val liveSession =
            if (candidateById != null && candidateById.isEffectivelyActive()) {
                candidateById
            } else {
                liveLocationSessions.values
                    .filter { !it.isOutgoing && it.peerId == initialSession.peerId && it.isEffectivelyActive() }
                    .maxByOrNull { it.updatedAtMs }
                    ?: candidateById
                    ?: initialSession
            }
        val displayTitle = linkedDevice?.displayName?.ifBlank { liveSession.chatId } ?: liveSession.chatId
        val active = liveSession.isEffectivelyActive()
        FullScreenLiveMapViewer(
            title = displayTitle,
            latitude = liveSession.latitude,
            longitude = liveSession.longitude,
            accuracyMeters = liveSession.accuracyMeters,
            updatedAtMs = liveSession.updatedAtMs,
            mode = liveSession.mode,
            isLiveActive = active,
            isOutgoing = false,
            isApproximate = liveSession.isApproximate,
            expiresAtMs = liveSession.expiresAtMs,
            styleConfig = mapLibreStyleConfig,
            markerTitle = displayTitle,
            markerAvatarUri = linkedDevice?.peer?.avatarUri.orEmpty(),
            markerPeerId = liveSession.peerId,
            onDismiss = { liveMapViewerTarget = null },
            onRefreshNow =
                if (active && liveSession.sessionId.isNotBlank()) {
                    { onRequestPeerLiveLocation?.invoke(liveSession.peerId, liveSession.chatId, liveSession.sessionId) }
                } else {
                    null
                },
            onSendWatchHeartbeat =
                if (active && liveSession.sessionId.isNotBlank()) {
                    { isStart ->
                        onSendWatchHeartbeat?.invoke(liveSession.peerId, liveSession.chatId, liveSession.sessionId, isStart)
                    }
                } else {
                    null
                },
            onSendWatchStop =
                if (active && liveSession.sessionId.isNotBlank()) {
                    {
                        onSendWatchStop?.invoke(liveSession.peerId, liveSession.chatId, liveSession.sessionId)
                    }
                } else {
                    null
                },
        )
    }

    if (showNotificationPermissionRationaleDialog) {
        NotificationPermissionRationaleDialog(
            message =
                "To receive alerts for new chat messages, inline replies, and quick actions, please enable notifications for ZopHop in the app's settings.",
            onDismiss = { showNotificationPermissionRationaleDialog = false },
            onOpenSettings = {
                showNotificationPermissionRationaleDialog = false
                openAppNotificationSettings(context)
            },
        )
    }

    pendingDeleteThread?.let { thread ->
        val displayTitle =
            findConnectedDeviceForChat(
                thread.chatId,
                thread.chatTitle,
                connectedDevices,
                allThreadIds,
            )?.displayName
                ?.ifBlank { thread.chatTitle }
                ?: thread.chatTitle
        AlertDialog(
            onDismissRequest = { pendingDeleteThread = null },
            title = { Text("Delete Conversation?") },
            text = {
                Text(
                    "Delete '$displayTitle' and all ${thread.messageCount} stored message(s)?",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteChat(thread.chatId)
                        pendingDeleteThread = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteThread = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun ChatsSearchResultsContent(
    query: String,
    matchingThreads: List<ChatThreadSummary>,
    matchingMessages: List<ChatMessageEntity>,
    connectedDevices: List<ConnectedChatDevice>,
    linkedDeviceByChatId: Map<String, ConnectedChatDevice?>,
    allThreadIds: Set<String>,
    context: Context,
    use24Hour: Boolean,
    onOpenChat: (ChatThreadSummary) -> Unit,
    onLongClickThread: (ChatThreadSummary) -> Unit,
    onOpenSearchedMessage: (ChatMessageEntity) -> Unit,
) {
    if (matchingThreads.isEmpty() && matchingMessages.isEmpty()) {
        SearchEmptyState(query = query)
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
    ) {
        if (matchingThreads.isNotEmpty()) {
            item(key = "search_header_chats", contentType = "search_header") {
                SearchSectionHeader(title = "Chats")
            }
            items(
                items = matchingThreads,
                key = { "thread_${it.chatId}" },
                contentType = { "search_thread" },
            ) { thread ->
                val linkedDevice = linkedDeviceByChatId[thread.chatId]
                WhatsAppThreadListItem(
                    thread = thread,
                    linkedDevice = linkedDevice,
                    highlightQuery = query,
                    context = context,
                    use24Hour = use24Hour,
                    onClick = { onOpenChat(thread) },
                    onLongClick = { onLongClickThread(thread) },
                    modifier = Modifier.animateItem(),
                )
            }
        }

        if (matchingMessages.isNotEmpty()) {
            item(key = "search_header_messages", contentType = "search_header") {
                SearchSectionHeader(title = "Messages")
            }
            items(
                items = matchingMessages,
                key = { "msg_${it.id}" },
                contentType = { "search_message" },
            ) { msg ->
                val linkedDevice =
                    linkedDeviceByChatId[msg.chatId]
                        ?: remember(msg.chatId, connectedDevices, allThreadIds) {
                            findConnectedDeviceForChat(
                                msg.chatId,
                                msg.chatTitle,
                                connectedDevices,
                                allThreadIds,
                            )
                        }
                Column(modifier = Modifier.animateItem()) {
                    WhatsAppSearchedMessageRow(
                        message = msg,
                        linkedDevice = linkedDevice,
                        searchQuery = query,
                        use24Hour = use24Hour,
                        onClick = { onOpenSearchedMessage(msg) },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp),
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatsThreadListContent(
    threads: List<ChatThreadSummary>,
    connectedDevices: List<ConnectedChatDevice>,
    linkedDeviceByChatId: Map<String, ConnectedChatDevice?>,
    allThreadIds: Set<String>,
    context: Context,
    use24Hour: Boolean,
    showNotificationBanner: Boolean,
    onEnableNotifications: () -> Unit,
    onDismissNotificationBanner: () -> Unit,
    showFullScreenCallBanner: Boolean,
    onEnableFullScreenCallAlerts: () -> Unit,
    onDismissFullScreenCallBanner: () -> Unit,
    onOpenChat: (ChatThreadSummary) -> Unit,
    onLongClickThread: (ChatThreadSummary) -> Unit,
    modifier: Modifier = Modifier,
    onOpenPeerProfile: ((ConnectedChatDevice) -> Unit)? = null,
    onViewIncomingLiveLocation: ((ChatLiveLocationSession, ConnectedChatDevice?) -> Unit)? = null,
    remoteTypingState: Map<String, Boolean> = emptyMap(),
    liveLocationSessions: Map<String, ChatLiveLocationSession> = emptyMap(),
    peerLocationPolicies: Map<String, PeerLocationSharePolicy> = emptyMap(),
) {
    val sessionIndex = remember(liveLocationSessions) { buildLiveLocationSessionIndex(liveLocationSessions) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 6.dp, bottom = 88.dp),
    ) {
        item(key = "notification_permission_banner", contentType = "permission_banner") {
            AnimatedVisibility(
                visible = showNotificationBanner,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                ChatsNotificationPermissionBanner(
                    onEnableClick = onEnableNotifications,
                    onDismissClick = onDismissNotificationBanner,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        item(key = "full_screen_call_permission_banner", contentType = "permission_banner") {
            AnimatedVisibility(
                visible = showFullScreenCallBanner,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                ChatsFullScreenCallPermissionBanner(
                    onEnableClick = onEnableFullScreenCallAlerts,
                    onDismissClick = onDismissFullScreenCallBanner,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        items(
            items = threads,
            key = { it.chatId },
            contentType = { "whatsapp_thread" },
        ) { thread ->
            val linkedDevice =
                if (linkedDeviceByChatId.containsKey(thread.chatId)) {
                    linkedDeviceByChatId[thread.chatId]
                } else {
                    remember(thread.chatId, thread.chatTitle, connectedDevices, allThreadIds) {
                        findConnectedDeviceForChat(
                            thread.chatId,
                            thread.chatTitle,
                            connectedDevices,
                            allThreadIds,
                        )
                    }
                }
            val peerId = linkedDevice?.peer?.peerId.orEmpty()
            val isPeerTyping = peerId.isNotBlank() && remoteTypingState[peerId] == true
            val peerPolicy = if (peerId.isNotBlank()) peerLocationPolicies[peerId] else null
            val incomingLiveSession = sessionIndex.findIncoming(thread.chatId, peerId)
            val isLiveLocationActive =
                sessionIndex.hasOutgoing(thread.chatId, peerId) || (peerPolicy?.isActiveNow() == true)
            val isLiveLocationWarning =
                peerPolicy != null &&
                    peerPolicy.isActiveNow() &&
                    peerPolicy.status != LiveLocationPolicyStatus.ACTIVE
            val onRowClick = remember(thread.chatId, thread.lastTimestamp, onOpenChat) { { onOpenChat(thread) } }
            val onRowLongClick = remember(thread.chatId, onLongClickThread) { { onLongClickThread(thread) } }
            val onRowAvatarClick =
                remember(linkedDevice, onOpenPeerProfile) {
                    linkedDevice?.let { device -> onOpenPeerProfile?.let { cb -> { cb(device) } } }
                }
            val onRowViewLocation =
                remember(incomingLiveSession, linkedDevice, onViewIncomingLiveLocation) {
                    incomingLiveSession?.let { session ->
                        onViewIncomingLiveLocation?.let { cb -> { cb(session, linkedDevice) } }
                    }
                }
            WhatsAppThreadListItem(
                thread = thread,
                linkedDevice = linkedDevice,
                isPeerTyping = isPeerTyping,
                isLiveLocationActive = isLiveLocationActive,
                isLiveLocationWarning = isLiveLocationWarning,
                highlightQuery = "",
                context = context,
                use24Hour = use24Hour,
                onClick = onRowClick,
                onLongClick = onRowLongClick,
                onAvatarClick = onRowAvatarClick,
                onViewIncomingLocation = onRowViewLocation,
                incomingLiveLocationUpdatedAtMs = incomingLiveSession?.updatedAtMs ?: 0L,
                modifier = Modifier.animateItem(),
            )
        }
    }
}

private class LiveLocationSessionIndex(
    private val incomingByChatId: Map<String, ChatLiveLocationSession>,
    private val incomingByPeerId: Map<String, ChatLiveLocationSession>,
    private val outgoingChatIds: Set<String>,
    private val outgoingPeerIds: Set<String>,
) {
    fun findIncoming(
        chatId: String,
        peerId: String,
    ): ChatLiveLocationSession? = incomingByChatId[chatId] ?: if (peerId.isNotBlank()) incomingByPeerId[peerId] else null

    fun hasOutgoing(
        chatId: String,
        peerId: String,
    ): Boolean = chatId in outgoingChatIds || (peerId.isNotBlank() && peerId in outgoingPeerIds)
}

private fun buildLiveLocationSessionIndex(
    sessions: Map<String, ChatLiveLocationSession>,
): LiveLocationSessionIndex {
    val incomingByChatId = mutableMapOf<String, ChatLiveLocationSession>()
    val incomingByPeerId = mutableMapOf<String, ChatLiveLocationSession>()
    val outgoingChatIds = mutableSetOf<String>()
    val outgoingPeerIds = mutableSetOf<String>()
    sessions.values.forEach { session ->
        if (!session.isEffectivelyActive()) return@forEach
        if (session.isOutgoing) {
            if (session.chatId.isNotBlank()) outgoingChatIds.add(session.chatId)
            if (session.peerId.isNotBlank()) outgoingPeerIds.add(session.peerId)
        } else {
            if (session.chatId.isNotBlank()) incomingByChatId.putIfAbsent(session.chatId, session)
            if (session.peerId.isNotBlank()) incomingByPeerId.putIfAbsent(session.peerId, session)
        }
    }
    return LiveLocationSessionIndex(incomingByChatId, incomingByPeerId, outgoingChatIds, outgoingPeerIds)
}

@Composable
private fun WhatsAppThreadListItem(
    thread: ChatThreadSummary,
    linkedDevice: ConnectedChatDevice?,
    isPeerTyping: Boolean = false,
    isLiveLocationActive: Boolean = false,
    isLiveLocationWarning: Boolean = false,
    highlightQuery: String,
    context: Context,
    use24Hour: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onAvatarClick: (() -> Unit)? = null,
    onViewIncomingLocation: (() -> Unit)? = null,
    incomingLiveLocationUpdatedAtMs: Long = 0L,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        if (isWorkflowThread(thread, linkedDevice)) {
            WorkflowThreadCard(
                thread = thread,
                highlightQuery = highlightQuery,
                use24Hour = use24Hour,
                onClick = onClick,
                onLongClick = onLongClick,
            )
        } else {
            WhatsAppThreadRow(
                thread = thread,
                linkedDevice = linkedDevice,
                isPeerTyping = isPeerTyping,
                isLiveLocationActive = isLiveLocationActive,
                isLiveLocationWarning = isLiveLocationWarning,
                highlightQuery = highlightQuery,
                context = context,
                use24Hour = use24Hour,
                onClick = onClick,
                onLongClick = onLongClick,
                onAvatarClick = onAvatarClick,
                onViewIncomingLocation = onViewIncomingLocation,
                incomingLiveLocationUpdatedAtMs = incomingLiveLocationUpdatedAtMs,
            )
            HorizontalDivider(
                modifier = Modifier.padding(start = 78.dp, end = 16.dp),
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
            )
        }
    }
}

@Composable
private fun WorkflowThreadCard(
    thread: ChatThreadSummary,
    highlightQuery: String,
    use24Hour: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val sourceVisual = remember(thread.lastSourceType) { resolveWorkflowSourceVisual(thread.lastSourceType) }
    val timeLabel = remember(thread.lastTimestamp, use24Hour) { formatChatThreadTime(thread.lastTimestamp, use24Hour) }
    val isOutgoing = thread.lastDirection == ChatDirection.OUTGOING
    val previewPrefix =
        if (!isOutgoing &&
            thread.lastSender.isNotBlank() &&
            !thread.lastSender.equals(thread.chatTitle, ignoreCase = true)
        ) {
            "${thread.lastSender}: "
        } else {
            ""
        }
    val hasMetadataRow =
        thread.lastWorkflowName.isNotBlank() ||
            (thread.lastTopic.isNotBlank() && thread.lastTopic != "chat")

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by
        animateFloatAsState(
            targetValue = if (isPressed) 0.985f else 1f,
            animationSpec = spring(stiffness = Spring.StiffnessMedium),
            label = "WorkflowCardPressScale",
        )
    val borderColor by
        animateColorAsState(
            targetValue =
                sourceVisual.accentColor.copy(
                    alpha = if (thread.unreadCount > 0) 0.45f else 0.18f,
                ),
            animationSpec = tween(220),
            label = "WorkflowCardBorder",
        )

    Surface(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 5.dp)
                .graphicsLayer {
                    scaleX = pressScale
                    scaleY = pressScale
                }
                .clip(RoundedCornerShape(16.dp))
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = androidx.compose.material3.ripple(),
                    onClick = onClick,
                    onLongClick = onLongClick,
                ),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(width = 1.dp, color = borderColor),
        tonalElevation = 1.dp,
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        drawRect(
                            color = sourceVisual.accentColor,
                            size = Size(4.dp.toPx(), size.height),
                        )
                    }.padding(start = 16.dp, end = 12.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier =
                    Modifier
                        .size(46.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(sourceVisual.accentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = sourceVisual.icon,
                    contentDescription = "${sourceVisual.label} workflow",
                    tint = sourceVisual.accentColor,
                    modifier = Modifier.size(23.dp),
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val highlightAccent = MaterialTheme.colorScheme.primary
                        Text(
                            text =
                                buildHighlightedText(
                                    text = thread.chatTitle,
                                    query = highlightQuery,
                                    highlightColor = highlightAccent,
                                    highlightBackground = highlightAccent.copy(alpha = 0.18f),
                                ),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = if (thread.unreadCount > 0) FontWeight.Bold else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = sourceVisual.accentColor.copy(alpha = 0.12f),
                        ) {
                            Text(
                                text = sourceVisual.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = sourceVisual.accentColor,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = timeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color =
                            if (thread.unreadCount > 0) {
                                sourceVisual.accentColor
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        fontWeight = if (thread.unreadCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (isOutgoing && !thread.lastIsDeleted) {
                        ChatDeliveryStatusIcon(
                            status = thread.lastDeliveryStatus,
                            tintDefault = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val bodyHighlightAccent = MaterialTheme.colorScheme.primary
                    val formattedPreviewBody =
                        remember(
                            thread.lastIsDeleted,
                            thread.lastDirection,
                            thread.lastMessageType,
                            thread.lastBody,
                            thread.lastPayloadJson,
                        ) {
                            when {
                                thread.lastIsDeleted ->
                                    ChatRichContentFormatter.formatDeletedPreview(isOutgoing)
                                thread.lastMessageType != ChatMessageType.TEXT ->
                                    ChatRichContentFormatter.formatPreview(
                                        messageType = thread.lastMessageType,
                                        body = thread.lastBody,
                                        payloadJson = thread.lastPayloadJson,
                                    )
                                else -> dev.zophop.data.ChatMarkdownParser.stripToPlainPreview(thread.lastBody)
                            }
                        }
                    Text(
                        text =
                            buildHighlightedText(
                                text = previewPrefix + formattedPreviewBody,
                                query = highlightQuery,
                                highlightColor = bodyHighlightAccent,
                                highlightBackground = bodyHighlightAccent.copy(alpha = 0.18f),
                            ),
                        style = MaterialTheme.typography.bodyMedium,
                        fontStyle = if (thread.lastIsDeleted) FontStyle.Italic else FontStyle.Normal,
                        color =
                            if (thread.unreadCount > 0 && !thread.lastIsDeleted) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    AnimatedVisibility(
                        visible = thread.unreadCount > 0,
                        enter = scaleIn(spring(dampingRatio = 0.65f)) + fadeIn(),
                        exit = scaleOut() + fadeOut(),
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .clip(CircleShape)
                                    .background(sourceVisual.accentColor)
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (thread.unreadCount > 99) "99+" else thread.unreadCount.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                        }
                    }
                }

                if (hasMetadataRow) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (thread.lastWorkflowName.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.weight(1f, fill = false),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AccountTree,
                                    contentDescription = null,
                                    tint = sourceVisual.accentColor,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = thread.lastWorkflowName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (thread.lastTopic.isNotBlank() && thread.lastTopic != "chat") {
                            Surface(
                                shape = RoundedCornerShape(4.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Text(
                                    text = "#${thread.lastTopic}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun WhatsAppSearchedMessageRow(
    message: ChatMessageEntity,
    linkedDevice: ConnectedChatDevice?,
    searchQuery: String,
    use24Hour: Boolean,
    onClick: () -> Unit,
) {
    val displayTitle = linkedDevice?.displayName?.ifBlank { message.chatTitle } ?: message.chatTitle
    val timeLabel = remember(message.timestamp, use24Hour) { formatChatThreadTime(message.timestamp, use24Hour) }
    val isOutgoing = message.direction == ChatDirection.OUTGOING
    val displayBody =
        remember(message.messageType, message.body, message.payloadJson) {
            if (message.messageType != ChatMessageType.TEXT) {
                ChatRichContentFormatter.formatPreview(
                    messageType = message.messageType,
                    body = message.body,
                    payloadJson = message.payloadJson,
                )
            } else {
                dev.zophop.data.ChatMarkdownParser.stripToPlainPreview(message.body)
            }
        }
    val snippet =
        remember(displayBody, searchQuery) {
            buildSearchSnippet(displayBody, searchQuery)
        }
    val senderPrefix =
        when {
            isOutgoing -> "You: "
            message.sender.isNotBlank() && !message.sender.equals(displayTitle, ignoreCase = true) ->
                "${message.sender}: "
            else -> ""
        }

    val workflowTag =
        if (isWorkflowMessage(message)) {
            val rawTag = message.executionId.ifBlank { message.workflowId }.trim().removePrefix("#")
            if (rawTag.isNotBlank()) "#$rawTag" else message.workflowName
        } else {
            ""
        }

    val isDark = LocalAppIsDark.current ?: isSystemInDarkTheme()
    val highlightAccent = MaterialTheme.colorScheme.primary
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface.copy(alpha = if (isDark) 0.88f else 0.94f))
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text =
                        buildHighlightedText(
                            text = displayTitle,
                            query = searchQuery,
                            highlightColor = highlightAccent,
                            highlightBackground = highlightAccent.copy(alpha = 0.18f),
                        ),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (workflowTag.isNotBlank()) {
                    val visual = resolveWorkflowSourceVisual(message.sourceType)
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = visual.accentColor.copy(alpha = 0.12f),
                    ) {
                        Text(
                            text = workflowTag,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = visual.accentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            Text(
                text = timeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (isOutgoing) {
                ChatDeliveryStatusIcon(
                    status = message.deliveryStatus,
                    tintDefault = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text =
                    buildHighlightedText(
                        text = senderPrefix + snippet,
                        query = searchQuery,
                        highlightColor = highlightAccent,
                        highlightBackground = highlightAccent.copy(alpha = 0.18f),
                    ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Suppress("CyclomaticComplexMethod")
@Composable
private fun WhatsAppThreadRow(
    thread: ChatThreadSummary,
    linkedDevice: ConnectedChatDevice?,
    isPeerTyping: Boolean = false,
    isLiveLocationActive: Boolean = false,
    isLiveLocationWarning: Boolean = false,
    highlightQuery: String,
    context: Context,
    use24Hour: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onAvatarClick: (() -> Unit)? = null,
    onViewIncomingLocation: (() -> Unit)? = null,
    incomingLiveLocationUpdatedAtMs: Long = 0L,
) {
    val displayTitle = linkedDevice?.displayName?.ifBlank { thread.chatTitle } ?: thread.chatTitle
    val initials = remember(displayTitle) { computeChatInitials(displayTitle) }
    val peerAvatarUri = linkedDevice?.peer?.avatarUri.orEmpty()
    val peerId = linkedDevice?.peer?.peerId.orEmpty()
    val initialAvatarBitmap =
        remember(peerAvatarUri, peerId, displayTitle) {
            PeerProfileImageStore
                .getCachedBitmapForPeer(
                    pathOrUri = peerAvatarUri,
                    peerId = peerId,
                    name = displayTitle,
                    maxDimPx = 128,
                )?.asImageBitmap()
        }
    val avatarBitmap by produceState<ImageBitmap?>(
        initialValue = initialAvatarBitmap,
        peerAvatarUri,
        peerId,
        displayTitle,
    ) {
        if (initialAvatarBitmap != null) {
            value = initialAvatarBitmap
            return@produceState
        }
        value =
            withContext(Dispatchers.IO) {
                val path =
                    PeerProfileImageStore.resolvePeerImagePath(
                        context = context,
                        pathOrUri = peerAvatarUri,
                        peerId = peerId,
                        name = displayTitle,
                    )
                if (path.isNotBlank()) {
                    PeerProfileImageStore.loadBitmap(context, path, maxDimPx = 128)?.asImageBitmap()
                } else {
                    null
                }
            }
    }
    val timeLabel = remember(thread.lastTimestamp, use24Hour) { formatChatThreadTime(thread.lastTimestamp, use24Hour) }
    val isDark = LocalAppIsDark.current ?: isSystemInDarkTheme()
    val isOutgoing = thread.lastDirection == ChatDirection.OUTGOING
    val highlightAccent = MaterialTheme.colorScheme.primary
    val previewPrefix =
        if (!isOutgoing && thread.lastSender.isNotBlank() && !thread.lastSender.equals(displayTitle, ignoreCase = true)) {
            "${thread.lastSender}: "
        } else {
            ""
        }

    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                ).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(modifier = Modifier.size(52.dp)) {
            Box(
                modifier =
                    Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .then(
                            if (onAvatarClick != null) {
                                Modifier.clickable(onClick = onAvatarClick)
                            } else {
                                Modifier
                            },
                        ),
                contentAlignment = Alignment.Center,
            ) {
                val currentAvatar = avatarBitmap
                if (currentAvatar != null) {
                    Image(
                        bitmap = currentAvatar,
                        contentDescription = displayTitle,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(
                        text = initials,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            if (linkedDevice != null) {
                val dotColor =
                    if (linkedDevice.isOnline) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    }
                Box(
                    modifier =
                        Modifier
                            .size(14.dp)
                            .align(Alignment.BottomEnd)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(2.dp)
                            .clip(CircleShape)
                            .background(dotColor),
                )
            }
            if (isLiveLocationActive || isLiveLocationWarning) {
                Box(
                    modifier =
                        Modifier
                            .size(16.dp)
                            .align(Alignment.TopEnd)
                            .testTag("thread_avatar_location_badge")
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(1.5.dp)
                            .clip(CircleShape)
                            .background(
                                if (isLiveLocationWarning) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.tertiary
                                },
                            ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = "Live location active",
                        tint =
                            if (isLiveLocationWarning) {
                                MaterialTheme.colorScheme.onError
                            } else {
                                MaterialTheme.colorScheme.onTertiary
                            },
                        modifier = Modifier.size(10.dp),
                    )
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (highlightQuery.isBlank()) {
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (thread.unreadCount > 0) FontWeight.Bold else FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    val highlightedTitle =
                        remember(displayTitle, highlightQuery, highlightAccent) {
                            buildHighlightedText(
                                text = displayTitle,
                                query = highlightQuery,
                                highlightColor = highlightAccent,
                                highlightBackground = highlightAccent.copy(alpha = 0.18f),
                            )
                        }
                    Text(
                        text = highlightedTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (thread.unreadCount > 0) FontWeight.Bold else FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color =
                        if (thread.unreadCount > 0) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    fontWeight = if (thread.unreadCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                )
            }

            if (isPeerTyping) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "typing",
                        style = MaterialTheme.typography.bodyMedium,
                        fontStyle = FontStyle.Italic,
                        fontWeight = FontWeight.Medium,
                        color = if (isDark) Color(0xFF4ADE80) else Color(0xFF25D366),
                    )
                    TypingDotsIndicator(
                        dotColor = if (isDark) Color(0xFF4ADE80) else Color(0xFF25D366),
                    )
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (isOutgoing && !thread.lastIsDeleted) {
                        ChatDeliveryStatusIcon(
                            status = thread.lastDeliveryStatus,
                            tintDefault = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val formattedPreviewBody =
                        remember(
                            thread.lastIsDeleted,
                            thread.lastDirection,
                            thread.lastMessageType,
                            thread.lastBody,
                            thread.lastPayloadJson,
                        ) {
                            when {
                                thread.lastIsDeleted ->
                                    ChatRichContentFormatter.formatDeletedPreview(isOutgoing)
                                thread.lastMessageType != ChatMessageType.TEXT ->
                                    ChatRichContentFormatter.formatPreview(
                                        messageType = thread.lastMessageType,
                                        body = thread.lastBody,
                                        payloadJson = thread.lastPayloadJson,
                                    )
                                else -> dev.zophop.data.ChatMarkdownParser.stripToPlainPreview(thread.lastBody)
                            }
                        }
                    val fullPreviewText = previewPrefix + formattedPreviewBody
                    if (highlightQuery.isBlank()) {
                        Text(
                            text = fullPreviewText,
                            style = MaterialTheme.typography.bodyMedium,
                            fontStyle = if (thread.lastIsDeleted) FontStyle.Italic else FontStyle.Normal,
                            color =
                                if (thread.unreadCount > 0 && !thread.lastIsDeleted) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        val highlightedPreview =
                            remember(fullPreviewText, highlightQuery, highlightAccent) {
                                buildHighlightedText(
                                    text = fullPreviewText,
                                    query = highlightQuery,
                                    highlightColor = highlightAccent,
                                    highlightBackground = highlightAccent.copy(alpha = 0.18f),
                                )
                            }
                        Text(
                            text = highlightedPreview,
                            style = MaterialTheme.typography.bodyMedium,
                            fontStyle = if (thread.lastIsDeleted) FontStyle.Italic else FontStyle.Normal,
                            color =
                                if (thread.unreadCount > 0 && !thread.lastIsDeleted) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (onViewIncomingLocation != null) {
                        LiveLocationFreshnessIcon(
                            updatedAtMs = incomingLiveLocationUpdatedAtMs,
                            containerHeight = 22.dp,
                            iconSize = 18.dp,
                            modifier =
                                Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(onClick = onViewIncomingLocation)
                                    .testTag("thread_live_location_chip"),
                        )
                    }
                }
            }
            if (thread.unreadCount > 0) {
                Box(
                    modifier =
                        Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (thread.unreadCount > 99) "99+" else thread.unreadCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchEmptyState(query: String) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        OutlinedCard(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.SearchOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(44.dp),
                )
                Text(
                    text = "No Matching Chats or Messages",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "No conversations or stored messages matched '$query'.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
internal fun ChatsNotificationPermissionBanner(
    onEnableClick: () -> Unit,
    onDismissClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedCard(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag("chats_notification_permission_banner"),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        colors =
            CardDefaults.outlinedCardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Default.NotificationsOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Enable App Notifications",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                IconButton(
                    onClick = onDismissClick,
                    modifier =
                        Modifier
                            .size(24.dp)
                            .testTag("chats_dismiss_notifications_banner"),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss notification banner",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Text(
                text = "Turn on app notifications to receive alerts, inline replies, and quick actions for new chat messages.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Button(
                    onClick = onEnableClick,
                    modifier =
                        Modifier
                            .heightIn(min = 34.dp)
                            .testTag("chats_enable_notifications_button"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Enable Notifications", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
internal fun ChatsFullScreenCallPermissionBanner(
    onEnableClick: () -> Unit,
    onDismissClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedCard(
        modifier =
            modifier
                .fillMaxWidth()
                .testTag("chats_full_screen_call_permission_banner"),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        colors =
            CardDefaults.outlinedCardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Default.Call,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Allow Full-Screen Call Alerts",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                IconButton(
                    onClick = onDismissClick,
                    modifier =
                        Modifier
                            .size(24.dp)
                            .testTag("chats_dismiss_full_screen_call_banner"),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss full-screen call banner",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Text(
                text = "Enable full-screen notifications so incoming P2P calls wake the screen and open the answer screen while locked.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Button(
                    onClick = onEnableClick,
                    modifier =
                        Modifier
                            .heightIn(min = 34.dp)
                            .testTag("chats_enable_full_screen_call_button"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Enable Full-Screen Calls", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun ChatsEmptyState(
    hasConnectedDevices: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        OutlinedCard(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Chat,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp),
                )
                Text(
                    text = "No Chat Messages Yet",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text =
                        if (hasConnectedDevices) {
                            "Tap the New Chat button below to message any connected device, or add a Message Sink node to any workflow."
                        } else {
                            "Add a Message Sink node to any workflow to store incoming SMS, notifications, P2P messages, or formatted payloads as organized chat threads."
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

internal fun buildHighlightedText(
    text: String,
    query: String,
    highlightColor: Color = DEFAULT_SEARCH_HIGHLIGHT,
    highlightBackground: Color = DEFAULT_SEARCH_HIGHLIGHT.copy(alpha = 0.18f),
): AnnotatedString {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        var startIndex = 0
        while (startIndex < text.length) {
            val matchIndex = text.indexOf(trimmed, startIndex = startIndex, ignoreCase = true)
            if (matchIndex < 0) break
            val endIndex = matchIndex + trimmed.length
            addStyle(
                style =
                    SpanStyle(
                        fontWeight = FontWeight.Bold,
                        color = highlightColor,
                        background = highlightBackground,
                    ),
                start = matchIndex,
                end = endIndex,
            )
            startIndex = endIndex
        }
    }
}

internal fun buildSearchSnippet(
    body: String,
    query: String,
): String {
    val trimmed = query.trim()
    val matchIndex = if (trimmed.isNotEmpty()) body.indexOf(trimmed, ignoreCase = true) else -1
    if (matchIndex <= SNIPPET_TRIGGER_INDEX) return body
    val rawStart = (matchIndex - SNIPPET_LOOKBACK_CHARS).coerceAtLeast(0)
    val spaceIdx = body.lastIndexOf(' ', startIndex = matchIndex).takeIf { it >= rawStart }
    val sliceStart = if (spaceIdx != null) spaceIdx + 1 else rawStart
    return if (sliceStart > 0) "…${body.substring(sliceStart)}" else body
}

internal fun computeChatInitials(title: String): String {
    val parts =
        title
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
    return when {
        parts.isEmpty() -> "CH"
        parts.size == 1 -> parts[0].take(2).uppercase(Locale.getDefault())
        else -> (parts[0].take(1) + parts[1].take(1)).uppercase(Locale.getDefault())
    }
}

private val monthDayFormatThreadLocal =
    object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat = SimpleDateFormat("MMM d", Locale.getDefault())
    }

private fun formatChatThreadTime(
    epochMillis: Long,
    use24Hour: Boolean = false,
): String {
    if (epochMillis <= 0L) return ""
    val nowCal = Calendar.getInstance()
    val msgCal = Calendar.getInstance().apply { timeInMillis = epochMillis }
    val sameDay =
        nowCal.get(Calendar.YEAR) == msgCal.get(Calendar.YEAR) &&
            nowCal.get(Calendar.DAY_OF_YEAR) == msgCal.get(Calendar.DAY_OF_YEAR)
    return if (sameDay) {
        formatClockTime(epochMillis, use24Hour = use24Hour)
    } else {
        monthDayFormatThreadLocal.get()?.format(Date(epochMillis)).orEmpty()
    }
}
