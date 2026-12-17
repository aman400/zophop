package dev.zophop.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import dev.zophop.data.LiveLocationMode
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
    val uiState by viewModel.uiState.collectAsState()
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

    LaunchedEffect(chatsViewModel) {
        chatsViewModel?.ensureLocalIdentity()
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
                item(key = "chat_settings_my_profile") {
                    MyProfileSettingsCard(
                        localIdentity = localIdentity,
                        isSharingLiveLocation = isSharingLiveLocation,
                        onClick = { showMyProfileSheet = true },
                    )
                }
            }

            item(key = "chat_settings_smart_actions") {
                SmartChatActionsCard(
                    checked = uiState.enableSmartChatActions,
                    onCheckedChange = { viewModel.toggleSmartChatActions(it) },
                )
            }

            item(key = "chat_settings_sounds") {
                InChatSoundsCard(
                    checked = uiState.enableInChatSounds,
                    onCheckedChange = { viewModel.toggleInChatSounds(it) },
                )
            }

            item(key = "chat_settings_enter_to_send") {
                EnterToSendCard(
                    checked = uiState.enterToSend,
                    onCheckedChange = { viewModel.toggleEnterToSend(it) },
                )
            }

            item(key = "chat_settings_p2p_listener") {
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

            item(key = "chat_settings_wss_relay") {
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

            item(key = "chat_settings_call_traversal") {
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
                    onOpenCredentials = onOpenCredentials,
                )
            }

            item(key = "chat_settings_live_location") {
                val peerItems =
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
                LiveLocationSettingsCard(
                    styleCredentialId = uiState.mapLibreStyleCredentialId,
                    styleUrl = uiState.mapLibreStyleUrl,
                    idleMode = uiState.longTermLocationIdleMode,
                    periodicMinutes = uiState.longTermLocationPeriodicMinutes,
                    minDistanceMeters = uiState.longTermLocationMinDistanceMeters,
                    credentials = credentials,
                    peerItems = peerItems,
                    hasBackgroundPermissionWarning = hasLiveLocWarning,
                    onSelectStyleCredentialId = {
                        viewModel.updateMapLibreStyleCredentialId(it)
                        chatsViewModel?.refreshSettings()
                    },
                    onSaveStyleUrl = { url ->
                        viewModel.updateMapLibreStyleUrl(url)
                        chatsViewModel?.refreshSettings()
                        Toast.makeText(context, "Updated MapLibre style URL", Toast.LENGTH_SHORT).show()
                    },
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
                    onOpenCredentials = onOpenCredentials,
                    onOpenAppSettings = { LocationPermissionHelper.openAppLocationSettings(context) },
                )
            }

            item(key = "chat_settings_credentials_link") {
                OutlinedCard(
                    onClick = onOpenCredentials,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("chat_settings_credentials_card"),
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
                            imageVector = Icons.Default.Key,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Blob Server, Relay & Messaging Credentials",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Configure Blob Auth, Relay Server, ntfy, Gotify & other credentials in Vault",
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
