package dev.zophop.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.zophop.BuildConfig
import dev.zophop.core.ui.AppThemeMode
import dev.zophop.core.ui.AppThemePalette
import dev.zophop.core.ui.AppTimeFormat
import dev.zophop.core.ui.components.BiometricAuthHelper
import dev.zophop.core.ui.components.KEY_NOTIF_PERMISSION_REQUESTED
import dev.zophop.core.ui.components.NotificationPermissionRationaleDialog
import dev.zophop.core.ui.components.UI_PREFS_NAME
import dev.zophop.core.ui.components.openAppNotificationSettings
import dev.zophop.core.ui.components.shouldShowNotificationPermissionRationale
import dev.zophop.core.ui.formatClockTime
import dev.zophop.core.ui.resolveUse24HourTime
import dev.zophop.domain.engine.plugin.ExternalPluginServiceInfo
import dev.zophop.feature.backup.ExportBackupDialog
import dev.zophop.feature.backup.ImportBackupDialog
import dev.zophop.feature.calls.ui.rememberCallPermissionController
import dev.zophop.ui.p2p.P2pCallTraversalSettingsCard
import dev.zophop.ui.p2p.P2pListenerSettingsCard
import dev.zophop.ui.p2p.P2pPairingBottomSheet
import dev.zophop.ui.p2p.P2pWssRelaySettingsCard
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Suppress("LongParameterList", "LongMethod", "CyclomaticComplexMethod")
@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    hasSmsPermission: Boolean,
    onRequestSmsPermission: () -> Unit,
    hasNotificationPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    searchQuery: String = "",
    onClearSearch: (() -> Unit)? = null,
) {
    val uiState by viewModel.uiState.collectAsState()
    val discoveredPlugins by viewModel.discoveredPlugins.collectAsState()
    val context = LocalContext.current

    var pendingEnableWorkflowNotifications by remember { mutableStateOf(false) }
    var showNotificationPermissionRationaleDialog by remember { mutableStateOf(false) }
    var showExportBackupDialog by remember { mutableStateOf(false) }
    var showImportBackupDialog by remember { mutableStateOf(false) }
    var showP2pPairingSheet by remember { mutableStateOf(false) }
    val p2pServerStatus by viewModel.p2pServerStatus.collectAsState()
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    val uiPrefs = remember(context) { context.getSharedPreferences(UI_PREFS_NAME, Context.MODE_PRIVATE) }

    LaunchedEffect(hasNotificationPermission) {
        if (hasNotificationPermission) {
            uiPrefs.edit { putBoolean(KEY_NOTIF_PERMISSION_REQUESTED, false) }
            if (pendingEnableWorkflowNotifications) {
                pendingEnableWorkflowNotifications = false
                viewModel.toggleShowWorkflowNotifications(true)
            }
        }
    }

    val workflowsState by viewModel.workflows.collectAsState()
    val credentialsState by viewModel.credentials.collectAsState()
    val preconditionsState by viewModel.preconditions.collectAsState()

    val workflows = workflowsState.orEmpty()
    val credentials = credentialsState.orEmpty()
    val preconditions = preconditionsState.orEmpty()

    val permissionsState = rememberSettingsPermissions(context)
    val callPermissionController = rememberCallPermissionController()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    viewModel.checkPermissionsAndStatus()
                    permissionsState.refresh()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    fun authenticateSecurityToggle(targetState: Boolean) {
        BiometricAuthHelper.requestBiometricUnlock(
            context = context,
            title = "Vault Security Lock",
            subtitle = "Authenticate using biometrics or device lock to change vault security settings.",
            onSuccess = { viewModel.toggleLockCredentialsWithBiometric(targetState) },
            onError = { message ->
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            },
            allowBypassWhenNoLockEnrolled = !targetState,
        )
    }

    val trimmedQuery = searchQuery.trim()
    val pluginKeywords =
        remember(discoveredPlugins) {
            discoveredPlugins.joinToString(" ") {
                "${it.manifest.displayName} ${it.manifest.description} ${it.packageName}"
            }
        }
    val showGlobalSwitch =
        matchesSettingsQuery(
            trimmedQuery,
            "Global Automations Switch",
            "Global Workflows Engine Enabled master toggle pause resume quick settings tile",
        )
    val showExecutionAlerts =
        matchesSettingsQuery(
            trimmedQuery,
            "Workflow Execution Alerts",
            "Show Live Execution Notifications background alerts notification",
        )
    val showTheme =
        matchesSettingsQuery(
            trimmedQuery,
            "Appearance & Theme",
            "dark light system palette theme color emerald ocean violet sunset rose slate",
        )
    val showTimeFormat =
        matchesSettingsQuery(
            trimmedQuery,
            "Time Format",
            "12-hour 24-hour system clock am pm timestamp chats logs workflows",
        )
    val showSmartChatActions =
        matchesSettingsQuery(
            trimmedQuery,
            "Smart Chat Actions",
            "On-Device Contextual Chips copy otp maps calendar contact chats",
        )
    val showVaultLock =
        matchesSettingsQuery(
            trimmedQuery,
            "Vault Security & Lock",
            "Lock Credentials with Device Lock biometrics fingerprint pin pattern password vault",
        )
    val showConcurrency =
        matchesSettingsQuery(
            trimmedQuery,
            "Concurrency & Execution Queue",
            "Max Parallel Executions Max Queue Size Queue Expiry Timeout retry delay",
        )
    val showP2pListener =
        matchesSettingsQuery(
            trimmedQuery,
            "P2P Device Listener",
            "peer mTLS port network mode endpoint pairing rotate tls key certificate chat vpn healthcheck precondition retry",
        )
    val showP2pWssRelay =
        matchesSettingsQuery(
            trimmedQuery,
            "WSS Signaling Relay",
            "wss websocket relay signaling nat cgnat off-lan call chat wake",
        )
    val showP2pCallTraversal =
        matchesSettingsQuery(
            trimmedQuery,
            "P2P Voice Calls STUN TURN Wake",
            "voice call stun turn relay ice nat traversal wake ping ntfy gotify",
        )
    val showPermissions =
        matchesSettingsQuery(
            trimmedQuery,
            "App Permissions",
            "Receive SMS Send SMS Location GPS Phone State SIM Microphone Voice Calls Audio Bluetooth Devices Show Notifications Full-Screen Call Alerts Read App Notifications Battery Keep App Running Optimization $pluginKeywords",
        )
    val showBackup =
        matchesSettingsQuery(
            trimmedQuery,
            "Backup & Data Management",
            "Export Import Restore JSON PIN password portable backup",
        )
    val showInstalledPlugins =
        matchesSettingsQuery(
            trimmedQuery,
            "Installed Node Plugins",
            "Node Plugin Ecosystem external modules $pluginKeywords",
        )
    val showAbout =
        matchesSettingsQuery(
            trimmedQuery,
            "About ZopHop",
            "v${BuildConfig.VERSION_NAME} official website docs documentation",
        )
    val hasAnySettingsMatch =
        showGlobalSwitch ||
            showExecutionAlerts ||
            showTheme ||
            showTimeFormat ||
            showSmartChatActions ||
            showVaultLock ||
            showConcurrency ||
            showP2pListener ||
            showP2pWssRelay ||
            showP2pCallTraversal ||
            showPermissions ||
            showBackup ||
            showInstalledPlugins ||
            showAbout

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { Spacer(modifier = Modifier.height(12.dp)) }

            if (!hasAnySettingsMatch && trimmedQuery.isNotEmpty()) {
                item(key = "settings_search_empty") {
                    SettingsSearchEmptyCard(
                        query = trimmedQuery,
                        onClearSearch = onClearSearch,
                    )
                }
            }

            if (showGlobalSwitch) {
                item(key = "settings_global_switch") {
                    GlobalWorkflowsSwitchCard(
                        checked = uiState.globalWorkflowsEnabled,
                        onCheckedChange = { viewModel.toggleGlobalWorkflowsEnabled(it) },
                    )
                }
            }

            if (showExecutionAlerts) {
                item(key = "settings_execution_alerts") {
                    val activity = LocalActivity.current
                    WorkflowExecutionAlertsCard(
                        checked = uiState.showWorkflowNotifications,
                        hasNotificationPermission = hasNotificationPermission,
                        onCheckedChange = { enable ->
                            pendingEnableWorkflowNotifications = false
                            viewModel.toggleShowWorkflowNotifications(enable)
                        },
                        onRequestEnableWithoutPermission = {
                            pendingEnableWorkflowNotifications = true
                            if (shouldShowNotificationPermissionRationale(context, activity, uiPrefs)) {
                                showNotificationPermissionRationaleDialog = true
                            } else {
                                uiPrefs.edit { putBoolean(KEY_NOTIF_PERMISSION_REQUESTED, true) }
                                onRequestNotificationPermission()
                            }
                        },
                    )
                }
            }

            if (showTheme) {
                item(key = "settings_theme") {
                    SettingsThemeSection(
                        selectedMode = AppThemeMode.fromId(uiState.themeMode),
                        onSelectMode = { mode -> viewModel.updateThemeMode(mode.id) },
                        selectedPalette = AppThemePalette.fromId(uiState.themePalette),
                        onSelectPalette = { palette -> viewModel.updateThemePalette(palette.id) },
                    )
                }
            }

            if (showTimeFormat) {
                item(key = "settings_time_format") {
                    TimeFormatSettingsCard(
                        selectedFormat = AppTimeFormat.fromId(uiState.timeFormat),
                        onSelectFormat = { format -> viewModel.updateTimeFormat(format.id) },
                    )
                }
            }

            if (showSmartChatActions) {
                item(key = "settings_smart_chat") {
                    SmartChatActionsCard(
                        checked = uiState.enableSmartChatActions,
                        onCheckedChange = { viewModel.toggleSmartChatActions(it) },
                    )
                }
                item(key = "settings_in_chat_sounds") {
                    InChatSoundsCard(
                        checked = uiState.enableInChatSounds,
                        onCheckedChange = { viewModel.toggleInChatSounds(it) },
                    )
                }
            }

            if (showVaultLock) {
                item(key = "settings_vault_lock") {
                    VaultSecurityLockCard(
                        checked = uiState.lockCredentialsWithBiometric,
                        onCheckedChange = { authenticateSecurityToggle(it) },
                    )
                }
            }

            if (showConcurrency) {
                item(key = "settings_concurrency") {
                    ConcurrencyAndQueueCard(
                        maxParallel = uiState.maxParallelExecutions,
                        onMaxParallelChange = { viewModel.updateMaxParallelExecutions(it) },
                        maxQueue = uiState.maxExecutionQueueSize,
                        onMaxQueueChange = { viewModel.updateMaxExecutionQueueSize(it) },
                        queueTimeoutMinutes = uiState.expiryMinutes.toIntOrNull() ?: 10,
                        onQueueTimeoutMinutesChange = { viewModel.updateExpiryMinutes(it.toString()) },
                    )
                }
            }

            if (showP2pListener) {
                item(key = "settings_p2p_listener") {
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
            }

            if (showP2pWssRelay) {
                item(key = "settings_p2p_wss_relay") {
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
                    )
                }
            }

            if (showP2pCallTraversal) {
                item(key = "settings_p2p_call_traversal") {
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
                    )
                }
            }

            // System Permissions & Optimization Section
            if (showPermissions) {
                item(key = "settings_permissions") {
                    SettingsPermissionsSection(
                        hasSmsPermission = hasSmsPermission,
                        onRequestSmsPermission = onRequestSmsPermission,
                        hasSendSmsPermission = permissionsState.hasSendSmsPermission,
                        onRequestSendSmsPermission = permissionsState.onRequestSendSmsPermission,
                        hasLocationPermission = permissionsState.hasLocationPermission,
                        onRequestLocationPermission = permissionsState.onRequestLocationPermission,
                        hasPhoneStatePermission = permissionsState.hasPhoneStatePermission,
                        onRequestPhoneStatePermission = permissionsState.onRequestPhoneStatePermission,
                        hasBluetoothPermission = callPermissionController.hasBluetoothPermission,
                        onRequestBluetoothPermission = {
                            callPermissionController.requestBluetooth {
                                permissionsState.refresh()
                            }
                        },
                        hasNotificationPermission = hasNotificationPermission,
                        onRequestNotificationPermission = onRequestNotificationPermission,
                        hasNotificationListenerPermission = uiState.hasNotificationListenerPermission,
                        onRequestNotificationListenerPermission = {
                            try {
                                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            } catch (_: Exception) {
                            }
                        },
                        isBatteryOptimized = uiState.isBatteryOptimized,
                        onRequestIgnoreBatteryOptimizations = {
                            try {
                                // Prompting battery exemption is essential for continuous SMS/P2P reliability.
                                @SuppressLint("BatteryLife")
                                val intent =
                                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                        data = "package:${context.packageName}".toUri()
                                    }
                                context.startActivity(intent)
                            } catch (_: Exception) {
                                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            }
                        },
                        discoveredPlugins = discoveredPlugins,
                        hasMicrophonePermission = callPermissionController.hasMicrophonePermission,
                        onRequestMicrophonePermission = {
                            callPermissionController.requestMicrophone {}
                        },
                        hasFullScreenIntentPermission = permissionsState.hasFullScreenIntentPermission,
                        onRequestFullScreenIntentPermission = permissionsState.onRequestFullScreenIntentPermission,
                    )
                }
            }

            if (showBackup) {
                item(key = "settings_backup") {
                    BackupAndRestoreCard(
                        onExport = { showExportBackupDialog = true },
                        onImport = { showImportBackupDialog = true },
                    )
                }
            }

            if (showInstalledPlugins) {
                item(key = "settings_plugins") {
                    InstalledNodePluginsCard(discoveredPlugins = discoveredPlugins)
                }
            }

            if (showAbout) {
                item(key = "settings_about") {
                    AboutAppCard(
                        onVisitWebsite = {
                            try {
                                val intent = Intent(Intent.ACTION_VIEW, "https://aman400.github.io/zophop".toUri())
                                context.startActivity(intent)
                            } catch (_: Exception) {
                            }
                        },
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(32.dp)) }
        }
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

    if (showP2pPairingSheet) {
        P2pPairingBottomSheet(
            viewModel = viewModel,
            onDismiss = { showP2pPairingSheet = false },
        )
    }

    if (showNotificationPermissionRationaleDialog) {
        NotificationPermissionRationaleDialog(
            onDismiss = {
                showNotificationPermissionRationaleDialog = false
                pendingEnableWorkflowNotifications = false
            },
            onOpenSettings = {
                showNotificationPermissionRationaleDialog = false
                openAppNotificationSettings(context)
            },
        )
    }
}

