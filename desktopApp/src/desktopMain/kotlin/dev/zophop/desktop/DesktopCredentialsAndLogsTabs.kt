package dev.zophop.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NetworkPing
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.core.ui.formatShortDateTime
import dev.zophop.core.ui.rememberUse24HourTime
import dev.zophop.data.WorkflowExecutionLogEntity
import dev.zophop.domain.engine.CredentialHealthChecker
import dev.zophop.domain.engine.plugin.BuiltInPluginRegistry
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.Workflow
import dev.zophop.plugin.api.ConfigFieldSpec
import dev.zophop.plugin.immich.ImmichClient
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.ui.chats.peerChatId
import kotlinx.coroutines.launch
import java.util.UUID

private val CREATABLE_CREDENTIAL_TYPES =
    listOf(
        CredentialType.RELAY_AUTH,
        CredentialType.BLOB_AUTH,
        CredentialType.IMMICH_AUTH,
        CredentialType.NTFY_AUTH,
        CredentialType.GOTIFY_AUTH,
        CredentialType.BEARER_TOKEN,
        CredentialType.BASIC_AUTH,
        CredentialType.HEADER_SET,
    )

private val VISIBLE_CALL_CHAT_CREDENTIAL_TYPES =
    setOf(
        CredentialType.P2P_PEER,
        CredentialType.RELAY_AUTH,
        CredentialType.BLOB_AUTH,
        CredentialType.IMMICH_AUTH,
        CredentialType.NTFY_AUTH,
        CredentialType.GOTIFY_AUTH,
        CredentialType.BEARER_TOKEN,
        CredentialType.BASIC_AUTH,
        CredentialType.HEADER_SET,
    )

private val SAFE_HINT_KEYS = listOf("serverUrl", "baseUrl", "url", "host", "smtpHost", "username", "fromEmail", "email")

private enum class LogStatusFilter(
    val label: String,
    val rawStatus: String?,
) {
    ALL("All", null),
    SUCCESS("Success", "SUCCESS"),
    PRECONDITION_FAILED("Guard Blocked", "PRECONDITION_FAILED"),
    FAILED("Failed", "FAILED"),
    CANCELLED("Cancelled", "CANCELLED"),
}

