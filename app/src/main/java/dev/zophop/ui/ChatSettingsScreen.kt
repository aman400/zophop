package dev.zophop.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.data.AppSettings
import dev.zophop.data.LiveLocationMode
import dev.zophop.domain.model.CredentialType
import dev.zophop.feature.chat.domain.ChatsViewModel
import dev.zophop.feature.location.permission.LocationPermissionHelper
import dev.zophop.feature.location.ui.LiveLocationPeerSettingItem
import dev.zophop.feature.location.ui.LiveLocationSettingsCard
import dev.zophop.ui.chats.MyProfileSettingsCard
import dev.zophop.ui.chats.MyProfileSheet
import dev.zophop.ui.p2p.P2pCallTraversalSettingsCard
import dev.zophop.ui.p2p.P2pListenerSettingsCard
import dev.zophop.ui.p2p.P2pPairingBottomSheet
import dev.zophop.ui.p2p.P2pWssRelaySettingsCard
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatSettingsScreen(
    viewModel: MainViewModel,
    onOpenCredentials: () -> Unit,
    onBack: () -> Unit,
    chatsViewModel: ChatsViewModel? = null,
) {
    val uiState by viewModel.chatSettingsUiState.collectAsState()
    val p2pServerStatus by viewModel.p2pServerStatus.collectAsState()
    val preconditionsState by viewModel.preconditions.collectAsState()
    val emptyPeerPolicies = remember { kotlinx.coroutines.flow.MutableStateFlow(emptyMap<String, dev.zophop.data.PeerLocationSharePolicy>()) }
    val emptyConnectedDevices = remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList<dev.zophop.ui.chats.ConnectedChatDevice>()) }
    val emptyWarning = remember { kotlinx.coroutines.flow.MutableStateFlow(false) }
    val emptyIdentity = remember { kotlinx.coroutines.flow.MutableStateFlow<dev.zophop.plugin.p2p.P2pIdentity?>(null) }

    val emptySessions = remember { kotlinx.coroutines.flow.MutableStateFlow(emptyMap<String, dev.zophop.feature.chat.domain.ChatLiveLocationSession>()) }
    val peerPolicies by (chatsViewModel?.peerLocationPolicies ?: emptyPeerPolicies).collectAsState()
    val liveLocationSessions by (chatsViewModel?.liveLocationSessions ?: emptySessions).collectAsState()
    val isSharingLiveLocation =
        remember(peerPolicies, liveLocationSessions) {
            liveLocationSessions.values.any { it.isOutgoing && it.isEffectivelyActive() } ||
                peerPolicies.values.any { it.isActiveNow() }
        }
    val connectedDevices by (chatsViewModel?.connectedChatDevices ?: emptyConnectedDevices).collectAsState()
    val hasLiveLocWarning by (chatsViewModel?.liveLocationPermissionWarning ?: emptyWarning).collectAsState()
    val credentialsState by viewModel.credentials.collectAsState()
    val preconditions = preconditionsState.orEmpty()
    val credentials = credentialsState.orEmpty()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var showP2pPairingSheet by remember { mutableStateOf(false) }
    var showMyProfileSheet by remember { mutableStateOf(false) }
    val localIdentity by (chatsViewModel?.localIdentity ?: emptyIdentity).collectAsState()

    val blobCredentials =
        remember(credentials) {
            credentials.filter {
                it.type == CredentialType.BLOB_AUTH &&
                    !it.dataMap["serverUrl"].isNullOrBlank()
            }
        }
    val hasBlobServerConfigured = blobCredentials.isNotEmpty()
    val immichCredentials =
        remember(credentials) {
            credentials.filter {
                it.type.equals(CredentialType.IMMICH_AUTH, ignoreCase = true) &&
                    !it.dataMap["serverUrl"].isNullOrBlank()
            }
        }
    val liveLocationPeerItems =
        remember(connectedDevices, peerPolicies) {
            connectedDevices.map { dev ->
                val policy = peerPolicies[dev.peer.peerId]
                LiveLocationPeerSettingItem(
                    peerId = dev.peer.peerId,
                    displayName = dev.displayName,
                    isAlwaysOnEnabled = policy?.mode == LiveLocationMode.ALWAYS,
                    isApproximate = policy?.isApproximate ?: false,
                    activeTimedExpiresAtMs =
                        if (policy?.mode == LiveLocationMode.TIMED) policy.expiresAtMs else 0L,
                )
            }
        }

    LaunchedEffect(chatsViewModel) {
        chatsViewModel?.ensureLocalIdentity()
    }
    LaunchedEffect(hasBlobServerConfigured, uiState.p2pBlobCredentialId) {
        viewModel.refreshBlobServerCapability()
    }

    val listState = rememberLazyListState()
    BackHandler(onBack = onBack)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Chat & P2P Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .imePadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (chatsViewModel != null) {
                item(key = "chat_settings_my_profile", contentType = "profile_card") {
                    MyProfileSettingsCard(
                        localIdentity = localIdentity,
                        isSharingLiveLocation = isSharingLiveLocation,
                        onClick = { showMyProfileSheet = true },
                    )
                }
            }

            item(key = "chat_settings_smart_actions", contentType = "toggle_card") {
                SmartChatActionsCard(
                    checked = uiState.enableSmartChatActions,
                    onCheckedChange = { viewModel.toggleSmartChatActions(it) },
                )
            }

            item(key = "chat_settings_sounds", contentType = "toggle_card") {
                InChatSoundsCard(
                    checked = uiState.enableInChatSounds,
                    onCheckedChange = { viewModel.toggleInChatSounds(it) },
                )
            }

            item(key = "chat_settings_enter_to_send", contentType = "toggle_card") {
                EnterToSendCard(
                    checked = uiState.enterToSend,
                    onCheckedChange = { viewModel.toggleEnterToSend(it) },
                )
            }

            item(key = "chat_settings_p2p_listener", contentType = "p2p_listener_card") {
                P2pListenerSettingsCard(
                    p2pEnabled = uiState.p2pServerEnabled,
                    listenPort = uiState.p2pListenPort,
                    networkMode = uiState.p2pNetworkMode,
                    serverStatus = p2pServerStatus,
                    onToggleEnabled = { viewModel.toggleP2pServerEnabled(it) },
                    onApplyPort = { viewModel.updateP2pListenPort(it) },
                    onSelectNetworkMode = { viewModel.updateP2pNetworkMode(it) },
                    onRefreshEndpoints = { viewModel.refreshLocalP2pEndpoints() },
                    onOpenPairing = { showP2pPairingSheet = true },
                    onRotateDeviceCert = {
                        coroutineScope.launch {
                            val (rotated, notified) = viewModel.rotateLocalP2pIdentity()
                            Toast.makeText(
                                context,
                                "Rotated TLS key (v${rotated.keyVersion}). Notified $notified peer(s).",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    p2pChatRequireVpn = uiState.p2pChatRequireVpn,
                    p2pChatRequireHealthCheck = uiState.p2pChatRequireHealthCheck,
                    p2pChatPreconditionIds = uiState.p2pChatPreconditionIds,
                    p2pChatMaxAutoRetries = uiState.p2pChatMaxAutoRetries,
                    p2pChatRetryIntervalSeconds = uiState.p2pChatRetryIntervalSeconds,
                    p2pChatQueueTimeoutMinutes = uiState.p2pChatQueueTimeoutMinutes,
                    availablePreconditions = preconditions,
                    onToggleChatRequireVpn = { viewModel.updateP2pChatRequireVpn(it) },
                    onToggleChatRequireHealthCheck = { viewModel.updateP2pChatRequireHealthCheck(it) },
                    onUpdateChatPreconditionIds = { viewModel.updateP2pChatPreconditionIds(it) },
                    onUpdateChatRetryConfig = { retries, interval, timeout ->
                        viewModel.updateP2pChatRetryConfig(retries, interval, timeout)
                        Toast.makeText(context, "Updated P2P chat retry policy", Toast.LENGTH_SHORT).show()
                    },
                )
            }

            item(key = "chat_settings_wss_relay", contentType = "wss_relay_card") {
                P2pWssRelaySettingsCard(
                    relayEnabled = uiState.p2pRelayEnabled,
                    relayUrl = uiState.p2pRelayUrl,
                    relayToken = uiState.p2pRelayToken,
                    serverStatus = p2pServerStatus,
                    onToggleRelayEnabled = { viewModel.updateP2pRelayEnabled(it) },
                    onApplyRelayConfig = { url, token ->
                        viewModel.updateP2pRelayConfig(url, token)
                        Toast.makeText(context, "Updated WSS signaling relay config", Toast.LENGTH_SHORT).show()
                    },
                    isLockEnabled = uiState.lockCredentialsWithBiometric,
                    credentials = credentials,
                    selectedCredentialId = uiState.p2pRelayCredentialId,
                    onSelectCredentialId = { viewModel.updateP2pRelayCredentialId(it) },
                    onOpenCredentials = onOpenCredentials,
                )
            }

            item(key = "chat_settings_large_file_transfer", contentType = "large_file_card") {
                LargeFileTransferModeCard(
                    selectedMode = uiState.p2pLargeFileTransferMode,
                    blobCredentials = blobCredentials,
                    selectedCredentialId = uiState.p2pBlobCredentialId,
                    isBlobServerSupported = uiState.isBlobServerSupported,
                    onSelectCredentialId = { viewModel.updateP2pBlobCredentialId(it) },
                    onRefreshCapability = { viewModel.refreshBlobServerCapability(forceRefresh = true) },
                    onSelectMode = { mode ->
                        viewModel.updateP2pLargeFileTransferMode(mode)
                    },
                    onOpenCredentials = onOpenCredentials,
                )
            }

            item(key = "chat_settings_call_traversal", contentType = "call_traversal_card") {
                P2pCallTraversalSettingsCard(
                    iceEnabled = uiState.p2pCallIceEnabled,
                    stunUrls = uiState.p2pCallStunUrls,
                    turnUrl = uiState.p2pCallTurnUrl,
                    turnUsername = uiState.p2pCallTurnUsername,
                    turnPassword = uiState.p2pCallTurnPassword,
                    forceRelay = uiState.p2pCallForceRelay,
                    wakeNodeId = uiState.p2pCallWakeNodeId,
                    credentials = credentials,
                    onToggleIceEnabled = { viewModel.updateP2pCallIceEnabled(it) },
                    onApplyIceConfig = { stun, turn, user, pass, forceRelay ->
                        viewModel.updateP2pCallIceServers(stun, turn, user, pass, forceRelay)
                        Toast.makeText(context, "Updated voice call STUN/TURN config", Toast.LENGTH_SHORT).show()
                    },
                    onSelectWakeNodeId = { viewModel.updateP2pCallWakeNodeId(it) },
                    isLockEnabled = uiState.lockCredentialsWithBiometric,
                    selectedTurnCredentialId = uiState.p2pCallTurnCredentialId,
                    onSelectTurnCredentialId = { viewModel.updateP2pCallTurnCredentialId(it) },
                    videoQuality = uiState.p2pCallVideoQuality,
                    audioQuality = uiState.p2pCallAudioQuality,
                    onSelectVideoQuality = { viewModel.updateP2pCallQuality(videoQuality = it) },
                    onSelectAudioQuality = { viewModel.updateP2pCallQuality(audioQuality = it) },
                    autoPipOnScreenShare = uiState.p2pCallAutoPipOnScreenShare,
                    onToggleAutoPipOnScreenShare = { viewModel.updateP2pCallAutoPipOnScreenShare(it) },
                    onOpenCredentials = onOpenCredentials,
                )
            }

            item(key = "chat_settings_immich", contentType = "immich_card") {
                ImmichSettingsCard(
                    immichCredentials = immichCredentials,
                    selectedCredentialId = uiState.immichCredentialId,
                    autoSaveImages = uiState.immichAutoSaveImages,
                    autoSaveVideos = uiState.immichAutoSaveVideos,
                    wifiOnly = uiState.immichAutoSaveWifiOnly,
                    onSelectCredentialId = { viewModel.updateImmichSettings(credentialId = it) },
                    onToggleAutoSaveImages = { viewModel.updateImmichSettings(autoSaveImages = it) },
                    onToggleAutoSaveVideos = { viewModel.updateImmichSettings(autoSaveVideos = it) },
                    onToggleWifiOnly = { viewModel.updateImmichSettings(wifiOnly = it) },
                    onOpenCredentials = onOpenCredentials,
                )
            }

            item(key = "chat_settings_live_location", contentType = "live_location_card") {
                LiveLocationSettingsCard(
                    idleMode = uiState.longTermLocationIdleMode,
                    periodicMinutes = uiState.longTermLocationPeriodicMinutes,
                    minDistanceMeters = uiState.longTermLocationMinDistanceMeters,
                    peerItems = liveLocationPeerItems,
                    hasBackgroundPermissionWarning = hasLiveLocWarning,
                    onUpdateLongTermConfig = { mode, minutes, meters ->
                        viewModel.updateLongTermLocationConfig(mode, minutes, meters)
                        chatsViewModel?.refreshSettings()
                        chatsViewModel?.syncLiveLocationBackgroundEngines()
                    },
                    onTogglePeerAlwaysOn = { peerId, enabled, approx ->
                        chatsViewModel?.setAlwaysLiveLocation(
                            peerId = peerId,
                            chatId = "p2p:$peerId",
                            enabled = enabled,
                            isApproximate = approx,
                            sendAnchorMessage = false,
                        )
                    },
                    onOpenAppSettings = { LocationPermissionHelper.openAppLocationSettings(context) },
                )
            }
        }
    }

    if (showP2pPairingSheet) {
        P2pPairingBottomSheet(
            viewModel = viewModel,
            onDismiss = { showP2pPairingSheet = false },
        )
    }

    if (showMyProfileSheet && chatsViewModel != null) {
        MyProfileSheet(
            chatsViewModel = chatsViewModel,
            onDismiss = { showMyProfileSheet = false },
        )
    }
}

