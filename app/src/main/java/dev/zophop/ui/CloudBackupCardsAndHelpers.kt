package dev.zophop.ui

import android.content.Context
import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import android.util.Base64
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import dev.zophop.data.DatabaseEncryption
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.feature.backup.BackupArchiveManifest
import dev.zophop.feature.backup.BackupBridge
import dev.zophop.feature.backup.BackupService
import dev.zophop.feature.backup.CloudBackupClient
import dev.zophop.feature.backup.CloudBackupSyncEngine
import dev.zophop.feature.backup.CloudSnapshotManifest
import dev.zophop.feature.backup.CloudSnapshotRecord
import dev.zophop.feature.backup.ExportOptions
import dev.zophop.feature.backup.ImportConflictStrategy
import dev.zophop.ui.credentials.resolveBackupServerUrl
import dev.zophop.worker.backup.CloudBackupFrequency
import dev.zophop.worker.backup.CloudBackupPrefs
import dev.zophop.worker.backup.CloudBackupScheduler
import dev.zophop.worker.backup.CloudBackupWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

internal fun formatRestoreResultMessage(res: dev.zophop.feature.backup.ImportResult): String =
    buildString {
        append("Restored ${res.importedWorkflowsCount} workflows, ${res.importedCredentialsCount} credentials, ")
        append("${res.importedPreconditionsCount} preconditions, ${res.importedMessagesCount} messages, ${res.importedMediaCount} media")
        if (res.importedMiniAppSectionsCount > 0) {
            append(", ${res.importedMiniAppSectionsCount} mini app(s)")
        }
        if (res.warnings.isNotEmpty()) {
            append("\nWarnings: ${res.warnings.joinToString(" • ")}")
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CloudBackupTopBar(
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

internal fun resolveActiveServerUrl(
    selectedCredential: Credential?,
    prefs: android.content.SharedPreferences,
): String =
    selectedCredential?.let(::resolveBackupServerUrl)
        ?: prefs.getString(CloudBackupPrefs.KEY_SERVER_URL, "").orEmpty().trim()

internal fun filterServerCredentials(availableCredentials: List<Credential>): List<Credential> =
    availableCredentials.filter {
        it.type.equals(CredentialType.BLOB_AUTH, ignoreCase = true) &&
            resolveBackupServerUrl(it).isNotBlank()
    }

internal fun resolveInitialCredentialId(
    prefs: android.content.SharedPreferences,
    serverCreds: List<Credential>,
): String =
    prefs.getString(CloudBackupPrefs.KEY_SELECTED_CREDENTIAL_ID, "").orEmpty().ifBlank {
        serverCreds.firstOrNull()?.id.orEmpty()
    }

internal fun isWorkActive(latestWork: WorkInfo?): Boolean =
    latestWork?.state in setOf(WorkInfo.State.RUNNING, WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED)

internal fun hasActiveCloudSession(prefs: android.content.SharedPreferences): Boolean =
    prefs.getString(CloudBackupPrefs.KEY_SESSION_TOKEN_ENC, "").orEmpty().isNotBlank() &&
        prefs.getString(CloudBackupPrefs.KEY_CACHED_BRK_ENC, "").orEmpty().isNotBlank()

internal fun resolveCloudAuthToken(
    prefs: android.content.SharedPreferences,
    activeCredToken: String,
): String {
    if (activeCredToken.isNotBlank()) return activeCredToken
    val encToken = prefs.getString(CloudBackupPrefs.KEY_SESSION_TOKEN_ENC, "").orEmpty()
    return if (encToken.isNotBlank()) DatabaseEncryption.decrypt(encToken) else ""
}

internal suspend fun fetchCloudUsage(
    client: CloudBackupClient,
    serverUrl: String,
    token: String,
) = if (token.isNotBlank()) {
    runCatching { withContext(Dispatchers.IO) { client.getUsage(serverUrl, token) } }.getOrNull()
} else {
    null
}

@Composable
internal fun BackupStatusCard(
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
internal fun BackupStatusSummaryDetails(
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
internal fun ServerCredentialCard(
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
internal fun ScheduleAndSyncCard(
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
internal fun LocalArchiveCard(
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
internal fun LocalRestoreDialogHost(
    localManifest: BackupArchiveManifest,
    onDismiss: () -> Unit,
    onConfirmRestore: (
        restoreWorkflows: Boolean,
        restorePreconditions: Boolean,
        restoreCredentials: Boolean,
        restoreChats: Boolean,
        restoreMedia: Boolean,
        restoreMiniApps: Boolean,
        selectedMiniAppIds: Set<String>?,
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
    val miniAppSummary =
        if (localManifest.includesMiniApps && localManifest.miniAppCount > 0) {
            ", ${localManifest.miniAppCount} mini app(s)"
        } else {
            ""
        }
    val summaryText =
        if (hasLegacyUnknownConfig) {
            "Config included (unlock to read items), ${localManifest.messagesCount} messages, ${localManifest.mediaCount} media$miniAppSummary"
        } else {
            "${localManifest.workflowsCount} workflows, ${localManifest.preconditionsCount} preconditions, " +
                "${localManifest.credentialsCount} credentials, ${localManifest.messagesCount} messages, ${localManifest.mediaCount} media$miniAppSummary"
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
        hasMiniApps = localManifest.includesMiniApps && localManifest.miniAppCount > 0,
        workflowsCount = if (hasLegacyUnknownConfig) null else localManifest.workflowsCount.takeIf { localManifest.includesConfig },
        preconditionsCount = if (hasLegacyUnknownConfig) null else localManifest.preconditionsCount.takeIf { localManifest.includesConfig },
        credentialsCount = if (hasLegacyUnknownConfig) null else localManifest.credentialsCount.takeIf { localManifest.includesConfig },
        messagesCount = localManifest.messagesCount.takeIf { localManifest.includesChats },
        mediaCount = localManifest.mediaCount.takeIf { localManifest.includesMedia },
        miniAppsCount = localManifest.miniAppCount.takeIf { localManifest.includesMiniApps },
        miniAppIds = localManifest.miniAppIds,
        onDismiss = onDismiss,
        onConfirmRestore = onConfirmRestore,
    )
}

@Composable
internal fun RemoteRestoreDialogHost(
    snap: CloudSnapshotRecord,
    remoteMan: CloudSnapshotManifest?,
    onDismiss: () -> Unit,
    onConfirmRestore: (
        restoreWorkflows: Boolean,
        restorePreconditions: Boolean,
        restoreCredentials: Boolean,
        restoreChats: Boolean,
        restoreMedia: Boolean,
        restoreMiniApps: Boolean,
        selectedMiniAppIds: Set<String>?,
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
        hasMiniApps = remoteMan?.includesMiniApps == true && remoteMan.miniAppCount > 0,
        workflowsCount = if (remoteHasLegacyConfig) null else remoteMan?.workflowsCount?.takeIf { remoteMan.includesConfig },
        preconditionsCount = if (remoteHasLegacyConfig) null else remoteMan?.preconditionsCount?.takeIf { remoteMan.includesConfig },
        credentialsCount = if (remoteHasLegacyConfig) null else remoteMan?.credentialsCount?.takeIf { remoteMan.includesConfig },
        messagesCount = remoteMan?.messagesCount?.takeIf { remoteMan.includesChats } ?: snap.messageCount,
        mediaCount = remoteMan?.mediaCount?.takeIf { remoteMan.includesMedia } ?: snap.mediaCount,
        miniAppsCount = remoteMan?.miniAppCount?.takeIf { remoteMan.includesMiniApps },
        miniAppIds = remoteMan?.miniAppIds.orEmpty(),
        onDismiss = onDismiss,
        onConfirmRestore = { rw, rp, rc, rch, rm, rma, selectedIds, strategy, _ ->
            onConfirmRestore(rw, rp, rc, rch, rm, rma, selectedIds, strategy)
        },
    )
}

internal fun isLegacyRemoteConfig(remoteMan: CloudSnapshotManifest?): Boolean =
    remoteMan != null &&
        remoteMan.includesConfig &&
        remoteMan.configObjectKey.isNotBlank() &&
        remoteMan.workflowsCount == 0 &&
        remoteMan.preconditionsCount == 0 &&
        remoteMan.credentialsCount == 0

internal fun snapshotCreatedAtMs(createdAt: Long): Long =
    if (createdAt in 1L until 10_000_000_000L) createdAt * 1000L else createdAt

internal fun buildRemoteRestoreSummary(
    snap: CloudSnapshotRecord,
    remoteMan: CloudSnapshotManifest?,
    remoteHasLegacyConfig: Boolean,
): String {
    val miniAppPart =
        if (remoteMan?.includesMiniApps == true && remoteMan.miniAppCount > 0) {
            ", ${remoteMan.miniAppCount} mini app(s)"
        } else {
            ""
        }
    return when {
        remoteMan == null ->
            "Snapshot from ${DateUtils.getRelativeTimeSpanString(snapshotCreatedAtMs(snap.createdAt))} (${snap.messageCount} messages, ${snap.mediaCount} media)"
        remoteHasLegacyConfig ->
            "Config included, ${remoteMan.messagesCount} messages, ${remoteMan.mediaCount} media$miniAppPart"
        else ->
            "${remoteMan.workflowsCount} workflows, ${remoteMan.preconditionsCount} preconditions, " +
                "${remoteMan.credentialsCount} credentials, ${remoteMan.messagesCount} messages, ${remoteMan.mediaCount} media$miniAppPart"
    }
}

internal data class LocalExportOutcome(
    val exportedAtMs: Long,
    val sizeBytes: Long,
    val messagesCount: Int,
    val mediaCount: Int,
)

internal suspend fun exportArchiveToUri(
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

internal suspend fun stageArchiveFromUri(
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

internal suspend fun restoreRemoteCloudSnapshot(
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
    restoreMiniApps: Boolean = true,
    selectedMiniAppIds: Set<String>? = null,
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
                restoreMiniApps = restoreMiniApps,
                selectedMiniAppIds = selectedMiniAppIds,
            )
        }
    } finally {
        brk.fill(0)
        scratch.deleteRecursively()
    }
}
