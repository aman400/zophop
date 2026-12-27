package dev.zophop.ui

import android.content.Context
import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.work.WorkInfo
import androidx.work.WorkManager
import dev.zophop.core.ui.components.BiometricAuthHelper
import dev.zophop.data.DatabaseEncryption
import dev.zophop.data.PreconditionEntity
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.Workflow
import dev.zophop.feature.backup.BackupArchiveManifest
import dev.zophop.feature.backup.BackupBridge
import dev.zophop.feature.backup.BackupDependencyResolver
import dev.zophop.feature.backup.BackupService
import dev.zophop.feature.backup.CloudBackupClient
import dev.zophop.feature.backup.CloudBackupSyncEngine
import dev.zophop.feature.backup.CloudSnapshotManifest
import dev.zophop.feature.backup.CloudSnapshotPage
import dev.zophop.feature.backup.CloudSnapshotRecord
import dev.zophop.feature.backup.ExportOptions
import dev.zophop.feature.backup.ImportConflictStrategy
import dev.zophop.feature.backup.MediaBackupFilter
import dev.zophop.ui.credentials.resolveBackupServerToken
import dev.zophop.ui.credentials.resolveBackupServerUrl
import dev.zophop.worker.backup.CloudBackupFrequency
import dev.zophop.worker.backup.CloudBackupPrefs
import dev.zophop.worker.backup.CloudBackupScheduler
import dev.zophop.worker.backup.CloudBackupWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CloudBackupDialog(
    backupBridge: BackupBridge,
    backupService: BackupService,
    availableCredentials: List<Credential> = emptyList(),
    @Suppress("UNUSED_PARAMETER") defaultRelayUrl: String = "",
    @Suppress("UNUSED_PARAMETER") defaultRelayToken: String = "",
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

    LaunchedEffect(backupService) {
        allWorkflows = backupService.getAvailableWorkflows()
        allPreconditions = backupService.getAvailablePreconditions()
        allVaultCredentials = backupService.getAvailableCredentials()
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
    var pendingLocalImportFile by remember { mutableStateOf<File?>(null) }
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
            selectedWorkflowIds = if (customWorkflowSelection) selectedWorkflowIds else null,
            selectedCredentialIds = if (customCredentialSelection) selectedBackupCredentialIds else null,
            selectedPreconditionIds = if (customPreconditionSelection) selectedPreconditionIds else null,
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
            onConfirmRestore = { rw, rp, rc, rch, rm, strategy, pass ->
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
            onConfirmRestore = { rw, rp, rc, rch, rm, strategy ->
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

private fun formatRestoreResultMessage(res: dev.zophop.feature.backup.ImportResult): String =
    "Restored ${res.importedWorkflowsCount} workflows, ${res.importedCredentialsCount} credentials, " +
        "${res.importedPreconditionsCount} preconditions, ${res.importedMessagesCount} messages, ${res.importedMediaCount} media"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CloudBackupTopBar(
    isConnected: Boolean,
    activeServerUrl: String,
    handle: String,
    onDismiss: () -> Unit,
) {
    TopAppBar(
        title = {
            Column {
                Text("Cloud & Chat Backup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    text =
                        if (isConnected && activeServerUrl.isNotBlank()) {
                            "Ready • ${handle.ifBlank { "Vault credential" }}"
                        } else {
                            "Encrypted ZopHop Server + S3"
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        navigationIcon = {
            IconButton(onClick = onDismiss) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
        },
    )
}

private fun resolveActiveServerUrl(
    selectedCredential: Credential?,
    prefs: android.content.SharedPreferences,
): String =
    selectedCredential?.let(::resolveBackupServerUrl)
        ?: prefs.getString(CloudBackupPrefs.KEY_SERVER_URL, "").orEmpty().trim()

private fun filterServerCredentials(availableCredentials: List<Credential>): List<Credential> =
    availableCredentials.filter {
        it.type.equals(CredentialType.BLOB_AUTH, ignoreCase = true) &&
            resolveBackupServerUrl(it).isNotBlank()
    }

private fun resolveInitialCredentialId(
    prefs: android.content.SharedPreferences,
    serverCreds: List<Credential>,
): String =
    prefs.getString(CloudBackupPrefs.KEY_SELECTED_CREDENTIAL_ID, "").orEmpty().ifBlank {
        serverCreds.firstOrNull()?.id.orEmpty()
    }

private fun isWorkActive(latestWork: WorkInfo?): Boolean =
    latestWork?.state in setOf(WorkInfo.State.RUNNING, WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED)

private fun hasActiveCloudSession(prefs: android.content.SharedPreferences): Boolean =
    prefs.getString(CloudBackupPrefs.KEY_SESSION_TOKEN_ENC, "").orEmpty().isNotBlank() &&
        prefs.getString(CloudBackupPrefs.KEY_CACHED_BRK_ENC, "").orEmpty().isNotBlank()

private fun resolveCloudAuthToken(
    prefs: android.content.SharedPreferences,
    activeCredToken: String,
): String {
    if (activeCredToken.isNotBlank()) return activeCredToken
    val encToken = prefs.getString(CloudBackupPrefs.KEY_SESSION_TOKEN_ENC, "").orEmpty()
    return if (encToken.isNotBlank()) DatabaseEncryption.decrypt(encToken) else ""
}

private suspend fun fetchCloudUsage(
    client: CloudBackupClient,
    serverUrl: String,
    token: String,
) = if (token.isNotBlank()) {
    runCatching { withContext(Dispatchers.IO) { client.getUsage(serverUrl, token) } }.getOrNull()
} else {
    null
}

@Composable
private fun BackupStatusCard(
    context: Context,
    latestWork: WorkInfo?,
    isBackupRunning: Boolean,
    wifiOnly: Boolean,
    lastBackupMs: Long,
    lastChatBytes: Long,
    lastMediaBytes: Long,
    lastMessageCount: Int,
    lastMediaCount: Int,
    lastBackupTrigger: String,
    lastLocalExportMs: Long,
    lastLocalExportSizeBytes: Long,
    lastLocalExportMessages: Int,
    lastLocalExportMedia: Int,
    statusMessage: String,
    onRetryBackup: () -> Unit,
) {
    val workState = latestWork?.state
    val isFailed = workState == WorkInfo.State.FAILED
    val isCancelled = workState == WorkInfo.State.CANCELLED
    val isSucceeded = workState == WorkInfo.State.SUCCEEDED
    val cardContainerColor =
        when {
            isBackupRunning -> MaterialTheme.colorScheme.primaryContainer
            isFailed -> MaterialTheme.colorScheme.errorContainer
            isCancelled -> MaterialTheme.colorScheme.surfaceVariant
            else -> MaterialTheme.colorScheme.surface
        }
    val cardContentColor =
        when {
            isBackupRunning -> MaterialTheme.colorScheme.onPrimaryContainer
            isFailed -> MaterialTheme.colorScheme.onErrorContainer
            isCancelled -> MaterialTheme.colorScheme.onSurfaceVariant
            else -> MaterialTheme.colorScheme.onSurface
        }
    val cardSecondaryColor =
        when {
            isBackupRunning -> MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
            isFailed -> MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f)
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    val cardTitle =
        when {
            isBackupRunning ->
                latestWork?.progress?.getString(CloudBackupWorker.KEY_PROGRESS_STAGE)
                    ?: if (workState == WorkInfo.State.ENQUEUED) {
                        if (wifiOnly) "Waiting for Wi-Fi / starting..." else "Starting cloud backup..."
                    } else {
                        "Backing up..."
                    }
            isFailed -> "Backup Failed"
            isCancelled -> "Backup Cancelled"
            isSucceeded -> "Last Backup • Complete"
            else -> "Last Backup"
        }

    Surface(
        color = cardContainerColor,
        contentColor = cardContentColor,
        shape = MaterialTheme.shapes.medium,
        border =
            if (!isBackupRunning && !isFailed && !isCancelled) {
                androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            } else {
                null
            },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector =
                            when {
                                isFailed -> Icons.Default.ErrorOutline
                                isBackupRunning -> Icons.Default.CloudUpload
                                else -> Icons.Default.CheckCircle
                            },
                        contentDescription = null,
                        tint =
                            when {
                                isFailed -> MaterialTheme.colorScheme.error
                                isBackupRunning || lastBackupMs > 0L || lastLocalExportMs > 0L || isSucceeded ->
                                    MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = cardTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                when {
                    isBackupRunning -> {
                        TextButton(onClick = { CloudBackupScheduler.cancelManualBackup(context) }) {
                            Text("Cancel")
                        }
                    }
                    isFailed || isCancelled -> {
                        TextButton(onClick = onRetryBackup) { Text("Retry") }
                    }
                }
            }

            if (isBackupRunning && latestWork != null) {
                val uploadedBytes = latestWork.progress.getLong(CloudBackupWorker.KEY_PROGRESS_UPLOADED_BYTES, 0L)
                val totalBytes = latestWork.progress.getLong(CloudBackupWorker.KEY_PROGRESS_TOTAL_BYTES, 0L)
                val percent = latestWork.progress.getInt(CloudBackupWorker.KEY_PROGRESS_PERCENT, 0)
                if (totalBytes > 0L) {
                    Text(
                        text =
                            String.format(
                                Locale.US,
                                "%.2f MB / %.2f MB • %d%%",
                                uploadedBytes / (1024.0 * 1024.0),
                                totalBytes / (1024.0 * 1024.0),
                                percent,
                            ),
                        style = MaterialTheme.typography.bodySmall,
                        color = cardSecondaryColor,
                    )
                    LinearProgressIndicator(
                        progress = { (percent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            } else if (isFailed) {
                val err = latestWork?.outputData?.getString(CloudBackupWorker.KEY_ERROR) ?: "Backup failed"
                Text(text = err, style = MaterialTheme.typography.bodySmall, color = cardContentColor)
            }

            BackupStatusSummaryDetails(
                context = context,
                latestWork = latestWork,
                isSucceeded = isSucceeded,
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
                isBackupRunning = isBackupRunning,
                cardContentColor = cardContentColor,
                cardSecondaryColor = cardSecondaryColor,
            )
        }
    }
}

@Composable
private fun BackupStatusSummaryDetails(
    context: Context,
    latestWork: WorkInfo?,
    isSucceeded: Boolean,
    lastBackupMs: Long,
    lastChatBytes: Long,
    lastMediaBytes: Long,
    lastMessageCount: Int,
    lastMediaCount: Int,
    lastBackupTrigger: String,
    lastLocalExportMs: Long,
    lastLocalExportSizeBytes: Long,
    lastLocalExportMessages: Int,
    lastLocalExportMedia: Int,
    statusMessage: String,
    isBackupRunning: Boolean,
    cardContentColor: androidx.compose.ui.graphics.Color,
    cardSecondaryColor: androidx.compose.ui.graphics.Color,
) {
    if (lastBackupMs > 0L) {
        val rel = DateUtils.getRelativeTimeSpanString(lastBackupMs)
        val totalBytes = lastChatBytes + lastMediaBytes
        val triggerSuffix = if (lastBackupTrigger.isNotBlank()) " • $lastBackupTrigger" else ""
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Cloud: $rel$triggerSuffix",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = cardContentColor,
            )
            val countsSuffix =
                if (lastMessageCount > 0 || lastMediaCount > 0) " • $lastMessageCount messages, $lastMediaCount media" else ""
            Text(
                text =
                    "${Formatter.formatShortFileSize(context, totalBytes)} uploaded " +
                        "(${Formatter.formatShortFileSize(context, lastChatBytes)} chats, ${Formatter.formatShortFileSize(context, lastMediaBytes)} media)$countsSuffix",
                style = MaterialTheme.typography.bodySmall,
                color = cardSecondaryColor,
            )
        }
    } else if (isSucceeded && latestWork != null) {
        val uploaded = latestWork.outputData.getLong("uploaded_bytes", 0L)
        val msgs = latestWork.outputData.getInt("messages", 0)
        val media = latestWork.outputData.getInt("media", 0)
        val countsSuffix = if (msgs > 0 || media > 0) " • $msgs messages, $media media" else ""
        Text(
            text = "Cloud: ${Formatter.formatShortFileSize(context, uploaded)} uploaded$countsSuffix",
            style = MaterialTheme.typography.bodySmall,
            color = cardSecondaryColor,
        )
    } else {
        Text(
            text = "Cloud: No backup completed yet",
            style = MaterialTheme.typography.bodySmall,
            color = cardSecondaryColor,
        )
    }

    if (lastLocalExportMs > 0L) {
        HorizontalDivider(color = cardSecondaryColor.copy(alpha = 0.25f))
        val relLocal = DateUtils.getRelativeTimeSpanString(lastLocalExportMs)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "Local export: $relLocal",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = cardContentColor,
            )
            Text(
                text = "${Formatter.formatShortFileSize(context, lastLocalExportSizeBytes)} • $lastLocalExportMessages messages, $lastLocalExportMedia media",
                style = MaterialTheme.typography.bodySmall,
                color = cardSecondaryColor,
            )
        }
    }

    if (statusMessage.isNotBlank() && !isBackupRunning) {
        HorizontalDivider(color = cardSecondaryColor.copy(alpha = 0.25f))
        Text(
            text = statusMessage,
            style = MaterialTheme.typography.bodySmall,
            color = cardSecondaryColor,
        )
    }
}

@Composable
private fun ServerCredentialCard(
    context: Context,
    serverCreds: List<Credential>,
    selectedCredential: Credential?,
    activeServerUrl: String,
    isConnected: Boolean,
    usedQuotaBytes: Long,
    totalQuotaBytes: Long,
    onOpenCredentials: (() -> Unit)?,
    onDismiss: () -> Unit,
    onSelectCredential: (Credential) -> Unit,
    onOpenDashboard: () -> Unit,
    onSignOut: () -> Unit,
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("ZopHop Server Credential", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                if (isConnected) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                        Text("Unlocked", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            Text(
                text = "User Tokens are configured in Vault credentials. Pick a ZopHop Server credential below to back up and restore.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (serverCreds.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No ZopHop Server credential found in Vault yet.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp),
                    )
                }
                if (onOpenCredentials != null) {
                    Button(
                        onClick = {
                            onDismiss()
                            onOpenCredentials()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Set Up Credential in Vault")
                    }
                }
            } else {
                var showCredMenu by remember { mutableStateOf(false) }
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { showCredMenu = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = selectedCredential?.let { "${it.name} (${resolveBackupServerUrl(it)})" } ?: "Select Credential",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                    }
                    DropdownMenu(
                        expanded = showCredMenu,
                        onDismissRequest = { showCredMenu = false },
                    ) {
                        serverCreds.forEach { cred ->
                            DropdownMenuItem(
                                text = { Text("${cred.name} — ${resolveBackupServerUrl(cred)}") },
                                onClick = {
                                    showCredMenu = false
                                    onSelectCredential(cred)
                                },
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        enabled = activeServerUrl.isNotBlank(),
                        onClick = onOpenDashboard,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Dashboard", maxLines = 1)
                    }
                    if (isConnected) {
                        TextButton(onClick = onSignOut) { Text("Sign Out") }
                    }
                }
            }

            if (totalQuotaBytes > 0L) {
                val progress = (usedQuotaBytes.toFloat() / totalQuotaBytes.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                Text(
                    text = "Quota: ${Formatter.formatShortFileSize(context, usedQuotaBytes)} / ${Formatter.formatShortFileSize(context, totalQuotaBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ScheduleAndSyncCard(
    context: Context,
    wifiOnly: Boolean,
    scheduleFreq: CloudBackupFrequency,
    isConnected: Boolean,
    isBusy: Boolean,
    isBackupRunning: Boolean,
    activeServerUrl: String,
    latestPeriodicWork: WorkInfo?,
    lastBackupMs: Long,
    lastChatBytes: Long,
    lastMediaBytes: Long,
    onToggleWifiOnly: (Boolean) -> Unit,
    onSelectFrequency: (CloudBackupFrequency) -> Unit,
    onBackupNow: () -> Unit,
    onRestoreLatest: () -> Unit,
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.CloudUpload, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Schedule & Cloud Sync", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Back up over Wi-Fi only", style = MaterialTheme.typography.bodySmall)
                Switch(checked = wifiOnly, onCheckedChange = onToggleWifiOnly)
            }

            Text("Automatic Schedule", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CloudBackupFrequency.entries.forEach { freq ->
                    FilterChip(
                        selected = scheduleFreq == freq,
                        onClick = { onSelectFrequency(freq) },
                        label = { Text(freq.name.lowercase().replaceFirstChar { it.uppercase() }) },
                    )
                }
            }

            if (scheduleFreq != CloudBackupFrequency.OFF) {
                val nextRunMs = latestPeriodicWork?.nextScheduleTimeMillis ?: Long.MAX_VALUE
                val periodicSummary =
                    when {
                        !isConnected -> "Paused until ZopHop Server credential is unlocked."
                        latestPeriodicWork == null -> "Not yet scheduled — tap a schedule option above."
                        latestPeriodicWork.state == WorkInfo.State.RUNNING -> "Automatic backup running now..."
                        latestPeriodicWork.state == WorkInfo.State.FAILED -> "Last automatic backup failed. Check credentials & network."
                        nextRunMs in 1 until Long.MAX_VALUE -> {
                            val rel = DateUtils.getRelativeTimeSpanString(nextRunMs)
                            "Next automatic backup: $rel (${if (wifiOnly) "Wi-Fi only" else "Any network"})"
                        }
                        else -> "Scheduled (${scheduleFreq.name.lowercase().replaceFirstChar { it.uppercase() }} • ${if (wifiOnly) "Wi-Fi only" else "Any network"})"
                    }
                Text(
                    text = periodicSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color =
                        if (latestPeriodicWork?.state == WorkInfo.State.FAILED) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                )
            }

            if (lastBackupMs > 0L) {
                val rel = DateUtils.getRelativeTimeSpanString(lastBackupMs)
                Text(
                    text = "Last cloud backup: $rel (${Formatter.formatShortFileSize(context, lastChatBytes)} chats, ${Formatter.formatShortFileSize(context, lastMediaBytes)} media)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    enabled = isConnected && !isBusy && !isBackupRunning && activeServerUrl.isNotBlank(),
                    onClick = onBackupNow,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (isBackupRunning) "Backing Up..." else "Back Up Now")
                }
                OutlinedButton(
                    enabled = isConnected && !isBusy && activeServerUrl.isNotBlank(),
                    onClick = onRestoreLatest,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Restore Backup", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            if (!isConnected) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = "Unlock your ZopHop Server credential in Vault to enable Back Up Now & Restore.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalArchiveCard(
    isBusy: Boolean,
    onExport: () -> Unit,
    onImport: () -> Unit,
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Save, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Local Archive (.zophopbackup)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    enabled = !isBusy,
                    onClick = onExport,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Export File")
                }
                OutlinedButton(
                    enabled = !isBusy,
                    onClick = onImport,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Import File")
                }
            }
        }
    }
}

@Composable
private fun LocalRestoreDialogHost(
    localManifest: BackupArchiveManifest,
    onDismiss: () -> Unit,
    onConfirmRestore: (
        restoreWorkflows: Boolean,
        restorePreconditions: Boolean,
        restoreCredentials: Boolean,
        restoreChats: Boolean,
        restoreMedia: Boolean,
        strategy: ImportConflictStrategy,
        passphrase: String,
    ) -> Unit,
) {
    val hasLegacyUnknownConfig =
        localManifest.includesConfig &&
            localManifest.isEncrypted &&
            localManifest.workflowsCount == 0 &&
            localManifest.preconditionsCount == 0 &&
            localManifest.credentialsCount == 0
    val summaryText =
        if (hasLegacyUnknownConfig) {
            "Config included (unlock to read items), ${localManifest.messagesCount} messages, ${localManifest.mediaCount} media"
        } else {
            "${localManifest.workflowsCount} workflows, ${localManifest.preconditionsCount} preconditions, " +
                "${localManifest.credentialsCount} credentials, ${localManifest.messagesCount} messages, ${localManifest.mediaCount} media"
        }
    RestoreOptionsDialog(
        title = "Restore Local Archive",
        summary = summaryText,
        requiresPassphrase = localManifest.isEncrypted,
        initialPassphrase = "",
        hasWorkflows = hasLegacyUnknownConfig || (localManifest.includesConfig && localManifest.workflowsCount > 0),
        hasPreconditions = hasLegacyUnknownConfig || (localManifest.includesConfig && localManifest.preconditionsCount > 0),
        hasCredentials = hasLegacyUnknownConfig || (localManifest.includesConfig && localManifest.credentialsCount > 0),
        hasChats = localManifest.includesChats && localManifest.messagesCount > 0,
        hasMedia = localManifest.includesMedia && localManifest.mediaCount > 0,
        workflowsCount = if (hasLegacyUnknownConfig) null else localManifest.workflowsCount.takeIf { localManifest.includesConfig },
        preconditionsCount = if (hasLegacyUnknownConfig) null else localManifest.preconditionsCount.takeIf { localManifest.includesConfig },
        credentialsCount = if (hasLegacyUnknownConfig) null else localManifest.credentialsCount.takeIf { localManifest.includesConfig },
        messagesCount = localManifest.messagesCount.takeIf { localManifest.includesChats },
        mediaCount = localManifest.mediaCount.takeIf { localManifest.includesMedia },
        onDismiss = onDismiss,
        onConfirmRestore = onConfirmRestore,
    )
}

@Composable
private fun RemoteRestoreDialogHost(
    snap: CloudSnapshotRecord,
    remoteMan: CloudSnapshotManifest?,
    onDismiss: () -> Unit,
    onConfirmRestore: (
        restoreWorkflows: Boolean,
        restorePreconditions: Boolean,
        restoreCredentials: Boolean,
        restoreChats: Boolean,
        restoreMedia: Boolean,
        strategy: ImportConflictStrategy,
    ) -> Unit,
) {
    val remoteHasLegacyConfig = isLegacyRemoteConfig(remoteMan)
    val summaryText = buildRemoteRestoreSummary(snap, remoteMan, remoteHasLegacyConfig)
    val configAvailable = remoteMan == null || remoteHasLegacyConfig
    RestoreOptionsDialog(
        title = "Restore Cloud Snapshot",
        summary = summaryText,
        requiresPassphrase = false,
        initialPassphrase = "",
        hasWorkflows = configAvailable || (remoteMan?.includesConfig == true && remoteMan.workflowsCount > 0),
        hasPreconditions = configAvailable || (remoteMan?.includesConfig == true && remoteMan.preconditionsCount > 0),
        hasCredentials = configAvailable || (remoteMan?.includesConfig == true && remoteMan.credentialsCount > 0),
        hasChats = remoteMan == null || (remoteMan.includesChats && remoteMan.messagesCount > 0),
        hasMedia = remoteMan == null || (remoteMan.includesMedia && remoteMan.mediaCount > 0),
        workflowsCount = if (remoteHasLegacyConfig) null else remoteMan?.workflowsCount?.takeIf { remoteMan.includesConfig },
        preconditionsCount = if (remoteHasLegacyConfig) null else remoteMan?.preconditionsCount?.takeIf { remoteMan.includesConfig },
        credentialsCount = if (remoteHasLegacyConfig) null else remoteMan?.credentialsCount?.takeIf { remoteMan.includesConfig },
        messagesCount = remoteMan?.messagesCount?.takeIf { remoteMan.includesChats } ?: snap.messageCount,
        mediaCount = remoteMan?.mediaCount?.takeIf { remoteMan.includesMedia } ?: snap.mediaCount,
        onDismiss = onDismiss,
        onConfirmRestore = { rw, rp, rc, rch, rm, strategy, _ ->
            onConfirmRestore(rw, rp, rc, rch, rm, strategy)
        },
    )
}

private fun isLegacyRemoteConfig(remoteMan: CloudSnapshotManifest?): Boolean =
    remoteMan != null &&
        remoteMan.includesConfig &&
        remoteMan.configObjectKey.isNotBlank() &&
        remoteMan.workflowsCount == 0 &&
        remoteMan.preconditionsCount == 0 &&
        remoteMan.credentialsCount == 0

private fun snapshotCreatedAtMs(createdAt: Long): Long =
    if (createdAt in 1L until 10_000_000_000L) createdAt * 1000L else createdAt

private fun buildRemoteRestoreSummary(
    snap: CloudSnapshotRecord,
    remoteMan: CloudSnapshotManifest?,
    remoteHasLegacyConfig: Boolean,
): String =
    when {
        remoteMan == null ->
            "Snapshot from ${DateUtils.getRelativeTimeSpanString(snapshotCreatedAtMs(snap.createdAt))} (${snap.messageCount} messages, ${snap.mediaCount} media)"
        remoteHasLegacyConfig ->
            "Config included, ${remoteMan.messagesCount} messages, ${remoteMan.mediaCount} media"
        else ->
            "${remoteMan.workflowsCount} workflows, ${remoteMan.preconditionsCount} preconditions, " +
                "${remoteMan.credentialsCount} credentials, ${remoteMan.messagesCount} messages, ${remoteMan.mediaCount} media"
    }

private data class BackupSelectionState(
    val includeWorkflows: Boolean,
    val customWorkflowSelection: Boolean,
    val selectedWorkflowIds: Set<String>,
    val includePreconditions: Boolean,
    val customPreconditionSelection: Boolean,
    val selectedPreconditionIds: Set<String>,
    val includeCredentials: Boolean,
    val customCredentialSelection: Boolean,
    val selectedCredentialIds: Set<String>,
    val autoIncludeDependencies: Boolean,
    val includeChats: Boolean,
    val includeMedia: Boolean,
    val includePhotos: Boolean,
    val includeVideos: Boolean,
    val includeAudio: Boolean,
    val includeDocs: Boolean,
) {
    fun hasAnySelection(
        totalWorkflows: Int,
        totalPreconditions: Int,
        totalCredentials: Int,
    ): Boolean {
        val wfSelected = includeWorkflows && totalWorkflows > 0 && (!customWorkflowSelection || selectedWorkflowIds.isNotEmpty())
        val precSelected = includePreconditions && totalPreconditions > 0 && (!customPreconditionSelection || selectedPreconditionIds.isNotEmpty())
        val credSelected = includeCredentials && totalCredentials > 0 && (!customCredentialSelection || selectedCredentialIds.isNotEmpty())
        val mediaSelected = includeMedia && (includePhotos || includeVideos || includeAudio || includeDocs)
        return wfSelected || precSelected || credSelected || includeChats || mediaSelected
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RestoreOptionsDialog(
    title: String,
    summary: String,
    requiresPassphrase: Boolean,
    initialPassphrase: String,
    hasWorkflows: Boolean,
    hasPreconditions: Boolean,
    hasCredentials: Boolean,
    hasChats: Boolean,
    hasMedia: Boolean,
    workflowsCount: Int? = null,
    preconditionsCount: Int? = null,
    credentialsCount: Int? = null,
    messagesCount: Int? = null,
    mediaCount: Int? = null,
    onDismiss: () -> Unit,
    onConfirmRestore: (
        restoreWorkflows: Boolean,
        restorePreconditions: Boolean,
        restoreCredentials: Boolean,
        restoreChats: Boolean,
        restoreMedia: Boolean,
        strategy: ImportConflictStrategy,
        passphrase: String,
    ) -> Unit,
) {
    var restoreWorkflows by remember { mutableStateOf(hasWorkflows) }
    var restorePreconditions by remember { mutableStateOf(hasPreconditions) }
    var restoreCredentials by remember { mutableStateOf(hasCredentials) }
    var restoreChats by remember { mutableStateOf(hasChats) }
    var restoreMedia by remember { mutableStateOf(hasMedia) }
    var strategy by remember { mutableStateOf(ImportConflictStrategy.SKIP_EXISTING) }
    var passphrase by remember { mutableStateOf(initialPassphrase) }
    var showPassphrase by remember { mutableStateOf(false) }

    val selectedCount =
        listOf(restoreWorkflows, restorePreconditions, restoreCredentials, restoreChats, restoreMedia).count { it }
    val allAvailableSelected =
        (!hasWorkflows || restoreWorkflows) &&
            (!hasPreconditions || restorePreconditions) &&
            (!hasCredentials || restoreCredentials) &&
            (!hasChats || restoreChats) &&
            (!hasMedia || restoreMedia)
    val chatsOnlySelected =
        !restoreWorkflows && !restorePreconditions && !restoreCredentials && (restoreChats || restoreMedia)
    val automationOnlySelected =
        (restoreWorkflows || restorePreconditions || restoreCredentials) && !restoreChats && !restoreMedia

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Scaffold(
            topBar = {
                RestoreOptionsTopBar(title = title, onDismiss = onDismiss)
            },
            bottomBar = {
                RestoreOptionsBottomBar(
                    canRestore = (!requiresPassphrase || passphrase.isNotBlank()) && selectedCount > 0,
                    selectedCount = selectedCount,
                    onDismiss = onDismiss,
                    onConfirm = {
                        onConfirmRestore(
                            restoreWorkflows,
                            restorePreconditions,
                            restoreCredentials,
                            restoreChats,
                            restoreMedia,
                            strategy,
                            passphrase,
                        )
                    },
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
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                RestoreContentsSummaryCard(summary = summary)

                RestoreQuickPresetsRow(
                    hasChats = hasChats,
                    hasMedia = hasMedia,
                    hasWorkflows = hasWorkflows,
                    hasPreconditions = hasPreconditions,
                    hasCredentials = hasCredentials,
                    allAvailableSelected = allAvailableSelected && selectedCount > 0,
                    chatsOnlySelected = chatsOnlySelected,
                    automationOnlySelected = automationOnlySelected,
                    onSelectAll = {
                        restoreWorkflows = hasWorkflows
                        restorePreconditions = hasPreconditions
                        restoreCredentials = hasCredentials
                        restoreChats = hasChats
                        restoreMedia = hasMedia
                    },
                    onSelectChatsOnly = {
                        restoreWorkflows = false
                        restorePreconditions = false
                        restoreCredentials = false
                        restoreChats = hasChats
                        restoreMedia = hasMedia
                    },
                    onSelectAutomationOnly = {
                        restoreWorkflows = hasWorkflows
                        restorePreconditions = hasPreconditions
                        restoreCredentials = hasCredentials
                        restoreChats = false
                        restoreMedia = false
                    },
                )

                // Automation group
                RestoreAutomationCard(
                    hasWorkflows = hasWorkflows,
                    hasPreconditions = hasPreconditions,
                    hasCredentials = hasCredentials,
                    workflowsCount = workflowsCount,
                    preconditionsCount = preconditionsCount,
                    credentialsCount = credentialsCount,
                    restoreWorkflows = restoreWorkflows,
                    restorePreconditions = restorePreconditions,
                    restoreCredentials = restoreCredentials,
                    onToggleWorkflows = { restoreWorkflows = it },
                    onTogglePreconditions = { restorePreconditions = it },
                    onToggleCredentials = { restoreCredentials = it },
                    countSubtitle = ::formatRestoreCountSubtitle,
                )

                // Messaging group
                RestoreMessagingCard(
                    hasChats = hasChats,
                    hasMedia = hasMedia,
                    messagesCount = messagesCount,
                    mediaCount = mediaCount,
                    restoreChats = restoreChats,
                    restoreMedia = restoreMedia,
                    onToggleChats = { restoreChats = it },
                    onToggleMedia = { restoreMedia = it },
                    countSubtitle = ::formatRestoreCountSubtitle,
                )

                // Conflict Resolution cards
                RestoreConflictCard(
                    strategy = strategy,
                    onSelectStrategy = { strategy = it },
                )

                if (requiresPassphrase) {
                    RestorePassphraseCard(
                        passphrase = passphrase,
                        showPassphrase = showPassphrase,
                        onPassphraseChange = { passphrase = it },
                        onToggleShowPassphrase = { showPassphrase = !showPassphrase },
                    )
                }
            }
        }
    }
}

private fun formatRestoreCountSubtitle(
    available: Boolean,
    count: Int?,
    unitSingular: String,
    unitPlural: String,
    fallback: String,
): String =
    when {
        !available -> "Not in this backup"
        count != null -> "$count ${if (count == 1) unitSingular else unitPlural}"
        else -> fallback
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RestoreOptionsTopBar(
    title: String,
    onDismiss: () -> Unit,
) {
    TopAppBar(
        title = {
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Choose what to restore and how conflicts are handled",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        navigationIcon = {
            IconButton(onClick = onDismiss) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
        },
    )
}

@Composable
private fun RestoreOptionsBottomBar(
    canRestore: Boolean,
    selectedCount: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    Surface(tonalElevation = 3.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                Text("Cancel")
            }
            Button(
                enabled = canRestore,
                onClick = onConfirm,
                modifier = Modifier.weight(1.3f),
            ) {
                Text(if (selectedCount > 0) "Restore ($selectedCount)" else "Restore")
            }
        }
    }
}

@Composable
private fun RestoreContentsSummaryCard(summary: String) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                "Backup Contents",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RestoreQuickPresetsRow(
    hasChats: Boolean,
    hasMedia: Boolean,
    hasWorkflows: Boolean,
    hasPreconditions: Boolean,
    hasCredentials: Boolean,
    allAvailableSelected: Boolean,
    chatsOnlySelected: Boolean,
    automationOnlySelected: Boolean,
    onSelectAll: () -> Unit,
    onSelectChatsOnly: () -> Unit,
    onSelectAutomationOnly: () -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = allAvailableSelected,
            onClick = onSelectAll,
            label = { Text("Restore All") },
        )
        if (hasChats || hasMedia) {
            FilterChip(
                selected = chatsOnlySelected,
                onClick = onSelectChatsOnly,
                label = { Text("Chats Only") },
            )
        }
        if (hasWorkflows || hasPreconditions || hasCredentials) {
            FilterChip(
                selected = automationOnlySelected,
                onClick = onSelectAutomationOnly,
                label = { Text("Automation Only") },
            )
        }
    }
}

@Composable
private fun RestoreAutomationCard(
    hasWorkflows: Boolean,
    hasPreconditions: Boolean,
    hasCredentials: Boolean,
    workflowsCount: Int?,
    preconditionsCount: Int?,
    credentialsCount: Int?,
    restoreWorkflows: Boolean,
    restorePreconditions: Boolean,
    restoreCredentials: Boolean,
    onToggleWorkflows: (Boolean) -> Unit,
    onTogglePreconditions: (Boolean) -> Unit,
    onToggleCredentials: (Boolean) -> Unit,
    countSubtitle: (Boolean, Int?, String, String, String) -> String,
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "Automation",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            BackupCategoryToggleRow(
                icon = Icons.Default.AccountTree,
                title = "Workflows",
                subtitle = countSubtitle(hasWorkflows, workflowsCount, "workflow", "workflows", "Included in backup"),
                checked = restoreWorkflows,
                enabled = hasWorkflows,
                onCheckedChange = onToggleWorkflows,
            )
            HorizontalDivider()
            BackupCategoryToggleRow(
                icon = Icons.Default.Shield,
                title = "Preconditions",
                subtitle = countSubtitle(hasPreconditions, preconditionsCount, "precondition", "preconditions", "Included in backup"),
                checked = restorePreconditions,
                enabled = hasPreconditions,
                onCheckedChange = onTogglePreconditions,
            )
            HorizontalDivider()
            BackupCategoryToggleRow(
                icon = Icons.Default.Key,
                title = "Credentials",
                subtitle = countSubtitle(hasCredentials, credentialsCount, "credential", "credentials", "Included in backup"),
                checked = restoreCredentials,
                enabled = hasCredentials,
                onCheckedChange = onToggleCredentials,
            )
        }
    }
}

@Composable
private fun RestoreMessagingCard(
    hasChats: Boolean,
    hasMedia: Boolean,
    messagesCount: Int?,
    mediaCount: Int?,
    restoreChats: Boolean,
    restoreMedia: Boolean,
    onToggleChats: (Boolean) -> Unit,
    onToggleMedia: (Boolean) -> Unit,
    countSubtitle: (Boolean, Int?, String, String, String) -> String,
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "Messaging",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            BackupCategoryToggleRow(
                icon = Icons.AutoMirrored.Filled.Chat,
                title = "Chats",
                subtitle = countSubtitle(hasChats, messagesCount, "message", "messages", "Messages & reactions"),
                checked = restoreChats,
                enabled = hasChats,
                onCheckedChange = onToggleChats,
            )
            HorizontalDivider()
            BackupCategoryToggleRow(
                icon = Icons.Default.PhotoLibrary,
                title = "Chat Media",
                subtitle = countSubtitle(hasMedia, mediaCount, "file", "files", "Photos, videos, audio & docs"),
                checked = restoreMedia,
                enabled = hasMedia,
                onCheckedChange = onToggleMedia,
            )
        }
    }
}

@Composable
private fun RestoreConflictCard(
    strategy: ImportConflictStrategy,
    onSelectStrategy: (ImportConflictStrategy) -> Unit,
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "If Items Already Exist",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            ConflictOptionCard(
                selected = strategy == ImportConflictStrategy.SKIP_EXISTING,
                title = "Skip existing",
                badge = "Recommended",
                description = "Keeps your current local items when an ID or name already exists.",
                onClick = { onSelectStrategy(ImportConflictStrategy.SKIP_EXISTING) },
            )
            ConflictOptionCard(
                selected = strategy == ImportConflictStrategy.KEEP_BOTH,
                title = "Keep both",
                badge = null,
                description = "Keeps your current items and imports conflicting items as copies.",
                onClick = { onSelectStrategy(ImportConflictStrategy.KEEP_BOTH) },
            )
            ConflictOptionCard(
                selected = strategy == ImportConflictStrategy.OVERWRITE,
                title = "Overwrite existing",
                badge = null,
                description = "Replaces local items and chat messages with the backup's version.",
                onClick = { onSelectStrategy(ImportConflictStrategy.OVERWRITE) },
            )
        }
    }
}

@Composable
private fun RestorePassphraseCard(
    passphrase: String,
    showPassphrase: Boolean,
    onPassphraseChange: (String) -> Unit,
    onToggleShowPassphrase: () -> Unit,
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Text("Encrypted Archive", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
            OutlinedTextField(
                value = passphrase,
                onValueChange = onPassphraseChange,
                label = { Text("Archive Passphrase / Recovery Key") },
                visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = onToggleShowPassphrase) {
                        Icon(
                            imageVector = if (showPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (showPassphrase) "Hide passphrase" else "Show passphrase",
                        )
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun LocalArchiveExportDialog(
    allWorkflows: List<Workflow>,
    allPreconditions: List<PreconditionEntity>,
    allVaultCredentials: List<Credential>,
    initialPassphrase: String,
    onDismiss: () -> Unit,
    onConfirmExport: (ExportOptions) -> Unit,
) {
    var selection by remember {
        mutableStateOf(
            BackupSelectionState(
                includeWorkflows = true,
                customWorkflowSelection = false,
                selectedWorkflowIds = emptySet(),
                includePreconditions = true,
                customPreconditionSelection = false,
                selectedPreconditionIds = emptySet(),
                includeCredentials = true,
                customCredentialSelection = false,
                selectedCredentialIds = emptySet(),
                autoIncludeDependencies = true,
                includeChats = true,
                includeMedia = false,
                includePhotos = true,
                includeVideos = false,
                includeAudio = true,
                includeDocs = true,
            ),
        )
    }
    var passphrase by remember { mutableStateOf(initialPassphrase) }
    var showPassphrase by remember { mutableStateOf(false) }

    val effectiveWfIds =
        if (!selection.includeWorkflows) {
            emptySet()
        } else if (selection.customWorkflowSelection) {
            selection.selectedWorkflowIds
        } else {
            allWorkflows.map { it.id }.toSet()
        }
    val wfDeps =
        remember(effectiveWfIds, allWorkflows, allPreconditions) {
            BackupDependencyResolver.resolveWorkflowDependencies(effectiveWfIds, allWorkflows, allPreconditions)
        }
    val effectivePrecs =
        remember(
            selection.includePreconditions,
            selection.customPreconditionSelection,
            selection.selectedPreconditionIds,
            allPreconditions,
            selection.autoIncludeDependencies,
            wfDeps,
        ) {
            val base =
                if (!selection.includePreconditions) {
                    emptySet()
                } else if (selection.customPreconditionSelection) {
                    selection.selectedPreconditionIds
                } else {
                    allPreconditions.map { it.id }.toSet()
                }
            val combined = if (selection.autoIncludeDependencies) base + wfDeps.preconditionIds else base
            allPreconditions.filter { it.id in combined }
        }
    val precCredDeps =
        remember(effectivePrecs, selection.autoIncludeDependencies) {
            if (selection.autoIncludeDependencies && effectivePrecs.isNotEmpty()) {
                BackupDependencyResolver.findRelatedCredentialIdsForPreconditions(effectivePrecs)
            } else {
                emptySet()
            }
        }
    val autoCredCount = if (selection.autoIncludeDependencies) (wfDeps.credentialIds + precCredDeps).size else 0
    val autoPrecCount = if (selection.autoIncludeDependencies) wfDeps.preconditionIds.size else 0
    val hasAnySelection = selection.hasAnySelection(allWorkflows.size, allPreconditions.size, allVaultCredentials.size)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("Export .zophopbackup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("Choose what to include in this local archive", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                )
            },
            bottomBar = {
                Surface(tonalElevation = 3.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                            Text("Cancel")
                        }
                        Button(
                            enabled = hasAnySelection,
                            onClick = {
                                onConfirmExport(
                                    ExportOptions(
                                        includeWorkflows = selection.includeWorkflows,
                                        includeCredentials = selection.includeCredentials,
                                        includePreconditions = selection.includePreconditions,
                                        selectedWorkflowIds = if (selection.customWorkflowSelection) selection.selectedWorkflowIds else null,
                                        selectedCredentialIds = if (selection.customCredentialSelection) selection.selectedCredentialIds else null,
                                        selectedPreconditionIds = if (selection.customPreconditionSelection) selection.selectedPreconditionIds else null,
                                        autoIncludeDependencies = selection.autoIncludeDependencies,
                                        includeChats = selection.includeChats,
                                        includeMedia = selection.includeMedia,
                                        mediaFilter = MediaBackupFilter(selection.includePhotos, selection.includeVideos, selection.includeAudio, selection.includeDocs),
                                        encryptSecrets = passphrase.isNotBlank(),
                                        password = passphrase.takeIf { it.isNotBlank() },
                                    ),
                                )
                            },
                            modifier = Modifier.weight(1.3f),
                        ) {
                            Text("Export File")
                        }
                    }
                }
            },
        ) { innerPadding ->
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                BackupItemsSelectionSection(
                    allWorkflows = allWorkflows,
                    allPreconditions = allPreconditions,
                    allVaultCredentials = allVaultCredentials,
                    includeWorkflows = selection.includeWorkflows,
                    customWorkflowSelection = selection.customWorkflowSelection,
                    selectedWorkflowIds = selection.selectedWorkflowIds,
                    includePreconditions = selection.includePreconditions,
                    customPreconditionSelection = selection.customPreconditionSelection,
                    selectedPreconditionIds = selection.selectedPreconditionIds,
                    includeCredentials = selection.includeCredentials,
                    customCredentialSelection = selection.customCredentialSelection,
                    selectedCredentialIds = selection.selectedCredentialIds,
                    autoIncludeDependencies = selection.autoIncludeDependencies,
                    autoIncludedPrecCount = autoPrecCount,
                    autoIncludedCredCount = autoCredCount,
                    includeChats = selection.includeChats,
                    chatsSubtitle = "Messages & reactions",
                    includeMedia = selection.includeMedia,
                    mediaSubtitle = "Photos, videos, audio & documents",
                    includePhotos = selection.includePhotos,
                    includeVideos = selection.includeVideos,
                    includeAudio = selection.includeAudio,
                    includeDocs = selection.includeDocs,
                    onUpdate = { selection = it },
                )

                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Text("Archive Encryption (Optional)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            "Leave blank for an unencrypted file, or set a passphrase to lock credentials and chat messages.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = passphrase,
                            onValueChange = { passphrase = it },
                            label = { Text("Archive Passphrase") },
                            visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showPassphrase = !showPassphrase }) {
                                    Icon(
                                        imageVector = if (showPassphrase) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (showPassphrase) "Hide passphrase" else "Show passphrase",
                                    )
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

private enum class BackupPickerTarget {
    WORKFLOWS,
    PRECONDITIONS,
    CREDENTIALS,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackupItemsSelectionSection(
    allWorkflows: List<Workflow>,
    allPreconditions: List<PreconditionEntity>,
    allVaultCredentials: List<Credential>,
    includeWorkflows: Boolean,
    customWorkflowSelection: Boolean,
    selectedWorkflowIds: Set<String>,
    includePreconditions: Boolean,
    customPreconditionSelection: Boolean,
    selectedPreconditionIds: Set<String>,
    includeCredentials: Boolean,
    customCredentialSelection: Boolean,
    selectedCredentialIds: Set<String>,
    autoIncludeDependencies: Boolean,
    autoIncludedPrecCount: Int,
    autoIncludedCredCount: Int,
    includeChats: Boolean,
    chatsSubtitle: String,
    includeMedia: Boolean,
    mediaSubtitle: String,
    includePhotos: Boolean,
    includeVideos: Boolean,
    includeAudio: Boolean,
    includeDocs: Boolean,
    onUpdate: (BackupSelectionState) -> Unit,
) {
    var activePicker by remember { mutableStateOf<BackupPickerTarget?>(null) }

    val current =
        BackupSelectionState(
            includeWorkflows = includeWorkflows,
            customWorkflowSelection = customWorkflowSelection,
            selectedWorkflowIds = selectedWorkflowIds,
            includePreconditions = includePreconditions,
            customPreconditionSelection = customPreconditionSelection,
            selectedPreconditionIds = selectedPreconditionIds,
            includeCredentials = includeCredentials,
            customCredentialSelection = customCredentialSelection,
            selectedCredentialIds = selectedCredentialIds,
            autoIncludeDependencies = autoIncludeDependencies,
            includeChats = includeChats,
            includeMedia = includeMedia,
            includePhotos = includePhotos,
            includeVideos = includeVideos,
            includeAudio = includeAudio,
            includeDocs = includeDocs,
        )

    val isEverything =
        includeWorkflows &&
            !customWorkflowSelection &&
            includePreconditions &&
            !customPreconditionSelection &&
            includeCredentials &&
            !customCredentialSelection &&
            includeChats
    val isChatsOnly =
        !includeWorkflows && !includePreconditions && !includeCredentials && (includeChats || includeMedia)
    val isAutomationOnly =
        (includeWorkflows || includePreconditions || includeCredentials) && !includeChats && !includeMedia

    fun formatCategorySubtitle(
        total: Int,
        enabled: Boolean,
        custom: Boolean,
        selected: Int,
    ): String =
        when {
            total == 0 -> "None available"
            !enabled -> "Not included"
            !custom -> "All $total included"
            else -> "$selected of $total selected"
        }

    val summaryParts = buildBackupSummaryParts(current, allWorkflows, allPreconditions, allVaultCredentials)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BackupPresetsRow(
            isEverything = isEverything,
            isChatsOnly = isChatsOnly,
            isAutomationOnly = isAutomationOnly,
            current = current,
            onUpdate = onUpdate,
        )

        BackupSummaryBanner(summaryParts = summaryParts)

        BackupAutomationGroup(
            allWorkflows = allWorkflows,
            allPreconditions = allPreconditions,
            allVaultCredentials = allVaultCredentials,
            current = current,
            autoIncludedPrecCount = autoIncludedPrecCount,
            autoIncludedCredCount = autoIncludedCredCount,
            formatCategorySubtitle = ::formatCategorySubtitle,
            onUpdate = onUpdate,
            onOpenPicker = { activePicker = it },
        )

        BackupMessagingGroup(
            current = current,
            chatsSubtitle = chatsSubtitle,
            mediaSubtitle = mediaSubtitle,
            onUpdate = onUpdate,
        )
    }

    BackupItemPickerHost(
        activePicker = activePicker,
        allWorkflows = allWorkflows,
        allPreconditions = allPreconditions,
        allVaultCredentials = allVaultCredentials,
        current = current,
        onDismiss = { activePicker = null },
        onUpdate = { updated ->
            onUpdate(updated)
            activePicker = null
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackupPresetsRow(
    isEverything: Boolean,
    isChatsOnly: Boolean,
    isAutomationOnly: Boolean,
    current: BackupSelectionState,
    onUpdate: (BackupSelectionState) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = isEverything,
            onClick = {
                onUpdate(
                    current.copy(
                        includeWorkflows = true,
                        customWorkflowSelection = false,
                        includePreconditions = true,
                        customPreconditionSelection = false,
                        includeCredentials = true,
                        customCredentialSelection = false,
                        includeChats = true,
                    ),
                )
            },
            label = { Text("Everything") },
        )
        FilterChip(
            selected = isChatsOnly,
            onClick = {
                onUpdate(
                    current.copy(
                        includeWorkflows = false,
                        includePreconditions = false,
                        includeCredentials = false,
                        includeChats = true,
                    ),
                )
            },
            label = { Text("Chats Only") },
        )
        FilterChip(
            selected = isAutomationOnly,
            onClick = {
                onUpdate(
                    current.copy(
                        includeWorkflows = true,
                        customWorkflowSelection = false,
                        includePreconditions = true,
                        customPreconditionSelection = false,
                        includeCredentials = true,
                        customCredentialSelection = false,
                        includeChats = false,
                        includeMedia = false,
                    ),
                )
            },
            label = { Text("Automation Only") },
        )
    }
}

@Composable
private fun BackupSummaryBanner(summaryParts: List<String>) {
    Surface(
        color =
            if (summaryParts.isEmpty()) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            },
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = if (summaryParts.isEmpty()) "Select at least one category to back up." else summaryParts.joinToString(" • "),
            style = MaterialTheme.typography.bodySmall,
            color =
                if (summaryParts.isEmpty()) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun BackupAutomationGroup(
    allWorkflows: List<Workflow>,
    allPreconditions: List<PreconditionEntity>,
    allVaultCredentials: List<Credential>,
    current: BackupSelectionState,
    autoIncludedPrecCount: Int,
    autoIncludedCredCount: Int,
    formatCategorySubtitle: (Int, Boolean, Boolean, Int) -> String,
    onUpdate: (BackupSelectionState) -> Unit,
    onOpenPicker: (BackupPickerTarget) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "Automation",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            BackupCategoryToggleRow(
                icon = Icons.Default.AccountTree,
                title = "Workflows",
                subtitle = formatCategorySubtitle(allWorkflows.size, current.includeWorkflows, current.customWorkflowSelection, current.selectedWorkflowIds.size),
                checked = current.includeWorkflows,
                enabled = allWorkflows.isNotEmpty(),
                onCheckedChange = { onUpdate(current.copy(includeWorkflows = it)) },
                actionLabel =
                    if (current.includeWorkflows && allWorkflows.isNotEmpty()) {
                        if (current.customWorkflowSelection) "Edit" else "Choose"
                    } else {
                        null
                    },
                onActionClick = {
                    if (!current.customWorkflowSelection && current.selectedWorkflowIds.isEmpty()) {
                        onUpdate(current.copy(selectedWorkflowIds = allWorkflows.map { it.id }.toSet()))
                    }
                    onOpenPicker(BackupPickerTarget.WORKFLOWS)
                },
            )
            HorizontalDivider()
            BackupCategoryToggleRow(
                icon = Icons.Default.Shield,
                title = "Preconditions",
                subtitle = formatCategorySubtitle(allPreconditions.size, current.includePreconditions, current.customPreconditionSelection, current.selectedPreconditionIds.size),
                checked = current.includePreconditions,
                enabled = allPreconditions.isNotEmpty(),
                onCheckedChange = { onUpdate(current.copy(includePreconditions = it)) },
                actionLabel =
                    if (current.includePreconditions && allPreconditions.isNotEmpty()) {
                        if (current.customPreconditionSelection) "Edit" else "Choose"
                    } else {
                        null
                    },
                onActionClick = {
                    if (!current.customPreconditionSelection && current.selectedPreconditionIds.isEmpty()) {
                        onUpdate(current.copy(selectedPreconditionIds = allPreconditions.map { it.id }.toSet()))
                    }
                    onOpenPicker(BackupPickerTarget.PRECONDITIONS)
                },
            )
            HorizontalDivider()
            BackupCategoryToggleRow(
                icon = Icons.Default.Key,
                title = "Credentials",
                subtitle = formatCategorySubtitle(allVaultCredentials.size, current.includeCredentials, current.customCredentialSelection, current.selectedCredentialIds.size),
                checked = current.includeCredentials,
                enabled = allVaultCredentials.isNotEmpty(),
                onCheckedChange = { onUpdate(current.copy(includeCredentials = it)) },
                actionLabel =
                    if (current.includeCredentials && allVaultCredentials.isNotEmpty()) {
                        if (current.customCredentialSelection) "Edit" else "Choose"
                    } else {
                        null
                    },
                onActionClick = {
                    if (!current.customCredentialSelection && current.selectedCredentialIds.isEmpty()) {
                        onUpdate(current.copy(selectedCredentialIds = allVaultCredentials.map { it.id }.toSet()))
                    }
                    onOpenPicker(BackupPickerTarget.CREDENTIALS)
                },
            )
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        "Include linked items",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text =
                            if (current.autoIncludeDependencies) {
                                "Adds $autoIncludedPrecCount precondition(s) & $autoIncludedCredCount credential(s) referenced by selected items"
                            } else {
                                "Only backs up explicitly selected items"
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = current.autoIncludeDependencies,
                    onCheckedChange = { onUpdate(current.copy(autoIncludeDependencies = it)) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackupMessagingGroup(
    current: BackupSelectionState,
    chatsSubtitle: String,
    mediaSubtitle: String,
    onUpdate: (BackupSelectionState) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "Messaging",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            BackupCategoryToggleRow(
                icon = Icons.AutoMirrored.Filled.Chat,
                title = "Chats",
                subtitle = if (current.includeChats) chatsSubtitle else "Not included",
                checked = current.includeChats,
                onCheckedChange = { onUpdate(current.copy(includeChats = it)) },
            )
            HorizontalDivider()
            BackupCategoryToggleRow(
                icon = Icons.Default.PhotoLibrary,
                title = "Chat Media",
                subtitle = if (current.includeMedia) mediaSubtitle else "Not included",
                checked = current.includeMedia,
                onCheckedChange = { onUpdate(current.copy(includeMedia = it)) },
            )
            if (current.includeMedia) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(start = 40.dp),
                ) {
                    FilterChip(
                        selected = current.includePhotos,
                        onClick = { onUpdate(current.copy(includePhotos = !current.includePhotos)) },
                        label = { Text("Photos") },
                    )
                    FilterChip(
                        selected = current.includeVideos,
                        onClick = { onUpdate(current.copy(includeVideos = !current.includeVideos)) },
                        label = { Text("Videos") },
                    )
                    FilterChip(
                        selected = current.includeAudio,
                        onClick = { onUpdate(current.copy(includeAudio = !current.includeAudio)) },
                        label = { Text("Audio") },
                    )
                    FilterChip(
                        selected = current.includeDocs,
                        onClick = { onUpdate(current.copy(includeDocs = !current.includeDocs)) },
                        label = { Text("Docs") },
                    )
                }
            }
        }
    }
}

@Composable
private fun BackupItemPickerHost(
    activePicker: BackupPickerTarget?,
    allWorkflows: List<Workflow>,
    allPreconditions: List<PreconditionEntity>,
    allVaultCredentials: List<Credential>,
    current: BackupSelectionState,
    onDismiss: () -> Unit,
    onUpdate: (BackupSelectionState) -> Unit,
) {
    when (activePicker) {
        BackupPickerTarget.WORKFLOWS -> {
            BackupItemPickerDialog(
                title = "Select Workflows",
                items = allWorkflows.map { it.id to it.name },
                initialSelectedIds = if (current.customWorkflowSelection) current.selectedWorkflowIds else allWorkflows.map { it.id }.toSet(),
                onDismiss = onDismiss,
                onDone = { ids ->
                    val isCustom = ids.size < allWorkflows.size
                    onUpdate(
                        current.copy(
                            includeWorkflows = ids.isNotEmpty(),
                            customWorkflowSelection = isCustom,
                            selectedWorkflowIds = if (isCustom) ids else emptySet(),
                        ),
                    )
                },
            )
        }
        BackupPickerTarget.PRECONDITIONS -> {
            BackupItemPickerDialog(
                title = "Select Preconditions",
                items = allPreconditions.map { it.id to it.name },
                initialSelectedIds = if (current.customPreconditionSelection) current.selectedPreconditionIds else allPreconditions.map { it.id }.toSet(),
                onDismiss = onDismiss,
                onDone = { ids ->
                    val isCustom = ids.size < allPreconditions.size
                    onUpdate(
                        current.copy(
                            includePreconditions = ids.isNotEmpty(),
                            customPreconditionSelection = isCustom,
                            selectedPreconditionIds = if (isCustom) ids else emptySet(),
                        ),
                    )
                },
            )
        }
        BackupPickerTarget.CREDENTIALS -> {
            BackupItemPickerDialog(
                title = "Select Credentials",
                items = allVaultCredentials.map { it.id to "${it.name} (${it.type})" },
                initialSelectedIds = if (current.customCredentialSelection) current.selectedCredentialIds else allVaultCredentials.map { it.id }.toSet(),
                onDismiss = onDismiss,
                onDone = { ids ->
                    val isCustom = ids.size < allVaultCredentials.size
                    onUpdate(
                        current.copy(
                            includeCredentials = ids.isNotEmpty(),
                            customCredentialSelection = isCustom,
                            selectedCredentialIds = if (isCustom) ids else emptySet(),
                        ),
                    )
                },
            )
        }
        null -> Unit
    }
}

@Composable
private fun rememberAutoIncludedCounts(
    includeWorkflows: Boolean,
    customWorkflowSelection: Boolean,
    selectedWorkflowIds: Set<String>,
    includePreconditions: Boolean,
    customPreconditionSelection: Boolean,
    selectedPreconditionIds: Set<String>,
    autoIncludeDependencies: Boolean,
    allWorkflows: List<Workflow>,
    allPreconditions: List<PreconditionEntity>,
): Pair<Int, Int> {
    val effectiveWorkflowIds =
        remember(includeWorkflows, customWorkflowSelection, selectedWorkflowIds, allWorkflows) {
            when {
                !includeWorkflows -> emptySet()
                customWorkflowSelection -> selectedWorkflowIds
                else -> allWorkflows.map { it.id }.toSet()
            }
        }
    val workflowDeps =
        remember(effectiveWorkflowIds, allWorkflows, allPreconditions) {
            BackupDependencyResolver.resolveWorkflowDependencies(
                selectedWorkflowIds = effectiveWorkflowIds,
                availableWorkflows = allWorkflows,
                availablePreconditions = allPreconditions,
            )
        }
    val effectivePreconditions =
        remember(includePreconditions, customPreconditionSelection, selectedPreconditionIds, allPreconditions, autoIncludeDependencies, workflowDeps) {
            val base =
                when {
                    !includePreconditions -> emptySet()
                    customPreconditionSelection -> selectedPreconditionIds
                    else -> allPreconditions.map { it.id }.toSet()
                }
            val combined = if (autoIncludeDependencies) base + workflowDeps.preconditionIds else base
            allPreconditions.filter { it.id in combined }
        }
    val preconditionCredDeps =
        remember(effectivePreconditions, autoIncludeDependencies) {
            if (autoIncludeDependencies && effectivePreconditions.isNotEmpty()) {
                BackupDependencyResolver.findRelatedCredentialIdsForPreconditions(effectivePreconditions)
            } else {
                emptySet()
            }
        }
    val precCount = if (autoIncludeDependencies) workflowDeps.preconditionIds.size else 0
    val credCount = if (autoIncludeDependencies) (workflowDeps.credentialIds + preconditionCredDeps).size else 0
    return precCount to credCount
}

private fun persistSelectedCredential(
    prefs: android.content.SharedPreferences,
    selectedCredential: Credential?,
    activeServerUrl: String,
    activeCredToken: String,
) {
    selectedCredential?.let { cred ->
        prefs.edit()
            .putString(CloudBackupPrefs.KEY_SELECTED_CREDENTIAL_ID, cred.id)
            .apply {
                if (activeServerUrl.isNotBlank()) putString(CloudBackupPrefs.KEY_SERVER_URL, activeServerUrl)
                if (activeCredToken.isNotBlank()) {
                    putString(CloudBackupPrefs.KEY_SERVER_TOKEN_ENC, DatabaseEncryption.encrypt(activeCredToken))
                }
            }
            .apply()
    }
}

private data class LocalExportOutcome(
    val exportedAtMs: Long,
    val sizeBytes: Long,
    val messagesCount: Int,
    val mediaCount: Int,
)

private suspend fun exportArchiveToUri(
    context: Context,
    prefs: android.content.SharedPreferences,
    backupService: BackupService,
    options: ExportOptions,
    uri: Uri,
): LocalExportOutcome {
    val tmp = File(context.cacheDir, "export_${System.currentTimeMillis()}.zophopbackup")
    val manifest = backupService.exportArchive(options = options, outFile = tmp)
    val exportedSize = tmp.length()
    withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(uri)?.use { out ->
            tmp.inputStream().use { it.copyTo(out) }
        }
        tmp.delete()
    }
    val now = System.currentTimeMillis()
    prefs.edit()
        .putLong(CloudBackupPrefs.KEY_LAST_LOCAL_EXPORT_MS, now)
        .putLong(CloudBackupPrefs.KEY_LAST_LOCAL_EXPORT_SIZE_BYTES, exportedSize)
        .putInt(CloudBackupPrefs.KEY_LAST_LOCAL_EXPORT_MESSAGES, manifest.messagesCount)
        .putInt(CloudBackupPrefs.KEY_LAST_LOCAL_EXPORT_MEDIA, manifest.mediaCount)
        .apply()
    return LocalExportOutcome(now, exportedSize, manifest.messagesCount, manifest.mediaCount)
}

private suspend fun stageArchiveFromUri(
    context: Context,
    backupService: BackupService,
    uri: Uri,
): Pair<File, BackupArchiveManifest> {
    val tmp = File(context.cacheDir, "import_${System.currentTimeMillis()}.zophopbackup")
    withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { input ->
            tmp.outputStream().use { input.copyTo(it) }
        }
    }
    return tmp to backupService.inspectArchive(tmp)
}

@Immutable
private data class SnapshotRowUi(
    val key: String,
    val id: String,
    val kindLabel: String,
    val isLatest: Boolean,
    val relTime: String,
    val formattedDate: String,
    val statsText: String,
    val record: CloudSnapshotRecord,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RemoteSnapshotHistoryDialog(
    context: Context,
    loadPage: suspend (page: Int, pageSize: Int) -> CloudSnapshotPage,
    onSelectSnapshot: suspend (CloudSnapshotRecord) -> Unit,
    onDismiss: () -> Unit,
) {
    val pageSize = 20
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    val dateFmt = remember { SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.getDefault()) }
    val latestLoadPage by rememberUpdatedState(loadPage)

    var reloadKey by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf<List<SnapshotRowUi>>(emptyList()) }
    var total by remember { mutableIntStateOf(0) }
    var nextPageToLoad by remember { mutableIntStateOf(1) }
    var hasMore by remember { mutableStateOf(false) }
    var hasLoadedOnce by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var loadMoreError by remember { mutableStateOf<String?>(null) }
    var selectingSnapshotId by remember { mutableStateOf<String?>(null) }
    var selectError by remember { mutableStateOf<String?>(null) }

    val isSelecting = selectingSnapshotId != null
    val sheetState =
        rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { !isSelecting },
        )

    fun mapSnapshotsToRows(
        snaps: List<CloudSnapshotRecord>,
        markFirstAsLatest: Boolean,
    ): List<SnapshotRowUi> =
        snaps.mapIndexed { idx, snap ->
            val createdMs = snapshotCreatedAtMs(snap.createdAt)
            SnapshotRowUi(
                key = snap.id.ifBlank { "${snap.createdAt}-${snap.manifestObjectKey}" },
                id = snap.id,
                kindLabel = snap.kind.uppercase(Locale.US),
                isLatest = markFirstAsLatest && idx == 0,
                relTime = if (createdMs > 0L) DateUtils.getRelativeTimeSpanString(createdMs).toString() else "Unknown date",
                formattedDate = if (createdMs > 0L) dateFmt.format(Date(createdMs)) else snap.id.take(12),
                statsText = formatSnapshotStats(context, snap),
                record = snap,
            )
        }

    LaunchedEffect(reloadKey) {
        isLoading = true
        isLoadingMore = false
        errorMsg = null
        loadMoreError = null
        hasMore = false
        nextPageToLoad = 1
        try {
            val resp = latestLoadPage(1, pageSize)
            val mapped =
                withContext(Dispatchers.Default) {
                    mapSnapshotsToRows(resp.snapshots, markFirstAsLatest = true)
                }
            rows = mapped
            total = resp.total.coerceAtLeast(mapped.size)
            hasLoadedOnce = true
            hasMore = resp.hasMore || (resp.page < resp.totalPages && resp.snapshots.isNotEmpty())
            nextPageToLoad = (resp.page.coerceAtLeast(1)) + 1
        } catch (ce: CancellationException) {
            throw ce
        } catch (err: Exception) {
            android.util.Log.w("CloudBackupDialog", "Failed to load backup history page 1", err)
            errorMsg = err.message ?: "Failed to load snapshots"
        } finally {
            isLoading = false
        }
    }

    fun loadNextPage() {
        if (isLoading || isLoadingMore || !hasMore) return
        val targetPage = nextPageToLoad
        val reloadSnapshot = reloadKey
        isLoadingMore = true
        loadMoreError = null
        scope.launch {
            try {
                val resp = latestLoadPage(targetPage, pageSize)
                if (reloadSnapshot != reloadKey) return@launch
                val existingKeys = rows.mapTo(HashSet()) { it.key }
                val newMapped =
                    withContext(Dispatchers.Default) {
                        mapSnapshotsToRows(resp.snapshots, markFirstAsLatest = false)
                            .filterNot { it.key in existingKeys }
                    }
                rows = rows + newMapped
                total = resp.total.coerceAtLeast(rows.size)
                nextPageToLoad = targetPage + 1
                hasMore =
                    newMapped.isNotEmpty() &&
                        (resp.hasMore || resp.page < resp.totalPages)
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Exception) {
                android.util.Log.w("CloudBackupDialog", "Failed to load backup history page $targetPage", err)
                loadMoreError = err.message ?: "Failed to load more backups"
            } finally {
                if (reloadSnapshot == reloadKey) {
                    isLoadingMore = false
                }
            }
        }
    }

    LaunchedEffect(listState, rows.size, hasMore, isLoading, isLoadingMore) {
        snapshotFlow {
            val layoutInfo = listState.layoutInfo
            val totalItems = layoutInfo.totalItemsCount
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            totalItems > 0 && lastVisible >= totalItems - 5
        }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                if (hasMore && !isLoading && !isLoadingMore) {
                    loadNextPage()
                }
            }
    }

    val handleSelect: (CloudSnapshotRecord) -> Unit = { snap ->
        selectError = null
        selectingSnapshotId = snap.id
        scope.launch {
            runCatching { onSelectSnapshot(snap) }
                .onFailure { err ->
                    selectError = "Could not inspect snapshot: ${err.message}"
                }
            selectingSnapshotId = null
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isSelecting) onDismiss() },
        sheetState = sheetState,
        sheetGesturesEnabled = !isSelecting,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = cs.surface,
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize().navigationBarsPadding()) {
            RemoteSnapshotHistoryHeader(
                hasPageData = hasLoadedOnce,
                total = total,
                canRefresh = !isLoading && !isSelecting,
                canDismiss = !isSelecting,
                onRefresh = { reloadKey++ },
                onDismiss = onDismiss,
            )

            HorizontalDivider()

            selectError?.let { err ->
                Surface(
                    color = cs.errorContainer,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onErrorContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            RemoteSnapshotHistoryBody(
                rows = rows,
                listState = listState,
                isLoading = isLoading,
                isLoadingMore = isLoadingMore,
                loadMoreError = loadMoreError,
                errorMsg = errorMsg,
                selectingSnapshotId = selectingSnapshotId,
                onRetry = { reloadKey++ },
                onRetryLoadMore = { loadNextPage() },
                onSelect = handleSelect,
                modifier = Modifier.fillMaxWidth().weight(1f),
            )

            HorizontalDivider()

            RemoteSnapshotHistoryFooter(
                loadedCount = rows.size,
                total = total,
                hasMore = hasMore,
                canDismiss = !isSelecting,
                onDismiss = onDismiss,
            )
        }
    }
}