private enum class DesktopCredentialSortOption(
    val label: String,
) {
    NAME_ASC("Name (A–Z)"),
    NAME_DESC("Name (Z–A)"),
    UPDATED_DESC("Recently Updated"),
    TYPE("Type"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopCredentialsPane(container: DesktopAppContainer) {
    val allCredentials by container.credentialRepository.getAllCredentialsFlow().collectAsState(emptyList())
    val workflows by container.workflowRepository.getAllWorkflowsFlow().collectAsState(emptyList())
    val preconditions by container.preconditionRepository.getAllPreconditionsFlow().collectAsState(emptyList())
    // Show only credentials used for calls, chat, relay, media storage, and maps (hide P2P_IDENTITY & workflow-only types).
    val credentials =
        remember(allCredentials) {
            allCredentials.filter { cred ->
                VISIBLE_CALL_CHAT_CREDENTIAL_TYPES.any { it.equals(cred.type, ignoreCase = true) }
            }
        }
    var searchQuery by remember { mutableStateOf("") }
    var selectedTypeFilter by remember { mutableStateOf<String?>(null) }
    var sortOption by remember { mutableStateOf(DesktopCredentialSortOption.NAME_ASC) }
    var showSortMenu by remember { mutableStateOf(false) }
    var selectedCredentialId by remember { mutableStateOf<String?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<Credential?>(null) }
    var pingStatus by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pingLogs by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    var isPinging by remember { mutableStateOf(false) }
    val authManager = container.vaultAuthManager
    val isVaultUnlocked by authManager.isVaultUnlocked.collectAsState()
    val isOsAuthEnabled by authManager.isOsAuthEnabled.collectAsState()
    val hasPasscode by authManager.hasPasscode.collectAsState()
    val isAuthConfigured = (isOsAuthEnabled && authManager.isOsAuthAvailable) || hasPasscode
    var showSecurityDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val linkedWorkflowCounts =
        remember(workflows) {
            workflows.associate { wf -> wf.id to wf }.let { _ ->
                val map = mutableMapOf<String, Int>()
                workflows.forEach { wf ->
                    wf.nodes.forEach { node ->
                        val cfg = node.configJson
                        credentials.forEach { cred ->
                            if (cred.id.isNotBlank() && cfg.contains(cred.id)) {
                                map[cred.id] = (map[cred.id] ?: 0) + 1
                            }
                        }
                    }
                }
                map
            }
        }
    val linkedPreconditionCounts =
        remember(preconditions) {
            preconditions.filter { it.credentialId.isNotBlank() }.groupingBy { it.credentialId }.eachCount()
        }

    val availableTypes = remember(credentials) { credentials.map { it.type }.distinct().sorted() }
    val filteredCredentials =
        remember(credentials, searchQuery, selectedTypeFilter, sortOption) {
            val q = searchQuery.trim()
            val matched =
                credentials.filter { cred ->
                    val matchesType = selectedTypeFilter == null || cred.type == selectedTypeFilter
                    val matchesQuery =
                        q.isEmpty() ||
                            cred.name.contains(q, ignoreCase = true) ||
                            cred.type.contains(q, ignoreCase = true) ||
                            cred.dataMap["username"].orEmpty().contains(q, ignoreCase = true) ||
                            friendlyCredentialTypeLabel(cred.type).contains(q, ignoreCase = true)
                    matchesType && matchesQuery
                }
            when (sortOption) {
                DesktopCredentialSortOption.NAME_ASC -> matched.sortedBy { it.name.lowercase() }
                DesktopCredentialSortOption.NAME_DESC -> matched.sortedByDescending { it.name.lowercase() }
                DesktopCredentialSortOption.UPDATED_DESC -> matched.sortedByDescending { it.updatedAt }
                DesktopCredentialSortOption.TYPE ->
                    matched.sortedWith(compareBy({ friendlyCredentialTypeLabel(it.type) }, { it.name.lowercase() }))
            }
        }

    LaunchedEffect(credentials, isCreatingNew) {
        if (!isCreatingNew) {
            if (selectedCredentialId == null || credentials.none { it.id == selectedCredentialId }) {
                selectedCredentialId = credentials.firstOrNull()?.id
            }
        }
    }

    val selectedCredential = if (isCreatingNew) null else credentials.firstOrNull { it.id == selectedCredentialId }

    Column(modifier = Modifier.fillMaxSize()) {
        // Top header matching Workflows hub header
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AutomationIconTile(icon = Icons.Default.Lock, enabled = true, sizeDp = 34)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Credentials",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    val peerCount = credentials.count { it.type.equals(CredentialType.P2P_PEER, ignoreCase = true) }
                    val customCount = credentials.size - peerCount
                    Text(
                        text = "$customCount secret${if (customCount == 1) "" else "s"} • " +
                            "$peerCount paired peer${if (peerCount == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!isAuthConfigured) {
                    OutlinedButton(onClick = { showSecurityDialog = true }) {
                        Text("Set Passcode")
                    }
                } else if (isVaultUnlocked) {
                    TextButton(onClick = { showSecurityDialog = true }) {
                        Text("Security")
                    }
                    OutlinedButton(onClick = { authManager.lockVault() }) {
                        Text("Lock")
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        if (!isAuthConfigured) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text =
                            if (authManager.isOsAuthAvailable) {
                                "Vault lock is disabled. Enable ${authManager.osAuthMethodLabel} or set a passcode to protect secrets."
                            } else {
                                "System authentication is unavailable on this device. Set a vault passcode to protect secrets."
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f).padding(end = 12.dp),
                    )
                    TextButton(onClick = { showSecurityDialog = true }) {
                        Text("Configure")
                    }
                }
            }
        }

        if (!isVaultUnlocked) {
            DesktopVaultLockCard(
                authManager = authManager,
                reason = "Authenticate to view or edit stored credentials in ZopHop.",
            )
            return@Column
        }

        DesktopSplitScreenLayout(
            listPane = {
                Column(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AutomationSearchBar(
                                query = searchQuery,
                                placeholder = "Search credentials…",
                                onQueryChange = { searchQuery = it },
                                modifier = Modifier.weight(1f),
                            )
                            Box {
                                FilledTonalIconButton(
                                    onClick = { showSortMenu = true },
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Icon(Icons.Default.SwapVert, contentDescription = "Sort credentials", modifier = Modifier.size(18.dp))
                                }
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false },
                                ) {
                                    DesktopCredentialSortOption.entries.forEach { option ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = option.label,
                                                    color =
                                                        if (sortOption == option) {
                                                            MaterialTheme.colorScheme.primary
                                                        } else {
                                                            MaterialTheme.colorScheme.onSurface
                                                        },
                                                )
                                            },
                                            onClick = {
                                                sortOption = option
                                                showSortMenu = false
                                            },
                                        )
                                    }
                                }
                            }
                            FilledTonalIconButton(
                                onClick = { isCreatingNew = true },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Add Credential", modifier = Modifier.size(18.dp))
                            }
                        }

                        if (availableTypes.size > 1) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                FilterChip(
                                    selected = selectedTypeFilter == null,
                                    onClick = { selectedTypeFilter = null },
                                    label = { Text("All (${credentials.size})") },
                                )
                                availableTypes.forEach { type ->
                                    val count = credentials.count { it.type == type }
                                    FilterChip(
                                        selected = selectedTypeFilter == type,
                                        onClick = { selectedTypeFilter = type },
                                        label = { Text("${friendlyCredentialTypeLabel(type)} ($count)") },
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    when {
                        credentials.isEmpty() -> {
                            Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                                AutomationEmptyStateCard(
                                    icon = Icons.Default.Key,
                                    title = "No credentials stored",
                                    subtitle = "Save encrypted API tokens and logins.",
                                    actionLabel = "Add Credential",
                                    onAction = { isCreatingNew = true },
                                )
                            }
                        }
                        filteredCredentials.isEmpty() -> {
                            Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                                AutomationEmptyStateCard(
                                    icon = Icons.Default.Key,
                                    title = "No matches",
                                    subtitle = "Try clearing your search or filters.",
                                    actionLabel = "Reset",
                                    onAction = {
                                        searchQuery = ""
                                        selectedTypeFilter = null
                                    },
                                )
                            }
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentPadding = PaddingValues(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(
                                    filteredCredentials,
                                    key = { it.id },
                                    contentType = { "credential_row" },
                                ) { cred ->
                                    CredentialListRow(
                                        credential = cred,
                                        linkedWorkflowCount = linkedWorkflowCounts[cred.id] ?: 0,
                                        linkedPreconditionCount = linkedPreconditionCounts[cred.id] ?: 0,
                                        selected = !isCreatingNew && cred.id == selectedCredentialId,
                                        onClick = {
                                            isCreatingNew = false
                                            pingStatus = null
                                            selectedCredentialId = cred.id
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            },
            detailPane = {
                when {
                    isCreatingNew -> {
                        CredentialDetailEditorPane(
                            initial = null,
                            onSave = { created ->
                                scope.launch {
                                    container.credentialRepository.saveCredential(created)
                                    isCreatingNew = false
                                    selectedCredentialId = created.id
                                }
                            },
                            onCancelNew = {
                                isCreatingNew = false
                                selectedCredentialId = credentials.firstOrNull()?.id
                            },
                            onDelete = {},
                        )
                    }
                    selectedCredential != null -> {
                        val isPeer = selectedCredential.type.equals(CredentialType.P2P_PEER, ignoreCase = true)
                        CredentialDetailEditorPane(
                            initial = selectedCredential,
                            linkedWorkflowCount = linkedWorkflowCounts[selectedCredential.id] ?: 0,
                            linkedPreconditionCount = linkedPreconditionCounts[selectedCredential.id] ?: 0,
                            isPinging = isPinging,
                            pingStatus = pingStatus?.takeIf { it.first == selectedCredential.id }?.second,
                            pingLogs = pingLogs[selectedCredential.id].orEmpty(),
                            onClearPingLogs = { pingLogs = pingLogs - selectedCredential.id },
                            onPingPeer =
                                if (isPeer) {
                                    {
                                        isPinging = true
                                        val startMs = System.currentTimeMillis()
                                        scope.launch {
                                            try {
                                                val peer = P2pIdentityStore.credentialToPeer(selectedCredential)
                                                val existing = pingLogs[selectedCredential.id].orEmpty()
                                                val endpointDesc =
                                                    selectedCredential.dataMap["endpoints"]?.takeIf { it.isNotBlank() }
                                                        ?: peer.peerId.take(12)
                                                val preLogs = existing + "[+0ms] Pinging ${peer.name.ifBlank { peer.deviceName }} ($endpointDesc)..."
                                                pingLogs = pingLogs + (selectedCredential.id to preLogs)
                                                val res = container.pingPeer(peer)
                                                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                                                val line =
                                                    res.fold(
                                                        onSuccess = { (label, ms) -> "[+${elapsed}ms] PASS: Reachable: $label (${ms}ms)" },
                                                        onFailure = { err -> "[+${elapsed}ms] FAIL: ${err.message.orEmpty().ifBlank { "Unreachable" }}" },
                                                    )
                                                pingLogs = pingLogs + (selectedCredential.id to (preLogs + line))
                                                pingStatus =
                                                    selectedCredential.id to
                                                    res.fold(
                                                        onSuccess = { (label, ms) -> "Reachable: $label (${ms}ms)" },
                                                        onFailure = { err -> "Ping failed: ${err.message.orEmpty()}" },
                                                    )
                                            } finally {
                                                isPinging = false
                                            }
                                        }
                                    }
                                } else {
                                    null
                                },
                            onSave = { updated ->
                                scope.launch { container.credentialRepository.saveCredential(updated) }
                            },
                            onCancelNew = {},
                            onDelete = { pendingDelete = selectedCredential },
                        )
                    }
                    else -> {
                        DesktopDetailPlaceholder(
                            icon = Icons.Default.Lock,
                            title = "Select a credential",
                            subtitle = "Choose a stored secret from the left panel to view or update it, or add a new credential.",
                            actionLabel = "Add Credential",
                            onAction = { isCreatingNew = true },
                        )
                    }
                }
            },
        )
    }

    pendingDelete?.let { cred ->
        val isPeerCred = cred.type.equals(CredentialType.P2P_PEER, ignoreCase = true)
        val deleteMessage =
            if (isPeerCred) {
                "Are you sure you want to delete '${cred.name}'? Its chat history and local profile cache will also be removed."
            } else {
                "Are you sure you want to delete '${cred.name}'? Workflows using it will fail until updated."
            }
        AutomationDeleteConfirmDialog(
            title = "Delete Credential?",
            message = deleteMessage,
            onConfirm = {
                scope.launch {
                    val peerId =
                        if (isPeerCred) {
                            P2pIdentityStore.credentialToPeer(cred).peerId
                        } else {
                            ""
                        }
                    container.credentialRepository.deleteCredential(cred.id)
                    if (peerId.isNotBlank()) {
                        DesktopProfileImageStore.clearPeerImages(container.profileDir, peerId, isCover = false)
                        DesktopProfileImageStore.clearPeerImages(container.profileDir, peerId, isCover = true)
                        container.chatRepository.deleteMessagesForPeer(peerId)
                        container.chatRepository.deleteChatThread(peerChatId(peerId))
                        val companionState = container.companionClient.state.value
                        if (container.companionClient.isCompanionMode() &&
                            companionState.primaryPeerId.equals(peerId, ignoreCase = true)
                        ) {
                            container.companionClient.unlinkAndSwitchToIndependentMode(wipeCompanionData = true)
                        }
                    }
                    if (selectedCredentialId == cred.id) selectedCredentialId = null
                    pendingDelete = null
                }
            },
            onDismiss = { pendingDelete = null },
        )
    }

    if (showSecurityDialog) {
        DesktopVaultSecurityDialog(
            authManager = authManager,
            onDismiss = { showSecurityDialog = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CredentialListRow(
    credential: Credential,
    linkedWorkflowCount: Int,
    linkedPreconditionCount: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val isPeer = credential.type.equals(CredentialType.P2P_PEER, ignoreCase = true)
    val username = if (isPeer) credential.dataMap["username"].orEmpty().trim() else ""
    val containerColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surface,
        animationSpec = tween(160),
        label = "CredentialRowBg",
    )
    val borderColor =
        if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outlineVariant

    OutlinedCard(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        colors = CardDefaults.outlinedCardColors(containerColor = containerColor),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AutomationIconTile(icon = credentialIconForType(credential.type), enabled = true, sizeDp = 36)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = credential.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (username.isNotBlank()) {
                    Text(
                        text = "@$username",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AutomationMetaBadge(
                        text = friendlyCredentialTypeLabel(credential.type),
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    if (linkedWorkflowCount > 0) {
                        AutomationMetaBadge(text = "$linkedWorkflowCount WF")
                    }
                    if (linkedPreconditionCount > 0) {
                        AutomationMetaBadge(text = "$linkedPreconditionCount PC")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CredentialDetailEditorPane(
    initial: Credential?,
    onSave: (Credential) -> Unit,
    onCancelNew: () -> Unit,
    onDelete: () -> Unit,
    linkedWorkflowCount: Int = 0,
    linkedPreconditionCount: Int = 0,
    isPinging: Boolean = false,
    pingStatus: String? = null,
    pingLogs: List<String> = emptyList(),
    onClearPingLogs: () -> Unit = {},
    onPingPeer: (() -> Unit)? = null,
) {
    val isNew = initial == null
    var isEditing by remember(initial?.id, isNew) { mutableStateOf(isNew) }
    val specs = remember { BuiltInPluginRegistry.getBuiltInCredentialSpecs() }
    var selectedType by remember(initial?.id, isNew) { mutableStateOf(initial?.type ?: CredentialType.RELAY_AUTH) }
    var name by remember(initial?.id, isNew, isEditing) { mutableStateOf(initial?.name.orEmpty()) }
    val fieldValues =
        remember(selectedType, initial?.id, initial?.updatedAt, isEditing) {
            mutableStateMapOf<String, String>().apply {
                if (initial != null && initial.type == selectedType) {
                    putAll(initial.dataMap)
                }
            }
        }
    val revealedFields = remember(initial?.id, selectedType) { mutableStateMapOf<String, Boolean>() }
    val activeSpec = specs.firstOrNull { it.typeId.equals(selectedType, ignoreCase = true) }
    val editableKeys =
        remember(activeSpec) {
            activeSpec?.fields?.map { it.key }?.takeIf { it.isNotEmpty() } ?: listOf("token")
        }

    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    // Match Android CredentialBottomSheet: only edit fields declared in the spec while preserving hidden metadata keys.
    val currentDataMap =
        if (initial != null && initial.type.equals(selectedType, ignoreCase = true)) {
            initial.dataMap.toMutableMap().apply {
                editableKeys.forEach { key ->
                    val next = fieldValues[key].orEmpty()
                    if (next.isBlank()) remove(key) else put(key, next)
                }
            }
        } else {
            fieldValues.filterKeys { it in editableKeys }.filterValues { it.isNotBlank() }.toMap()
        }
    val isDirty =
        isNew ||
            name != initial?.name.orEmpty() ||
            currentDataMap != initial?.dataMap.orEmpty()

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AutomationIconTile(icon = credentialIconForType(selectedType), enabled = true, sizeDp = 38)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = name.ifBlank { if (isNew) "New Credential" else "Credential" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isNew) {
                            AutomationMetaBadge(text = "NEW")
                        } else if (isDirty) {
                            AutomationMetaBadge(
                                text = "Unsaved",
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                    }
                    val usageSuffix =
                        buildList {
                            if (linkedWorkflowCount > 0) add("$linkedWorkflowCount workflow${if (linkedWorkflowCount == 1) "" else "s"}")
                            if (linkedPreconditionCount > 0) {
                                add("$linkedPreconditionCount precondition${if (linkedPreconditionCount == 1) "" else "s"}")
                            }
                        }.joinToString(" • ")
                    Text(
                        if (usageSuffix.isNotBlank()) "${friendlyCredentialTypeLabel(selectedType)} • $usageSuffix" else friendlyCredentialTypeLabel(selectedType),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (onPingPeer != null) {
                    OutlinedButton(
                        onClick = onPingPeer,
                        enabled = !isPinging,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        if (isPinging) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.NetworkPing, contentDescription = null, modifier = Modifier.size(15.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(if (isPinging) "Pinging…" else "Ping", fontSize = 12.sp)
                    }
                }
                if (isEditing) {
                    TextButton(
                        onClick = {
                            if (isNew) {
                                onCancelNew()
                            } else {
                                isEditing = false
                            }
                        },
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        enabled = name.isNotBlank() && isDirty,
                        shape = RoundedCornerShape(10.dp),
                        onClick = {
                            onSave(
                                initial?.copy(name = name.trim(), dataMap = currentDataMap)
                                    ?: Credential(
                                        id = UUID.randomUUID().toString(),
                                        name = name.trim(),
                                        type = selectedType,
                                        dataMap = currentDataMap,
                                    ),
                            )
                            isEditing = false
                        },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                } else {
                    OutlinedButton(
                        onClick = { isEditing = true },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Edit", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = "Delete",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            pingStatus?.let { status ->
                val isOk = status.startsWith("Reachable:")
                Surface(
                    color =
                        if (isOk) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.75f)
                        },
                    contentColor =
                        if (isOk) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(status, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp))
                }
            }
            if (pingLogs.isNotEmpty()) {
                DesktopHealthcheckTerminalLogBox(
                    logs = pingLogs,
                    onCopy = { clipboard.setText(AnnotatedString(pingLogs.joinToString("\n"))) },
                    onClear = onClearPingLogs,
                )
            }

            OutlinedCard(
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Details", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    if (isNew) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            CREATABLE_CREDENTIAL_TYPES.forEach { type ->
                                FilterChip(
                                    selected = selectedType == type,
                                    onClick = { selectedType = type },
                                    leadingIcon = {
                                        Icon(credentialIconForType(type), contentDescription = null, modifier = Modifier.size(14.dp))
                                    },
                                    label = { Text(friendlyCredentialTypeLabel(type)) },
                                )
                            }
                        }
                    }
                    if (isEditing) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Credential Name *") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                        )
                    } else {
                        CredentialFieldReadOnlyRow(
                            label = "Type",
                            value = friendlyCredentialTypeLabel(selectedType),
                            isSecret = false,
                            isRevealed = true,
                            onToggleReveal = {},
                            onCopy = { clipboard.setText(AnnotatedString(friendlyCredentialTypeLabel(selectedType))) },
                        )
                        CredentialFieldReadOnlyRow(
                            label = "Credential Name",
                            value = initial?.name.orEmpty(),
                            isSecret = false,
                            isRevealed = true,
                            onToggleReveal = {},
                            onCopy = { clipboard.setText(AnnotatedString(initial?.name.orEmpty())) },
                        )
                    }
                }
            }

            OutlinedCard(
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Encrypted Fields", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    if (activeSpec != null && activeSpec.fields.isNotEmpty()) {
                        activeSpec.fields.forEach { field ->
                            val textSpec = field as? ConfigFieldSpec.TextField
                            val isSecret = textSpec?.isSecret == true
                            val isRevealed = revealedFields[field.key] == true
                            val rawVal = fieldValues[field.key].orEmpty()
                            val isP2pIdentityType =
                                selectedType.equals(CredentialType.P2P_PEER, ignoreCase = true) ||
                                    selectedType.equals(CredentialType.P2P_IDENTITY, ignoreCase = true)
                            val isLockedPeerId = !isNew && isP2pIdentityType && field.key == "peerId"
                            val isRequired =
                                !field.label.contains("optional", ignoreCase = true) &&
                                    field.tooltip?.contains("optional", ignoreCase = true) != true
                            val displayLabel =
                                if (isRequired && !isLockedPeerId && !field.label.trimEnd().endsWith("*")) {
                                    "${field.label} *"
                                } else {
                                    field.label
                                }
                            if (isEditing && !isLockedPeerId) {
                                CredentialFieldEditorRow(
                                    label = displayLabel,
                                    value = rawVal,
                                    placeholder = textSpec?.placeholder,
                                    tooltip = field.tooltip,
                                    singleLine = textSpec?.singleLine ?: (field !is ConfigFieldSpec.CodeTemplateField),
                                    minLines = (field as? ConfigFieldSpec.CodeTemplateField)?.minLines ?: 1,
                                    isSecret = isSecret,
                                    isRevealed = isRevealed,
                                    onValueChange = { fieldValues[field.key] = it },
                                    onToggleReveal = { revealedFields[field.key] = !isRevealed },
                                    onCopy = { clipboard.setText(AnnotatedString(rawVal)) },
                                )
                            } else {
                                CredentialFieldReadOnlyRow(
                                    label = if (isLockedPeerId && isEditing) "${field.label} (read-only)" else field.label,
                                    value = rawVal,
                                    isSecret = isSecret,
                                    isRevealed = isRevealed,
                                    onToggleReveal = { revealedFields[field.key] = !isRevealed },
                                    onCopy = { clipboard.setText(AnnotatedString(rawVal)) },
                                )
                            }
                        }
                    } else {
                        val isRevealed = revealedFields["token"] == true
                        val rawVal = fieldValues["token"].orEmpty()
                        if (isEditing) {
                            CredentialFieldEditorRow(
                                label = "Secret / Token *",
                                value = rawVal,
                                placeholder = null,
                                tooltip = null,
                                singleLine = true,
                                minLines = 1,
                                isSecret = true,
                                isRevealed = isRevealed,
                                onValueChange = { fieldValues["token"] = it },
                                onToggleReveal = { revealedFields["token"] = !isRevealed },
                                onCopy = { clipboard.setText(AnnotatedString(rawVal)) },
                            )
                        } else {
                            CredentialFieldReadOnlyRow(
                                label = "Secret / Token",
                                value = rawVal,
                                isSecret = true,
                                isRevealed = isRevealed,
                                onToggleReveal = { revealedFields["token"] = !isRevealed },
                                onCopy = { clipboard.setText(AnnotatedString(rawVal)) },
                            )
                        }
                    }
                }
            }

            if (selectedType.equals(CredentialType.IMMICH_AUTH, ignoreCase = true)) {
                DesktopImmichCredentialSection(credentialDataMap = currentDataMap)
            } else if (CredentialHealthChecker.supportsHealthcheck(selectedType)) {
                DesktopCredentialHealthcheckSection(
                    credentialType = selectedType,
                    credentialDataMap = currentDataMap,
                )
            }
        }
    }
}

@Composable
private fun DesktopCredentialHealthcheckSection(
    credentialType: String,
    credentialDataMap: Map<String, String>,
) {
    val scope = rememberCoroutineScope()
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var isTesting by remember(credentialType, credentialDataMap) { mutableStateOf(false) }
    var testStatus by remember(credentialType, credentialDataMap) { mutableStateOf<Pair<Boolean, String>?>(null) }
    var healthLogs by remember(credentialType, credentialDataMap) { mutableStateOf<List<String>>(emptyList()) }

    OutlinedCard(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Service Healthcheck",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Button(
                onClick = {
                    isTesting = true
                    testStatus = null
                    scope.launch {
                        val report = CredentialHealthChecker.checkHealthWithLogs(credentialType, credentialDataMap)
                        isTesting = false
                        testStatus = report.ok to report.summary
                        healthLogs = healthLogs + report.logs
                    }
                },
                enabled = !isTesting,
                shape = RoundedCornerShape(10.dp),
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Checking…")
                } else {
                    Text("Check Health")
                }
            }
            testStatus?.let { (ok, msg) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (healthLogs.isNotEmpty()) {
                DesktopHealthcheckTerminalLogBox(
                    logs = healthLogs,
                    onCopy = { clipboard.setText(AnnotatedString(healthLogs.joinToString("\n"))) },
                    onClear = { healthLogs = emptyList() },
                )
            }
        }
    }
}

@Composable
private fun DesktopHealthcheckTerminalLogBox(
    logs: List<String>,
    onCopy: () -> Unit,
    onClear: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = androidx.compose.ui.graphics.Color(0xFF0E141B),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Healthcheck Logs",
                    style = MaterialTheme.typography.labelSmall,
                    color = androidx.compose.ui.graphics.Color(0xFF8FA4B8),
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onCopy, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Text("Copy", fontSize = 11.sp, color = androidx.compose.ui.graphics.Color(0xFF9EC5FE))
                    }
                    TextButton(onClick = onClear, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Text("Clear", fontSize = 11.sp, color = androidx.compose.ui.graphics.Color(0xFF8FA4B8))
                    }
                }
            }
            Text(
                text = logs.joinToString("\n"),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                ),
                color = androidx.compose.ui.graphics.Color(0xFFD5E1EC),
                modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp).verticalScroll(rememberScrollState()),
            )
        }
    }
}

