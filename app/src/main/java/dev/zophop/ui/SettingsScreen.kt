package dev.zophop.ui

import android.Manifest
import android.annotation.SuppressLint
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSliderState
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import dev.zophop.feature.calls.ui.hasFullScreenCallIntentPermission
import dev.zophop.feature.calls.ui.openFullScreenIntentSettings
import dev.zophop.feature.calls.ui.rememberCallPermissionController
import dev.zophop.update.AppUpdateCheckResult
import dev.zophop.update.GitHubAppUpdater
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Suppress("LongParameterList", "LongMethod", "CyclomaticComplexMethod")
private enum class SettingsGroup(
    val title: String,
    val subtitle: String,
) {
    AUTOMATION_ENGINE(
        title = "Automation & Engine",
        subtitle = "Execution alerts, concurrency & queue limits",
    ),
    APPEARANCE_DISPLAY(
        title = "Appearance & Display",
        subtitle = "Theme mode, color palette & 12h/24h time format",
    ),
    PERMISSIONS_SYSTEM(
        title = "Permissions & Security",
        subtitle = "Vault security lock, SMS, Location, Phone, Notifications & Battery",
    ),
    PLUGINS_ABOUT(
        title = "Plugins & About",
        subtitle = "Installed node plugins, app version & GitHub updates",
    ),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    hasSmsPermission: Boolean,
    onRequestSmsPermission: () -> Unit,
    hasNotificationPermission: Boolean,
    onRequestNotificationPermission: () -> Unit,
    searchQuery: String = "",
    onClearSearch: (() -> Unit)? = null,
    onOpenChatSettings: () -> Unit = {},
    onOpenCredentials: () -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsState()
    val discoveredPlugins by viewModel.discoveredPlugins.collectAsState()
    val context = LocalContext.current

    var pendingEnableWorkflowNotifications by remember { mutableStateOf(false) }
    var showNotificationPermissionRationaleDialog by remember { mutableStateOf(false) }
    var showCloudBackupDialog by remember { mutableStateOf(false) }
    var activeGroup by remember { mutableStateOf<SettingsGroup?>(null) }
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
    val showChatSettings =
        matchesSettingsQuery(
            trimmedQuery,
            "Chat & P2P Settings",
            "smart chat actions sounds p2p device listener port network mode wss signaling relay stun turn wake",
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
            "v${BuildConfig.VERSION_NAME} official website docs documentation check update github release",
        )
    val hasAnySettingsMatch =
        showExecutionAlerts ||
            showTheme ||
            showTimeFormat ||
            showChatSettings ||
            showVaultLock ||
            showConcurrency ||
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "settings_top_spacer") { Spacer(modifier = Modifier.height(12.dp)) }

            if (trimmedQuery.isEmpty()) {
                item(key = "settings_group_automation") {
                    SettingsNavigationCard(
                        icon = Icons.Default.Bolt,
                        title = SettingsGroup.AUTOMATION_ENGINE.title,
                        subtitle = SettingsGroup.AUTOMATION_ENGINE.subtitle,
                        onClick = { activeGroup = SettingsGroup.AUTOMATION_ENGINE },
                        testTag = "settings_group_automation",
                    )
                }
                item(key = "settings_group_appearance") {
                    SettingsNavigationCard(
                        icon = Icons.Default.Palette,
                        title = SettingsGroup.APPEARANCE_DISPLAY.title,
                        subtitle = SettingsGroup.APPEARANCE_DISPLAY.subtitle,
                        onClick = { activeGroup = SettingsGroup.APPEARANCE_DISPLAY },
                        testTag = "settings_group_appearance",
                    )
                }
                item(key = "settings_chat_p2p_nav") {
                    SettingsNavigationCard(
                        icon = Icons.AutoMirrored.Filled.Chat,
                        title = "Chat & P2P Settings",
                        subtitle = "Smart actions, sounds, P2P listener, WSS signaling & STUN/TURN relay",
                        onClick = onOpenChatSettings,
                        testTag = "settings_chat_p2p_card",
                    )
                }
                item(key = "settings_group_backup") {
                    SettingsNavigationCard(
                        icon = Icons.Default.CloudUpload,
                        title = "Backup & Data",
                        subtitle = "Cloud & Chat Backup (ZopHop Server + S3), local .zophopbackup export & import",
                        onClick = { showCloudBackupDialog = true },
                        testTag = "settings_group_backup",
                    )
                }
                item(key = "settings_group_permissions") {
                    SettingsNavigationCard(
                        icon = Icons.Default.Security,
                        title = SettingsGroup.PERMISSIONS_SYSTEM.title,
                        subtitle = SettingsGroup.PERMISSIONS_SYSTEM.subtitle,
                        onClick = { activeGroup = SettingsGroup.PERMISSIONS_SYSTEM },
                        testTag = "settings_group_permissions",
                    )
                }
                item(key = "settings_group_plugins_about") {
                    SettingsNavigationCard(
                        icon = Icons.Default.Extension,
                        title = SettingsGroup.PLUGINS_ABOUT.title,
                        subtitle = SettingsGroup.PLUGINS_ABOUT.subtitle,
                        onClick = { activeGroup = SettingsGroup.PLUGINS_ABOUT },
                        testTag = "settings_group_plugins_about",
                    )
                }
            } else {
                if (!hasAnySettingsMatch) {
                    item(key = "settings_search_empty") {
                        SettingsSearchEmptyCard(
                            query = trimmedQuery,
                            onClearSearch = onClearSearch,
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

                if (showChatSettings) {
                    item(key = "settings_chat_p2p_nav") {
                        SettingsNavigationCard(
                            icon = Icons.AutoMirrored.Filled.Chat,
                            title = "Chat & P2P Settings",
                            subtitle = "Smart actions, sounds, P2P listener, WSS signaling & STUN/TURN relay",
                            onClick = onOpenChatSettings,
                            testTag = "settings_chat_p2p_card",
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
                        SettingsNavigationCard(
                            icon = Icons.Default.CloudUpload,
                            title = "Backup & Data",
                            subtitle = "Cloud & Chat Backup (ZopHop Server + S3), local .zophopbackup export & import",
                            onClick = { showCloudBackupDialog = true },
                            testTag = "settings_group_backup",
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
            }

            item { Spacer(modifier = Modifier.height(32.dp)) }
        }
    }

    activeGroup?.let { group ->
        Dialog(
            onDismissRequest = { activeGroup = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text(group.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(group.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = { activeGroup = null }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        },
                    )
                },
            ) { innerPadding ->
                LazyColumn(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item { Spacer(modifier = Modifier.height(4.dp)) }
                    when (group) {
                        SettingsGroup.AUTOMATION_ENGINE -> {
                            item(key = "group_execution_alerts") {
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
                            item(key = "group_concurrency") {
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
                        SettingsGroup.APPEARANCE_DISPLAY -> {
                            item(key = "group_theme") {
                                SettingsThemeSection(
                                    selectedMode = AppThemeMode.fromId(uiState.themeMode),
                                    onSelectMode = { mode -> viewModel.updateThemeMode(mode.id) },
                                    selectedPalette = AppThemePalette.fromId(uiState.themePalette),
                                    onSelectPalette = { palette -> viewModel.updateThemePalette(palette.id) },
                                )
                            }
                            item(key = "group_time_format") {
                                TimeFormatSettingsCard(
                                    selectedFormat = AppTimeFormat.fromId(uiState.timeFormat),
                                    onSelectFormat = { format -> viewModel.updateTimeFormat(format.id) },
                                )
                            }
                        }
                        SettingsGroup.PERMISSIONS_SYSTEM -> {
                            item(key = "group_vault_lock") {
                                VaultSecurityLockCard(
                                    checked = uiState.lockCredentialsWithBiometric,
                                    onCheckedChange = { authenticateSecurityToggle(it) },
                                )
                            }
                            item(key = "group_permissions") {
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
                        SettingsGroup.PLUGINS_ABOUT -> {
                            item(key = "group_plugins") {
                                InstalledNodePluginsCard(discoveredPlugins = discoveredPlugins)
                            }
                            item(key = "group_about") {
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
                    }
                    item { Spacer(modifier = Modifier.height(24.dp)) }
                }
            }
        }
    }

    if (showCloudBackupDialog) {
        CloudBackupDialog(
            backupBridge = viewModel.backupBridge,
            backupService = viewModel.backupService,
            availableCredentials = credentials,
            defaultRelayUrl = uiState.p2pRelayUrl,
            defaultRelayToken = uiState.p2pRelayToken,
            onOpenCredentials = {
                showCloudBackupDialog = false
                onOpenCredentials()
            },
            onDismiss = { showCloudBackupDialog = false },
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
private fun SettingsNavigationCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String,
) {
    OutlinedCard(
        onClick = onClick,
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(testTag),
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
                var isDraggingMaxParallel by remember { mutableStateOf(false) }
                LaunchedEffect(maxParallel, isDraggingMaxParallel) {
                    if (!isDraggingMaxParallel && maxParallelState.value != maxParallel.toFloat()) {
                        maxParallelState.value = maxParallel.toFloat()
                    }
                }
                Slider(
                    state = maxParallelState,
                    onValueChange = {
                        isDraggingMaxParallel = true
                        maxParallelState.value = it
                    },
                    onValueChangeFinished = {
                        isDraggingMaxParallel = false
                        onMaxParallelChange(maxParallelState.value.roundToInt())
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
                var isDraggingMaxQueue by remember { mutableStateOf(false) }
                LaunchedEffect(maxQueue, isDraggingMaxQueue) {
                    if (!isDraggingMaxQueue && maxQueueState.value != maxQueue.toFloat()) {
                        maxQueueState.value = maxQueue.toFloat()
                    }
                }
                Slider(
                    state = maxQueueState,
                    onValueChange = {
                        isDraggingMaxQueue = true
                        maxQueueState.value = it
                    },
                    onValueChangeFinished = {
                        isDraggingMaxQueue = false
                        onMaxQueueChange(maxQueueState.value.roundToInt())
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
                var isDraggingQueueTimeout by remember { mutableStateOf(false) }
                LaunchedEffect(queueTimeoutMinutes, isDraggingQueueTimeout) {
                    if (!isDraggingQueueTimeout && queueTimeoutState.value != queueTimeoutMinutes.toFloat()) {
                        queueTimeoutState.value = queueTimeoutMinutes.toFloat()
                    }
                }
                Slider(
                    state = queueTimeoutState,
                    onValueChange = {
                        isDraggingQueueTimeout = true
                        queueTimeoutState.value = it
                    },
                    onValueChangeFinished = {
                        isDraggingQueueTimeout = false
                        onQueueTimeoutMinutesChange(queueTimeoutState.value.roundToInt())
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

            GitHubAppUpdateSection()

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

@Composable
private fun GitHubAppUpdateSection() {
    val context = LocalContext.current
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    var isChecking by remember { mutableStateOf(false) }
    var checkResult by remember { mutableStateOf<AppUpdateCheckResult?>(null) }
    var checkError by remember { mutableStateOf<String?>(null) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf(0f) }
    var downloadError by remember { mutableStateOf<String?>(null) }

    OutlinedButton(
        onClick = {
            if (isChecking || isDownloading) return@OutlinedButton
            isChecking = true
            checkError = null
            downloadError = null
            coroutineScope.launch {
                val result = GitHubAppUpdater.checkForUpdate(BuildConfig.VERSION_NAME)
                isChecking = false
                result
                    .onSuccess { checkResult = it }
                    .onFailure { err -> checkError = err.message ?: "Failed to check GitHub releases" }
            }
        },
        enabled = !isChecking && !isDownloading,
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("settings_check_update_button"),
    ) {
        if (isChecking) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Checking GitHub Releases...")
        } else {
            Icon(
                imageVector = Icons.Default.Download,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text("Check for Updates")
        }
    }

    checkError?.let { errorMsg ->
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "Update check failed: $errorMsg",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(10.dp),
            )
        }
    }

    when (val currentResult = checkResult) {
        is AppUpdateCheckResult.UpToDate -> {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "You're on the latest version (v${currentResult.currentVersion})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }

        is AppUpdateCheckResult.UpdateAvailable -> {
            val release = currentResult.latestRelease
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Update available: ${release.releaseName.ifBlank { release.tagName }}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    if (!release.apkFileName.isNullOrBlank()) {
                        val sizeMb =
                            if (release.apkSizeBytes > 0L) {
                                String.format(java.util.Locale.US, " • %.1f MB", release.apkSizeBytes / (1024.0 * 1024.0))
                            } else {
                                ""
                            }
                        val abiSuffix = release.selectedAbi?.let { " ($it)" } ?: " (universal)"
                        Text(
                            text = "${release.apkFileName}$abiSuffix$sizeMb",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                        )
                    }
                    if (release.releaseNotes.isNotBlank()) {
                        Text(
                            text = release.releaseNotes.take(280),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (isDownloading) {
                        LinearProgressIndicator(
                            progress = { downloadProgress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "Downloading APK (${(downloadProgress * 100).toInt()}%)...",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    downloadError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val apkUrl = release.apkDownloadUrl
                        if (!apkUrl.isNullOrBlank()) {
                            Button(
                                enabled = !isDownloading,
                                onClick = {
                                    if (!GitHubAppUpdater.canRequestPackageInstalls(context)) {
                                        Toast.makeText(
                                            context,
                                            "Allow ZopHop to install app updates, then tap Download & Install again.",
                                            Toast.LENGTH_LONG,
                                        ).show()
                                        GitHubAppUpdater.openInstallPermissionSettings(context)
                                        return@Button
                                    }
                                    isDownloading = true
                                    downloadProgress = 0f
                                    downloadError = null
                                    coroutineScope.launch {
                                        val fileRes =
                                            GitHubAppUpdater.downloadApk(
                                                context = context,
                                                downloadUrl = apkUrl,
                                                fileName = release.apkFileName ?: "zophop-${release.versionName}.apk",
                                                onProgress = { progress -> downloadProgress = progress },
                                            )
                                        isDownloading = false
                                        fileRes
                                            .onSuccess { apkFile ->
                                                runCatching {
                                                    GitHubAppUpdater.launchApkInstaller(context, apkFile)
                                                }.onFailure { installErr ->
                                                    downloadError = installErr.message ?: "Unable to launch installer"
                                                }
                                            }.onFailure { err ->
                                                downloadError = err.message ?: "APK download failed"
                                            }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Download & Install", maxLines = 1)
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW, release.htmlUrl.toUri())
                                runCatching { context.startActivity(intent) }.getOrNull()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("GitHub Release", maxLines = 1)
                        }
                    }
                }
            }
        }

        null -> Unit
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

private fun checkCanUseFullScreenIntent(context: Context): Boolean =
    hasFullScreenCallIntentPermission(context)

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
                openFullScreenIntentSettings(context)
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