@Composable
private fun BackupAndRestoreCard(
    onExport: () -> Unit,
    onImport: () -> Unit,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Upload,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Backup & Data Management",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            Text(
                text = "Export workflows, credentials (optionally protected with a PIN/password), and preconditions to a portable JSON backup file, or restore from an existing backup.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onExport,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Export", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onImport,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Import", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun GlobalWorkflowsSwitchCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.AccountTree,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Global Automations Switch",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Global Workflows Engine Enabled",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Master toggle to pause or resume all workflow processing. Individual workflow states are preserved across toggles and can also be controlled from the Quick Settings Tile.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                )
            }
        }
    }
}

@Composable
private fun WorkflowExecutionAlertsCard(
    checked: Boolean,
    hasNotificationPermission: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onRequestEnableWithoutPermission: () -> Unit,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Notifications,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Workflow Execution Alerts",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Show Live Execution Notifications",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Display ongoing status notifications when background workflows execute",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    modifier = Modifier.testTag("workflow_execution_alerts_switch"),
                    checked = checked,
                    onCheckedChange = { enable ->
                        val notifGranted = Build.VERSION.SDK_INT < 33 || hasNotificationPermission
                        if (enable && !notifGranted) {
                            onRequestEnableWithoutPermission()
                        } else {
                            onCheckedChange(enable)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun TimeFormatSettingsCard(
    selectedFormat: AppTimeFormat,
    onSelectFormat: (AppTimeFormat) -> Unit,
) {
    val context = LocalContext.current
    val previewEpochMs =
        remember {
            java.util.Calendar
                .getInstance()
                .apply {
                    set(java.util.Calendar.HOUR_OF_DAY, 14)
                    set(java.util.Calendar.MINUTE, 30)
                    set(java.util.Calendar.SECOND, 0)
                    set(java.util.Calendar.MILLISECOND, 0)
                }.timeInMillis
        }
    val use24HourPreview = resolveUse24HourTime(selectedFormat, context)
    val previewLabel =
        remember(use24HourPreview) {
            formatClockTime(previewEpochMs, use24Hour = use24HourPreview)
        }

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Time Format",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                SettingsValueBadge(text = previewLabel)
            }

            Text(
                text = "Choose how timestamps are displayed across chats, message details, and workflow execution logs.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth(),
            ) {
                val formats = AppTimeFormat.entries
                formats.forEachIndexed { index, format ->
                    val isSelected = selectedFormat == format
                    SegmentedButton(
                        selected = isSelected,
                        onClick = { onSelectFormat(format) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = formats.size),
                        modifier = Modifier.testTag("time_format_${format.id}"),
                        icon = {
                            SegmentedButtonDefaults.Icon(
                                active = isSelected,
                                activeContent = {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                inactiveContent = {
                                    Icon(
                                        imageVector = Icons.Default.Schedule,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                            )
                        },
                        label = {
                            Text(
                                text = format.label,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SmartChatActionsCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Smart Chat Actions",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "On-Device Contextual Chips",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Show offline Copy OTP, Open Maps, Save Contact, and Calendar chips in chats",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    modifier = Modifier.testTag("smart_chat_actions_switch"),
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                )
            }
        }
    }
}

@Composable
private fun InChatSoundsCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Notifications,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "In-Chat Sound Effects",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Message Audio Feedback",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Play subtle sounds when sending and receiving messages inside an active chat",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    modifier = Modifier.testTag("in_chat_sounds_switch"),
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                )
            }
        }
    }
}

@Composable
private fun VaultSecurityLockCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Vault Security & Lock",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Lock Credentials with Device Lock",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Requires Biometrics or Device Credentials (PIN, Pattern, Password) to view secret passwords in Vault",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = checked,
                    onCheckedChange = onCheckedChange,
                )
            }
        }
    }
}