@Composable
private fun DesktopImmichCredentialSection(credentialDataMap: Map<String, String>) {
    val scope = rememberCoroutineScope()
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var isTesting by remember { mutableStateOf(false) }
    var testStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var healthLogs by remember(credentialDataMap) { mutableStateOf<List<String>>(emptyList()) }

    val rawUrl = credentialDataMap["serverUrl"].orEmpty().trim()
    val apiKey =
        credentialDataMap["apiKey"]?.trim()?.takeIf { it.isNotBlank() }
            ?: credentialDataMap["token"]?.trim().orEmpty()
    val validUrl = ImmichClient.normalizeServerUrl(rawUrl)

    OutlinedCard(
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.PhotoLibrary,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Immich API Key Setup",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                text = "In your Immich web dashboard, open Account Settings → API Keys → New API Key, then paste the key above.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Required API Key Permissions:",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val permissions =
                    listOf(
                        "user.read" to "Verify connection & account info",
                        "asset.read" to "Browse/search library & duplicate check",
                        "asset.view" to "Load photo & video thumbnails",
                        "asset.download" to "Download originals to share in chat",
                        "asset.upload" to "Save chat photos & auto-save incoming media",
                    )
                permissions.forEach { (perm, desc) ->
                    Text(
                        text = "• $perm — $desc",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (rawUrl.isNotBlank() && validUrl == null) {
                Text(
                    text = "Server URL must be a valid http(s) URL (e.g. https://photos.example.com).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Button(
                onClick = {
                    val url = validUrl ?: return@Button
                    isTesting = true
                    testStatus = null
                    scope.launch {
                        val report =
                            CredentialHealthChecker.checkHealthWithLogs(
                                CredentialType.IMMICH_AUTH,
                                credentialDataMap + ("serverUrl" to url),
                            )
                        isTesting = false
                        testStatus = report.ok to report.summary
                        healthLogs = healthLogs + report.logs
                    }
                },
                enabled = !isTesting && validUrl != null && apiKey.isNotBlank(),
                shape = RoundedCornerShape(10.dp),
            ) {
                if (isTesting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Testing…")
                } else {
                    Text("Test Immich Connection")
                }
            }
            testStatus?.let { (ok, msg) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            }
            if (healthLogs.isNotEmpty()) {
                DesktopHealthcheckTerminalLogBox(
                    logs = healthLogs,
                    onCopy = { clipboard.setText(AnnotatedString(healthLogs.joinToString("\n"))) },
                    onClear = { healthLogs = emptyList() },
                )
            }
        }
    }
}

@Composable
private fun CredentialFieldReadOnlyRow(
    label: String,
    value: String,
    isSecret: Boolean,
    isRevealed: Boolean,
    onToggleReveal: () -> Unit,
    onCopy: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val displayText =
                    when {
                        value.isBlank() -> "Not set"
                        isSecret && !isRevealed -> "•".repeat(value.length.coerceIn(8, 24))
                        else -> value
                    }
                SelectionContainer {
                    Text(
                        text = displayText,
                        style =
                            if (isSecret && value.isNotBlank()) {
                                MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                            } else {
                                MaterialTheme.typography.bodyMedium
                            },
                        color =
                            if (value.isBlank()) {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                    )
                }
            }
            if (isSecret && value.isNotBlank()) {
                IconButton(onClick = onToggleReveal, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = if (isRevealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = if (isRevealed) "Hide value" else "Show value",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (value.isNotBlank()) {
                IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy value",
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CredentialFieldEditorRow(
    label: String,
    value: String,
    placeholder: String?,
    tooltip: String?,
    singleLine: Boolean,
    minLines: Int,
    isSecret: Boolean,
    isRevealed: Boolean,
    onValueChange: (String) -> Unit,
    onToggleReveal: () -> Unit,
    onCopy: () -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = placeholder?.takeIf { it.isNotBlank() }?.let { ph -> { Text(ph) } },
        supportingText = tooltip?.takeIf { it.isNotBlank() }?.let { tip -> { Text(tip) } },
        modifier = Modifier.fillMaxWidth(),
        singleLine = singleLine,
        minLines = if (singleLine) 1 else minLines.coerceAtLeast(2),
        maxLines = if (singleLine) 1 else 6,
        shape = RoundedCornerShape(10.dp),
        textStyle =
            if (isSecret) {
                MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            } else {
                MaterialTheme.typography.bodyMedium
            },
        visualTransformation =
            if (isSecret && !isRevealed) {
                PasswordVisualTransformation()
            } else {
                VisualTransformation.None
            },
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isSecret) {
                    IconButton(onClick = onToggleReveal, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = if (isRevealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (isRevealed) "Hide value" else "Show value",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                if (value.isNotBlank()) {
                    IconButton(onClick = onCopy, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = "Copy value",
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExecutionLogsSection(
    container: DesktopAppContainer,
    logs: List<WorkflowExecutionLogEntity>,
    workflows: List<Workflow>,
    initialWorkflowFilterId: String?,
    onClearWorkflowFilter: () -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf(LogStatusFilter.ALL) }
    var expandedLogIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmClearWorkflowLogs by remember { mutableStateOf(false) }
    val use24Hour = rememberUse24HourTime()
    val scope = rememberCoroutineScope()

    val workflowNames = remember(workflows) { workflows.associate { it.id to it.name } }
    val scopedLogs =
        remember(logs, initialWorkflowFilterId) {
            if (initialWorkflowFilterId == null) logs else logs.filter { it.workflowId == initialWorkflowFilterId }
        }

    val filteredLogs =
        remember(scopedLogs, searchQuery, statusFilter, workflowNames) {
            val q = searchQuery.trim()
            scopedLogs.filter { log ->
                val matchesStatus =
                    statusFilter.rawStatus == null || log.status.equals(statusFilter.rawStatus, ignoreCase = true)
                val wfName = workflowNames[log.workflowId].orEmpty()
                val matchesQuery =
                    q.isEmpty() ||
                        wfName.contains(q, ignoreCase = true) ||
                        log.workflowId.contains(q, ignoreCase = true) ||
                        log.logs.contains(q, ignoreCase = true) ||
                        log.errorReason.orEmpty().contains(q, ignoreCase = true)
                matchesStatus && matchesQuery
            }
        }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AutomationSearchBar(
                query = searchQuery,
                placeholder = "Search logs, workflows, or errors…",
                onQueryChange = { searchQuery = it },
                modifier = Modifier.weight(1f),
            )
            if (initialWorkflowFilterId != null && scopedLogs.isNotEmpty()) {
                OutlinedButton(
                    onClick = { confirmClearWorkflowLogs = true },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Clear Logs")
                }
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (initialWorkflowFilterId != null) {
                val wfLabel = workflowNames[initialWorkflowFilterId] ?: "#$initialWorkflowFilterId"
                FilterChip(
                    selected = true,
                    onClick = onClearWorkflowFilter,
                    label = { Text("Workflow: $wfLabel") },
                    trailingIcon = {
                        Icon(Icons.Default.Close, contentDescription = "Clear workflow filter", modifier = Modifier.size(14.dp))
                    },
                )
            }
            LogStatusFilter.entries.forEach { filter ->
                val count =
                    if (filter.rawStatus == null) {
                        scopedLogs.size
                    } else {
                        scopedLogs.count { it.status.equals(filter.rawStatus, ignoreCase = true) }
                    }
                if (filter == LogStatusFilter.ALL || count > 0 || statusFilter == filter) {
                    FilterChip(
                        selected = statusFilter == filter,
                        onClick = { statusFilter = filter },
                        label = { Text("${filter.label} ($count)") },
                    )
                }
            }
        }

        when {
            scopedLogs.isEmpty() -> {
                AutomationEmptyStateCard(
                    icon = Icons.Default.History,
                    title = "No execution logs yet",
                    subtitle = "Run any workflow to inspect step-by-step execution output and precondition checks here.",
                )
            }
            filteredLogs.isEmpty() -> {
                AutomationEmptyStateCard(
                    icon = Icons.Default.History,
                    title = "No matching logs",
                    subtitle = "Try clearing your search or switching the status filter.",
                    actionLabel = "Reset Filters",
                    onAction = {
                        searchQuery = ""
                        statusFilter = LogStatusFilter.ALL
                    },
                )
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(
                        filteredLogs,
                        key = { it.id },
                        contentType = { "execution_log_row" },
                    ) { log ->
                        val (statusBg, statusFg) = executionStatusColors(log.status)
                        val isExpanded = log.id in expandedLogIds
                        val wfName = workflowNames[log.workflowId] ?: "Deleted Workflow"
                        OutlinedCard(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp).animateContentSize(animationSpec = tween(180)),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        AutomationMetaBadge(
                                            text = friendlyStatusLabel(log.status),
                                            containerColor = statusBg,
                                            contentColor = statusFg,
                                            borderColor = statusFg.copy(alpha = 0.25f),
                                        )
                                        Text(
                                            text = wfName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                            shape = RoundedCornerShape(6.dp),
                                        ) {
                                            Text(
                                                text = "#${log.workflowId}",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = formatShortDateTime(log.timestamp, use24Hour = use24Hour),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        IconButton(
                                            onClick = { scope.launch { container.workflowRepository.deleteExecutionLogById(log.id) } },
                                            modifier = Modifier.size(28.dp),
                                        ) {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = "Delete log",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }

                                log.errorReason?.takeIf { it.isNotBlank() }?.let { err ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.Default.Error, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Text(err, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }

                                if (log.logs.isNotBlank()) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                    Row(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    expandedLogIds =
                                                        if (isExpanded) expandedLogIds - log.id else expandedLogIds + log.id
                                                }.padding(vertical = 2.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = if (isExpanded) "Hide execution output" else "Show execution output",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Icon(
                                            imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    if (isExpanded) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            SelectionContainer {
                                                Text(
                                                    text = log.logs,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 11.sp,
                                                    modifier = Modifier.padding(10.dp),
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
        }
    }

    if (confirmClearWorkflowLogs && initialWorkflowFilterId != null) {
        val wfLabel = workflowNames[initialWorkflowFilterId] ?: "#$initialWorkflowFilterId"
        AutomationDeleteConfirmDialog(
            title = "Clear Workflow Logs?",
            message = "Delete all execution logs for '$wfLabel'?",
            onConfirm = {
                scope.launch {
                    container.workflowRepository.clearLogsForWorkflow(initialWorkflowFilterId)
                    confirmClearWorkflowLogs = false
                }
            },
            onDismiss = { confirmClearWorkflowLogs = false },
        )
    }
}
