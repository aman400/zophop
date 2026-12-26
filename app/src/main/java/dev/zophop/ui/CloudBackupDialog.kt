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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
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

    val serverCreds =
        remember(availableCredentials) {
            availableCredentials.filter {
                it.type.equals(CredentialType.BLOB_AUTH, ignoreCase = true) &&
                    resolveBackupServerUrl(it).isNotBlank()
            }
        }

    var selectedCredentialId by remember {
        mutableStateOf(
            prefs.getString(CloudBackupPrefs.KEY_SELECTED_CREDENTIAL_ID, "").orEmpty().ifBlank {
                serverCreds.firstOrNull()?.id.orEmpty()
            },
        )
    }

    val selectedCredential =
        remember(serverCreds, selectedCredentialId) {
            serverCreds.firstOrNull { it.id == selectedCredentialId } ?: serverCreds.firstOrNull()
        }

    val activeServerUrl =
        remember(selectedCredential) {
            selectedCredential?.let(::resolveBackupServerUrl)
                ?: prefs.getString(CloudBackupPrefs.KEY_SERVER_URL, "").orEmpty().trim()
        }
    val activeCredToken =
        remember(selectedCredential) {
            selectedCredential?.let(::resolveBackupServerToken).orEmpty()
        }
    val handle = remember { prefs.getString(CloudBackupPrefs.KEY_HANDLE, "").orEmpty() }

    LaunchedEffect(selectedCredential?.id, activeServerUrl, activeCredToken) {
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

    fun resolveActiveAuthToken(): String {
        if (activeCredToken.isNotBlank()) return activeCredToken
        val encToken = prefs.getString(CloudBackupPrefs.KEY_SESSION_TOKEN_ENC, "").orEmpty()
        return if (encToken.isNotBlank()) DatabaseEncryption.decrypt(encToken) else ""
    }

    var isConnected by remember {
        mutableStateOf(
            prefs.getString(CloudBackupPrefs.KEY_SESSION_TOKEN_ENC, "").orEmpty().isNotBlank() &&
                prefs.getString(CloudBackupPrefs.KEY_CACHED_BRK_ENC, "").orEmpty().isNotBlank(),
        )
    }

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
    val isBackupRunning =
        latestWork?.state == WorkInfo.State.RUNNING ||
            latestWork?.state == WorkInfo.State.ENQUEUED ||
            latestWork?.state == WorkInfo.State.BLOCKED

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
    val autoIncludedCredCount =
        remember(workflowDeps, preconditionCredDeps, autoIncludeDependencies) {
            if (autoIncludeDependencies) (workflowDeps.credentialIds + preconditionCredDeps).size else 0
        }
    val autoIncludedPrecCount =
        remember(workflowDeps, autoIncludeDependencies) {
            if (autoIncludeDependencies) workflowDeps.preconditionIds.size else 0
        }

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
            .putBoolean(CloudBackupPrefs.KEY_INCLUDE_WORKFLOWS, includeWorkflows)
            .putBoolean(CloudBackupPrefs.KEY_WORKFLOW_SELECTION_CUSTOM, customWorkflowSelection)
            .putStringSet(CloudBackupPrefs.KEY_SELECTED_WORKFLOW_IDS, selectedWorkflowIds)
            .putBoolean(CloudBackupPrefs.KEY_INCLUDE_PRECONDITIONS, includePreconditions)
            .putBoolean(CloudBackupPrefs.KEY_PRECONDITION_SELECTION_CUSTOM, customPreconditionSelection)
            .putStringSet(CloudBackupPrefs.KEY_SELECTED_PRECONDITION_IDS, selectedPreconditionIds)
            .putBoolean(CloudBackupPrefs.KEY_INCLUDE_CREDENTIALS, includeCredentials)
            .putBoolean(CloudBackupPrefs.KEY_CREDENTIAL_SELECTION_CUSTOM, customCredentialSelection)
            .putStringSet(CloudBackupPrefs.KEY_SELECTED_CREDENTIAL_IDS, selectedBackupCredentialIds)
            .putBoolean(CloudBackupPrefs.KEY_AUTO_INCLUDE_DEPS, autoIncludeDependencies)
            .putBoolean(CloudBackupPrefs.KEY_INCLUDE_CHATS, includeChats)
            .putBoolean(CloudBackupPrefs.KEY_INCLUDE_MEDIA, includeMedia)
            .putBoolean(CloudBackupPrefs.KEY_INCLUDE_PHOTOS, includePhotos)
            .putBoolean(CloudBackupPrefs.KEY_INCLUDE_VIDEOS, includeVideos)
            .putBoolean(CloudBackupPrefs.KEY_INCLUDE_AUDIO, includeAudio)
            .putBoolean(CloudBackupPrefs.KEY_INCLUDE_DOCS, includeDocs)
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
            scope.launch {
                isBusy = true
                statusMessage = "Exporting local .zophopbackup archive..."
                try {
                    val tmp = File(context.cacheDir, "export_${System.currentTimeMillis()}.zophopbackup")
                    val manifest = backupService.exportArchive(options = pendingLocalExportOptions ?: buildExportOptions(), outFile = tmp)
                    val exportedSize = tmp.length()
                    pendingLocalExportOptions = null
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
                    lastLocalExportMs = now
                    lastLocalExportSizeBytes = exportedSize
                    lastLocalExportMessages = manifest.messagesCount
                    lastLocalExportMedia = manifest.mediaCount
                    statusMessage = "Exported ${manifest.messagesCount} messages, ${manifest.mediaCount} media files"
                } catch (e: Exception) {
                    statusMessage = "Local export failed: ${e.message}"
                } finally {
                    isBusy = false
                }
            }
        }

    val importArchiveLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                isBusy = true
                statusMessage = "Inspecting .zophopbackup archive..."
                try {
                    val tmp = File(context.cacheDir, "import_${System.currentTimeMillis()}.zophopbackup")
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            tmp.outputStream().use { input.copyTo(it) }
                        }
                    }
                    val manifest = backupService.inspectArchive(tmp)
                    pendingLocalImportFile?.delete()
                    pendingLocalImportFile = tmp
                    pendingLocalManifest = manifest
                    statusMessage = ""
                } catch (e: Exception) {
                    statusMessage = "Could not read archive: ${e.message}"
                } finally {
                    isBusy = false
                }
            }
        }

    LaunchedEffect(isConnected, activeServerUrl, activeCredToken) {
        if (isConnected && activeServerUrl.isNotBlank()) {
            val token = resolveActiveAuthToken()
            if (token.isNotBlank()) {
                runCatching {
                    withContext(Dispatchers.IO) {
                        client.getUsage(activeServerUrl, token)
                    }
                }.onSuccess { usage ->
                    usedQuotaBytes = usage.usedBytes
                    totalQuotaBytes = usage.quotaBytes
                }
            }
        }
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
                            latestWork.progress.getString(CloudBackupWorker.KEY_PROGRESS_STAGE)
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

                // Single Unified Backup Status & Last Backup Card
                Surface(
                    color = cardContainerColor,
                    contentColor = cardContentColor,
                    shape = MaterialTheme.shapes.medium,
                    border =
                        if (!isBackupRunning && !isFailed && !isCancelled) {
                            androidx.compose.foundation.BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant,
                            )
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
                                    TextButton(
                                        onClick = {
                                            persistOptions()
                                            CloudBackupScheduler.triggerManualBackup(context, wifiOnly)
                                        },
                                    ) {
                                        Text("Retry")
                                    }
                                }
                            }
                        }

                        if (isBackupRunning) {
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
                            val err = latestWork.outputData.getString(CloudBackupWorker.KEY_ERROR) ?: "Backup failed"
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = cardContentColor,
                            )
                        }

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
                                Text(
                                    text =
                                        "${Formatter.formatShortFileSize(context, totalBytes)} uploaded " +
                                            "(${Formatter.formatShortFileSize(context, lastChatBytes)} chats, ${Formatter.formatShortFileSize(context, lastMediaBytes)} media)" +
                                            if (lastMessageCount > 0 || lastMediaCount > 0) " • $lastMessageCount messages, $lastMediaCount media" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cardSecondaryColor,
                                )
                            }
                        } else if (isSucceeded) {
                            val uploaded = latestWork.outputData.getLong("uploaded_bytes", 0L)
                            val msgs = latestWork.outputData.getInt("messages", 0)
                            val media = latestWork.outputData.getInt("media", 0)
                            Text(
                                text =
                                    "Cloud: ${Formatter.formatShortFileSize(context, uploaded)} uploaded" +
                                        if (msgs > 0 || media > 0) " • $msgs messages, $media media" else "",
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
                }

                // 1. ZopHop Server Credential (Managed in Vault)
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
                                                selectedCredentialId = cred.id
                                                persistOptions()
                                                statusMessage = "Selected Vault credential: ${cred.name}"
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
                                    onClick = {
                                        val dashUrl = "${activeServerUrl.trimEnd('/')}/account"
                                        runCatching { uriHandler.openUri(dashUrl) }
                                            .onFailure { statusMessage = "Could not open browser: ${it.message}" }
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Dashboard", maxLines = 1)
                                }
                                if (isConnected) {
                                    TextButton(
                                        onClick = {
                                            prefs.edit()
                                                .remove(CloudBackupPrefs.KEY_SESSION_TOKEN_ENC)
                                                .remove(CloudBackupPrefs.KEY_CACHED_BRK_ENC)
                                                .apply()
                                            CloudBackupScheduler.cancelPeriodic(context)
                                            isConnected = false
                                            statusMessage = "Signed out of cloud backup session"
                                        },
                                    ) {
                                        Text("Sign Out")
                                    }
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

                // 3. Schedule & Cloud Sync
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
                            Switch(checked = wifiOnly, onCheckedChange = { wifiOnly = it; persistOptions(reschedulePeriodic = true) })
                        }

                        Text("Automatic Schedule", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CloudBackupFrequency.entries.forEach { freq ->
                                FilterChip(
                                    selected = scheduleFreq == freq,
                                    onClick = { scheduleFreq = freq; persistOptions(reschedulePeriodic = true) },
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
                                onClick = {
                                    persistOptions()
                                    CloudBackupScheduler.triggerManualBackup(context, wifiOnly)
                                    statusMessage = ""
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(if (isBackupRunning) "Backing Up..." else "Back Up Now")
                            }
                            OutlinedButton(
                                enabled = isConnected && !isBusy && activeServerUrl.isNotBlank(),
                                onClick = {
                                    scope.launch {
                                        isBusy = true
                                        statusMessage = "Checking latest cloud snapshot..."
                                        try {
                                            val session = resolveActiveAuthToken()
                                            val latest =
                                                withContext(Dispatchers.IO) {
                                                    client.listSnapshots(activeServerUrl, session).maxByOrNull { it.createdAt }
                                                } ?: throw IllegalStateException("No cloud snapshots found")
                                            val brk =
                                                Base64.decode(
                                                    DatabaseEncryption.decrypt(prefs.getString(CloudBackupPrefs.KEY_CACHED_BRK_ENC, "").orEmpty()),
                                                    Base64.NO_WRAP,
                                                )
                                            val scratch = File(context.cacheDir, "cloud_inspect_scratch")
                                            val inspectedManifest =
                                                try {
                                                    withContext(Dispatchers.IO) {
                                                        CloudBackupSyncEngine(client).fetchSnapshotManifest(
                                                            serverUrl = activeServerUrl,
                                                            sessionToken = session,
                                                            brk = brk,
                                                            snapshot = latest,
                                                            scratchDir = scratch,
                                                        )
                                                    }
                                                } finally {
                                                    brk.fill(0)
                                                    scratch.deleteRecursively()
                                                }
                                            pendingRemoteManifest = inspectedManifest
                                            pendingRemoteSnapshot = latest
                                            statusMessage = ""
                                        } catch (e: Exception) {
                                            statusMessage = "Could not load snapshots: ${e.message}"
                                        } finally {
                                            isBusy = false
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Restore Latest")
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

                // 4. Local Archive (.zophopbackup)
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
                                onClick = {
                                    requireBiometricIfEnabled(
                                        title = "Unlock Local Export",
                                        subtitle = "Authenticate to export a local backup archive",
                                        onUnlocked = { showLocalExportPicker = true },
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Export File")
                            }
                            OutlinedButton(
                                enabled = !isBusy,
                                onClick = {
                                    requireBiometricIfEnabled(
                                        title = "Unlock Local Import",
                                        subtitle = "Authenticate to import a local backup archive",
                                        onUnlocked = { importArchiveLauncher.launch(arrayOf("*/*")) },
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Import File")
                            }
                        }
                    }
                }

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

    val localManifest = pendingLocalManifest
    val localFile = pendingLocalImportFile
    if (localManifest != null && localFile != null) {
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
            onDismiss = {
                localFile.delete()
                pendingLocalImportFile = null
                pendingLocalManifest = null
            },
            onConfirmRestore = { rw, rp, rc, rch, rm, strategy, pass ->
                pendingLocalImportFile = null
                pendingLocalManifest = null
                scope.launch {
                    isBusy = true
                    statusMessage = "Restoring local .zophopbackup archive..."
                    try {
                        val result =
                            backupService.importArchive(
                                archiveFile = localFile,
                                passphrase = pass.takeIf { it.isNotBlank() },
                                strategy = strategy,
                                restoreConfig = rw || rp || rc,
                                restoreChats = rch,
                                restoreMedia = rm,
                                restoreWorkflows = rw,
                                restorePreconditions = rp,
                                restoreCredentials = rc,
                            )
                        statusMessage =
                            "Restored ${result.importedWorkflowsCount} workflows, ${result.importedCredentialsCount} credentials, ${result.importedPreconditionsCount} preconditions, ${result.importedMessagesCount} messages, ${result.importedMediaCount} media"
                    } catch (e: Exception) {
                        statusMessage = "Local restore failed: ${e.message}"
                    } finally {
                        localFile.delete()
                        isBusy = false
                    }
                }
            },
        )
    }

    pendingRemoteSnapshot?.let { snap ->
        val remoteMan = pendingRemoteManifest
        val remoteHasLegacyConfig =
            remoteMan != null &&
                remoteMan.includesConfig &&
                remoteMan.configObjectKey.isNotBlank() &&
                remoteMan.workflowsCount == 0 &&
                remoteMan.preconditionsCount == 0 &&
                remoteMan.credentialsCount == 0
        val summaryText =
            if (remoteMan != null) {
                if (remoteHasLegacyConfig) {
                    "Config included, ${remoteMan.messagesCount} messages, ${remoteMan.mediaCount} media"
                } else {
                    "${remoteMan.workflowsCount} workflows, ${remoteMan.preconditionsCount} preconditions, " +
                        "${remoteMan.credentialsCount} credentials, ${remoteMan.messagesCount} messages, ${remoteMan.mediaCount} media"
                }
            } else {
                "Snapshot from ${DateUtils.getRelativeTimeSpanString(snap.createdAt)} (${snap.messageCount} messages, ${snap.mediaCount} media)"
            }
        RestoreOptionsDialog(
            title = "Restore Cloud Snapshot",
            summary = summaryText,
            requiresPassphrase = false,
            initialPassphrase = "",
            hasWorkflows = remoteMan == null || remoteHasLegacyConfig || (remoteMan.includesConfig && remoteMan.workflowsCount > 0),
            hasPreconditions = remoteMan == null || remoteHasLegacyConfig || (remoteMan.includesConfig && remoteMan.preconditionsCount > 0),
            hasCredentials = remoteMan == null || remoteHasLegacyConfig || (remoteMan.includesConfig && remoteMan.credentialsCount > 0),
            hasChats = remoteMan == null || (remoteMan.includesChats && remoteMan.messagesCount > 0),
            hasMedia = remoteMan == null || (remoteMan.includesMedia && remoteMan.mediaCount > 0),
            workflowsCount = if (remoteHasLegacyConfig) null else remoteMan?.workflowsCount?.takeIf { remoteMan.includesConfig },
            preconditionsCount = if (remoteHasLegacyConfig) null else remoteMan?.preconditionsCount?.takeIf { remoteMan.includesConfig },
            credentialsCount = if (remoteHasLegacyConfig) null else remoteMan?.credentialsCount?.takeIf { remoteMan.includesConfig },
            messagesCount = remoteMan?.messagesCount?.takeIf { remoteMan.includesChats } ?: snap.messageCount,
            mediaCount = remoteMan?.mediaCount?.takeIf { remoteMan.includesMedia } ?: snap.mediaCount,
            onDismiss = {
                pendingRemoteSnapshot = null
                pendingRemoteManifest = null
            },
            onConfirmRestore = { rw, rp, rc, rch, rm, strategy, _ ->
                pendingRemoteSnapshot = null
                pendingRemoteManifest = null
                scope.launch {
                    isBusy = true
                    statusMessage = "Restoring cloud snapshot..."
                    try {
                        val session = resolveActiveAuthToken()
                        val brk = Base64.decode(DatabaseEncryption.decrypt(prefs.getString(CloudBackupPrefs.KEY_CACHED_BRK_ENC, "").orEmpty()), Base64.NO_WRAP)
                        val scratch = File(context.cacheDir, "cloud_restore_scratch")
                        val res =
                            withContext(Dispatchers.IO) {
                                CloudBackupSyncEngine(client).restoreSnapshot(
                                    bridge = backupBridge,
                                    serverUrl = activeServerUrl,
                                    sessionToken = session,
                                    brk = brk,
                                    snapshot = snap,
                                    scratchDir = scratch,
                                    restoreConfig = rw || rp || rc,
                                    restoreChats = rch,
                                    restoreMedia = rm,
                                    strategy = strategy,
                                    restoreWorkflows = rw,
                                    restorePreconditions = rp,
                                    restoreCredentials = rc,
                                )
                            }
                        brk.fill(0)
                        scratch.deleteRecursively()
                        statusMessage =
                            "Restored ${res.importedWorkflowsCount} workflows, ${res.importedCredentialsCount} credentials, ${res.importedPreconditionsCount} preconditions, ${res.importedMessagesCount} messages, ${res.importedMediaCount} media"
                    } catch (e: Exception) {
                        statusMessage = "Restore failed: ${e.message}"
                    } finally {
                        isBusy = false
                    }
                }
            },
        )
    }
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

    fun countSubtitle(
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
                            enabled = (!requiresPassphrase || passphrase.isNotBlank()) && selectedCount > 0,
                            onClick = {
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
                            modifier = Modifier.weight(1.3f),
                        ) {
                            Text(if (selectedCount > 0) "Restore ($selectedCount)" else "Restore")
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

                // Quick presets
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = allAvailableSelected && selectedCount > 0,
                        onClick = {
                            restoreWorkflows = hasWorkflows
                            restorePreconditions = hasPreconditions
                            restoreCredentials = hasCredentials
                            restoreChats = hasChats
                            restoreMedia = hasMedia
                        },
                        label = { Text("Restore All") },
                    )
                    if (hasChats || hasMedia) {
                        FilterChip(
                            selected = chatsOnlySelected,
                            onClick = {
                                restoreWorkflows = false
                                restorePreconditions = false
                                restoreCredentials = false
                                restoreChats = hasChats
                                restoreMedia = hasMedia
                            },
                            label = { Text("Chats Only") },
                        )
                    }
                    if (hasWorkflows || hasPreconditions || hasCredentials) {
                        FilterChip(
                            selected = automationOnlySelected,
                            onClick = {
                                restoreWorkflows = hasWorkflows
                                restorePreconditions = hasPreconditions
                                restoreCredentials = hasCredentials
                                restoreChats = false
                                restoreMedia = false
                            },
                            label = { Text("Automation Only") },
                        )
                    }
                }

                // Automation group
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
                            onCheckedChange = { restoreWorkflows = it },
                        )
                        HorizontalDivider()
                        BackupCategoryToggleRow(
                            icon = Icons.Default.Shield,
                            title = "Preconditions",
                            subtitle = countSubtitle(hasPreconditions, preconditionsCount, "precondition", "preconditions", "Included in backup"),
                            checked = restorePreconditions,
                            enabled = hasPreconditions,
                            onCheckedChange = { restorePreconditions = it },
                        )
                        HorizontalDivider()
                        BackupCategoryToggleRow(
                            icon = Icons.Default.Key,
                            title = "Credentials",
                            subtitle = countSubtitle(hasCredentials, credentialsCount, "credential", "credentials", "Included in backup"),
                            checked = restoreCredentials,
                            enabled = hasCredentials,
                            onCheckedChange = { restoreCredentials = it },
                        )
                    }
                }

                // Messaging group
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
                            onCheckedChange = { restoreChats = it },
                        )
                        HorizontalDivider()
                        BackupCategoryToggleRow(
                            icon = Icons.Default.PhotoLibrary,
                            title = "Chat Media",
                            subtitle = countSubtitle(hasMedia, mediaCount, "file", "files", "Photos, videos, audio & docs"),
                            checked = restoreMedia,
                            enabled = hasMedia,
                            onCheckedChange = { restoreMedia = it },
                        )
                    }
                }

                // Conflict Resolution cards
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
                            onClick = { strategy = ImportConflictStrategy.SKIP_EXISTING },
                        )
                        ConflictOptionCard(
                            selected = strategy == ImportConflictStrategy.KEEP_BOTH,
                            title = "Keep both",
                            badge = null,
                            description = "Keeps your current items and imports conflicting items as copies.",
                            onClick = { strategy = ImportConflictStrategy.KEEP_BOTH },
                        )
                        ConflictOptionCard(
                            selected = strategy == ImportConflictStrategy.OVERWRITE,
                            title = "Overwrite existing",
                            badge = null,
                            description = "Replaces local items and chat messages with the backup's version.",
                            onClick = { strategy = ImportConflictStrategy.OVERWRITE },
                        )
                    }
                }

                if (requiresPassphrase) {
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
                                onValueChange = { passphrase = it },
                                label = { Text("Archive Passphrase / Recovery Key") },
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

    val summaryParts =
        buildList {
            if (includeWorkflows && allWorkflows.isNotEmpty()) {
                val n = if (customWorkflowSelection) selectedWorkflowIds.size else allWorkflows.size
                if (n > 0) add(if (!customWorkflowSelection) "All $n workflows" else "$n workflow(s)")
            }
            if (includePreconditions && allPreconditions.isNotEmpty()) {
                val n = if (customPreconditionSelection) selectedPreconditionIds.size else allPreconditions.size
                if (n > 0) add(if (!customPreconditionSelection) "All $n preconditions" else "$n precondition(s)")
            }
            if (includeCredentials && allVaultCredentials.isNotEmpty()) {
                val n = if (customCredentialSelection) selectedCredentialIds.size else allVaultCredentials.size
                if (n > 0) add(if (!customCredentialSelection) "All $n credentials" else "$n credential(s)")
            }
            if (includeChats) add("Chats")
            if (includeMedia) add("Media")
        }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Quick Presets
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

        // Automation group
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
                    subtitle = formatCategorySubtitle(allWorkflows.size, includeWorkflows, customWorkflowSelection, selectedWorkflowIds.size),
                    checked = includeWorkflows,
                    enabled = allWorkflows.isNotEmpty(),
                    onCheckedChange = { onUpdate(current.copy(includeWorkflows = it)) },
                    actionLabel =
                        if (includeWorkflows && allWorkflows.isNotEmpty()) {
                            if (customWorkflowSelection) "Edit" else "Choose"
                        } else {
                            null
                        },
                    onActionClick = {
                        if (!customWorkflowSelection && selectedWorkflowIds.isEmpty()) {
                            onUpdate(current.copy(selectedWorkflowIds = allWorkflows.map { it.id }.toSet()))
                        }
                        activePicker = BackupPickerTarget.WORKFLOWS
                    },
                )
                HorizontalDivider()
                BackupCategoryToggleRow(
                    icon = Icons.Default.Shield,
                    title = "Preconditions",
                    subtitle = formatCategorySubtitle(allPreconditions.size, includePreconditions, customPreconditionSelection, selectedPreconditionIds.size),
                    checked = includePreconditions,
                    enabled = allPreconditions.isNotEmpty(),
                    onCheckedChange = { onUpdate(current.copy(includePreconditions = it)) },
                    actionLabel =
                        if (includePreconditions && allPreconditions.isNotEmpty()) {
                            if (customPreconditionSelection) "Edit" else "Choose"
                        } else {
                            null
                        },
                    onActionClick = {
                        if (!customPreconditionSelection && selectedPreconditionIds.isEmpty()) {
                            onUpdate(current.copy(selectedPreconditionIds = allPreconditions.map { it.id }.toSet()))
                        }
                        activePicker = BackupPickerTarget.PRECONDITIONS
                    },
                )
                HorizontalDivider()
                BackupCategoryToggleRow(
                    icon = Icons.Default.Key,
                    title = "Credentials",
                    subtitle = formatCategorySubtitle(allVaultCredentials.size, includeCredentials, customCredentialSelection, selectedCredentialIds.size),
                    checked = includeCredentials,
                    enabled = allVaultCredentials.isNotEmpty(),
                    onCheckedChange = { onUpdate(current.copy(includeCredentials = it)) },
                    actionLabel =
                        if (includeCredentials && allVaultCredentials.isNotEmpty()) {
                            if (customCredentialSelection) "Edit" else "Choose"
                        } else {
                            null
                        },
                    onActionClick = {
                        if (!customCredentialSelection && selectedCredentialIds.isEmpty()) {
                            onUpdate(current.copy(selectedCredentialIds = allVaultCredentials.map { it.id }.toSet()))
                        }
                        activePicker = BackupPickerTarget.CREDENTIALS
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
                                if (autoIncludeDependencies) {
                                    "Adds $autoIncludedPrecCount precondition(s) & $autoIncludedCredCount credential(s) referenced by selected items"
                                } else {
                                    "Only backs up explicitly selected items"
                                },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = autoIncludeDependencies,
                        onCheckedChange = { onUpdate(current.copy(autoIncludeDependencies = it)) },
                    )
                }
            }
        }

        // Messaging group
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
                    subtitle = if (includeChats) chatsSubtitle else "Not included",
                    checked = includeChats,
                    onCheckedChange = { onUpdate(current.copy(includeChats = it)) },
                )
                HorizontalDivider()
                BackupCategoryToggleRow(
                    icon = Icons.Default.PhotoLibrary,
                    title = "Chat Media",
                    subtitle = if (includeMedia) mediaSubtitle else "Not included",
                    checked = includeMedia,
                    onCheckedChange = { onUpdate(current.copy(includeMedia = it)) },
                )
                if (includeMedia) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(start = 40.dp),
                    ) {
                        FilterChip(
                            selected = includePhotos,
                            onClick = { onUpdate(current.copy(includePhotos = !includePhotos)) },
                            label = { Text("Photos") },
                        )
                        FilterChip(
                            selected = includeVideos,
                            onClick = { onUpdate(current.copy(includeVideos = !includeVideos)) },
                            label = { Text("Videos") },
                        )
                        FilterChip(
                            selected = includeAudio,
                            onClick = { onUpdate(current.copy(includeAudio = !includeAudio)) },
                            label = { Text("Audio") },
                        )
                        FilterChip(
                            selected = includeDocs,
                            onClick = { onUpdate(current.copy(includeDocs = !includeDocs)) },
                            label = { Text("Docs") },
                        )
                    }
                }
            }
        }
    }

    when (activePicker) {
        BackupPickerTarget.WORKFLOWS -> {
            BackupItemPickerDialog(
                title = "Select Workflows",
                items = allWorkflows.map { it.id to it.name },
                initialSelectedIds = if (customWorkflowSelection) selectedWorkflowIds else allWorkflows.map { it.id }.toSet(),
                onDismiss = { activePicker = null },
                onDone = { ids ->
                    val allIds = allWorkflows.map { it.id }.toSet()
                    val isCustom = ids.size < allIds.size
                    onUpdate(
                        current.copy(
                            includeWorkflows = ids.isNotEmpty(),
                            customWorkflowSelection = isCustom,
                            selectedWorkflowIds = if (isCustom) ids else emptySet(),
                        ),
                    )
                    activePicker = null
                },
            )
        }
        BackupPickerTarget.PRECONDITIONS -> {
            BackupItemPickerDialog(
                title = "Select Preconditions",
                items = allPreconditions.map { it.id to it.name },
                initialSelectedIds = if (customPreconditionSelection) selectedPreconditionIds else allPreconditions.map { it.id }.toSet(),
                onDismiss = { activePicker = null },
                onDone = { ids ->
                    val allIds = allPreconditions.map { it.id }.toSet()
                    val isCustom = ids.size < allIds.size
                    onUpdate(
                        current.copy(
                            includePreconditions = ids.isNotEmpty(),
                            customPreconditionSelection = isCustom,
                            selectedPreconditionIds = if (isCustom) ids else emptySet(),
                        ),
                    )
                    activePicker = null
                },
            )
        }
        BackupPickerTarget.CREDENTIALS -> {
            BackupItemPickerDialog(
                title = "Select Credentials",
                items = allVaultCredentials.map { it.id to "${it.name} (${it.type})" },
                initialSelectedIds = if (customCredentialSelection) selectedCredentialIds else allVaultCredentials.map { it.id }.toSet(),
                onDismiss = { activePicker = null },
                onDone = { ids ->
                    val allIds = allVaultCredentials.map { it.id }.toSet()
                    val isCustom = ids.size < allIds.size
                    onUpdate(
                        current.copy(
                            includeCredentials = ids.isNotEmpty(),
                            customCredentialSelection = isCustom,
                            selectedCredentialIds = if (isCustom) ids else emptySet(),
                        ),
                    )
                    activePicker = null
                },
            )
        }
        null -> Unit
    }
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