@Composable
internal fun SmartChatActionsCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Smart Chat Actions",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Show offline Copy OTP, Open Maps, Save Contact, and Calendar chips in chats",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag("smart_chat_actions_switch"),
            )
        }
    }
}

@Composable
internal fun InChatSoundsCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "In-Chat Sound Effects",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Play subtle sounds when sending and receiving messages inside an active chat",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag("in_chat_sounds_switch"),
            )
        }
    }
}

@Composable
internal fun EnterToSendCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Send,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "Enter is Send",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text =
                        if (checked) {
                            "Pressing Enter sends the message (Shift+Enter inserts a new line)"
                        } else {
                            "Pressing Enter inserts a new line"
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag("enter_to_send_switch"),
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
internal fun ImmichSettingsCard(
    immichCredentials: List<dev.zophop.domain.model.Credential>,
    selectedCredentialId: String,
    autoSaveImages: Boolean,
    autoSaveVideos: Boolean,
    wifiOnly: Boolean,
    onSelectCredentialId: (String) -> Unit,
    onToggleAutoSaveImages: (Boolean) -> Unit,
    onToggleAutoSaveVideos: (Boolean) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onOpenCredentials: () -> Unit,
) {
    var showCredMenu by remember { mutableStateOf(false) }
    val selectedCred =
        remember(immichCredentials, selectedCredentialId) {
            immichCredentials.firstOrNull { it.id == selectedCredentialId }
                ?: immichCredentials.firstOrNull()
        }
    val hasImmich = selectedCred != null
    val serverUrl = selectedCred?.dataMap?.get("serverUrl")?.trim().orEmpty()

    OutlinedCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("chat_settings_immich_card"),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.PhotoLibrary,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Immich Integration",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text =
                            if (hasImmich) {
                                "Connected • $serverUrl"
                            } else {
                                "Add an Immich credential in Vault to share & auto-save media"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (immichCredentials.isNotEmpty()) {
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { showCredMenu = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Key,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text =
                                    selectedCred?.let { cred ->
                                        val url = cred.dataMap["serverUrl"].orEmpty().trim()
                                        if (url.isNotBlank()) "${cred.name} ($url)" else cred.name
                                    } ?: "Select Immich Server",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                            )
                            Icon(imageVector = Icons.Default.ArrowDropDown, contentDescription = null)
                        }
                        DropdownMenu(
                            expanded = showCredMenu,
                            onDismissRequest = { showCredMenu = false },
                        ) {
                            immichCredentials.forEach { cred ->
                                val url = cred.dataMap["serverUrl"].orEmpty().trim()
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(cred.name, fontWeight = FontWeight.Medium)
                                            if (url.isNotBlank()) {
                                                Text(
                                                    url,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    },
                                    onClick = {
                                        showCredMenu = false
                                        onSelectCredentialId(cred.id)
                                    },
                                )
                            }
                        }
                    }
                }
                TextButton(onClick = onOpenCredentials) {
                    Text(if (immichCredentials.isEmpty()) "Configure Immich" else "Manage in Vault")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-save incoming photos",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "Batches and deduplicates received photos to Immich",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = autoSaveImages,
                    onCheckedChange = onToggleAutoSaveImages,
                    enabled = hasImmich,
                    modifier = Modifier.testTag("immich_auto_save_images_switch"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto-save incoming videos",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "Batches and deduplicates received videos to Immich",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = autoSaveVideos,
                    onCheckedChange = onToggleAutoSaveVideos,
                    enabled = hasImmich,
                    modifier = Modifier.testTag("immich_auto_save_videos_switch"),
                )
            }

            if (autoSaveImages || autoSaveVideos) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Wi-Fi only",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "Wait for unmetered Wi-Fi before uploading",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = wifiOnly,
                        onCheckedChange = onToggleWifiOnly,
                        enabled = hasImmich,
                        modifier = Modifier.testTag("immich_auto_save_wifi_only_switch"),
                    )
                }
            }
        }
    }
}