@Composable
private fun ConcurrencyAndQueueCard(
    maxParallel: Int,
    onMaxParallelChange: (Int) -> Unit,
    maxQueue: Int,
    onMaxQueueChange: (Int) -> Unit,
    queueTimeoutMinutes: Int,
    onQueueTimeoutMinutesChange: (Int) -> Unit,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.AccountTree,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Concurrency & Execution Queue",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Max Parallel Executions",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Limit concurrent workflow executions (Default: 3)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SettingsValueBadge(text = "$maxParallel Active")
                }
                val maxParallelState =
                    rememberSliderState(
                        value = maxParallel.toFloat(),
                        steps = 8,
                        trackRange = 1f..10f,
                    )
                LaunchedEffect(maxParallel) {
                    if (maxParallelState.value != maxParallel.toFloat()) {
                        maxParallelState.value = maxParallel.toFloat()
                    }
                }
                Slider(
                    state = maxParallelState,
                    onValueChange = {
                        maxParallelState.value = it
                        onMaxParallelChange(it.roundToInt())
                    },
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Max Queue Size",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Maximum background executions queued (Default: 20)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SettingsValueBadge(text = "Max $maxQueue")
                }
                val maxQueueState =
                    rememberSliderState(
                        value = maxQueue.toFloat(),
                        steps = 18,
                        trackRange = 5f..100f,
                    )
                LaunchedEffect(maxQueue) {
                    if (maxQueueState.value != maxQueue.toFloat()) {
                        maxQueueState.value = maxQueue.toFloat()
                    }
                }
                Slider(
                    state = maxQueueState,
                    onValueChange = {
                        maxQueueState.value = it
                        onMaxQueueChange(it.roundToInt())
                    },
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Queue Expiry Timeout",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Duration queued executions wait for preconditions before expiring",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SettingsValueBadge(text = "${queueTimeoutMinutes}m Timeout")
                }
                val queueTimeoutState =
                    rememberSliderState(
                        value = queueTimeoutMinutes.toFloat(),
                        steps = 58,
                        trackRange = 1f..60f,
                    )
                LaunchedEffect(queueTimeoutMinutes) {
                    if (queueTimeoutState.value != queueTimeoutMinutes.toFloat()) {
                        queueTimeoutState.value = queueTimeoutMinutes.toFloat()
                    }
                }
                Slider(
                    state = queueTimeoutState,
                    onValueChange = {
                        queueTimeoutState.value = it
                        onQueueTimeoutMinutesChange(it.roundToInt())
                    },
                )
            }
        }
    }
}

