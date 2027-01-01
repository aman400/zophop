package dev.zophop.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dev.zophop.core.ui.components.BiometricAuthHelper
import dev.zophop.data.PreconditionEntity
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.Workflow
import dev.zophop.feature.backup.BackupArchiveManifest
import dev.zophop.feature.backup.BackupBridge
import dev.zophop.feature.backup.BackupService
import dev.zophop.feature.backup.CloudBackupClient
import dev.zophop.feature.backup.CloudSnapshotManifest
import dev.zophop.feature.backup.CloudSnapshotRecord
import dev.zophop.feature.backup.ExportOptions
import dev.zophop.feature.backup.MediaBackupFilter
import dev.zophop.feature.backup.MiniAppBackupInfo
import dev.zophop.ui.credentials.resolveBackupServerToken
import dev.zophop.worker.backup.CloudBackupFrequency
import dev.zophop.worker.backup.CloudBackupPrefs
import dev.zophop.worker.backup.CloudBackupScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CloudBackupDialog(
    backupBridge: BackupBridge,
    backupService: BackupService,
    availableCredentials: List<Credential> = emptyList(),
    onOpenCredentials: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences(CloudBackupPrefs.PREFS_NAME, Context.MODE_PRIVATE) }
    val client = remember { CloudBackupClient() }

    val serverCreds = remember(availableCredentials) { filterServerCredentials(availableCredentials) }

    var selectedCredentialId by remember {
        mutableStateOf(resolveInitialCredentialId(prefs, serverCreds))
    }

    val selectedCredential =
        remember(serverCreds, selectedCredentialId) {
            serverCreds.firstOrNull { it.id == selectedCredentialId } ?: serverCreds.firstOrNull()
        }

    val activeServerUrl = remember(selectedCredential) { resolveActiveServerUrl(selectedCredential, prefs) }
    val activeCredToken =
        remember(selectedCredential) {
            selectedCredential?.let(::resolveBackupServerToken).orEmpty()
        }
    val handle = remember { prefs.getString(CloudBackupPrefs.KEY_HANDLE, "").orEmpty() }

    LaunchedEffect(selectedCredential?.id, activeServerUrl, activeCredToken) {
        persistSelectedCredential(prefs, selectedCredential, activeServerUrl, activeCredToken)
    }

    fun resolveActiveAuthToken(): String = resolveCloudAuthToken(prefs, activeCredToken)

    var isConnected by remember { mutableStateOf(hasActiveCloudSession(prefs)) }

    // Available items to back up
    var allWorkflows by remember { mutableStateOf<List<Workflow>>(emptyList()) }
    var allPreconditions by remember { mutableStateOf<List<PreconditionEntity>>(emptyList()) }
    var allVaultCredentials by remember { mutableStateOf<List<Credential>>(emptyList()) }
    var allMiniApps by remember { mutableStateOf<List<MiniAppBackupInfo>>(emptyList()) }

    LaunchedEffect(backupService) {
        allWorkflows = backupService.getAvailableWorkflows()
        allPreconditions = backupService.getAvailablePreconditions()
        allVaultCredentials = backupService.getAvailableCredentials()
        allMiniApps = backupService.getAvailableMiniApps()
    }

    var pendingLocalImportFile by remember { mutableStateOf<File?>(null) }
    val latestPendingImportFile by rememberUpdatedState(pendingLocalImportFile)
    DisposableEffect(Unit) {
        onDispose {
            latestPendingImportFile?.takeIf { it.exists() }?.delete()
        }
    }

    var includeWorkflows by remember { mutableStateOf(prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_WORKFLOWS, true)) }
    var customWorkflowSelection by remember { mutableStateOf(prefs.getBoolean(CloudBackupPrefs.KEY_WORKFLOW_SELECTION_CUSTOM, false)) }
    var selectedWorkflowIds by remember {
        mutableStateOf(prefs.getStringSet(CloudBackupPrefs.KEY_SELECTED_WORKFLOW_IDS, emptySet()).orEmpty().toSet())
    }

    var includePreconditions by remember { mutableStateOf(prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_PRECONDITIONS, true)) }
    var customPreconditionSelection by remember { mutableStateOf(prefs.getBoolean(CloudBackupPrefs.KEY_PRECONDITION_SELECTION_CUSTOM, false)) }
    var selectedPreconditionIds by remember {
        mutableStateOf(prefs.getStringSet(CloudBackupPrefs.KEY_SELECTED_PRECONDITION_IDS, emptySet()).orEmpty().toSet())
    }

    var includeCredentials by remember { mutableStateOf(prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_CREDENTIALS, true)) }
    var customCredentialSelection by remember { mutableStateOf(prefs.getBoolean(CloudBackupPrefs.KEY_CREDENTIAL_SELECTION_CUSTOM, false)) }
    var selectedBackupCredentialIds by remember {
        mutableStateOf(prefs.getStringSet(CloudBackupPrefs.KEY_SELECTED_CREDENTIAL_IDS, emptySet()).orEmpty().toSet())
    }

    var includeMiniApps by remember { mutableStateOf(prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_MINI_APPS, true)) }
    var customMiniAppSelection by remember { mutableStateOf(prefs.getBoolean(CloudBackupPrefs.KEY_MINI_APP_SELECTION_CUSTOM, false)) }
    var selectedMiniAppIds by remember {
        mutableStateOf(prefs.getStringSet(CloudBackupPrefs.KEY_SELECTED_MINI_APP_IDS, emptySet()).orEmpty().toSet())
    }

    var autoIncludeDependencies by remember { mutableStateOf(prefs.getBoolean(CloudBackupPrefs.KEY_AUTO_INCLUDE_DEPS, true)) }

    var includeChats by remember { mutableStateOf(prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_CHATS, true)) }
    var includeMedia by remember { mutableStateOf(prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_MEDIA, false)) }
    var includePhotos by remember { mutableStateOf(prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_PHOTOS, true)) }
    var includeVideos by remember { mutableStateOf(prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_VIDEOS, false)) }
    var includeAudio by remember { mutableStateOf(prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_AUDIO, true)) }
    var includeDocs by remember { mutableStateOf(prefs.getBoolean(CloudBackupPrefs.KEY_INCLUDE_DOCS, true)) }

    var wifiOnly by remember { mutableStateOf(prefs.getBoolean(CloudBackupPrefs.KEY_WIFI_ONLY, true)) }
    var scheduleFreq by remember {
        mutableStateOf(
            runCatching {
                CloudBackupFrequency.valueOf(
                    prefs.getString(CloudBackupPrefs.KEY_SCHEDULE_FREQ, CloudBackupFrequency.OFF.name).orEmpty(),
                )
            }.getOrDefault(CloudBackupFrequency.OFF),
        )
    }

    var lastBackupMs by remember { mutableLongStateOf(prefs.getLong(CloudBackupPrefs.KEY_LAST_BACKUP_MS, 0L)) }
    var lastChatBytes by remember { mutableLongStateOf(prefs.getLong(CloudBackupPrefs.KEY_LAST_CHAT_BYTES, 0L)) }
    var lastMediaBytes by remember { mutableLongStateOf(prefs.getLong(CloudBackupPrefs.KEY_LAST_MEDIA_BYTES, 0L)) }
    var lastMessageCount by remember { mutableStateOf(prefs.getInt(CloudBackupPrefs.KEY_LAST_MESSAGE_COUNT, 0)) }
    var lastMediaCount by remember { mutableStateOf(prefs.getInt(CloudBackupPrefs.KEY_LAST_MEDIA_COUNT, 0)) }
    var lastBackupTrigger by remember { mutableStateOf(prefs.getString(CloudBackupPrefs.KEY_LAST_BACKUP_TRIGGER, "").orEmpty()) }
    var lastLocalExportMs by remember { mutableLongStateOf(prefs.getLong(CloudBackupPrefs.KEY_LAST_LOCAL_EXPORT_MS, 0L)) }
    var lastLocalExportSizeBytes by remember { mutableLongStateOf(prefs.getLong(CloudBackupPrefs.KEY_LAST_LOCAL_EXPORT_SIZE_BYTES, 0L)) }
    var lastLocalExportMessages by remember { mutableStateOf(prefs.getInt(CloudBackupPrefs.KEY_LAST_LOCAL_EXPORT_MESSAGES, 0)) }
    var lastLocalExportMedia by remember { mutableStateOf(prefs.getInt(CloudBackupPrefs.KEY_LAST_LOCAL_EXPORT_MEDIA, 0)) }
    var usedQuotaBytes by remember { mutableLongStateOf(0L) }
    var totalQuotaBytes by remember { mutableLongStateOf(0L) }
    var statusMessage by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }
    var showLocalExportPicker by remember { mutableStateOf(false) }
    var pendingLocalExportOptions by remember { mutableStateOf<ExportOptions?>(null) }
    var pendingLocalManifest by remember { mutableStateOf<BackupArchiveManifest?>(null) }
    var showRemoteHistoryDialog by remember { mutableStateOf(false) }
    var pendingRemoteSnapshot by remember { mutableStateOf<CloudSnapshotRecord?>(null) }
    var pendingRemoteManifest by remember { mutableStateOf<CloudSnapshotManifest?>(null) }

    val manualWorkInfos by
        WorkManager
            .getInstance(context)
            .getWorkInfosForUniqueWorkFlow(CloudBackupScheduler.ONE_TIME_WORK_NAME)
            .collectAsState(initial = emptyList())
    val periodicWorkInfos by
        WorkManager
            .getInstance(context)
            .getWorkInfosForUniqueWorkFlow(CloudBackupScheduler.PERIODIC_WORK_NAME)
            .collectAsState(initial = emptyList())
    val latestPeriodicWork = periodicWorkInfos.firstOrNull()
    val latestWork = manualWorkInfos.firstOrNull()
    val isBackupRunning = isWorkActive(latestWork)

    LaunchedEffect(latestWork?.state, latestPeriodicWork?.state) {
        if (latestWork?.state == WorkInfo.State.SUCCEEDED || latestPeriodicWork?.state == WorkInfo.State.ENQUEUED) {
            lastBackupMs = prefs.getLong(CloudBackupPrefs.KEY_LAST_BACKUP_MS, lastBackupMs)
            lastChatBytes = prefs.getLong(CloudBackupPrefs.KEY_LAST_CHAT_BYTES, lastChatBytes)
            lastMediaBytes = prefs.getLong(CloudBackupPrefs.KEY_LAST_MEDIA_BYTES, lastMediaBytes)
            lastMessageCount = prefs.getInt(CloudBackupPrefs.KEY_LAST_MESSAGE_COUNT, lastMessageCount)
            lastMediaCount = prefs.getInt(CloudBackupPrefs.KEY_LAST_MEDIA_COUNT, lastMediaCount)
            lastBackupTrigger = prefs.getString(CloudBackupPrefs.KEY_LAST_BACKUP_TRIGGER, lastBackupTrigger).orEmpty()
        }
    }

    val (autoIncludedPrecCount, autoIncludedCredCount) =
        rememberAutoIncludedCounts(
            includeWorkflows = includeWorkflows,
            customWorkflowSelection = customWorkflowSelection,
            selectedWorkflowIds = selectedWorkflowIds,
            includePreconditions = includePreconditions,
            customPreconditionSelection = customPreconditionSelection,
            selectedPreconditionIds = selectedPreconditionIds,
            autoIncludeDependencies = autoIncludeDependencies,
            allWorkflows = allWorkflows,
            allPreconditions = allPreconditions,
        )

    fun buildExportOptions(): ExportOptions =
        ExportOptions(
            includeWorkflows = includeWorkflows,
            includeCredentials = includeCredentials,
            includePreconditions = includePreconditions,
            includeMiniApps = includeMiniApps,
            selectedWorkflowIds = if (customWorkflowSelection) selectedWorkflowIds else null,
            selectedCredentialIds = if (customCredentialSelection) selectedBackupCredentialIds else null,
            selectedPreconditionIds = if (customPreconditionSelection) selectedPreconditionIds else null,
            selectedMiniAppIds = if (customMiniAppSelection) selectedMiniAppIds else null,
            autoIncludeDependencies = autoIncludeDependencies,
            includeChats = includeChats,
            includeMedia = includeMedia,
            mediaFilter = MediaBackupFilter(includePhotos, includeVideos, includeAudio, includeDocs),
            encryptSecrets = false,
            password = null,
        )

    fun persistOptions(reschedulePeriodic: Boolean = false) {
        persistBackupOptions(
            context = context,
            prefs = prefs,
            selectedCredential = selectedCredential,
            selectedCredentialId = selectedCredentialId,
            selection =
                BackupSelectionState(
                    includeWorkflows = includeWorkflows,
                    customWorkflowSelection = customWorkflowSelection,
                    selectedWorkflowIds = selectedWorkflowIds,
                    includePreconditions = includePreconditions,
                    customPreconditionSelection = customPreconditionSelection,
                    selectedPreconditionIds = selectedPreconditionIds,
                    includeCredentials = includeCredentials,
                    customCredentialSelection = customCredentialSelection,
                    selectedCredentialIds = selectedBackupCredentialIds,
                    autoIncludeDependencies = autoIncludeDependencies,
                    includeChats = includeChats,
                    includeMedia = includeMedia,
                    includePhotos = includePhotos,
                    includeVideos = includeVideos,
                    includeAudio = includeAudio,
                    includeDocs = includeDocs,
                    includeMiniApps = includeMiniApps,
                    customMiniAppSelection = customMiniAppSelection,
                    selectedMiniAppIds = selectedMiniAppIds,
                ),
            wifiOnly = wifiOnly,
            scheduleFreq = scheduleFreq,
            isConnected = isConnected,
            reschedulePeriodic = reschedulePeriodic,
        )
    }

    fun requireBiometricIfEnabled(
        title: String,
        subtitle: String,
        onUnlocked: () -> Unit,
    ) {
        if (!backupService.isBiometricLockEnabled()) {
            onUnlocked()
            return
        }
        BiometricAuthHelper.requestBiometricUnlock(
            context = context,
            title = title,
            subtitle = subtitle,
            onSuccess = onUnlocked,
            onError = { statusMessage = it },
        )
    }

    val exportArchiveLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
            if (uri == null) {
                pendingLocalExportOptions = null
                return@rememberLauncherForActivityResult
            }
            val exportOpts = pendingLocalExportOptions ?: buildExportOptions()
            pendingLocalExportOptions = null
            scope.launch {
                isBusy = true
                statusMessage = "Exporting local .zophopbackup archive..."
                runCatching { exportArchiveToUri(context, prefs, backupService, exportOpts, uri) }
                    .onSuccess { exported ->
                        lastLocalExportMs = exported.exportedAtMs
                        lastLocalExportSizeBytes = exported.sizeBytes
                        lastLocalExportMessages = exported.messagesCount
                        lastLocalExportMedia = exported.mediaCount
                        statusMessage = "Exported ${exported.messagesCount} messages, ${exported.mediaCount} media files"
                    }
                    .onFailure { e -> statusMessage = "Local export failed: ${e.message}" }
                isBusy = false
            }
        }

    val importArchiveLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                isBusy = true
                statusMessage = "Inspecting .zophopbackup archive..."
                runCatching { stageArchiveFromUri(context, backupService, uri) }
                    .onSuccess { (tmp, manifest) ->
                        pendingLocalImportFile?.delete()
                        pendingLocalImportFile = tmp
                        pendingLocalManifest = manifest
                        statusMessage = ""
                    }
                    .onFailure { e -> statusMessage = "Could not read archive: ${e.message}" }
                isBusy = false
            }
        }

    LaunchedEffect(isConnected, activeServerUrl, activeCredToken) {
        if (isConnected && activeServerUrl.isNotBlank()) {
            fetchCloudUsage(client, activeServerUrl, resolveActiveAuthToken())?.let { usage ->
                usedQuotaBytes = usage.usedBytes
                totalQuotaBytes = usage.quotaBytes
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Scaffold(
            topBar = {
                CloudBackupTopBar(
                    isConnected = isConnected,
                    activeServerUrl = activeServerUrl,
                    handle = handle,
                    onDismiss = onDismiss,
                )
            },
        ) { innerPadding ->
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BackupStatusCard(
                    context = context,
                    latestWork = latestWork,
                    isBackupRunning = isBackupRunning,
                    wifiOnly = wifiOnly,
                    lastBackupMs = lastBackupMs,
                    lastChatBytes = lastChatBytes,
                    lastMediaBytes = lastMediaBytes,
                    lastMessageCount = lastMessageCount,
                    lastMediaCount = lastMediaCount,
                    lastBackupTrigger = lastBackupTrigger,
                    lastLocalExportMs = lastLocalExportMs,
                    lastLocalExportSizeBytes = lastLocalExportSizeBytes,
                    lastLocalExportMessages = lastLocalExportMessages,
                    lastLocalExportMedia = lastLocalExportMedia,
                    statusMessage = statusMessage,
                    onRetryBackup = {
                        persistOptions()
                        CloudBackupScheduler.triggerManualBackup(context, wifiOnly)
                    },
                )

                ServerCredentialCard(
                    context = context,
                    serverCreds = serverCreds,
                    selectedCredential = selectedCredential,
                    activeServerUrl = activeServerUrl,
                    isConnected = isConnected,
                    usedQuotaBytes = usedQuotaBytes,
                    totalQuotaBytes = totalQuotaBytes,
                    onOpenCredentials = onOpenCredentials,
                    onDismiss = onDismiss,
                    onSelectCredential = { cred ->
                        selectedCredentialId = cred.id
                        persistOptions()
                        statusMessage = "Selected Vault credential: ${cred.name}"
                    },
                    onOpenDashboard = {
                        val dashUrl = "${activeServerUrl.trimEnd('/')}/account"
                        runCatching { uriHandler.openUri(dashUrl) }
                            .onFailure { statusMessage = "Could not open browser: ${it.message}" }
                    },
                    onSignOut = {
                        prefs.edit()
                            .remove(CloudBackupPrefs.KEY_SESSION_TOKEN_ENC)
                            .remove(CloudBackupPrefs.KEY_CACHED_BRK_ENC)
                            .apply()
                        CloudBackupScheduler.cancelPeriodic(context)
                        isConnected = false
                        statusMessage = "Signed out of cloud backup session"
                    },
                )

                // 2. What to Back Up (Granular Item Selection)
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("What to Back Up", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }

                        BackupItemsSelectionSection(
                            allWorkflows = allWorkflows,
                            allPreconditions = allPreconditions,
                            allVaultCredentials = allVaultCredentials,
                            allMiniApps = allMiniApps,
                            includeWorkflows = includeWorkflows,
                            customWorkflowSelection = customWorkflowSelection,
                            selectedWorkflowIds = selectedWorkflowIds,
                            includePreconditions = includePreconditions,
                            customPreconditionSelection = customPreconditionSelection,
                            selectedPreconditionIds = selectedPreconditionIds,
                            includeCredentials = includeCredentials,
                            customCredentialSelection = customCredentialSelection,
                            selectedCredentialIds = selectedBackupCredentialIds,
                            autoIncludeDependencies = autoIncludeDependencies,
                            autoIncludedPrecCount = autoIncludedPrecCount,
                            autoIncludedCredCount = autoIncludedCredCount,
                            includeChats = includeChats,
                            chatsSubtitle = "Incremental encrypted deltas",
                            includeMedia = includeMedia,
                            mediaSubtitle = "Deduplicated files (photos, videos, audio, docs)",
                            includePhotos = includePhotos,
                            includeVideos = includeVideos,
                            includeAudio = includeAudio,
                            includeDocs = includeDocs,
                            includeMiniApps = includeMiniApps,
                            customMiniAppSelection = customMiniAppSelection,
                            selectedMiniAppIds = selectedMiniAppIds,
                            onUpdate = { updated ->
                                includeWorkflows = updated.includeWorkflows
                                customWorkflowSelection = updated.customWorkflowSelection
                                selectedWorkflowIds = updated.selectedWorkflowIds
                                includePreconditions = updated.includePreconditions
                                customPreconditionSelection = updated.customPreconditionSelection
                                selectedPreconditionIds = updated.selectedPreconditionIds
                                includeCredentials = updated.includeCredentials
                                customCredentialSelection = updated.customCredentialSelection
                                selectedBackupCredentialIds = updated.selectedCredentialIds
                                autoIncludeDependencies = updated.autoIncludeDependencies
                                includeChats = updated.includeChats
                                includeMedia = updated.includeMedia
                                includePhotos = updated.includePhotos
                                includeVideos = updated.includeVideos
                                includeAudio = updated.includeAudio
                                includeDocs = updated.includeDocs
                                includeMiniApps = updated.includeMiniApps
                                customMiniAppSelection = updated.customMiniAppSelection
                                selectedMiniAppIds = updated.selectedMiniAppIds
                                persistOptions()
                            },
                        )
                    }
                }

                ScheduleAndSyncCard(
                    context = context,
                    wifiOnly = wifiOnly,
                    scheduleFreq = scheduleFreq,
                    isConnected = isConnected,
                    isBusy = isBusy,
                    isBackupRunning = isBackupRunning,
                    activeServerUrl = activeServerUrl,
                    latestPeriodicWork = latestPeriodicWork,
                    lastBackupMs = lastBackupMs,
                    lastChatBytes = lastChatBytes,
                    lastMediaBytes = lastMediaBytes,
                    onToggleWifiOnly = {
                        wifiOnly = it
                        persistOptions(reschedulePeriodic = true)
                    },
                    onSelectFrequency = { freq ->
                        scheduleFreq = freq
                        persistOptions(reschedulePeriodic = true)
                    },
                    onBackupNow = {
                        persistOptions()
                        CloudBackupScheduler.triggerManualBackup(context, wifiOnly)
                        statusMessage = ""
                    },
                    onRestoreLatest = {
                        showRemoteHistoryDialog = true
                    },
                )

                LocalArchiveCard(
                    isBusy = isBusy,
                    onExport = {
                        requireBiometricIfEnabled(
                            title = "Unlock Local Export",
                            subtitle = "Authenticate to export a local backup archive",
                            onUnlocked = { showLocalExportPicker = true },
                        )
                    },
                    onImport = {
                        requireBiometricIfEnabled(
                            title = "Unlock Local Import",
                            subtitle = "Authenticate to import a local backup archive",
                            onUnlocked = { importArchiveLauncher.launch(arrayOf("*/*")) },
                        )
                    },
                )

                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }

    if (showLocalExportPicker) {
        LocalArchiveExportDialog(
            allWorkflows = allWorkflows,
            allPreconditions = allPreconditions,
            allVaultCredentials = allVaultCredentials,
            allMiniApps = allMiniApps,
            initialPassphrase = "",
            onDismiss = { showLocalExportPicker = false },
            onConfirmExport = { options ->
                pendingLocalExportOptions = options
                showLocalExportPicker = false
                exportArchiveLauncher.launch("zophop-backup.zophopbackup")
            },
        )
    }

    CloudBackupRestoreDialogsHost(
        context = context,
        prefs = prefs,
        client = client,
        backupBridge = backupBridge,
        backupService = backupService,
        activeServerUrl = activeServerUrl,
        resolveAuthToken = ::resolveActiveAuthToken,
        pendingLocalManifest = pendingLocalManifest,
        pendingLocalImportFile = pendingLocalImportFile,
        showRemoteHistoryDialog = showRemoteHistoryDialog,
        pendingRemoteSnapshot = pendingRemoteSnapshot,
        pendingRemoteManifest = pendingRemoteManifest,
        onClearLocalImport = {
            pendingLocalImportFile = null
            pendingLocalManifest = null
        },
        onDismissRemoteHistory = { showRemoteHistoryDialog = false },
        onSnapshotSelected = { snap, manifest ->
            showRemoteHistoryDialog = false
            pendingRemoteManifest = manifest
            pendingRemoteSnapshot = snap
            statusMessage = ""
        },
        onClearRemoteRestore = {
            pendingRemoteSnapshot = null
            pendingRemoteManifest = null
        },
        onBusyChange = { isBusy = it },
        onStatusMessage = { statusMessage = it },
    )
}