@Suppress("LongParameterList")
@Composable
internal fun LargeFileTransferModeCard(
    selectedMode: String,
    blobCredentials: List<dev.zophop.domain.model.Credential> = emptyList(),
    selectedCredentialId: String = "",
    isBlobServerSupported: Boolean?,
    onSelectCredentialId: (String) -> Unit = {},
    onRefreshCapability: () -> Unit = {},
    onSelectMode: (String) -> Unit,
    onOpenCredentials: () -> Unit,
) {
    var showServerMenu by remember { mutableStateOf(false) }
    val selectedCredential =
        remember(blobCredentials, selectedCredentialId) {
            blobCredentials.firstOrNull { it.id == selectedCredentialId }
                ?: blobCredentials.firstOrNull()
        }
    val hasBlobServerConfigured = selectedCredential != null
    val selectedServerUrl = selectedCredential?.dataMap?.get("serverUrl")?.trim().orEmpty()
    val canUseBlobServer = hasBlobServerConfigured && isBlobServerSupported == true
    val options =
        listOf(
            Triple(
                AppSettings.FILE_TRANSFER_MODE_P2P_FIRST,
                "P2P Direct (ZopHop Server fallback)",
                if (canUseBlobServer) {
                    "Streams directly over WebRTC P2P when online; falls back to ZopHop Server (or S3) when offline."
                } else {
                    "Streams directly over WebRTC P2P (ZopHop Server fallback unavailable)."
                },
            ),
            Triple(
                AppSettings.FILE_TRANSFER_MODE_SERVER_FIRST,
                "ZopHop Server (if configured & supported)",
                "Uploads >1.5 MiB attachments directly to ZopHop Server / S3 when configured and supported; falls back to P2P otherwise.",
            ),
            Triple(
                AppSettings.FILE_TRANSFER_MODE_P2P_ONLY,
                "P2P Direct Only",
                "Always transfers directly peer-to-peer; pauses until the peer comes online without using ZopHop Server.",
            ),
        )
    OutlinedCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("chat_settings_large_file_transfer_card"),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.CloudUpload,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Large File Transfers (>1.5 MiB)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text =
                            when {
                                !hasBlobServerConfigured ->
                                    "No ZopHop Server configured (P2P will be used)"
                                isBlobServerSupported == null ->
                                    "Checking $selectedServerUrl…"
                                isBlobServerSupported ->
                                    "Ready • $selectedServerUrl"
                                else ->
                                    "File transfers disabled or unreachable • $selectedServerUrl"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hasBlobServerConfigured) {
                    IconButton(
                        onClick = onRefreshCapability,
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Re-check ZopHop Server",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (blobCredentials.isNotEmpty()) {
                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { showServerMenu = true },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Key,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text =
                                    selectedCredential?.let { cred ->
                                        val url = cred.dataMap["serverUrl"].orEmpty().trim()
                                        if (url.isNotBlank()) "${cred.name} ($url)" else cred.name
                                    } ?: "Select ZopHop Server",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = null,
                            )
                        }
                        DropdownMenu(
                            expanded = showServerMenu,
                            onDismissRequest = { showServerMenu = false },
                        ) {
                            blobCredentials.forEach { cred ->
                                val url = cred.dataMap["serverUrl"].orEmpty().trim()
                                DropdownMenuItem(
                                    text = {
                                        Column {
                                            Text(cred.name, fontWeight = FontWeight.Medium)
                                            if (url.isNotBlank()) {
                                                Text(
                                                    url,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    },
                                    onClick = {
                                        showServerMenu = false
                                        onSelectCredentialId(cred.id)
                                    },
                                )
                            }
                        }
                    }
                }
                TextButton(onClick = onOpenCredentials) {
                    Text(if (blobCredentials.isEmpty()) "Configure ZopHop Server" else "Manage in Vault")
                }
            }

            options.forEach { (mode, title, subtitle) ->
                val isOptionEnabled =
                    mode != AppSettings.FILE_TRANSFER_MODE_SERVER_FIRST || canUseBlobServer
                val isSelected = selectedMode == mode
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = isOptionEnabled) { onSelectMode(mode) }
                            .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RadioButton(
                        selected = isSelected,
                        onClick = { onSelectMode(mode) },
                        enabled = isOptionEnabled,
                        modifier = Modifier.testTag("file_transfer_mode_$mode"),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color =
                                if (isOptionEnabled) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                },
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color =
                                if (isOptionEnabled) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                },
                        )
                    }
                }
            }
        }
    }
}