@Composable
private fun InstalledNodePluginsCard(
    discoveredPlugins: List<ExternalPluginServiceInfo>,
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors =
            CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "🧩 Installed Node Plugins (${discoveredPlugins.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = "Discovers third-party plugin apps installed on this device that export custom workflow pipeline step nodes.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (discoveredPlugins.isEmpty()) {
                Text(
                    text = "No external plugin apps detected. Install a ZopHop plugin (e.g. Telegram Plugin) to see it here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                discoveredPlugins.forEach { plugin ->
                    PluginItemView(plugin)
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Extension,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = "Open Node Plugin Ecosystem",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            text = "Developers can build and publish custom nodes as standalone Android apps using the ZopHop Plugin API.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsValueBadge(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        shape = RoundedCornerShape(8.dp),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            softWrap = false,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

@Composable
internal fun PluginItemView(plugin: ExternalPluginServiceInfo) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = plugin.manifest.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(4.dp),
                ) {
                    Text(
                        text = "v${plugin.apiVersion}",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Text(
                text = plugin.manifest.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Package: ${plugin.packageName}",
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.outline,
            )
        }
    }
}

@Composable
private fun AboutAppCard(
    onVisitWebsite: () -> Unit,
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        colors =
            CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier =
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape),
                ) {
                    androidx.compose.foundation.Image(
                        painter =
                            androidx.compose.ui.res
                                .painterResource(id = dev.zophop.R.drawable.ic_launcher_background),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                    androidx.compose.foundation.Image(
                        painter =
                            androidx.compose.ui.res
                                .painterResource(id = dev.zophop.R.drawable.ic_launcher_foreground),
                        contentDescription = "App Icon",
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "About ZopHop",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Text(
                text = "Automatically forward SMS, notifications, and OTPs to your devices securely.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = onVisitWebsite,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Default.Language,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Visit Official Website & Docs")
            }
        }
    }
}

