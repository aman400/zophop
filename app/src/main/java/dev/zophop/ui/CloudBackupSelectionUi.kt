package dev.zophop.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.data.DatabaseEncryption
import dev.zophop.data.PreconditionEntity
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.Workflow
import dev.zophop.feature.backup.BackupDependencyResolver
import dev.zophop.feature.backup.ExportOptions
import dev.zophop.feature.backup.ImportConflictStrategy
import dev.zophop.feature.backup.MediaBackupFilter
import dev.zophop.feature.backup.MiniAppBackupInfo
import dev.zophop.plugin.api.miniapp.MiniAppBackupPolicy
import dev.zophop.plugin.api.miniapp.MiniAppRegistry
import dev.zophop.ui.credentials.resolveBackupServerToken
import dev.zophop.ui.credentials.resolveBackupServerUrl
import dev.zophop.worker.backup.CloudBackupFrequency
import dev.zophop.worker.backup.CloudBackupPrefs
import dev.zophop.worker.backup.CloudBackupScheduler
import kotlinx.coroutines.flow.filter

internal data class BackupSelectionState(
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
    val includeMiniApps: Boolean = true,
    val customMiniAppSelection: Boolean = false,
    val selectedMiniAppIds: Set<String> = emptySet(),
) {
    fun hasAnySelection(
        totalWorkflows: Int,
        totalPreconditions: Int,
        totalCredentials: Int,
        totalMiniApps: Int = 0,
    ): Boolean {
        val wfSelected = includeWorkflows && totalWorkflows > 0 && (!customWorkflowSelection || selectedWorkflowIds.isNotEmpty())
        val precSelected = includePreconditions && totalPreconditions > 0 && (!customPreconditionSelection || selectedPreconditionIds.isNotEmpty())
        val credSelected = includeCredentials && totalCredentials > 0 && (!customCredentialSelection || selectedCredentialIds.isNotEmpty())
        val mediaSelected = includeMedia && (includePhotos || includeVideos || includeAudio || includeDocs)
        val miniAppSelected = includeMiniApps && totalMiniApps > 0 && (!customMiniAppSelection || selectedMiniAppIds.isNotEmpty())
        return wfSelected || precSelected || credSelected || includeChats || mediaSelected || miniAppSelected
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun RestoreOptionsDialog(
    title: String,
    summary: String,
    requiresPassphrase: Boolean,
    initialPassphrase: String,
    hasWorkflows: Boolean,
    hasPreconditions: Boolean,
    hasCredentials: Boolean,
    hasChats: Boolean,
    hasMedia: Boolean,
    hasMiniApps: Boolean = false,
    workflowsCount: Int? = null,
    preconditionsCount: Int? = null,
    credentialsCount: Int? = null,
    messagesCount: Int? = null,
    mediaCount: Int? = null,
    miniAppsCount: Int? = null,
    miniAppIds: List<String> = emptyList(),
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
    var restoreWorkflows by remember { mutableStateOf(hasWorkflows) }
    var restorePreconditions by remember { mutableStateOf(hasPreconditions) }
    var restoreCredentials by remember { mutableStateOf(hasCredentials) }
    var restoreChats by remember { mutableStateOf(hasChats) }
    var restoreMedia by remember { mutableStateOf(hasMedia) }
    var restoreMiniApps by remember { mutableStateOf(hasMiniApps) }
    var selectedMiniAppIds by remember(miniAppIds) { mutableStateOf(miniAppIds.toSet()) }
    var strategy by remember { mutableStateOf(ImportConflictStrategy.SKIP_EXISTING) }
    var passphrase by remember { mutableStateOf(initialPassphrase) }
    var showPassphrase by remember { mutableStateOf(false) }

    val summaryState =
        computeRestoreSelectionSummary(
            hasWorkflows = hasWorkflows,
            hasPreconditions = hasPreconditions,
            hasCredentials = hasCredentials,
            hasChats = hasChats,
            hasMedia = hasMedia,
            hasMiniApps = hasMiniApps,
            miniAppIds = miniAppIds,
            restoreWorkflows = restoreWorkflows,
            restorePreconditions = restorePreconditions,
            restoreCredentials = restoreCredentials,
            restoreChats = restoreChats,
            restoreMedia = restoreMedia,
            restoreMiniApps = restoreMiniApps,
            selectedMiniAppIds = selectedMiniAppIds,
        )
    val effectiveRestoreMiniApps = summaryState.effectiveRestoreMiniApps
    val selectedCount = summaryState.selectedCount
    val allAvailableSelected = summaryState.allAvailableSelected
    val chatsOnlySelected = summaryState.chatsOnlySelected
    val automationOnlySelected = summaryState.automationOnlySelected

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
                            effectiveRestoreMiniApps,
                            if (effectiveRestoreMiniApps && miniAppIds.isNotEmpty()) selectedMiniAppIds else null,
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
                        restoreMiniApps = hasMiniApps
                        selectedMiniAppIds = miniAppIds.toSet()
                    },
                    onSelectChatsOnly = {
                        restoreWorkflows = false
                        restorePreconditions = false
                        restoreCredentials = false
                        restoreChats = hasChats
                        restoreMedia = hasMedia
                        restoreMiniApps = false
                    },
                    onSelectAutomationOnly = {
                        restoreWorkflows = hasWorkflows
                        restorePreconditions = hasPreconditions
                        restoreCredentials = hasCredentials
                        restoreChats = false
                        restoreMedia = false
                        restoreMiniApps = false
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

                if (hasMiniApps) {
                    RestoreMiniAppsCard(
                        miniAppsCount = miniAppsCount,
                        miniAppIds = miniAppIds,
                        restoreMiniApps = restoreMiniApps,
                        selectedMiniAppIds = selectedMiniAppIds,
                        onToggleMiniApps = { enabled ->
                            restoreMiniApps = enabled
                            if (enabled && selectedMiniAppIds.isEmpty()) {
                                selectedMiniAppIds = miniAppIds.toSet()
                            }
                        },
                        onToggleMiniAppId = { appId ->
                            val next =
                                if (appId in selectedMiniAppIds) {
                                    selectedMiniAppIds - appId
                                } else {
                                    selectedMiniAppIds + appId
                                }
                            selectedMiniAppIds = next
                            restoreMiniApps = next.isNotEmpty()
                        },
                    )
                }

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

internal fun formatRestoreCountSubtitle(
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
internal fun RestoreOptionsTopBar(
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
internal fun RestoreOptionsBottomBar(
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
internal fun RestoreContentsSummaryCard(summary: String) {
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
internal fun RestoreQuickPresetsRow(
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
internal fun RestoreAutomationCard(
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
internal fun RestoreMessagingCard(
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
internal fun RestoreConflictCard(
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
internal fun RestorePassphraseCard(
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
internal fun LocalArchiveExportDialog(
    allWorkflows: List<Workflow>,
    allPreconditions: List<PreconditionEntity>,
    allVaultCredentials: List<Credential>,
    allMiniApps: List<MiniAppBackupInfo> = emptyList(),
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
                includeMiniApps = true,
                customMiniAppSelection = false,
                selectedMiniAppIds = emptySet(),
            ),
        )
    }
    var showOptInUnencryptedWarning by remember { mutableStateOf(false) }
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
    val hasAnySelection = selection.hasAnySelection(allWorkflows.size, allPreconditions.size, allVaultCredentials.size, allMiniApps.size)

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
                                val selectedOptInApps = findSelectedOptInMiniApps(allMiniApps, selection)
                                if (passphrase.isBlank() && selectedOptInApps.isNotEmpty()) {
                                    showOptInUnencryptedWarning = true
                                } else {
                                    onConfirmExport(buildLocalExportOptions(selection, passphrase, allowOptInUnencrypted = false))
                                }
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
                    allMiniApps = allMiniApps,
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
                    includeMiniApps = selection.includeMiniApps,
                    customMiniAppSelection = selection.customMiniAppSelection,
                    selectedMiniAppIds = selection.selectedMiniAppIds,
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

    if (showOptInUnencryptedWarning) {
        OptInUnencryptedExportDialog(
            sensitiveNames = findSelectedOptInMiniApps(allMiniApps, selection).joinToString(", ") { it.displayName },
            onConfirm = {
                showOptInUnencryptedWarning = false
                onConfirmExport(buildLocalExportOptions(selection, passphrase = "", allowOptInUnencrypted = true))
            },
            onDismiss = { showOptInUnencryptedWarning = false },
        )
    }
}

private data class RestoreSelectionSummary(
    val effectiveRestoreMiniApps: Boolean,
    val selectedCount: Int,
    val allAvailableSelected: Boolean,
    val chatsOnlySelected: Boolean,
    val automationOnlySelected: Boolean,
)

private fun computeRestoreSelectionSummary(
    hasWorkflows: Boolean,
    hasPreconditions: Boolean,
    hasCredentials: Boolean,
    hasChats: Boolean,
    hasMedia: Boolean,
    hasMiniApps: Boolean,
    miniAppIds: List<String>,
    restoreWorkflows: Boolean,
    restorePreconditions: Boolean,
    restoreCredentials: Boolean,
    restoreChats: Boolean,
    restoreMedia: Boolean,
    restoreMiniApps: Boolean,
    selectedMiniAppIds: Set<String>,
): RestoreSelectionSummary {
    val effectiveMiniApps = restoreMiniApps && (miniAppIds.isEmpty() || selectedMiniAppIds.isNotEmpty())
    val hasAnyCore = restoreWorkflows || restorePreconditions || restoreCredentials
    val hasAnyMessaging = restoreChats || restoreMedia
    val miniAppsComplete = !hasMiniApps || (restoreMiniApps && (miniAppIds.isEmpty() || selectedMiniAppIds.size == miniAppIds.size))
    return RestoreSelectionSummary(
        effectiveRestoreMiniApps = effectiveMiniApps,
        selectedCount =
            listOf(restoreWorkflows, restorePreconditions, restoreCredentials, restoreChats, restoreMedia, effectiveMiniApps)
                .count { it },
        allAvailableSelected =
            (!hasWorkflows || restoreWorkflows) &&
                (!hasPreconditions || restorePreconditions) &&
                (!hasCredentials || restoreCredentials) &&
                (!hasChats || restoreChats) &&
                (!hasMedia || restoreMedia) &&
                miniAppsComplete,
        chatsOnlySelected = !hasAnyCore && !effectiveMiniApps && hasAnyMessaging,
        automationOnlySelected = hasAnyCore && !hasAnyMessaging && !effectiveMiniApps,
    )
}

private fun findSelectedOptInMiniApps(
    allMiniApps: List<MiniAppBackupInfo>,
    selection: BackupSelectionState,
): List<MiniAppBackupInfo> =
    if (!selection.includeMiniApps || !selection.customMiniAppSelection) {
        emptyList()
    } else {
        allMiniApps.filter { app ->
            app.policy == MiniAppBackupPolicy.OPT_IN_ENCRYPTED && app.appId in selection.selectedMiniAppIds
        }
    }

private fun buildLocalExportOptions(
    selection: BackupSelectionState,
    passphrase: String,
    allowOptInUnencrypted: Boolean,
): ExportOptions =
    ExportOptions(
        includeWorkflows = selection.includeWorkflows,
        includeCredentials = selection.includeCredentials,
        includePreconditions = selection.includePreconditions,
        includeMiniApps = selection.includeMiniApps,
        selectedWorkflowIds = if (selection.customWorkflowSelection) selection.selectedWorkflowIds else null,
        selectedCredentialIds = if (selection.customCredentialSelection) selection.selectedCredentialIds else null,
        selectedPreconditionIds = if (selection.customPreconditionSelection) selection.selectedPreconditionIds else null,
        selectedMiniAppIds = if (selection.customMiniAppSelection) selection.selectedMiniAppIds else null,
        autoIncludeDependencies = selection.autoIncludeDependencies,
        includeChats = selection.includeChats,
        includeMedia = selection.includeMedia,
        mediaFilter = MediaBackupFilter(selection.includePhotos, selection.includeVideos, selection.includeAudio, selection.includeDocs),
        encryptSecrets = passphrase.isNotBlank(),
        password = passphrase.takeIf { it.isNotBlank() },
        allowOptInEncryptedUnencrypted = allowOptInUnencrypted,
    )

@Composable
private fun OptInUnencryptedExportDialog(
    sensitiveNames: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export Sensitive Mini-App Data Unencrypted?") },
        text = {
            Text(
                "$sensitiveNames contains sensitive data marked for encrypted backups. " +
                    "Exporting without a passphrase will store it in plaintext inside the archive file.",
            )
        },
        confirmButton = {
            Button(onClick = onConfirm) { Text("Export Anyway") }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

internal enum class BackupPickerTarget {
    WORKFLOWS,
    PRECONDITIONS,
    CREDENTIALS,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BackupItemsSelectionSection(
    allWorkflows: List<Workflow>,
    allPreconditions: List<PreconditionEntity>,
    allVaultCredentials: List<Credential>,
    allMiniApps: List<MiniAppBackupInfo> = emptyList(),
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
    includeMiniApps: Boolean = true,
    customMiniAppSelection: Boolean = false,
    selectedMiniAppIds: Set<String> = emptySet(),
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
            includeMiniApps = includeMiniApps,
            customMiniAppSelection = customMiniAppSelection,
            selectedMiniAppIds = selectedMiniAppIds,
        )

    val isEverything =
        includeWorkflows &&
            !customWorkflowSelection &&
            includePreconditions &&
            !customPreconditionSelection &&
            includeCredentials &&
            !customCredentialSelection &&
            includeChats &&
            includeMiniApps
    val isChatsOnly =
        !includeWorkflows && !includePreconditions && !includeCredentials && !includeMiniApps && (includeChats || includeMedia)
    val isAutomationOnly =
        (includeWorkflows || includePreconditions || includeCredentials) && !includeChats && !includeMedia && !includeMiniApps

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

    val summaryParts = buildBackupSummaryParts(current, allWorkflows, allPreconditions, allVaultCredentials, allMiniApps)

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

        if (allMiniApps.isNotEmpty()) {
            BackupMiniAppsGroup(
                allMiniApps = allMiniApps,
                current = current,
                onUpdate = onUpdate,
            )
        }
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
internal fun BackupPresetsRow(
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
internal fun BackupSummaryBanner(summaryParts: List<String>) {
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
internal fun BackupAutomationGroup(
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
internal fun BackupMessagingGroup(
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
internal fun BackupItemPickerHost(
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
internal fun rememberAutoIncludedCounts(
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

internal fun persistSelectedCredential(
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

internal fun persistBackupOptions(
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
        .putBoolean(CloudBackupPrefs.KEY_INCLUDE_MINI_APPS, selection.includeMiniApps)
        .putBoolean(CloudBackupPrefs.KEY_MINI_APP_SELECTION_CUSTOM, selection.customMiniAppSelection)
        .putStringSet(CloudBackupPrefs.KEY_SELECTED_MINI_APP_IDS, selection.selectedMiniAppIds)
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

internal fun buildBackupSummaryParts(
    current: BackupSelectionState,
    allWorkflows: List<Workflow>,
    allPreconditions: List<PreconditionEntity>,
    allVaultCredentials: List<Credential>,
    allMiniApps: List<MiniAppBackupInfo> = emptyList(),
): List<String> =
    buildList {
        formatSummaryPart(current.includeWorkflows, current.customWorkflowSelection, current.selectedWorkflowIds.size, allWorkflows.size, "workflow")?.let(::add)
        formatSummaryPart(current.includePreconditions, current.customPreconditionSelection, current.selectedPreconditionIds.size, allPreconditions.size, "precondition")?.let(::add)
        formatSummaryPart(current.includeCredentials, current.customCredentialSelection, current.selectedCredentialIds.size, allVaultCredentials.size, "credential")?.let(::add)
        if (current.includeChats) add("Chats")
        if (current.includeMedia) add("Media")
        if (current.includeMiniApps && allMiniApps.isNotEmpty()) {
            val count =
                if (current.customMiniAppSelection) {
                    allMiniApps.count { it.appId in current.selectedMiniAppIds }
                } else {
                    allMiniApps.count { it.policy == MiniAppBackupPolicy.INCLUDED_BY_DEFAULT && it.isEnabled }
                }
            if (count > 0) add("$count app(s)")
        }
    }

internal fun formatSummaryPart(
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
internal fun BackupCategoryToggleRow(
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
internal fun ConflictOptionCard(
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
internal fun BackupItemPickerDialog(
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

@Composable
internal fun BackupMiniAppsGroup(
    allMiniApps: List<MiniAppBackupInfo>,
    current: BackupSelectionState,
    onUpdate: (BackupSelectionState) -> Unit,
) {
    val defaultIds =
        allMiniApps
            .filter { it.policy == MiniAppBackupPolicy.INCLUDED_BY_DEFAULT && it.isEnabled }
            .map { it.appId }
            .toSet()
    val effectiveSelectedIds =
        if (current.customMiniAppSelection) current.selectedMiniAppIds else defaultIds

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        "Mini Apps",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text =
                            if (!current.includeMiniApps) {
                                "Not included"
                            } else {
                                "${effectiveSelectedIds.count { id -> allMiniApps.any { it.appId == id } }} of ${allMiniApps.size} app(s) selected"
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = current.includeMiniApps,
                    onCheckedChange = { onUpdate(current.copy(includeMiniApps = it)) },
                )
            }
            if (current.includeMiniApps) {
                HorizontalDivider()
                allMiniApps.forEach { app ->
                    val checked = app.appId in effectiveSelectedIds
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val nextSet = if (checked) effectiveSelectedIds - app.appId else effectiveSelectedIds + app.appId
                                    onUpdate(
                                        current.copy(
                                            customMiniAppSelection = true,
                                            selectedMiniAppIds = nextSet,
                                        ),
                                    )
                                }
                                .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = {
                                val nextSet = if (checked) effectiveSelectedIds - app.appId else effectiveSelectedIds + app.appId
                                onUpdate(
                                    current.copy(
                                        customMiniAppSelection = true,
                                        selectedMiniAppIds = nextSet,
                                    ),
                                )
                            },
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.displayName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            val badges =
                                buildList {
                                    add("${app.itemCount} item(s)")
                                    if (app.policy == MiniAppBackupPolicy.OPT_IN_ENCRYPTED) add("Encrypted opt-in")
                                    if (!app.isEnabled) add("Disabled")
                                }
                            Text(
                                text = badges.joinToString(" • "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RestoreMiniAppsCard(
    miniAppsCount: Int?,
    miniAppIds: List<String>,
    restoreMiniApps: Boolean,
    selectedMiniAppIds: Set<String> = miniAppIds.toSet(),
    onToggleMiniApps: (Boolean) -> Unit,
    onToggleMiniAppId: (String) -> Unit = {},
) {
    val subtitle =
        when {
            miniAppIds.isNotEmpty() && !restoreMiniApps -> "Not restoring"
            miniAppIds.isNotEmpty() -> "${selectedMiniAppIds.count { it in miniAppIds }} of ${miniAppIds.size} selected"
            miniAppsCount != null && miniAppsCount > 0 -> "$miniAppsCount mini app(s) included"
            else -> "Included in backup"
        }
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "Mini Apps",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            BackupCategoryToggleRow(
                icon = Icons.Default.Tune,
                title = "Mini App Data",
                subtitle = subtitle,
                checked = restoreMiniApps,
                enabled = true,
                onCheckedChange = onToggleMiniApps,
            )
            if (restoreMiniApps && miniAppIds.isNotEmpty()) {
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    miniAppIds.forEach { appId ->
                        val plugin = MiniAppRegistry.getPlugin(appId)
                        val displayName = plugin?.displayName ?: appId.substringAfterLast('.')
                        val checked = appId in selectedMiniAppIds
                        val badge =
                            when {
                                plugin == null -> "Not installed"
                                !MiniAppRegistry.isEnabled(appId) -> "Disabled (will restore & notify)"
                                else -> null
                            }
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleMiniAppId(appId) }
                                    .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { onToggleMiniAppId(appId) },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                if (badge != null) {
                                    Text(
                                        text = badge,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