@Composable
private fun CloudBackupRestoreDialogsHost(
    context: Context,
    prefs: android.content.SharedPreferences,
    client: CloudBackupClient,
    backupBridge: BackupBridge,
    backupService: BackupService,
    activeServerUrl: String,
    resolveAuthToken: () -> String,
    pendingLocalManifest: BackupArchiveManifest?,
    pendingLocalImportFile: File?,
    showRemoteHistoryDialog: Boolean,
    pendingRemoteSnapshot: CloudSnapshotRecord?,
    pendingRemoteManifest: CloudSnapshotManifest?,
    onClearLocalImport: () -> Unit,
    onDismissRemoteHistory: () -> Unit,
    onSnapshotSelected: (CloudSnapshotRecord, CloudSnapshotManifest) -> Unit,
    onClearRemoteRestore: () -> Unit,
    onBusyChange: (Boolean) -> Unit,
    onStatusMessage: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()

    if (pendingLocalManifest != null && pendingLocalImportFile != null) {
        LocalRestoreDialogHost(
            localManifest = pendingLocalManifest,
            onDismiss = {
                pendingLocalImportFile.delete()
                onClearLocalImport()
            },
            onConfirmRestore = { rw, rp, rc, rch, rm, rma, selectedIds, strategy, pass ->
                onClearLocalImport()
                scope.launch {
                    onBusyChange(true)
                    onStatusMessage("Restoring local .zophopbackup archive...")
                    runCatching {
                        backupService.importArchive(
                            archiveFile = pendingLocalImportFile,
                            passphrase = pass.takeIf { it.isNotBlank() },
                            strategy = strategy,
                            restoreConfig = rw || rp || rc,
                            restoreChats = rch,
                            restoreMedia = rm,
                            restoreWorkflows = rw,
                            restorePreconditions = rp,
                            restoreCredentials = rc,
                            restoreMiniApps = rma,
                            selectedMiniAppIds = selectedIds,
                        )
                    }.onSuccess { result ->
                        onStatusMessage(formatRestoreResultMessage(result))
                    }.onFailure { e ->
                        onStatusMessage("Local restore failed: ${e.message}")
                    }
                    pendingLocalImportFile.delete()
                    onBusyChange(false)
                }
            },
        )
    }

    if (showRemoteHistoryDialog) {
        RemoteSnapshotHistoryDialog(
            context = context,
            loadPage = { page, pageSize ->
                withContext(Dispatchers.IO) {
                    client.listSnapshotsPage(
                        serverUrl = activeServerUrl,
                        sessionToken = resolveAuthToken(),
                        page = page,
                        pageSize = pageSize,
                    )
                }
            },
            onSelectSnapshot = { snap ->
                val manifest =
                    fetchRemoteManifestForSnapshot(
                        context = context,
                        prefs = prefs,
                        client = client,
                        serverUrl = activeServerUrl,
                        sessionToken = resolveAuthToken(),
                        snapshot = snap,
                    )
                onSnapshotSelected(snap, manifest)
            },
            onDismiss = onDismissRemoteHistory,
        )
    }

    pendingRemoteSnapshot?.let { snap ->
        RemoteRestoreDialogHost(
            snap = snap,
            remoteMan = pendingRemoteManifest,
            onDismiss = onClearRemoteRestore,
            onConfirmRestore = { rw, rp, rc, rch, rm, rma, selectedIds, strategy ->
                onClearRemoteRestore()
                scope.launch {
                    onBusyChange(true)
                    onStatusMessage("Restoring cloud snapshot...")
                    runCatching {
                        restoreRemoteCloudSnapshot(
                            context = context,
                            prefs = prefs,
                            client = client,
                            backupBridge = backupBridge,
                            serverUrl = activeServerUrl,
                            sessionToken = resolveAuthToken(),
                            snapshot = snap,
                            restoreWorkflows = rw,
                            restorePreconditions = rp,
                            restoreCredentials = rc,
                            restoreChats = rch,
                            restoreMedia = rm,
                            restoreMiniApps = rma,
                            selectedMiniAppIds = selectedIds,
                            strategy = strategy,
                        )
                    }.onSuccess { res ->
                        onStatusMessage(formatRestoreResultMessage(res))
                    }.onFailure { e ->
                        onStatusMessage("Restore failed: ${e.message}")
                    }
                    onBusyChange(false)
                }
            },
        )
    }
}