private class SettingsPermissionsState(
    val hasLocationPermission: Boolean,
    val hasPhoneStatePermission: Boolean,
    val hasSendSmsPermission: Boolean,
    val hasFullScreenIntentPermission: Boolean,
    val onRequestLocationPermission: () -> Unit,
    val onRequestPhoneStatePermission: () -> Unit,
    val onRequestSendSmsPermission: () -> Unit,
    val onRequestFullScreenIntentPermission: () -> Unit,
    val refresh: () -> Unit,
)

private fun checkCanUseFullScreenIntent(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    return runCatching { manager?.canUseFullScreenIntent() != false }.getOrDefault(true)
}

@Composable
private fun rememberSettingsPermissions(context: Context): SettingsPermissionsState {
    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED,
        )
    }

    var hasPhoneStatePermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED,
        )
    }

    var hasSendSmsPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED,
        )
    }

    var hasFullScreenIntentPermission by remember {
        mutableStateOf(checkCanUseFullScreenIntent(context))
    }

    fun refreshLocalPermissions() {
        hasLocationPermission =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        hasPhoneStatePermission =
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        hasSendSmsPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
        hasFullScreenIntentPermission = checkCanUseFullScreenIntent(context)
    }

    val locationPermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions(),
        ) {
            refreshLocalPermissions()
        }

    val phoneStatePermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) {
            refreshLocalPermissions()
        }

    val sendSmsPermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
        ) {
            refreshLocalPermissions()
        }

    return remember(
        hasLocationPermission,
        hasPhoneStatePermission,
        hasSendSmsPermission,
        hasFullScreenIntentPermission,
    ) {
        SettingsPermissionsState(
            hasLocationPermission = hasLocationPermission,
            hasPhoneStatePermission = hasPhoneStatePermission,
            hasSendSmsPermission = hasSendSmsPermission,
            hasFullScreenIntentPermission = hasFullScreenIntentPermission,
            onRequestLocationPermission = {
                locationPermissionLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                    ),
                )
            },
            onRequestPhoneStatePermission = {
                phoneStatePermissionLauncher.launch(Manifest.permission.READ_PHONE_STATE)
            },
            onRequestSendSmsPermission = {
                sendSmsPermissionLauncher.launch(Manifest.permission.SEND_SMS)
            },
            onRequestFullScreenIntentPermission = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                                data = "package:${context.packageName}".toUri()
                            },
                        )
                    }.onFailure {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = "package:${context.packageName}".toUri()
                                },
                            )
                        }
                    }
                }
            },
            refresh = ::refreshLocalPermissions,
        )
    }
}

internal fun matchesSettingsQuery(
    query: String,
    title: String,
    keywords: String,
): Boolean {
    if (query.isBlank()) return true
    val tokens = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val haystack = "$title $keywords"
    return tokens.all { token -> haystack.contains(token, ignoreCase = true) }
}

@Composable
private fun SettingsSearchEmptyCard(
    query: String,
    onClearSearch: (() -> Unit)?,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors =
            CardDefaults.outlinedCardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.SearchOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(36.dp),
            )
            Text(
                text = "No matching settings",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "No settings or permissions match \"$query\".",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (onClearSearch != null) {
                OutlinedButton(onClick = onClearSearch) {
                    Text("Clear Search")
                }
            }
        }
    }
}
