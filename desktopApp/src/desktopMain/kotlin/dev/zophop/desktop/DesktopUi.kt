package dev.zophop.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.AppThemeMode
import dev.zophop.core.ui.AppThemePalette
import dev.zophop.core.ui.AppTimeFormat
import dev.zophop.core.ui.LocalAppIsDark
import dev.zophop.core.ui.ZopHopTheme
import dev.zophop.core.ui.components.ZopHopSpriteBackdrop
import dev.zophop.data.AppSettings
import dev.zophop.feature.calls.domain.CallPhase
import dev.zophop.feature.calls.domain.CallSessionState
import dev.zophop.plugin.p2p.CompanionCallEventType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

enum class DesktopTab {
    CHATS,
    CALLS,
    NOTIFICATIONS,
    CREDENTIALS,
    APPS,
    SETTINGS,
}

@Composable
fun DesktopApp(
    container: DesktopAppContainer,
    onActivateWindow: () -> Unit = {},
    onApplyWindowTheme: (isDark: Boolean, background: Color) -> Unit = { _, _ -> },
    titleBar: @Composable () -> Unit = {},
) {
    val initialSettings = remember { container.settingsRepository.getSettings() }
    var themeMode by remember { mutableStateOf(AppThemeMode.fromId(initialSettings.themeMode)) }
    var themePalette by remember { mutableStateOf(AppThemePalette.fromId(initialSettings.themePalette)) }
    var timeFormat by remember { mutableStateOf(AppTimeFormat.fromId(initialSettings.timeFormat)) }
    var selectedTab by remember { mutableStateOf(DesktopTab.CHATS) }
    var showPairDialog by remember { mutableStateOf(false) }
    var pairDialogInitialTab by remember { mutableIntStateOf(0) }
    var replaceCompanionName by remember { mutableStateOf<String?>(null) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var isFindMyPhoneBusy by remember { mutableStateOf(false) }
    val localIdentity by container.localIdentity.collectAsState()
    val callState by container.callCoordinator.sessionState.collectAsState()
    val companionState by container.companionClient.state.collectAsState()
    val canViewCredentials =
        companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CREDENTIALS_VIEW)
    val canViewSettings =
        companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.SETTINGS_VIEW)
    val canViewApps =
        companionState.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.APPS_VIEW)
    LaunchedEffect(selectedTab, canViewCredentials, canViewApps) {
        if (selectedTab == DesktopTab.CREDENTIALS && !canViewCredentials) {
            selectedTab = DesktopTab.CHATS
        }
        if (selectedTab == DesktopTab.APPS && !canViewApps) {
            selectedTab = DesktopTab.CHATS
        }
    }
    val mirrorCall by container.companionClient.activeMirrorCall.collectAsState()
    val inAppToast by container.notificationManager.inAppToast.collectAsState()
    val totalUnread by container.chatRepository.getUnreadCountFlow().collectAsState(0)
    val unreadNotifications by container.notificationHistoryStore.unreadCount.collectAsState()
    val pendingOpenChatId by container.pendingOpenChatId.collectAsState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(pendingOpenChatId) {
        if (!pendingOpenChatId.isNullOrBlank()) {
            selectedTab = DesktopTab.CHATS
        }
    }

    LaunchedEffect(totalUnread) {
        container.notificationManager.updateUnreadBadge(totalUnread)
    }

    LaunchedEffect(callState.phase, callState.callId) {
        if (callState.phase == CallPhase.INCOMING_RINGING || callState.phase == CallPhase.OUTGOING_RINGING) {
            selectedTab = DesktopTab.CALLS
            if (callState.phase == CallPhase.INCOMING_RINGING) {
                onActivateWindow()
            }
        }
        if (callState.phase == CallPhase.OUTGOING_RINGING) {
            container.notificationManager.startOutgoingRingback(callState.callId)
        } else {
            container.notificationManager.stopOutgoingRingback()
        }
    }

    ZopHopTheme(
        themeMode = themeMode,
        themePalette = themePalette,
        timeFormat = timeFormat,
    ) {
        val resolvedIsDark = LocalAppIsDark.current ?: isSystemInDarkTheme()
        val windowBg = MaterialTheme.colorScheme.surfaceContainerLow
        LaunchedEffect(resolvedIsDark, windowBg) {
            onApplyWindowTheme(resolvedIsDark, windowBg)
        }
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                titleBar()
                val isRingingPrimary =
                    companionState.operatingMode == AppSettings.DESKTOP_MODE_COMPANION &&
                        companionState.findMyDeviceRinging
                AnimatedVisibility(
                    visible = isRingingPrimary,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    FindMyPhoneRingingBanner(
                        deviceName = companionState.primaryDeviceName.ifBlank { "your phone" },
                        onStopRinging = { container.companionClient.stopRingingPrimaryDevice() },
                    )
                }
                val activeMirrorCall = mirrorCall
                if (callState.phase != CallPhase.IDLE && callState.phase != CallPhase.INCOMING_RINGING) {
                    ActiveCallBanner(container = container, callState = callState)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                } else if (callState.phase == CallPhase.IDLE && activeMirrorCall != null) {
                    val mirrored = activeMirrorCall
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Default.Call, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                Column {
                                    Text(
                                        "Incoming ${mirrored.mediaType.lowercase()} call on phone",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                    Text(
                                        mirrored.remotePeerName.ifBlank { mirrored.remotePeerId.take(8) },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                    )
                                }
                            }
                            TextButton(
                                onClick = {
                                    container.companionClient.clearMirrorCall(mirrored.callId)
                                    container.notificationManager.stopIncomingCallAlert(mirrored.callId)
                                    scope.launch {
                                        container.companionClient.sendCallEvent(
                                            mirrored.copy(eventType = CompanionCallEventType.DECLINED_ON_COMPANION),
                                        )
                                    }
                                },
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            ) {
                                Text("Decline")
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                if (companionState.operatingMode == AppSettings.DESKTOP_MODE_COMPANION &&
                    companionState.pendingSasCode.isNotBlank()
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                "Confirm code on ${companionState.primaryDeviceName.ifBlank { "your phone" }}:",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Text(
                                "${companionState.pendingSasCode.take(3)} ${companionState.pendingSasCode.drop(3)}",
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    val isCompanionLinked =
                        companionState.operatingMode == AppSettings.DESKTOP_MODE_COMPANION &&
                            companionState.primaryPeerId.isNotBlank()
                    DesktopNavigationRail(
                        selectedTab = selectedTab,
                        totalUnread = totalUnread,
                        unreadNotifications = unreadNotifications,
                        localIdentity = localIdentity,
                        showCredentials = canViewCredentials,
                        showApps = canViewApps,
                        showFindMyPhone = isCompanionLinked,
                        isPhoneRinging = isRingingPrimary,
                        isFindMyPhoneBusy = isFindMyPhoneBusy,
                        onFindMyPhoneClick = {
                            if (!isFindMyPhoneBusy) {
                                isFindMyPhoneBusy = true
                                scope.launch {
                                    try {
                                        val phoneName =
                                            companionState.primaryDeviceName.ifBlank { "your phone" }
                                        val res =
                                            if (isRingingPrimary) {
                                                container.companionClient.stopRingingPrimaryDevice()
                                            } else {
                                                container.companionClient.ringPrimaryDevice()
                                            }
                                        res.onSuccess {
                                            container.notificationManager.notifySystem(
                                                title = "Find My Phone",
                                                body =
                                                    if (isRingingPrimary) {
                                                        "Stopped ringing on $phoneName."
                                                    } else {
                                                        "Ringing $phoneName…"
                                                    },
                                            )
                                        }.onFailure { err ->
                                            container.notificationManager.notifySystem(
                                                title = "Find My Phone",
                                                body = err.message ?: "Could not reach $phoneName.",
                                            )
                                        }
                                    } finally {
                                        isFindMyPhoneBusy = false
                                    }
                                }
                            }
                        },
                        onOpenProfile = { showProfileDialog = true },
                        onSelectTab = { selectedTab = it },
                    )
                    VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ZopHopSpriteBackdrop(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        when (selectedTab) {
                            DesktopTab.CHATS ->
                                DesktopChatsPane(
                                    container = container,
                                    requestedChatId = pendingOpenChatId,
                                    onConsumeRequestedChatId = { container.consumePendingOpenChatId() },
                                    onOpenPairDialog = {
                                        pairDialogInitialTab = 0
                                        replaceCompanionName = null
                                        showPairDialog = true
                                    },
                                    onOpenSettings = {
                                        selectedTab = DesktopTab.SETTINGS
                                    },
                                )
                            DesktopTab.CALLS -> DesktopCallsPane(container, onOpenChat = { selectedTab = DesktopTab.CHATS })
                            DesktopTab.NOTIFICATIONS ->
                                DesktopNotificationHistoryPane(
                                    container = container,
                                    timeFormat = timeFormat,
                                )
                            DesktopTab.CREDENTIALS ->
                                if (canViewCredentials) {
                                    DesktopCredentialsPane(container)
                                } else {
                                    DesktopChatsPane(
                                        container = container,
                                        onOpenPairDialog = {
                                            pairDialogInitialTab = 0
                                            replaceCompanionName = null
                                            showPairDialog = true
                                        },
                                        onOpenSettings = {},
                                    )
                                }
                            DesktopTab.APPS ->
                                if (canViewApps) {
                                    dev.zophop.desktop.apps.DesktopAppsPane(
                                        container = container,
                                        onOpenCredentials =
                                            if (canViewCredentials) {
                                                { selectedTab = DesktopTab.CREDENTIALS }
                                            } else {
                                                null
                                            },
                                    )
                                } else {
                                    DesktopChatsPane(
                                        container = container,
                                        onOpenPairDialog = {
                                            pairDialogInitialTab = 0
                                            replaceCompanionName = null
                                            showPairDialog = true
                                        },
                                        onOpenSettings = {},
                                    )
                                }
                            DesktopTab.SETTINGS ->
                                DesktopSettingsPane(
                                    container = container,
                                    themeMode = themeMode,
                                    themePalette = themePalette,
                                    timeFormat = timeFormat,
                                    canViewSharedSettings = canViewSettings,
                                    onOpenCredentials =
                                        if (canViewCredentials) {
                                            { selectedTab = DesktopTab.CREDENTIALS }
                                        } else {
                                            null
                                        },
                                    onOpenPairDialog = {
                                        pairDialogInitialTab = 0
                                        replaceCompanionName = null
                                        showPairDialog = true
                                    },
                                    onReplaceCompanion = { name ->
                                        pairDialogInitialTab = 0
                                        replaceCompanionName = name
                                        showPairDialog = true
                                    },
                                    onOpenProfileDialog = { showProfileDialog = true },
                                    onThemeModeChange = { next ->
                                        themeMode = next
                                        val cur = container.settingsRepository.getSettings()
                                        container.settingsRepository.saveSettings(cur.copy(themeMode = next.id))
                                    },
                                    onThemePaletteChange = { next ->
                                        themePalette = next
                                        val cur = container.settingsRepository.getSettings()
                                        container.settingsRepository.saveSettings(cur.copy(themePalette = next.id))
                                    },
                                    onTimeFormatChange = { next ->
                                        timeFormat = next
                                        val cur = container.settingsRepository.getSettings()
                                        container.settingsRepository.saveSettings(cur.copy(timeFormat = next.id))
                                    },
                                )
                        }
                    }
                }
            }
            if (showPairDialog) {
                PairDeviceDialog(
                    container = container,
                    initialTab = pairDialogInitialTab,
                    replaceCompanionName = replaceCompanionName,
                    onDismiss = {
                        showPairDialog = false
                        replaceCompanionName = null
                    },
                )
            }
            if (showProfileDialog) {
                DesktopProfileDialog(
                    container = container,
                    onDismiss = { showProfileDialog = false },
                )
            }
            val activeToast = inAppToast
            val profileImageVersion by DesktopProfileImageStore.imageVersion.collectAsState()
            val isDirectRinging = callState.phase == CallPhase.INCOMING_RINGING
            val mirroredRinging = mirrorCall?.takeIf { !isDirectRinging }
            val ringerVisible = isDirectRinging || mirroredRinging != null
            val ringerCallId = if (isDirectRinging) callState.callId else mirroredRinging?.callId.orEmpty()
            val ringerPeerId = if (isDirectRinging) callState.peerId else mirroredRinging?.remotePeerId.orEmpty()
            val ringerCallerName =
                if (isDirectRinging) {
                    callState.peerName.ifBlank { callState.peerId.take(8) }
                } else {
                    mirroredRinging?.remotePeerName.orEmpty().ifBlank { mirroredRinging?.remotePeerId.orEmpty().take(8) }
                }
            val ringerIsVideo =
                if (isDirectRinging) {
                    callState.isVideoCall
                } else {
                    mirroredRinging?.mediaType.equals("VIDEO", ignoreCase = true)
                }
            val ringerAvatarUri =
                remember(ringerPeerId, profileImageVersion) {
                    if (ringerPeerId.isBlank()) {
                        ""
                    } else {
                        DesktopProfileImageStore.resolvePeerImagePath(
                            profileDir = container.profileDir,
                            peerId = ringerPeerId,
                            isCover = false,
                        )
                    }
                }

            // Full WhatsApp-style Incoming Call Ringer Overlay (always visible above any tab)
            DesktopIncomingCallRingerOverlay(
                visible = ringerVisible,
                callId = ringerCallId,
                callerName = ringerCallerName.ifBlank { "Incoming Call" },
                avatarUri = ringerAvatarUri,
                isVideoCall = ringerIsVideo,
                isMirrorOnly = !isDirectRinging && mirroredRinging != null,
                onAccept =
                    if (isDirectRinging) {
                        {
                            container.notificationManager.stopIncomingCallAlert(callState.callId)
                            container.callCoordinator.acceptIncomingCall()
                            selectedTab = DesktopTab.CALLS
                        }
                    } else {
                        null
                    },
                onDecline = {
                    if (isDirectRinging) {
                        container.notificationManager.stopIncomingCallAlert(callState.callId)
                        container.callCoordinator.rejectIncomingCall()
                    } else if (mirroredRinging != null) {
                        container.companionClient.clearMirrorCall(mirroredRinging.callId)
                        container.notificationManager.stopIncomingCallAlert(mirroredRinging.callId)
                        scope.launch {
                            container.companionClient.sendCallEvent(
                                mirroredRinging.copy(eventType = CompanionCallEventType.DECLINED_ON_COMPANION),
                            )
                        }
                    }
                },
                onSilenceRingtone = {
                    container.notificationManager.stopIncomingCallAlert(ringerCallId)
                },
            )

            if (!ringerVisible && activeToast != null) {
                val toast = activeToast
                Box(modifier = Modifier.fillMaxSize().padding(18.dp), contentAlignment = Alignment.TopEnd) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shadowElevation = 6.dp,
                        modifier =
                            Modifier
                                .width(320.dp)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                                .clickable {
                                    container.notificationManager.onToastClicked(toast)
                                    if (toast.chatId.isNotBlank()) {
                                        selectedTab = DesktopTab.CHATS
                                    } else if (toast.type == DesktopNotificationType.SYSTEM) {
                                        selectedTab = DesktopTab.NOTIFICATIONS
                                    }
                                    onActivateWindow()
                                },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Chat,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    toast.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    toast.body,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(onClick = { container.notificationManager.dismissToast() }) {
                                Text("×")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DesktopNavigationRail(
    selectedTab: DesktopTab,
    totalUnread: Int,
    unreadNotifications: Int,
    localIdentity: dev.zophop.plugin.p2p.P2pIdentity?,
    showCredentials: Boolean,
    showApps: Boolean,
    showFindMyPhone: Boolean,
    isPhoneRinging: Boolean,
    isFindMyPhoneBusy: Boolean,
    onFindMyPhoneClick: () -> Unit,
    onOpenProfile: () -> Unit,
    onSelectTab: (DesktopTab) -> Unit,
) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.width(64.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        ZopHopBrandIcon(
            modifier =
                Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp)),
        )
        Spacer(Modifier.height(16.dp))
        NavigationRailItem(
            selected = selectedTab == DesktopTab.CHATS,
            onClick = { onSelectTab(DesktopTab.CHATS) },
            icon = {
                BadgedBox(
                    badge = {
                        if (totalUnread > 0) {
                            Badge { Text(if (totalUnread > 99) "99+" else totalUnread.toString()) }
                        }
                    },
                ) {
                    Icon(Icons.Default.Chat, contentDescription = "Chats")
                }
            },
        )
        NavigationRailItem(
            selected = selectedTab == DesktopTab.CALLS,
            onClick = { onSelectTab(DesktopTab.CALLS) },
            icon = { Icon(Icons.Default.Call, contentDescription = "Calls") },
        )
        NavigationRailItem(
            selected = selectedTab == DesktopTab.NOTIFICATIONS,
            onClick = { onSelectTab(DesktopTab.NOTIFICATIONS) },
            icon = {
                BadgedBox(
                    badge = {
                        if (unreadNotifications > 0) {
                            Badge { Text(if (unreadNotifications > 99) "99+" else unreadNotifications.toString()) }
                        }
                    },
                ) {
                    Icon(Icons.Default.Notifications, contentDescription = "Notifications")
                }
            },
        )
        if (showCredentials) {
            NavigationRailItem(
                selected = selectedTab == DesktopTab.CREDENTIALS,
                onClick = { onSelectTab(DesktopTab.CREDENTIALS) },
                icon = { Icon(Icons.Default.Lock, contentDescription = "Credentials") },
            )
        }
        if (showApps) {
            NavigationRailItem(
                selected = selectedTab == DesktopTab.APPS,
                onClick = { onSelectTab(DesktopTab.APPS) },
                icon = { Icon(Icons.Default.Apps, contentDescription = "Apps") },
            )
        }
        Spacer(Modifier.weight(1f))
        if (showFindMyPhone) {
            val tooltipText = if (isPhoneRinging) "Stop ringing phone" else "Find My Phone (ring)"
            TooltipArea(
                tooltip = {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.inverseSurface,
                        shadowElevation = 4.dp,
                    ) {
                        Text(
                            text = tooltipText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.inverseOnSurface,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                },
                modifier = Modifier.padding(bottom = 8.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color =
                        if (isPhoneRinging) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                    border =
                        BorderStroke(
                            1.dp,
                            if (isPhoneRinging) {
                                MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                        ),
                    modifier =
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !isFindMyPhoneBusy, onClick = onFindMyPhoneClick),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isFindMyPhoneBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color =
                                    if (isPhoneRinging) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                            )
                        } else {
                            Icon(
                                imageVector =
                                    if (isPhoneRinging) {
                                        Icons.Default.NotificationsOff
                                    } else {
                                        Icons.Default.NotificationsActive
                                    },
                                contentDescription = tooltipText,
                                tint =
                                    if (isPhoneRinging) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
        Box(
            modifier =
                Modifier
                    .padding(bottom = 6.dp)
                    .size(34.dp)
                    .clip(CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                    .clickable(onClick = onOpenProfile),
        ) {
            PeerAvatar(
                name = localIdentity?.deviceName.orEmpty().ifBlank { "Me" },
                sizeDp = 34,
                avatarUri = localIdentity?.avatarUri.orEmpty(),
            )
        }
        NavigationRailItem(
            selected = selectedTab == DesktopTab.SETTINGS,
            onClick = { onSelectTab(DesktopTab.SETTINGS) },
            icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
        )
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ActiveCallBanner(
    container: DesktopAppContainer,
    callState: CallSessionState,
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PeerAvatar(name = callState.peerName.ifBlank { "Peer" }, sizeDp = 36)
                Column {
                    Text(
                        text = callState.peerName.ifBlank { "Encrypted Call" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = "${if (callState.isVideoCall) "Video" else "Audio"} • ${callState.phase.name}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (callState.phase == CallPhase.INCOMING_RINGING) {
                    Button(onClick = { container.callCoordinator.acceptIncomingCall() }) {
                        Text("Accept")
                    }
                    Button(
                        onClick = { container.callCoordinator.rejectIncomingCall() },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text("Decline")
                    }
                } else {
                    FilledTonalButton(onClick = { container.callCoordinator.toggleMute() }) {
                        Icon(
                            imageVector = if (callState.isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (callState.isMuted) "Unmute" else "Mute")
                    }
                    Button(
                        onClick = { container.callCoordinator.endCall() },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Default.CallEnd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Hang up")
                    }
                }
            }
        }
    }
}

@Composable
private fun ZopHopBrandIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val sx = size.width / 108f
        val sy = size.height / 108f
        val sr = minOf(sx, sy)

        // Base gradient matching app/src/main/res/drawable/ic_launcher_background.xml
        drawRect(
            brush =
                Brush.linearGradient(
                    colorStops =
                        arrayOf(
                            0f to Color(0xFF111827),
                            1f to Color(0xFF090D16),
                        ),
                    start = Offset(0f, 0f),
                    end = Offset(size.width, size.height),
                ),
        )
        // Emerald glow (top left)
        drawRect(
            brush =
                Brush.radialGradient(
                    colorStops =
                        arrayOf(
                            0f to Color(0x8C10B981),
                            0.6f to Color(0x40064E3B),
                            1f to Color(0x00064E3B),
                        ),
                    center = Offset(22f * sx, 16f * sy),
                    radius = 82f * sr,
                ),
        )
        // Amber glow (bottom right)
        drawRect(
            brush =
                Brush.radialGradient(
                    colorStops =
                        arrayOf(
                            0f to Color(0x4DF59E0B),
                            1f to Color(0x00F59E0B),
                        ),
                    center = Offset(96f * sx, 100f * sy),
                    radius = 55f * sr,
                ),
        )

        // Bolt-shaped workflow path matching app/src/main/res/drawable/ic_launcher_foreground.xml
        val boltPath =
            Path().apply {
                moveTo(64.07f * sx, 31.23f * sy)
                lineTo(46.9f * sx, 54.99f * sy)
                lineTo(62.09f * sx, 54.99f * sy)
                lineTo(43.94f * sx, 76.77f * sy)
            }
        drawPath(
            path = boltPath,
            brush =
                Brush.verticalGradient(
                    colorStops =
                        arrayOf(
                            0f to Color(0xFF6EE7B7),
                            1f to Color(0xFF10B981),
                        ),
                    startY = 27f * sy,
                    endY = 82f * sy,
                ),
            style =
                Stroke(
                    width = 7.6f * sr,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
        )

        // Start node (mint + emerald center)
        drawCircle(
            color = Color(0xFFD1FAE5),
            radius = 6.93f * sr,
            center = Offset(64.07f * sx, 31.23f * sy),
        )
        drawCircle(
            color = Color(0xFF059669),
            radius = 2.8f * sr,
            center = Offset(64.07f * sx, 31.23f * sy),
        )

        // End node (amber + dark center)
        drawCircle(
            color = Color(0xFFFBBF24),
            radius = 6.93f * sr,
            center = Offset(43.94f * sx, 76.77f * sy),
        )
        drawCircle(
            color = Color(0xFF451A03),
            radius = 2.8f * sr,
            center = Offset(43.94f * sx, 76.77f * sy),
        )
    }
}

@Composable
private fun FindMyPhoneRingingBanner(
    deviceName: String,
    onStopRinging: suspend () -> Result<Unit>,
) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var elapsedSeconds by remember { mutableIntStateOf(0) }
    var isStopping by remember { mutableStateOf(false) }
    var stopError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        elapsedSeconds = 0
        while (true) {
            delay(1.seconds)
            elapsedSeconds += 1
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "findMyPhonePulse")
    val pulseState =
        pulseTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec =
                infiniteRepeatable(
                    animation = tween(durationMillis = 1200, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart,
                ),
            label = "ringPulse",
        )
    val pulseColor = cs.error
    val mins = elapsedSeconds / 60
    val secs = elapsedSeconds % 60
    val elapsedLabel = "%d:%02d".format(mins, secs)

    Column(modifier = Modifier.fillMaxWidth()) {
        Surface(
            color = cs.errorContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(40.dp)
                            .drawBehind {
                                val p = pulseState.value
                                val radius = (size.minDimension / 2f) * (0.85f + 0.5f * p)
                                drawCircle(
                                    color = pulseColor.copy(alpha = (1f - p) * 0.35f),
                                    radius = radius,
                                )
                            },
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = cs.error,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.NotificationsActive,
                                contentDescription = null,
                                tint = cs.onError,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Ringing $deviceName",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = cs.onErrorContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = cs.error.copy(alpha = 0.16f),
                            border = BorderStroke(0.5.dp, cs.error.copy(alpha = 0.35f)),
                        ) {
                            Text(
                                text = elapsedLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                color = cs.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = stopError ?: "Playing alarm at full volume on your phone",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (stopError != null) cs.error else cs.onErrorContainer.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    enabled = !isStopping,
                    onClick = {
                        isStopping = true
                        stopError = null
                        scope.launch {
                            val res = onStopRinging()
                            isStopping = false
                            if (res.isFailure) {
                                stopError = "Could not stop ringing: ${res.exceptionOrNull()?.message.orEmpty()}"
                            }
                        }
                    },
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = cs.error,
                            contentColor = cs.onError,
                        ),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.NotificationsOff,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isStopping) "Stopping…" else "Stop Ringing",
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        HorizontalDivider(color = cs.error.copy(alpha = 0.25f))
    }
}
