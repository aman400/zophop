package dev.zophop.desktop

import androidx.compose.animation.AnimatedContent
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
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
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
import dev.zophop.domain.model.CredentialType
import dev.zophop.feature.calls.domain.CallPhase
import dev.zophop.feature.calls.domain.CallSessionState
import dev.zophop.feature.calls.domain.IceServerConfigParser
import dev.zophop.plugin.p2p.CompanionCallEventType
import dev.zophop.plugin.p2p.P2pPairingPayload
import dev.zophop.plugin.p2p.QrCodeCodec
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.image.BufferedImage
import kotlin.time.Duration.Companion.seconds

enum class DesktopTab {
    CHATS,
    CALLS,
    NOTIFICATIONS,
    CREDENTIALS,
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
    LaunchedEffect(selectedTab, canViewCredentials) {
        if (selectedTab == DesktopTab.CREDENTIALS && !canViewCredentials) {
            selectedTab = DesktopTab.CHATS
        }
    }
    val mirrorCall by container.companionClient.activeMirrorCall.collectAsState()
    val inAppToast by container.notificationManager.inAppToast.collectAsState()
    val totalUnread by container.chatRepository.getUnreadCountFlow().collectAsState(0)
    val unreadNotifications by container.notificationHistoryStore.unreadCount.collectAsState()
    val scope = rememberCoroutineScope()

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

private enum class DesktopSettingsGroup(
    val title: String,
    val subtitle: String,
    val requiresSharedSettings: Boolean = false,
) {
    DEVICE_COMPANION(
        title = "Device & Companion",
        subtitle = "Operating mode, linked phone, pairing & P2P identity",
    ),
    APPEARANCE_DISPLAY(
        title = "Appearance & Display",
        subtitle = "Theme mode, color palette & 12h/24h time format",
    ),
    CHATS_NOTIFICATIONS(
        title = "Chats & Notifications",
        subtitle = "Smart actions, Enter key, alerts & audio/video devices",
    ),
    NETWORK_RELAY(
        title = "Network & Relay",
        subtitle = "WSS relay fallback, mDNS & STUN/TURN call traversal",
        requiresSharedSettings = true,
    ),
    BACKUP_DATA(
        title = "Backup & Data",
        subtitle = "Cloud & Chat Backup (ZopHop Server + S3)",
        requiresSharedSettings = true,
    ),
    STORAGE_ABOUT(
        title = "Storage & About",
        subtitle = "Media cache, app version & updates",
    ),
}

@Composable
private fun DesktopSettingsNavigationCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    OutlinedCard(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopSettingsPane(
    container: DesktopAppContainer,
    themeMode: AppThemeMode,
    themePalette: AppThemePalette,
    timeFormat: AppTimeFormat,
    canViewSharedSettings: Boolean = true,
    onOpenCredentials: (() -> Unit)? = null,
    onOpenPairDialog: () -> Unit,
    onReplaceCompanion: (String) -> Unit,
    onOpenProfileDialog: () -> Unit,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onThemePaletteChange: (AppThemePalette) -> Unit,
    onTimeFormatChange: (AppTimeFormat) -> Unit,
) {
    val identity by container.localIdentity.collectAsState()
    var activeGroup by remember { mutableStateOf<DesktopSettingsGroup?>(null) }

    LaunchedEffect(canViewSharedSettings, activeGroup) {
        if (!canViewSharedSettings && activeGroup?.requiresSharedSettings == true) {
            activeGroup = null
        }
    }

    AnimatedContent(
        targetState = activeGroup,
        transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(110)) },
        modifier = Modifier.fillMaxSize(),
    ) { group ->
        if (group == null) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().widthIn(max = 780.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        "Settings",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(2.dp))

                    DesktopMyProfileSettingsCard(
                        localIdentity = identity,
                        onClick = onOpenProfileDialog,
                    )

                    DesktopSettingsNavigationCard(
                        icon = Icons.Default.Devices,
                        title = DesktopSettingsGroup.DEVICE_COMPANION.title,
                        subtitle = DesktopSettingsGroup.DEVICE_COMPANION.subtitle,
                        onClick = { activeGroup = DesktopSettingsGroup.DEVICE_COMPANION },
                    )
                    DesktopSettingsNavigationCard(
                        icon = Icons.Default.Palette,
                        title = DesktopSettingsGroup.APPEARANCE_DISPLAY.title,
                        subtitle = DesktopSettingsGroup.APPEARANCE_DISPLAY.subtitle,
                        onClick = { activeGroup = DesktopSettingsGroup.APPEARANCE_DISPLAY },
                    )
                    DesktopSettingsNavigationCard(
                        icon = Icons.AutoMirrored.Filled.Chat,
                        title = DesktopSettingsGroup.CHATS_NOTIFICATIONS.title,
                        subtitle = DesktopSettingsGroup.CHATS_NOTIFICATIONS.subtitle,
                        onClick = { activeGroup = DesktopSettingsGroup.CHATS_NOTIFICATIONS },
                    )

                    if (canViewSharedSettings) {
                        DesktopSettingsNavigationCard(
                            icon = Icons.Default.Router,
                            title = DesktopSettingsGroup.NETWORK_RELAY.title,
                            subtitle = DesktopSettingsGroup.NETWORK_RELAY.subtitle,
                            onClick = { activeGroup = DesktopSettingsGroup.NETWORK_RELAY },
                        )
                        DesktopSettingsNavigationCard(
                            icon = Icons.Default.CloudUpload,
                            title = DesktopSettingsGroup.BACKUP_DATA.title,
                            subtitle = DesktopSettingsGroup.BACKUP_DATA.subtitle,
                            onClick = { activeGroup = DesktopSettingsGroup.BACKUP_DATA },
                        )
                    }

                    DesktopSettingsNavigationCard(
                        icon = Icons.Default.Info,
                        title = DesktopSettingsGroup.STORAGE_ABOUT.title,
                        subtitle = DesktopSettingsGroup.STORAGE_ABOUT.subtitle,
                        onClick = { activeGroup = DesktopSettingsGroup.STORAGE_ABOUT },
                    )

                    if (!canViewSharedSettings) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        "Shared phone settings hidden",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        "Network & Relay and Backup & Data are hidden by your linked phone's permissions. Local desktop settings, pairing, switching to Independent mode, and app updates remain available.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconButton(onClick = { activeGroup = null }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back to Settings",
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = group.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = group.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().widthIn(max = 780.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        when (group) {
                            DesktopSettingsGroup.DEVICE_COMPANION -> {
                                DesktopCompanionModeCard(
                                    container = container,
                                    onOpenPairDialog = onOpenPairDialog,
                                    onReplaceCompanion = onReplaceCompanion,
                                )
                                DesktopP2pIdentityCard(
                                    container = container,
                                    onOpenPairDialog = onOpenPairDialog,
                                )
                            }
                            DesktopSettingsGroup.APPEARANCE_DISPLAY -> {
                                DesktopAppearanceSettingsCard(
                                    themeMode = themeMode,
                                    themePalette = themePalette,
                                    timeFormat = timeFormat,
                                    onThemeModeChange = onThemeModeChange,
                                    onThemePaletteChange = onThemePaletteChange,
                                    onTimeFormatChange = onTimeFormatChange,
                                )
                            }
                            DesktopSettingsGroup.CHATS_NOTIFICATIONS -> {
                                DesktopNotificationsSettingsCard(container = container)
                                DesktopChatPreferencesCard(container)
                                DesktopAudioVideoDevicesCard(container)
                            }
                            DesktopSettingsGroup.NETWORK_RELAY -> {
                                if (canViewSharedSettings) {
                                    DesktopNetworkAndRelaySettingsCard(
                                        container = container,
                                        onOpenCredentials = onOpenCredentials,
                                    )
                                }
                            }
                            DesktopSettingsGroup.BACKUP_DATA -> {
                                if (canViewSharedSettings) {
                                    DesktopCloudBackupCard(
                                        container = container,
                                        onOpenCredentials = onOpenCredentials,
                                    )
                                }
                            }
                            DesktopSettingsGroup.STORAGE_ABOUT -> {
                                DesktopStorageAndCacheCard(container)
                                DesktopAboutCard(container)
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopAppearanceSettingsCard(
    themeMode: AppThemeMode,
    themePalette: AppThemePalette,
    timeFormat: AppTimeFormat,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onThemePaletteChange: (AppThemePalette) -> Unit,
    onTimeFormatChange: (AppTimeFormat) -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Appearance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = themeMode == mode,
                        onClick = { onThemeModeChange(mode) },
                        label = { Text(mode.label) },
                    )
                }
            }
            Text("Color Palette", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AppThemePalette.availablePalettes().forEach { palette ->
                    val selected = themePalette == palette
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color =
                            if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            },
                        modifier =
                            Modifier
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color =
                                        if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        },
                                    shape = RoundedCornerShape(12.dp),
                                ).clickable { onThemePaletteChange(palette) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(palette.previewPrimary),
                            )
                            Box(
                                modifier =
                                    Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(palette.previewSecondary),
                            )
                            Text(palette.displayName, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            Text("Time Format", style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppTimeFormat.entries.forEach { fmt ->
                    FilterChip(
                        selected = timeFormat == fmt,
                        onClick = { onTimeFormatChange(fmt) },
                        label = { Text(fmt.label) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopP2pIdentityCard(
    container: DesktopAppContainer,
    onOpenPairDialog: () -> Unit,
) {
    val identity by container.localIdentity.collectAsState()
    val port by container.serverPort.collectAsState()
    var serverEnabled by remember { mutableStateOf(container.settingsRepository.getSettings().p2pServerEnabled) }
    val scope = rememberCoroutineScope()

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("P2P Identity & Security", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Device Name: ${identity?.deviceName ?: "Loading..."}")
            Text("Peer ID: ${identity?.peerId ?: "Loading..."}", fontFamily = FontFamily.Monospace)
            Text(
                "Cert PIN (SHA-256): ${identity?.pinSha256 ?: "Loading..."}",
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Listening Port: ${if (port > 0) port else "Stopped"}")
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Enable Inbound P2P mTLS Server")
                Switch(
                    checked = serverEnabled,
                    onCheckedChange = { enabled ->
                        serverEnabled = enabled
                        val current = container.settingsRepository.getSettings()
                        container.settingsRepository.saveSettings(current.copy(p2pServerEnabled = enabled))
                        scope.launch {
                            if (enabled) {
                                container.start()
                            } else {
                                container.p2pServer.stop()
                            }
                        }
                    },
                )
            }
            Spacer(Modifier.height(6.dp))
            var showRotateConfirm by remember { mutableStateOf(false) }
            var rotateStatus by remember { mutableStateOf<String?>(null) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onOpenPairDialog) {
                    Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Pair New Device (QR / URI)")
                }
                OutlinedButton(onClick = { showRotateConfirm = true }) {
                    Text("Rotate TLS Certificate")
                }
            }
            rotateStatus?.let { msg ->
                Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (showRotateConfirm) {
                AlertDialog(
                    onDismissRequest = { showRotateConfirm = false },
                    title = { Text("Rotate Device TLS Certificate?") },
                    text = {
                        Text("Generates a new TLS certificate and increments key version. Already-paired devices will need to trust the rotated certificate.")
                    },
                    confirmButton = {
                        Button(onClick = {
                            showRotateConfirm = false
                            scope.launch {
                                val rotated =
                                    dev.zophop.plugin.p2p.P2pIdentityStore
                                        .rotateLocalIdentityCert(container.credentialRepository)
                                container.p2pServer.stop()
                                if (serverEnabled) container.start()
                                rotateStatus = "Rotated TLS cert to v${rotated.keyVersion}."
                            }
                        }) {
                            Text("Rotate")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showRotateConfirm = false }) { Text("Cancel") }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopAudioVideoDevicesCard(container: DesktopAppContainer) {
    var cameras by remember { mutableStateOf(emptyList<String>()) }
    var mics by remember { mutableStateOf(emptyList<String>()) }
    var speakers by remember { mutableStateOf(emptyList<String>()) }
    var selectedCamera by remember { mutableStateOf(container.callMediaEngine.getPreferredVideoDeviceName()) }
    val initialSettings = remember { container.settingsRepository.getSettings() }
    var selectedVideoQuality by remember {
        mutableStateOf(
            dev.zophop.feature.calls.domain.CallVideoQualityPreset
                .fromKey(initialSettings.p2pCallVideoQuality),
        )
    }
    var selectedAudioQuality by remember {
        mutableStateOf(
            dev.zophop.feature.calls.domain.CallAudioQualityPreset
                .fromKey(initialSettings.p2pCallAudioQuality),
        )
    }

    fun refreshDevices() {
        cameras = container.callMediaEngine.listVideoCaptureDevices()
        mics = container.callMediaEngine.listAudioCaptureDevices()
        speakers = container.callMediaEngine.listAudioRenderDevices()
    }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { refreshDevices() }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Call Audio & Video Devices", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { refreshDevices() }) {
                    Text("Refresh")
                }
            }
            Text(
                "Camera (${cameras.size})",
                style = MaterialTheme.typography.labelLarge,
            )
            if (cameras.isEmpty()) {
                Text(
                    "No cameras detected.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = selectedCamera == null,
                        onClick = {
                            selectedCamera = null
                            container.callMediaEngine.setPreferredVideoDeviceName(null)
                        },
                        label = { Text("System Default") },
                    )
                    cameras.forEach { cam ->
                        FilterChip(
                            selected = selectedCamera.equals(cam, ignoreCase = true),
                            onClick = {
                                selectedCamera = cam
                                container.callMediaEngine.setPreferredVideoDeviceName(cam)
                            },
                            label = { Text(cam) },
                        )
                    }
                }
            }
            Text(
                "Microphones: ${mics.joinToString().ifBlank { "System Default" }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Speakers: ${speakers.joinToString().ifBlank { "System Default" }}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider()
            Text("Call Quality & Data Usage", style = MaterialTheme.typography.labelLarge)
            Text(
                "Video: ${selectedVideoQuality.dataUsageSummary} • Audio: ${selectedAudioQuality.dataUsageSummary} (per direction)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                dev.zophop.feature.calls.domain.CallVideoQualityPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = selectedVideoQuality == preset,
                        onClick = {
                            selectedVideoQuality = preset
                            val cur = container.settingsRepository.getSettings()
                            container.settingsRepository.saveSettings(cur.copy(p2pCallVideoQuality = preset.key))
                        },
                        label = { Text(preset.label) },
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                dev.zophop.feature.calls.domain.CallAudioQualityPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = selectedAudioQuality == preset,
                        onClick = {
                            selectedAudioQuality = preset
                            val cur = container.settingsRepository.getSettings()
                            container.settingsRepository.saveSettings(cur.copy(p2pCallAudioQuality = preset.key))
                        },
                        label = { Text(preset.label) },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopStorageAndCacheCard(container: DesktopAppContainer) {
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<DesktopStorageSnapshot?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var showFileManager by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }

    fun recomputeSizes() {
        scope.launch {
            snapshot = loadDesktopStorageSnapshot(container)
        }
    }

    LaunchedEffect(container.activeStorageDir) {
        snapshot = loadDesktopStorageSnapshot(container)
    }

    val cur = snapshot
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Storage & Files", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (cur == null) {
                Text(
                    "Calculating storage usage…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    "${formatDesktopByteSize(cur.totalUsedBytes)} total • ${cur.mediaCount} file(s)",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    "Sent: ${cur.sentCount} (${formatDesktopByteSize(cur.sentBytes)}) • " +
                        "Received: ${cur.receivedCount} (${formatDesktopByteSize(cur.receivedBytes)}) • " +
                        "Profile photos: ${formatDesktopByteSize(cur.profileBytes)} • " +
                        "Temp cache: ${formatDesktopByteSize(cur.tempCacheBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (cur.orphanCount > 0) {
                    Text(
                        "${cur.orphanCount} orphaned file(s) (${formatDesktopByteSize(cur.orphanBytes)}) ready to clean up",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            statusNotice?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { showFileManager = true },
                    enabled = cur != null,
                ) {
                    Text("Manage Files")
                }
                OutlinedButton(
                    enabled = cur != null && cur.tempCacheBytes > 0L,
                    onClick = {
                        scope.launch {
                            val freed =
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    cleanupDesktopTempCache(container)
                                }
                            recomputeSizes()
                            statusNotice = "Temp cache cleared (${formatDesktopByteSize(freed)})."
                        }
                    },
                ) {
                    Text("Clean Cache")
                }
                OutlinedButton(
                    onClick = { showClearConfirm = true },
                    enabled = (cur?.mediaBytes ?: 0L) > 0L,
                ) {
                    Text("Clear All Media")
                }
            }
        }
    }

    if (showFileManager) {
        DesktopStorageManagerDialog(
            container = container,
            onDismiss = { showFileManager = false },
            onChanged = ::recomputeSizes,
        )
    }

    if (showClearConfirm) {
        AutomationDeleteConfirmDialog(
            title = "Clear Media Cache?",
            message = "Delete all locally cached photos, videos, audio notes, and files? Messages will remain intact.",
            onConfirm = {
                showClearConfirm = false
                scope.launch {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        container.mediaDir.listFiles()?.forEach { it.deleteRecursively() }
                    }
                    recomputeSizes()
                    statusNotice = "Media cache cleared."
                }
            },
            onDismiss = { showClearConfirm = false },
        )
    }
}

@Composable
private fun DesktopAboutCard(container: DesktopAppContainer) {
    val companionState by container.companionClient.state.collectAsState()
    val scope = rememberCoroutineScope()
    val osInfo = "${System.getProperty("os.name").orEmpty()} (${System.getProperty("os.arch").orEmpty()})"
    val currentVersion = remember { DesktopAppUpdater.currentVersion() }

    var checking by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }
    var availableRelease by remember { mutableStateOf<DesktopReleaseInfo?>(null) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("About ZopHop Desktop", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Version v$currentVersion • $osInfo",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Open-source P2P messaging, calling & companion app",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "Mode: ${if (companionState.operatingMode == AppSettings.DESKTOP_MODE_COMPANION) "Companion" else "Independent"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            statusText?.let { msg ->
                Text(
                    msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (statusIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !checking,
                    onClick = {
                        checking = true
                        statusText = null
                        statusIsError = false
                        scope.launch {
                            val res = DesktopAppUpdater.checkForUpdate(currentVersion = currentVersion)
                            checking = false
                            res
                                .onSuccess { result ->
                                    when (result) {
                                        is DesktopUpdateCheckResult.UpToDate -> {
                                            statusIsError = false
                                            statusText = "You're up to date (v${result.currentVersion})."
                                        }
                                        is DesktopUpdateCheckResult.UpdateAvailable -> {
                                            statusIsError = false
                                            statusText = "Update available: v${result.latestRelease.versionName}"
                                            availableRelease = result.latestRelease
                                        }
                                    }
                                }.onFailure { err ->
                                    statusIsError = true
                                    statusText = err.message ?: "Failed to check for updates"
                                }
                        }
                    },
                ) {
                    Text(if (checking) "Checking..." else "Check for Updates")
                }
                OutlinedButton(
                    onClick = {
                        runCatching {
                            java.awt.Desktop.getDesktop().browse(java.net.URI(DesktopAppUpdater.RELEASES_PAGE_URL))
                        }
                    },
                ) {
                    Text("Releases Page")
                }
            }
        }
    }

    availableRelease?.let { release ->
        val sizeSuffix =
            if (release.installerSizeBytes > 0L) {
                " (${formatDesktopByteSize(release.installerSizeBytes)})"
            } else {
                ""
            }
        AlertDialog(
            onDismissRequest = { availableRelease = null },
            title = { Text("Update Available: v${release.versionName}", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "You are currently running v$currentVersion.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (release.installerFileName != null) {
                        Text(
                            "Installer: ${release.installerFileName}$sizeSuffix",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    if (release.releaseNotes.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp),
                        ) {
                            Text(
                                release.releaseNotes,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.verticalScroll(rememberScrollState()).padding(10.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val targetUrl = release.installerDownloadUrl ?: release.htmlUrl
                        runCatching {
                            java.awt.Desktop.getDesktop().browse(java.net.URI(targetUrl))
                        }
                        availableRelease = null
                    },
                ) {
                    Text(if (release.installerDownloadUrl != null) "Download Installer" else "Open Release")
                }
            },
            dismissButton = {
                TextButton(onClick = { availableRelease = null }) {
                    Text("Later")
                }
            },
        )
    }
}

internal fun directorySizeBytes(dir: java.io.File): Long {
    if (!dir.exists()) return 0L
    return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}

internal fun formatDesktopByteSize(bytes: Long): String =
    when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> "${"%.1f".format(bytes / 1024.0)} KB"
        bytes < 1024L * 1024L * 1024L -> "${"%.1f".format(bytes / (1024.0 * 1024.0))} MB"
        else -> "${"%.2f".format(bytes / (1024.0 * 1024.0 * 1024.0))} GB"
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopNetworkAndRelaySettingsCard(
    container: DesktopAppContainer,
    onOpenCredentials: (() -> Unit)? = null,
) {
    val initial = remember { container.settingsRepository.getSettings() }
    val relayState by container.relayClient.state.collectAsState()
    val mdnsPeers by container.mdnsManager.discoveredPeers.collectAsState()
    val companionState by container.companionClient.state.collectAsState()
    val credentials by container.credentialRepository.getAllCredentialsFlow().collectAsState(initial = emptyList())
    val isCompanion = companionState.operatingMode == AppSettings.DESKTOP_MODE_COMPANION

    var allowInsecureHttp by remember { mutableStateOf(initial.allowInsecureHttp) }
    var relayEnabled by remember { mutableStateOf(initial.p2pRelayEnabled) }
    var selectedRelayCredentialId by remember { mutableStateOf(initial.p2pRelayCredentialId) }
    var iceEnabled by remember { mutableStateOf(initial.p2pCallIceEnabled) }
    var selectedTurnCredentialId by remember { mutableStateOf(initial.p2pCallTurnCredentialId) }
    var forceRelay by remember { mutableStateOf(initial.p2pCallForceRelay) }
    var wakeNodeId by remember { mutableStateOf(initial.p2pCallWakeNodeId) }
    var showRelayMenu by remember { mutableStateOf(false) }
    var showTurnMenu by remember { mutableStateOf(false) }

    val compatibleRelayCreds =
        remember(credentials) {
            credentials.filter {
                CredentialType.isCompatibleWith(it.type, CredentialType.RELAY_AUTH)
            }
        }
    val selectedRelayCred =
        remember(compatibleRelayCreds, selectedRelayCredentialId) {
            compatibleRelayCreds.firstOrNull { it.id == selectedRelayCredentialId }
        }
    val selectedTurnCred =
        remember(compatibleRelayCreds, selectedTurnCredentialId) {
            compatibleRelayCreds.firstOrNull { it.id == selectedTurnCredentialId }
        }
    val ntfyCredentials =
        remember(credentials) {
            credentials.filter { it.type.equals(CredentialType.NTFY_AUTH, ignoreCase = true) }
        }
    val effectiveRelayUrl = resolveRelayUrlFromCredential(selectedRelayCred)
    val hasTurnUri =
        IceServerConfigParser
            .parseUrlList(resolveRelayUrlFromCredential(selectedTurnCred))
            .any(IceServerConfigParser::isValidTurnUrl)

    LaunchedEffect(initial) {
        selectedRelayCredentialId = container.settingsRepository.getSettings().p2pRelayCredentialId
        selectedTurnCredentialId = container.settingsRepository.getSettings().p2pCallTurnCredentialId
    }

    val relayStatusText =
        when {
            !relayEnabled -> "Disabled • Direct LAN & VPN endpoints only"
            compatibleRelayCreds.isEmpty() -> "Enabled • Add a Relay Server credential in Vault"
            effectiveRelayUrl.isBlank() -> "Enabled • Select a Vault Relay credential"
            relayState.isConnected -> "Connected • $effectiveRelayUrl"
            else -> "Connecting • $effectiveRelayUrl"
        }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("WSS Relay, mDNS & Call Traversal", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "LAN mDNS Peers Discovered: ${mdnsPeers.size} • Relay: ${if (relayState.isConnected) "Connected" else "Disconnected"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            if (isCompanion) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "Companion Mode: Relay & call traversal settings are synced from your linked Android phone as Vault credentials and may be updated on the next sync.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Allow Private/Local HTTP (Self-Hosted)")
                Switch(
                    checked = allowInsecureHttp,
                    onCheckedChange = { checked ->
                        allowInsecureHttp = checked
                        val cur = container.settingsRepository.getSettings()
                        container.settingsRepository.saveSettings(cur.copy(allowInsecureHttp = checked))
                    },
                )
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("WSS Signaling Relay", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        relayStatusText,
                        style = MaterialTheme.typography.bodySmall,
                        color =
                            if (relayEnabled && relayState.isConnected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                    )
                }
                Switch(
                    checked = relayEnabled,
                    onCheckedChange = { checked ->
                        relayEnabled = checked
                        val cur = container.settingsRepository.getSettings()
                        container.settingsRepository.saveSettings(cur.copy(p2pRelayEnabled = checked))
                        container.configureRelayFromSettings()
                    },
                )
            }

            AnimatedVisibility(visible = relayEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Configure your Relay URL and bearer token in Vault Credentials (no manual override).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (compatibleRelayCreds.isEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                "No Relay Server credential found in Vault yet.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                        if (onOpenCredentials != null) {
                            OutlinedButton(
                                onClick = onOpenCredentials,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Set Up Credential in Vault")
                            }
                        }
                    } else {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { showRelayMenu = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text =
                                        selectedRelayCred?.let { cred ->
                                            val url = resolveRelayUrlFromCredential(cred)
                                            if (url.isNotBlank()) "${cred.name} ($url)" else cred.name
                                        } ?: "Select Relay Credential",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(20.dp))
                            }
                            DropdownMenu(
                                expanded = showRelayMenu,
                                onDismissRequest = { showRelayMenu = false },
                            ) {
                                compatibleRelayCreds.forEach { cred ->
                                    val url = resolveRelayUrlFromCredential(cred)
                                    DropdownMenuItem(
                                        text = { Text(if (url.isNotBlank()) "${cred.name} — $url" else cred.name) },
                                        onClick = {
                                            showRelayMenu = false
                                            selectedRelayCredentialId = cred.id
                                            val cur = container.settingsRepository.getSettings()
                                            container.settingsRepository.saveSettings(cur.copy(p2pRelayCredentialId = cred.id))
                                            container.configureRelayFromSettings()
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Call STUN/TURN Traversal", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (iceEnabled) {
                            selectedTurnCred?.let { "Using ${it.name}" } ?: "Enabled • Select a Vault STUN/TURN credential"
                        } else {
                            "Disabled • Direct peer connection only"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = iceEnabled,
                    onCheckedChange = { checked ->
                        iceEnabled = checked
                        val cur = container.settingsRepository.getSettings()
                        container.settingsRepository.saveSettings(cur.copy(p2pCallIceEnabled = checked))
                    },
                )
            }

            AnimatedVisibility(visible = iceEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Configure STUN/TURN servers, username, and password in Vault Credentials (no manual override).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (compatibleRelayCreds.isEmpty()) {
                        if (onOpenCredentials != null) {
                            OutlinedButton(
                                onClick = onOpenCredentials,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Add STUN/TURN Credential in Vault")
                            }
                        }
                    } else {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { showTurnMenu = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text =
                                        selectedTurnCred?.let { cred ->
                                            val url = resolveRelayUrlFromCredential(cred)
                                            if (url.isNotBlank()) "${cred.name} ($url)" else cred.name
                                        } ?: "Select STUN/TURN Credential",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(20.dp))
                            }
                            DropdownMenu(
                                expanded = showTurnMenu,
                                onDismissRequest = { showTurnMenu = false },
                            ) {
                                compatibleRelayCreds.forEach { cred ->
                                    val url = resolveRelayUrlFromCredential(cred)
                                    DropdownMenuItem(
                                        text = { Text(if (url.isNotBlank()) "${cred.name} — $url" else cred.name) },
                                        onClick = {
                                            showTurnMenu = false
                                            selectedTurnCredentialId = cred.id
                                            val cur = container.settingsRepository.getSettings()
                                            container.settingsRepository.saveSettings(cur.copy(p2pCallTurnCredentialId = cred.id))
                                        },
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Force TURN Relay for Calls", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                "Route media strictly through TURN to mask peer IP addresses",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = forceRelay && hasTurnUri,
                            enabled = hasTurnUri,
                            onCheckedChange = { checked ->
                                forceRelay = checked
                                val cur = container.settingsRepository.getSettings()
                                container.settingsRepository.saveSettings(cur.copy(p2pCallForceRelay = checked))
                            },
                        )
                    }
                }
            }

            HorizontalDivider()

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Call Wake Ping Relay (Optional)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "When direct invite fails, use an ntfy credential to wake the peer and retry",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (ntfyCredentials.isEmpty()) {
                    Text(
                        "No ntfy credentials found. Add an ntfy credential in Vault to enable call wake pings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(
                            selected = wakeNodeId.isBlank(),
                            onClick = {
                                wakeNodeId = ""
                                val cur = container.settingsRepository.getSettings()
                                container.settingsRepository.saveSettings(cur.copy(p2pCallWakeNodeId = ""))
                            },
                            label = { Text("Disabled") },
                        )
                        ntfyCredentials.forEach { cred ->
                            FilterChip(
                                selected = wakeNodeId == cred.id,
                                onClick = {
                                    wakeNodeId = cred.id
                                    val cur = container.settingsRepository.getSettings()
                                    container.settingsRepository.saveSettings(cur.copy(p2pCallWakeNodeId = cred.id))
                                },
                                label = { Text(cred.name.ifBlank { "ntfy Relay" }) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopChatPreferencesCard(container: DesktopAppContainer) {
    val initial = remember { container.settingsRepository.getSettings() }
    var smartActionsEnabled by remember { mutableStateOf(initial.enableSmartChatActions) }
    var enterToSend by remember { mutableStateOf(container.settingsStorage.getBoolean("desktop_enter_to_send", true)) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Chat Preferences", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Smart Chat Actions", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        "Show Copy OTP, Open Maps, Save Contact, Calendar, and Link chips",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = smartActionsEnabled,
                    onCheckedChange = { enabled ->
                        smartActionsEnabled = enabled
                        val cur = container.settingsRepository.getSettings()
                        container.settingsRepository.saveSettings(cur.copy(enableSmartChatActions = enabled))
                    },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Enter Key Sends Message", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        "When off, Enter inserts a new line and Ctrl/⌘+Enter sends",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = enterToSend,
                    onCheckedChange = { enabled ->
                        enterToSend = enabled
                        container.settingsStorage.putBoolean("desktop_enter_to_send", enabled)
                    },
                )
            }
        }
    }
}

@Composable
private fun PairDeviceDialog(
    container: DesktopAppContainer,
    initialTab: Int = 0,
    replaceCompanionName: String? = null,
    onDismiss: () -> Unit,
) {
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    var session by remember { mutableStateOf<DesktopAppContainer.PairingSession?>(null) }
    var sessionError by remember { mutableStateOf<String?>(null) }
    var pasteUri by remember { mutableStateOf("") }
    var pairingInProgress by remember { mutableStateOf(false) }
    var pairStatus by remember { mutableStateOf<String?>(null) }
    var pairIsError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(Unit) {
        runCatching { container.createPairingSession() }
            .onSuccess { session = it }
            .onFailure { sessionError = it.message ?: "Failed to start pairing session" }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (replaceCompanionName != null) "Replace Companion Device" else "Pair P2P Device",
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(modifier = Modifier.width(420.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Show QR / URI") })
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text(if (replaceCompanionName != null) "Paste Companion URI" else "Paste Peer URI") },
                    )
                }
                if (replaceCompanionName != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "Pairing a new phone will wipe all local data synced from $replaceCompanionName (chats, media, profiles & synced peers) and switch immediately.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                if (selectedTab == 0) {
                    val activeSession = session
                    if (sessionError != null) {
                        Text(sessionError.orEmpty(), color = MaterialTheme.colorScheme.error)
                    } else if (activeSession == null) {
                        Text("Generating pairing QR & PIN...")
                    } else {
                        val qrBitmap = remember(activeSession.qrUri) { renderQrBitmap(activeSession.qrUri, 260) }
                        if (qrBitmap != null) {
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = androidx.compose.ui.graphics.Color.White,
                                    modifier = Modifier.padding(4.dp),
                                ) {
                                    Image(
                                        bitmap = qrBitmap,
                                        contentDescription = "Pairing QR Code",
                                        modifier = Modifier.size(220.dp).padding(10.dp),
                                    )
                                }
                            }
                        }
                        Text(
                            if (replaceCompanionName != null) {
                                "Scan or paste this QR / URI on the new phone (Vault → Linked Desktops → Link Desktop → Scan / Paste):"
                            } else {
                                "Scan or paste this QR / URI in ZopHop on Android/iOS (Vault → Linked Desktops → Link Desktop → Scan / Paste for Companion Mode, or P2P Devices → Pair):"
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                activeSession.qrUri,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(8.dp),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { clipboard.setText(AnnotatedString(activeSession.qrUri)) },
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Copy URI")
                            }
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        runCatching { container.createPairingSession() }
                                            .onSuccess { session = it }
                                            .onFailure { sessionError = it.message }
                                    }
                                },
                            ) {
                                Text("Regenerate")
                            }
                        }
                    }
                } else {
                    Text(
                        if (replaceCompanionName != null) {
                            "Paste the Companion pairing URI from the new phone (Vault → Linked Desktops → Link Desktop):"
                        } else {
                            "Paste the `zophop://p2p/pair?...` URI from your Android or iOS device:"
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = pasteUri,
                        onValueChange = { pasteUri = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("zophop://p2p/pair?...") },
                        minLines = 3,
                        maxLines = 5,
                    )
                    pairStatus?.let { msg ->
                        Text(
                            msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (pairIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        )
                    }
                    Button(
                        enabled = !pairingInProgress && pasteUri.isNotBlank(),
                        colors =
                            if (replaceCompanionName != null) {
                                ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError,
                                )
                            } else {
                                ButtonDefaults.buttonColors()
                            },
                        onClick = {
                            if (replaceCompanionName != null) {
                                val parsed = P2pPairingPayload.parse(pasteUri.trim())
                                if (parsed == null || !parsed.isCompanionPairing) {
                                    pairIsError = true
                                    pairStatus =
                                        "Please paste a Companion pairing URI from Vault → Linked Desktops → Link Desktop on Android."
                                    return@Button
                                }
                            }
                            pairingInProgress = true
                            pairStatus = null
                            scope.launch {
                                val res = container.pairWithUri(pasteUri)
                                pairingInProgress = false
                                res.onSuccess { peer ->
                                    pairIsError = false
                                    pairStatus = "Paired with ${peer.deviceName.ifBlank { peer.peerId }}!"
                                }.onFailure { err ->
                                    pairIsError = true
                                    pairStatus = err.message ?: "Pairing failed"
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            when {
                                pairingInProgress -> "Pairing..."
                                replaceCompanionName != null -> "Wipe & Replace Companion"
                                else -> "Pair Device"
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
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

private fun renderQrBitmap(
    content: String,
    sizePx: Int,
): ImageBitmap? {
    val matrix = QrCodeCodec.encodeMatrix(content, sizePx) ?: return null
    val image = BufferedImage(matrix.width, matrix.height, BufferedImage.TYPE_INT_ARGB)
    image.setRGB(0, 0, matrix.width, matrix.height, matrix.argbPixels, 0, matrix.width)
    return image.toComposeImageBitmap()
}

@Composable
private fun DesktopNotificationsSettingsCard(container: DesktopAppContainer) {
    val soundsEnabled by container.notificationManager.soundsEnabled.collectAsState()
    var testNotice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(container) {
        container.notificationManager.updateSoundsEnabled(
            container.settingsRepository.getSettings().enableInChatSounds,
        )
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Notifications", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color =
                        if (soundsEnabled) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                ) {
                    Text(
                        text = if (soundsEnabled) "Sounds On" else "Sounds Off",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color =
                            if (soundsEnabled) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Notification & call sounds", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        if (soundsEnabled) {
                            "Enabled — chimes and call ringtones will play (banners always shown)"
                        } else {
                            "Muted — chimes and call ringtones are silenced (banners still shown)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = soundsEnabled,
                    onCheckedChange = { enabled ->
                        val cur = container.settingsRepository.getSettings()
                        container.settingsRepository.saveSettings(cur.copy(enableInChatSounds = enabled))
                        container.notificationManager.updateSoundsEnabled(enabled)
                    },
                )
            }
            OutlinedButton(
                onClick = {
                    container.notificationManager.sendTestNotification()
                    testNotice = "Test notification sent"
                },
            ) {
                Text("Send Test Notification")
            }
            testNotice?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopCompanionModeCard(
    container: DesktopAppContainer,
    onOpenPairDialog: () -> Unit,
    onReplaceCompanion: (String) -> Unit,
) {
    val compState by container.companionClient.state.collectAsState()
    val scope = rememberCoroutineScope()
    var showSwitchConfirm by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var isSyncRequestInFlight by remember { mutableStateOf(false) }

    val isCompanion = compState.operatingMode == AppSettings.DESKTOP_MODE_COMPANION
    val linkedName = compState.primaryDeviceName.ifBlank { compState.primaryPeerId.take(8) }
    val statusLabel =
        when (compState.status) {
            CompanionConnectionStatus.PAIRING_PENDING_APPROVAL -> "Waiting for approval on phone"
            CompanionConnectionStatus.SYNCING -> "Syncing…"
            CompanionConnectionStatus.CONNECTED_LAN -> "Synced via LAN"
            CompanionConnectionStatus.CONNECTED_RELAY -> "Synced via Relay"
            CompanionConnectionStatus.REVOKED -> "Unlinked / revoked on phone"
            CompanionConnectionStatus.OFFLINE -> "Phone offline"
            CompanionConnectionStatus.DISCONNECTED -> "Independent mode"
        }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Operating Mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (isCompanion) {
                            "Companion Mode • Linked to $linkedName"
                        } else {
                            "Independent Mode • Standalone device"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color =
                        when (compState.status) {
                            CompanionConnectionStatus.CONNECTED_LAN,
                            CompanionConnectionStatus.CONNECTED_RELAY,
                            -> MaterialTheme.colorScheme.primaryContainer
                            CompanionConnectionStatus.REVOKED -> MaterialTheme.colorScheme.errorContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                ) {
                    Text(
                        text = if (isCompanion) statusLabel else "Standalone",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            if (isCompanion && compState.pendingSasCode.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "VERIFY CODE ON PHONE",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            "${compState.pendingSasCode.take(3)} ${compState.pendingSasCode.drop(3)}",
                            style = MaterialTheme.typography.headlineSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            if (isCompanion && compState.lastError.isNotBlank()) {
                Text(compState.lastError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            statusNotice?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isCompanion) {
                    Button(
                        enabled = !isSyncRequestInFlight,
                        onClick = {
                            if (isSyncRequestInFlight) return@Button
                            isSyncRequestInFlight = true
                            statusNotice = "Requesting sync from phone…"
                            scope.launch {
                                try {
                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        container.companionClient.sendPresencePing()
                                        container.companionClient.requestInitialOrCatchUpSync(force = true)
                                    }
                                    statusNotice = "Requested sync from phone."
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    statusNotice = "Sync request failed: ${e.message.orEmpty()}"
                                } finally {
                                    isSyncRequestInFlight = false
                                }
                            }
                        },
                    ) {
                        Text(if (isSyncRequestInFlight) "Syncing…" else "Sync Now")
                    }
                    if (compState.findMyDeviceRinging) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val res = container.companionClient.stopRingingPrimaryDevice()
                                    statusNotice =
                                        if (res.isSuccess) {
                                            "Stopped ringing on phone."
                                        } else {
                                            "Could not stop alarm: ${res.exceptionOrNull()?.message.orEmpty()}"
                                        }
                                }
                            },
                            colors =
                                ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError,
                                ),
                        ) {
                            Icon(Icons.Default.NotificationsOff, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Stop Ringing")
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val res = container.companionClient.ringPrimaryDevice()
                                    statusNotice =
                                        if (res.isSuccess) {
                                            "Ringing your Android phone…"
                                        } else {
                                            "Could not ring phone: ${res.exceptionOrNull()?.message.orEmpty()}"
                                        }
                                }
                            },
                        ) {
                            Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Ring Phone")
                        }
                    }
                    OutlinedButton(onClick = { onReplaceCompanion(linkedName) }) {
                        Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Replace Companion")
                    }
                    OutlinedButton(onClick = { showSwitchConfirm = true }) {
                        Text("Switch to Independent")
                    }
                } else {
                    Button(onClick = onOpenPairDialog) {
                        Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Link to Android Phone")
                    }
                }
            }
            if (!isCompanion) {
                Text(
                    "To enable Companion Mode: on Android open Vault → Linked Desktops → Link Desktop, copy the pairing URI, and paste it in the \"Paste Peer URI\" tab of the Pair dialog.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showSwitchConfirm) {
        AlertDialog(
            onDismissRequest = { showSwitchConfirm = false },
            title = { Text("Switch to Independent Mode?") },
            text = {
                Text(
                    "Switching unlinks \"$linkedName\" and immediately wipes all cached companion data (messages, media, profile images, and synced peers). Your standalone Independent database is untouched.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSwitchConfirm = false
                        scope.launch {
                            container.companionClient.unlinkAndSwitchToIndependentMode(wipeCompanionData = true)
                        }
                    },
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                ) {
                    Text("Wipe & Switch")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSwitchConfirm = false }) {
                    Text("Cancel")
                }
            },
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