@Composable
private fun RemoteSnapshotHistoryHeader(
    hasPageData: Boolean,
    total: Int,
    canRefresh: Boolean,
    canDismiss: Boolean,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Default.History,
            contentDescription = null,
            tint = cs.primary,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Restore Cloud Backup",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text =
                    if (hasPageData) {
                        "$total backup${if (total == 1) "" else "s"} available • newest first"
                    } else {
                        "Choose a snapshot to restore"
                    },
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(enabled = canRefresh, onClick = onRefresh) {
            Icon(Icons.Default.Refresh, contentDescription = "Refresh history")
        }
        IconButton(enabled = canDismiss, onClick = onDismiss) {
            Icon(Icons.Default.Close, contentDescription = "Close")
        }
    }
}

@Composable
private fun RemoteSnapshotHistoryBody(
    rows: List<SnapshotRowUi>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    isLoading: Boolean,
    isLoadingMore: Boolean,
    loadMoreError: String?,
    errorMsg: String?,
    selectingSnapshotId: String?,
    onRetry: () -> Unit,
    onRetryLoadMore: () -> Unit,
    onSelect: (CloudSnapshotRecord) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        when {
            isLoading -> {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                    Text(
                        text = "Loading backup history…",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            errorMsg != null -> {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = cs.error)
                    Text(
                        text = errorMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.error,
                    )
                    OutlinedButton(onClick = onRetry) {
                        Text("Retry")
                    }
                }
            }
            rows.isEmpty() -> {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No cloud snapshots available yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            else -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(
                        items = rows,
                        key = { it.key },
                        contentType = { "snapshot_row" },
                    ) { row ->
                        RemoteSnapshotHistoryRow(
                            row = row,
                            isRowBusy = selectingSnapshotId == row.id,
                            enabled = selectingSnapshotId == null,
                            onSelect = { onSelect(row.record) },
                        )
                    }
                    if (isLoadingMore || loadMoreError != null) {
                        item(key = "footer_loader", contentType = "footer") {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isLoadingMore) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    TextButton(onClick = onRetryLoadMore) {
                                        Text(loadMoreError ?: "Retry loading more")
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

@Composable
private fun RemoteSnapshotHistoryRow(
    row: SnapshotRowUi,
    isRowBusy: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme

    OutlinedCard(
        modifier = Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onSelect),
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = cs.secondaryContainer,
                    ) {
                        Text(
                            text = row.kindLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.onSecondaryContainer,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    if (row.isLatest) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = cs.primaryContainer,
                        ) {
                            Text(
                                text = "Latest",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = cs.onPrimaryContainer,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text = row.relTime,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                Text(
                    text = row.formattedDate,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = row.statsText,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                enabled = enabled,
                onClick = onSelect,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                if (isRowBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                } else {
                    Text("Select", maxLines = 1)
                }
            }
        }
    }
}

private fun formatSnapshotStats(
    context: Context,
    snap: CloudSnapshotRecord,
): String {
    val totalBytes = (snap.chatBytes + snap.mediaBytes).coerceAtLeast(0L)
    return buildList {
        add("${snap.messageCount} msgs")
        if (snap.mediaCount > 0) add("${snap.mediaCount} media")
        if (snap.workflowsCount > 0) add("${snap.workflowsCount} workflows")
        if (snap.credentialsCount > 0) add("${snap.credentialsCount} creds")
        if (snap.preconditionsCount > 0) add("${snap.preconditionsCount} preconds")
        if (totalBytes > 0L) add(Formatter.formatShortFileSize(context, totalBytes))
    }.joinToString(" • ")
}

@Composable
private fun RemoteSnapshotHistoryFooter(
    loadedCount: Int,
    total: Int,
    hasMore: Boolean,
    canDismiss: Boolean,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text =
                when {
                    loadedCount == 0 -> ""
                    hasMore && total > 0 -> "Showing $loadedCount of $total"
                    total > 0 -> "$loadedCount backup${if (loadedCount == 1) "" else "s"} loaded"
                    else -> "Showing $loadedCount"
                },
            style = MaterialTheme.typography.labelMedium,
            color = cs.onSurfaceVariant,
            maxLines = 1,
        )
        TextButton(enabled = canDismiss, onClick = onDismiss) {
            Text("Close")
        }
    }
}

private suspend fun fetchRemoteManifestForSnapshot(
    context: Context,
    prefs: android.content.SharedPreferences,
    client: CloudBackupClient,
    serverUrl: String,
    sessionToken: String,
    snapshot: CloudSnapshotRecord,
): CloudSnapshotManifest {
    val brk = Base64.decode(DatabaseEncryption.decrypt(prefs.getString(CloudBackupPrefs.KEY_CACHED_BRK_ENC, "").orEmpty()), Base64.NO_WRAP)
    val scratch = File(context.cacheDir, "cloud_inspect_scratch_${System.currentTimeMillis()}")
    return try {
        withContext(Dispatchers.IO) {
            CloudBackupSyncEngine(client).fetchSnapshotManifest(
                serverUrl = serverUrl,
                sessionToken = sessionToken,
                brk = brk,
                snapshot = snapshot,
                scratchDir = scratch,
            )
        }
    } finally {
        brk.fill(0)
        scratch.deleteRecursively()
    }
}

private suspend fun restoreRemoteCloudSnapshot(
    context: Context,
    prefs: android.content.SharedPreferences,
    client: CloudBackupClient,
    backupBridge: BackupBridge,
    serverUrl: String,
    sessionToken: String,
    snapshot: CloudSnapshotRecord,
    restoreWorkflows: Boolean,
    restorePreconditions: Boolean,
    restoreCredentials: Boolean,
    restoreChats: Boolean,
    restoreMedia: Boolean,
    strategy: ImportConflictStrategy,
): dev.zophop.feature.backup.ImportResult {
    val brk = Base64.decode(DatabaseEncryption.decrypt(prefs.getString(CloudBackupPrefs.KEY_CACHED_BRK_ENC, "").orEmpty()), Base64.NO_WRAP)
    val scratch = File(context.cacheDir, "cloud_restore_scratch")
    return try {
        withContext(Dispatchers.IO) {
            CloudBackupSyncEngine(client).restoreSnapshot(
                bridge = backupBridge,
                serverUrl = serverUrl,
                sessionToken = sessionToken,
                brk = brk,
                snapshot = snapshot,
                scratchDir = scratch,
                restoreConfig = restoreWorkflows || restorePreconditions || restoreCredentials,
                restoreChats = restoreChats,
                restoreMedia = restoreMedia,
                strategy = strategy,
                restoreWorkflows = restoreWorkflows,
                restorePreconditions = restorePreconditions,
                restoreCredentials = restoreCredentials,
            )
        }
    } finally {
        brk.fill(0)
        scratch.deleteRecursively()
    }
}

private fun persistBackupOptions(
    context: Context,
    prefs: android.content.SharedPreferences,
    selectedCredential: Credential?,
    selectedCredentialId: String,
    selection: BackupSelectionState,
    wifiOnly: Boolean,
    scheduleFreq: CloudBackupFrequency,
    isConnected: Boolean,
    reschedulePeriodic: Boolean,
) {
    prefs.edit()
        .putString(CloudBackupPrefs.KEY_SELECTED_CREDENTIAL_ID, selectedCredential?.id ?: selectedCredentialId)
        .apply {
            selectedCredential?.let { cred ->
                val url = resolveBackupServerUrl(cred)
                val tok = resolveBackupServerToken(cred)
                if (url.isNotBlank()) putString(CloudBackupPrefs.KEY_SERVER_URL, url)
                if (tok.isNotBlank()) putString(CloudBackupPrefs.KEY_SERVER_TOKEN_ENC, DatabaseEncryption.encrypt(tok))
            }
        }
        .putBoolean(CloudBackupPrefs.KEY_INCLUDE_WORKFLOWS, selection.includeWorkflows)
        .putBoolean(CloudBackupPrefs.KEY_WORKFLOW_SELECTION_CUSTOM, selection.customWorkflowSelection)
        .putStringSet(CloudBackupPrefs.KEY_SELECTED_WORKFLOW_IDS, selection.selectedWorkflowIds)
        .putBoolean(CloudBackupPrefs.KEY_INCLUDE_PRECONDITIONS, selection.includePreconditions)
        .putBoolean(CloudBackupPrefs.KEY_PRECONDITION_SELECTION_CUSTOM, selection.customPreconditionSelection)
        .putStringSet(CloudBackupPrefs.KEY_SELECTED_PRECONDITION_IDS, selection.selectedPreconditionIds)
        .putBoolean(CloudBackupPrefs.KEY_INCLUDE_CREDENTIALS, selection.includeCredentials)
        .putBoolean(CloudBackupPrefs.KEY_CREDENTIAL_SELECTION_CUSTOM, selection.customCredentialSelection)
        .putStringSet(CloudBackupPrefs.KEY_SELECTED_CREDENTIAL_IDS, selection.selectedCredentialIds)
        .putBoolean(CloudBackupPrefs.KEY_AUTO_INCLUDE_DEPS, selection.autoIncludeDependencies)
        .putBoolean(CloudBackupPrefs.KEY_INCLUDE_CHATS, selection.includeChats)
        .putBoolean(CloudBackupPrefs.KEY_INCLUDE_MEDIA, selection.includeMedia)
        .putBoolean(CloudBackupPrefs.KEY_INCLUDE_PHOTOS, selection.includePhotos)
        .putBoolean(CloudBackupPrefs.KEY_INCLUDE_VIDEOS, selection.includeVideos)
        .putBoolean(CloudBackupPrefs.KEY_INCLUDE_AUDIO, selection.includeAudio)
        .putBoolean(CloudBackupPrefs.KEY_INCLUDE_DOCS, selection.includeDocs)
        .putBoolean(CloudBackupPrefs.KEY_WIFI_ONLY, wifiOnly)
        .putString(CloudBackupPrefs.KEY_SCHEDULE_FREQ, scheduleFreq.name)
        .apply()
    if (reschedulePeriodic) {
        if (isConnected) {
            CloudBackupScheduler.schedulePeriodic(context, scheduleFreq, wifiOnly)
        } else {
            CloudBackupScheduler.cancelPeriodic(context)
        }
    }
}

private fun buildBackupSummaryParts(
    current: BackupSelectionState,
    allWorkflows: List<Workflow>,
    allPreconditions: List<PreconditionEntity>,
    allVaultCredentials: List<Credential>,
): List<String> =
    buildList {
        formatSummaryPart(current.includeWorkflows, current.customWorkflowSelection, current.selectedWorkflowIds.size, allWorkflows.size, "workflow")?.let(::add)
        formatSummaryPart(current.includePreconditions, current.customPreconditionSelection, current.selectedPreconditionIds.size, allPreconditions.size, "precondition")?.let(::add)
        formatSummaryPart(current.includeCredentials, current.customCredentialSelection, current.selectedCredentialIds.size, allVaultCredentials.size, "credential")?.let(::add)
        if (current.includeChats) add("Chats")
        if (current.includeMedia) add("Media")
    }

private fun formatSummaryPart(
    included: Boolean,
    custom: Boolean,
    selectedSize: Int,
    totalSize: Int,
    label: String,
): String? {
    if (!included || totalSize <= 0) return null
    val count = if (custom) selectedSize else totalSize
    if (count <= 0) return null
    return if (!custom) "All $count ${label}s" else "$count $label(s)"
}

@Composable
private fun BackupCategoryToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            color =
                if (checked && enabled) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.size(34.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint =
                        if (checked && enabled) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (actionLabel != null && onActionClick != null) {
            TextButton(onClick = onActionClick) {
                Text(actionLabel)
            }
        }
        Switch(
            checked = checked && enabled,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun ConflictOptionCard(
    selected: Boolean,
    title: String,
    badge: String?,
    description: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color =
            if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
            },
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    if (badge != null) {
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackupItemPickerDialog(
    title: String,
    items: List<Pair<String, String>>,
    initialSelectedIds: Set<String>,
    onDismiss: () -> Unit,
    onDone: (Set<String>) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(initialSelectedIds) }
    val filtered =
        remember(items, query) {
            val q = query.trim()
            if (q.isEmpty()) items else items.filter { it.second.contains(q, ignoreCase = true) }
        }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${selected.size} of ${items.size} selected",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                )
            },
            bottomBar = {
                Surface(tonalElevation = 3.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                            Text("Cancel")
                        }
                        Button(onClick = { onDone(selected) }, modifier = Modifier.weight(1.3f)) {
                            Text("Done (${selected.size})")
                        }
                    }
                }
            },
        ) { innerPadding ->
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search items...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(onClick = { selected = items.map { it.first }.toSet() }) {
                        Text("Select All")
                    }
                    TextButton(onClick = { selected = emptySet() }) {
                        Text("Select None")
                    }
                }
                HorizontalDivider()
                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (filtered.isEmpty()) {
                        Text(
                            "No matching items",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    } else {
                        filtered.forEach { (id, label) ->
                            val isChecked = id in selected
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selected = if (isChecked) selected - id else selected + id
                                        }
                                        .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = {
                                        selected = if (isChecked) selected - id else selected + id
                                    },
                                )
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.bodyMedium,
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
