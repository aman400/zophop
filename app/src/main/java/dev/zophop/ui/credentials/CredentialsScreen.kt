package dev.zophop.ui.credentials

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.zophop.BuildConfig
import dev.zophop.core.ui.components.BiometricAuthHelper
import dev.zophop.core.ui.components.CredentialBottomSheet
import dev.zophop.core.ui.components.TerminalLogBottomSheet
import dev.zophop.core.ui.components.TerminalLogLevel
import dev.zophop.core.ui.components.TerminalLogLine
import dev.zophop.core.ui.components.TerminalProtocol
import dev.zophop.core.ui.components.TerminalStatItem
import dev.zophop.domain.engine.plugin.CredentialSpecRegistry
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.p2p.P2pServerStatus
import dev.zophop.plugin.immich.ImmichCredentialSection
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.MainViewModel
import dev.zophop.ui.p2p.LinkedCompanionsCard
import dev.zophop.ui.p2p.P2pMeshDevicesCard
import dev.zophop.ui.p2p.P2pMeshDevicesSummary
import dev.zophop.ui.p2p.P2pPairingBottomSheet
import dev.zophop.ui.p2p.P2pPeerDeliveryPolicyBottomSheet
import dev.zophop.ui.p2p.P2pPingTerminalDialog
import dev.zophop.ui.p2p.PAIRING_MODE_CONNECT
import dev.zophop.ui.p2p.PAIRING_MODE_MY_QR
import dev.zophop.ui.p2p.rememberLinkedCompanionsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Suppress("LongParameterList", "CyclomaticComplexMethod", "LongMethod")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CredentialsScreen(
    viewModel: MainViewModel,
    isLoading: Boolean = false,
    searchQuery: String = "",
    inUseOnly: Boolean? = null,
    onInUseOnlyChange: ((Boolean) -> Unit)? = null,
    typeFilter: String? = null,
    onTypeFilterChange: ((String?) -> Unit)? = null,
    sortOption: CredentialSortOption? = null,
    onSortOptionChange: ((CredentialSortOption) -> Unit)? = null,
    onResetFilters: (() -> Unit)? = null,
) {
    val uiState by viewModel.uiState.collectAsState()
    val credentialsState by viewModel.credentials.collectAsState()
    val workflowsState by viewModel.workflows.collectAsState()
    val preconditionsState by viewModel.preconditions.collectAsState()

    val credentials = credentialsState.orEmpty()
    val workflows = workflowsState.orEmpty()
    val preconditions = preconditionsState.orEmpty()
    val p2pServerStatus by viewModel.p2pServerStatus.collectAsState()

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var pluginRefreshTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    pluginRefreshTick++
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    var availableCredentialTypeIds by remember { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(pluginRefreshTick) {
        val specs = withContext(Dispatchers.IO) {
            CredentialSpecRegistry(context).getAllCredentialSpecs()
        }
        availableCredentialTypeIds = specs.map { it.typeId }.toSet()
    }

    if (isLoading) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp),
            )
        }
        return
    }
    var editingCredential by remember { mutableStateOf<Credential?>(null) }
    var pendingDeleteCredential by remember { mutableStateOf<Credential?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showP2pPairingSheet by remember { mutableStateOf(false) }
    var p2pRepairCredentialId by remember { mutableStateOf<String?>(null) }
    var p2pPairingInitialTab by remember { mutableIntStateOf(0) }
    var pingTargetPeer by remember { mutableStateOf<P2pPeerConfig?>(null) }
    var deliveryPolicyTargetPeer by remember { mutableStateOf<P2pPeerConfig?>(null) }
    var busyP2pCredId by remember { mutableStateOf<String?>(null) }
    var isRotatingLocalCert by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    var localInUseOnly by rememberSaveable { mutableStateOf(false) }
    var localTypeFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var localSortOption by rememberSaveable { mutableStateOf(CredentialSortOption.NAME_ASC) }

    val activeInUseOnly = inUseOnly ?: localInUseOnly
    val activeTypeFilter = if (onTypeFilterChange != null) typeFilter else localTypeFilter
    val activeSortOption = sortOption ?: localSortOption

    val applyInUseOnly: (Boolean) -> Unit = { next ->
        if (onInUseOnlyChange != null) onInUseOnlyChange(next) else localInUseOnly = next
    }
    val applyTypeFilter: (String?) -> Unit = { next ->
        if (onTypeFilterChange != null) onTypeFilterChange(next) else localTypeFilter = next
    }
    val applySortOption: (CredentialSortOption) -> Unit = { next ->
        if (onSortOptionChange != null) onSortOptionChange(next) else localSortOption = next
    }
    val resetAllControls: () -> Unit = {
        localInUseOnly = false
        localTypeFilter = null
        localSortOption = CredentialSortOption.NAME_ASC
        onResetFilters?.invoke()
    }

    val visibleCredentials =
        remember(credentials) {
            credentials.filterNot { it.type.equals(CredentialType.P2P_IDENTITY, ignoreCase = true) }
        }
    val linkedWorkflowCounts =
        remember(workflows) {
            val counts = mutableMapOf<String, Int>()
            workflows.forEach { wf ->
                val seenInWf = mutableSetOf<String>()
                wf.nodes.forEach { node ->
                    val credId =
                        runCatching {
                            parseJsonObjectSafe(node.configJson).optString("credentialId")
                        }.getOrDefault("")
                    if (credId.isNotBlank() && seenInWf.add(credId)) {
                        counts[credId] = (counts[credId] ?: 0) + 1
                    }
                }
            }
            counts
        }
    val linkedPreconditionCounts =
        remember(preconditions) {
            val counts = mutableMapOf<String, Int>()
            preconditions.forEach { prec ->
                val credId = prec.credentialId
                if (!credId.isNullOrBlank()) {
                    counts[credId] = (counts[credId] ?: 0) + 1
                }
            }
            counts
        }
    val linkedCredentialIds =
        remember(visibleCredentials, linkedWorkflowCounts, linkedPreconditionCounts) {
            visibleCredentials
                .asSequence()
                .map { it.id }
                .filter { id -> (linkedWorkflowCounts[id] ?: 0) > 0 || (linkedPreconditionCounts[id] ?: 0) > 0 }
                .toSet()
        }
    val availableTypes =
        remember(visibleCredentials) {
            extractAvailableCredentialTypes(visibleCredentials)
        }
    val filteredCredentials =
        remember(
            visibleCredentials,
            linkedCredentialIds,
            searchQuery,
            activeInUseOnly,
            activeTypeFilter,
            activeSortOption,
        ) {
            filterAndSortCredentials(
                credentials = visibleCredentials,
                linkedCredentialIds = linkedCredentialIds,
                searchQuery = searchQuery,
                inUseOnly = activeInUseOnly,
                typeFilter = activeTypeFilter,
                sortOption = activeSortOption,
            )
        }
    val hasActiveControls =
        activeInUseOnly ||
            activeTypeFilter != null ||
            searchQuery.isNotBlank() ||
            activeSortOption != CredentialSortOption.NAME_ASC

    val meshSummary =
        remember(p2pServerStatus, credentials, isRotatingLocalCert) {
            buildP2pMeshDevicesSummary(
                credentials = credentials,
                serverStatus = p2pServerStatus,
                isRotatingCert = isRotatingLocalCert,
            )
        }

    fun requestEnableSecurity() {
        BiometricAuthHelper.requestBiometricUnlock(
            context = context,
            title = "Enable Vault Security",
            subtitle = "Authenticate using biometrics or device PIN/pattern to enable vault security lock.",
            onSuccess = { viewModel.toggleLockCredentialsWithBiometric(true) },
            onError = { message ->
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            },
            allowBypassWhenNoLockEnrolled = false,
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (visibleCredentials.isNotEmpty()) {
                CredentialFilterStrip(
                    totalCount = visibleCredentials.size,
                    inUseCount = linkedCredentialIds.size,
                    inUseOnly = activeInUseOnly,
                    onInUseOnlyChange = applyInUseOnly,
                    typeFilter = activeTypeFilter,
                    availableTypes = availableTypes,
                    onTypeFilterChange = applyTypeFilter,
                    sortOption = activeSortOption,
                    hasActiveControls = hasActiveControls,
                    onResetFilters = resetAllControls,
                    modifier = Modifier.padding(top = 6.dp),
                    onSortOptionChange = applySortOption,
                )
            }

            val listState = rememberLazyListState()
            LazyColumn(
                state = listState,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(bottom = 88.dp),
            ) {
                item(key = "cred_top_spacer", contentType = "spacer") {
                    Spacer(modifier = Modifier.height(if (visibleCredentials.isNotEmpty()) 4.dp else 12.dp))
                }

                // Biometric Security Lock Suggestion Banner
                if (!hasActiveControls && !uiState.lockCredentialsWithBiometric && !uiState.dismissedBiometricBanner) {
                    item(key = "cred_biometric_banner", contentType = "banner") {
                        BiometricSecuritySuggestionBanner(
                            onEnableClick = { requestEnableSecurity() },
                            onDismissClick = { viewModel.dismissBiometricBanner() },
                        )
                    }
                }

                if (!hasActiveControls) {
                    item(key = "cred_p2p_mesh", contentType = "p2p_mesh") {
                        P2pMeshDevicesCard(
                            summary = meshSummary,
                            onPairDevice = {
                                p2pRepairCredentialId = null
                                p2pPairingInitialTab = PAIRING_MODE_CONNECT
                                showP2pPairingSheet = true
                            },
                            onShowMyQr = {
                                p2pRepairCredentialId = null
                                p2pPairingInitialTab = PAIRING_MODE_MY_QR
                                showP2pPairingSheet = true
                            },
                            onRotateLocalCert = {
                                coroutineScope.launch {
                                    isRotatingLocalCert = true
                                    val (rotated, notified) = viewModel.rotateLocalP2pIdentity()
                                    isRotatingLocalCert = false
                                    Toast.makeText(
                                        context,
                                        "Rotated device TLS cert (v${rotated.keyVersion}); notified $notified peer(s).",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                        )
                    }
                    item(key = "cred_linked_companions", contentType = "linked_companions") {
                        LinkedCompanionsSection(context = context)
                    }
                }

                if (visibleCredentials.isEmpty()) {
                    item(key = "cred_empty", contentType = "empty") {
                        OutlinedCard(
                            modifier = Modifier.fillMaxWidth(),
                            colors =
                                CardDefaults.outlinedCardColors(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                ),
                        ) {
                            Box(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "No saved credentials found. Tap '+ Add Credential' below to add one.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else if (filteredCredentials.isEmpty()) {
                    item(key = "cred_filtered_empty", contentType = "empty") {
                        CredentialFilteredEmptyCard(onResetFilters = resetAllControls)
                    }
                } else {
                    items(
                        items = filteredCredentials,
                        key = { it.id },
                        contentType = { if (it.type == CredentialType.P2P_PEER) "credential_p2p" else "credential_generic" },
                    ) { cred ->
                        val linkedWorkflowCount = linkedWorkflowCounts[cred.id] ?: 0
                        val linkedPreconditionCount = linkedPreconditionCounts[cred.id] ?: 0

                        val isMissingPlugin =
                            remember(cred.type, availableCredentialTypeIds) {
                                CredentialSpecRegistry.isCredentialTypeMissingPlugin(
                                    credentialType = cred.type,
                                    availableCredentialTypeIds = availableCredentialTypeIds,
                                )
                            }

                        CredentialCardItem(
                            credential = cred,
                            linkedWorkflowCount = linkedWorkflowCount,
                            linkedPreconditionCount = linkedPreconditionCount,
                            isMissingPlugin = isMissingPlugin,
                            isP2pActionBusy = busyP2pCredId == cred.id,
                            onEdit = { editingCredential = cred },
                            onDelete = { pendingDeleteCredential = cred },
                            onP2pPing = {
                                pingTargetPeer = P2pIdentityStore.credentialToPeer(cred)
                            },
                            onP2pHello = {
                                val peer = P2pIdentityStore.credentialToPeer(cred)
                                coroutineScope.launch {
                                    busyP2pCredId = cred.id
                                    viewModel
                                        .sendP2pHello(peer)
                                        .onSuccess {
                                            Toast.makeText(context, "Synced IP endpoints with ${peer.name}", Toast.LENGTH_SHORT).show()
                                        }.onFailure { err ->
                                            Toast.makeText(context, "Hello failed: ${err.message}", Toast.LENGTH_SHORT).show()
                                        }
                                    busyP2pCredId = null
                                }
                            },
                            onP2pRotateSecret = {
                                val peer = P2pIdentityStore.credentialToPeer(cred)
                                coroutineScope.launch {
                                    busyP2pCredId = cred.id
                                    viewModel
                                        .rotateP2pPeerSecret(peer)
                                        .onSuccess { rotated ->
                                            Toast.makeText(context, "Rotated shared secret to v${rotated.keyVersion}", Toast.LENGTH_SHORT).show()
                                        }.onFailure { err ->
                                            Toast.makeText(context, "Rotate failed: ${err.message}", Toast.LENGTH_SHORT).show()
                                        }
                                    busyP2pCredId = null
                                }
                            },
                            onP2pRepair = {
                                p2pRepairCredentialId = cred.id
                                p2pPairingInitialTab = PAIRING_MODE_CONNECT
                                showP2pPairingSheet = true
                            },
                            onP2pDeliveryPolicy = {
                                val targetPeer = P2pIdentityStore.credentialToPeer(cred)
                                if (uiState.lockCredentialsWithBiometric) {
                                    BiometricAuthHelper.requestBiometricUnlock(
                                        context = context,
                                        title = "Unlock Queue & Precondition Rules",
                                        subtitle = "Authenticate to view or modify queue & precondition rules for ${targetPeer.name}.",
                                        onSuccess = { deliveryPolicyTargetPeer = targetPeer },
                                        onError = { message ->
                                            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                                        },
                                    )
                                } else {
                                    deliveryPolicyTargetPeer = targetPeer
                                }
                            },
                        )
                    }
                }

                item(key = "cred_bottom_spacer", contentType = "spacer") {
                    Spacer(modifier = Modifier.height(80.dp))
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = { showAddDialog = true },
            icon = { Icon(Icons.Default.Add, contentDescription = "Add Credential") },
            text = { Text("Add Credential") },
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }

    if (showAddDialog) {
        CredentialBottomSheet(
            credential = null,
            linkedWorkflowCount = 0,
            linkedPreconditionCount = 0,
            isLockEnabled = uiState.lockCredentialsWithBiometric,
            onDismiss = { showAddDialog = false },
            onSave = { newCred ->
                viewModel.saveCredential(newCred)
                if (newCred.type.equals(CredentialType.BLOB_AUTH, ignoreCase = true)) {
                    val prefs = context.getSharedPreferences(dev.zophop.worker.backup.CloudBackupPrefs.PREFS_NAME, android.content.Context.MODE_PRIVATE)
                    val url = resolveBackupServerUrl(newCred)
                    val tok = resolveBackupServerToken(newCred)
                    prefs.edit()
                        .putString(dev.zophop.worker.backup.CloudBackupPrefs.KEY_SELECTED_CREDENTIAL_ID, newCred.id)
                        .apply {
                            if (url.isNotBlank()) putString(dev.zophop.worker.backup.CloudBackupPrefs.KEY_SERVER_URL, url)
                            if (tok.isNotBlank()) {
                                putString(
                                    dev.zophop.worker.backup.CloudBackupPrefs.KEY_SERVER_TOKEN_ENC,
                                    dev.zophop.data.DatabaseEncryption.encrypt(tok),
                                )
                            }
                        }
                        .apply()
                }
                showAddDialog = false
            },
            extraContent = { selectedTypeId, dataMap, onDataChanged ->
                when {
                    selectedTypeId.equals(CredentialType.BLOB_AUTH, ignoreCase = true) -> {
                        ZopHopServerCredentialSection(
                            credentialId = null,
                            credentialDataMap = dataMap,
                            onDataChanged = onDataChanged,
                        )
                    }
                    selectedTypeId.equals(CredentialType.IMMICH_AUTH, ignoreCase = true) -> {
                        var showImmichTerminal by remember { mutableStateOf(false) }
                        ImmichCredentialSection(
                            credentialDataMap = dataMap,
                            allowDebugHttp = BuildConfig.DEBUG,
                            onTestWithTerminal = { _, _ -> showImmichTerminal = true },
                        )
                        if (showImmichTerminal) {
                            CredentialHealthcheckTerminalSheet(
                                credentialType = selectedTypeId,
                                credentialDataMap = dataMap,
                                onDismiss = { showImmichTerminal = false },
                            )
                        }
                    }
                    dev.zophop.domain.engine.CredentialHealthChecker.supportsHealthcheck(selectedTypeId) -> {
                        CredentialHealthcheckSection(
                            credentialType = selectedTypeId,
                            credentialDataMap = dataMap,
                        )
                    }
                }
            },
        )
    }

    if (showP2pPairingSheet) {
        P2pPairingBottomSheet(
            viewModel = viewModel,
            targetRepairCredentialId = p2pRepairCredentialId,
            initialTab = p2pPairingInitialTab,
            onDismiss = { showP2pPairingSheet = false },
        )
    }

    pingTargetPeer?.let { targetPeer ->
        P2pPingTerminalDialog(
            peer = targetPeer,
            serverStatus = p2pServerStatus,
            createPingClient = { viewModel.createP2pPingClient(it) },
            onSendPacket = { peerArg, seq, client ->
                viewModel.pingP2pPeerPacket(peerArg, seq, client)
            },
            onDismiss = { pingTargetPeer = null },
        )
    }

    deliveryPolicyTargetPeer?.let { targetPeer ->
        P2pPeerDeliveryPolicyBottomSheet(
            peer = targetPeer,
            globalRequireVpn = uiState.p2pChatRequireVpn,
            globalRequireHealthCheck = uiState.p2pChatRequireHealthCheck,
            globalPreconditionIds = uiState.p2pChatPreconditionIds,
            globalMaxAutoRetries = uiState.p2pChatMaxAutoRetries,
            availablePreconditions = preconditions,
            onDismiss = { deliveryPolicyTargetPeer = null },
            onSave = { reqVpn, reqHealth, precIds, maxRetries ->
                viewModel.updatePeerDeliveryPolicy(
                    peerId = targetPeer.peerId,
                    requireVpnOverride = reqVpn,
                    requireHealthCheckOverride = reqHealth,
                    preconditionIds = precIds,
                    maxAutoRetriesOverride = maxRetries,
                )
                deliveryPolicyTargetPeer = null
                Toast.makeText(context, "Updated queue rules for ${targetPeer.name}", Toast.LENGTH_SHORT).show()
            },
        )
    }

    editingCredential?.let { cred ->
        val linkedWorkflows = remember(workflows, cred.id) { findLinkedWorkflows(workflows, cred.id) }
        val linkedPreconditions = remember(preconditions, cred.id) { preconditions.filter { it.credentialId == cred.id } }

        CredentialBottomSheet(
            credential = cred,
            linkedWorkflowCount = linkedWorkflows.size,
            linkedPreconditionCount = linkedPreconditions.size,
            isLockEnabled = uiState.lockCredentialsWithBiometric,
            onDismiss = { editingCredential = null },
            onSave = { updated ->
                viewModel.saveCredential(updated)
                if (updated.type.equals(CredentialType.BLOB_AUTH, ignoreCase = true)) {
                    val prefs = context.getSharedPreferences(dev.zophop.worker.backup.CloudBackupPrefs.PREFS_NAME, android.content.Context.MODE_PRIVATE)
                    val url = resolveBackupServerUrl(updated)
                    val tok = resolveBackupServerToken(updated)
                    prefs.edit()
                        .putString(dev.zophop.worker.backup.CloudBackupPrefs.KEY_SELECTED_CREDENTIAL_ID, updated.id)
                        .apply {
                            if (url.isNotBlank()) {
                                putString(dev.zophop.worker.backup.CloudBackupPrefs.KEY_SERVER_URL, url)
                            } else {
                                remove(dev.zophop.worker.backup.CloudBackupPrefs.KEY_SERVER_URL)
                            }
                            if (tok.isNotBlank()) {
                                putString(
                                    dev.zophop.worker.backup.CloudBackupPrefs.KEY_SERVER_TOKEN_ENC,
                                    dev.zophop.data.DatabaseEncryption.encrypt(tok),
                                )
                            } else {
                                remove(dev.zophop.worker.backup.CloudBackupPrefs.KEY_SERVER_TOKEN_ENC)
                            }
                        }
                        .apply()
                }
                editingCredential = null
            },
            extraContent = { selectedTypeId, dataMap, onDataChanged ->
                when {
                    selectedTypeId.equals(CredentialType.BLOB_AUTH, ignoreCase = true) -> {
                        ZopHopServerCredentialSection(
                            credentialId = cred.id,
                            credentialDataMap = dataMap,
                            onDataChanged = onDataChanged,
                        )
                    }
                    selectedTypeId.equals(CredentialType.IMMICH_AUTH, ignoreCase = true) -> {
                        var showImmichTerminal by remember { mutableStateOf(false) }
                        ImmichCredentialSection(
                            credentialDataMap = dataMap,
                            allowDebugHttp = BuildConfig.DEBUG,
                            onTestWithTerminal = { _, _ -> showImmichTerminal = true },
                        )
                        if (showImmichTerminal) {
                            CredentialHealthcheckTerminalSheet(
                                credentialType = selectedTypeId,
                                credentialDataMap = dataMap,
                                onDismiss = { showImmichTerminal = false },
                            )
                        }
                    }
                    dev.zophop.domain.engine.CredentialHealthChecker.supportsHealthcheck(selectedTypeId) -> {
                        CredentialHealthcheckSection(
                            credentialType = selectedTypeId,
                            credentialDataMap = dataMap,
                        )
                    }
                }
            },
        )
    }

    pendingDeleteCredential?.let { cred ->
        val linkedWorkflows = remember(workflows, cred.id) { findLinkedWorkflows(workflows, cred.id) }
        val linkedPreconditions = remember(preconditions, cred.id) { preconditions.filter { it.credentialId == cred.id } }

        if (linkedWorkflows.isNotEmpty() || linkedPreconditions.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = { pendingDeleteCredential = null },
                title = { Text("Cannot Delete Credential") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Credential '${cred.name}' is currently in use:")
                        if (linkedWorkflows.isNotEmpty()) {
                            Text("Workflows (${linkedWorkflows.size}):", fontWeight = FontWeight.Bold)
                            linkedWorkflows.forEach { wf ->
                                Text("• ${wf.name}")
                            }
                        }
                        if (linkedPreconditions.isNotEmpty()) {
                            Text("Preconditions (${linkedPreconditions.size}):", fontWeight = FontWeight.Bold)
                            linkedPreconditions.forEach { prec ->
                                Text("• ${prec.name}")
                            }
                        }
                        Text(
                            "Please remove this credential from the items above before deleting it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = { pendingDeleteCredential = null }) {
                        Text("OK")
                    }
                },
            )
        } else {
            val isPeerCredential = cred.type.equals(CredentialType.P2P_PEER, ignoreCase = true)
            var deletePeerChatHistory by remember(cred.id) { mutableStateOf(true) }
            AlertDialog(
                onDismissRequest = { pendingDeleteCredential = null },
                title = { Text("Delete Credential?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Are you sure you want to delete credential '${cred.name}'?")
                        if (isPeerCredential) {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { deletePeerChatHistory = !deletePeerChatHistory },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Checkbox(
                                    checked = deletePeerChatHistory,
                                    onCheckedChange = { deletePeerChatHistory = it },
                                )
                                Text(
                                    text = "Also delete chat history for this peer",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel.deleteCredential(
                                id = cred.id,
                                deletePeerChatHistory = isPeerCredential && deletePeerChatHistory,
                            )
                            pendingDeleteCredential = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text("Delete")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDeleteCredential = null }) {
                        Text("Cancel")
                    }
                },
            )
        }
    }
}

private fun findLinkedWorkflows(
    workflows: List<Workflow>,
    credentialId: String,
): List<Workflow> =
    workflows.filter { wf ->
        wf.nodes.any { node ->
            runCatching {
                parseJsonObjectSafe(node.configJson).optString("credentialId") == credentialId
            }.getOrDefault(false)
        }
    }

private fun buildP2pMeshDevicesSummary(
    credentials: List<Credential>,
    serverStatus: P2pServerStatus,
    isRotatingCert: Boolean,
): P2pMeshDevicesSummary {
    val localIdentity =
        credentials
            .firstOrNull { it.type.equals(CredentialType.P2P_IDENTITY, ignoreCase = true) }
            ?.let(P2pIdentityStore::credentialToIdentity)
    val pairedPeerCount =
        credentials.count { it.type.equals(CredentialType.P2P_PEER, ignoreCase = true) }
    val resolvedPeerId = serverStatus.peerId.ifBlank { localIdentity?.peerId.orEmpty() }
    val resolvedKeyVersion =
        if (serverStatus.peerId.isNotBlank()) serverStatus.keyVersion else localIdentity?.keyVersion ?: 1
    return P2pMeshDevicesSummary(
        peerId = resolvedPeerId,
        keyVersion = resolvedKeyVersion,
        isListenerRunning = serverStatus.isRunning,
        listenPort = serverStatus.port,
        vpnEndpoint = serverStatus.vpnEndpoint,
        lanEndpoint = serverStatus.lanEndpoint,
        pairedPeerCount = pairedPeerCount,
        isRotatingCert = isRotatingCert,
    )
}

@Composable
fun BiometricSecuritySuggestionBanner(
    onEnableClick: () -> Unit,
    onDismissClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        colors =
            CardDefaults.outlinedCardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Enhance Vault Security",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                IconButton(
                    onClick = onDismissClick,
                    modifier = Modifier.size(24.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Dismiss Suggestion",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            Text(
                text = "Require Biometrics or Device Credentials (PIN, Pattern, Password) to reveal secret passwords & tokens in your Vault.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Button(
                    onClick = onEnableClick,
                    modifier = Modifier.heightIn(min = 34.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Enable Biometric Lock", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

private val CredentialCardShape = RoundedCornerShape(14.dp)
private val CredentialIconShape = RoundedCornerShape(10.dp)
private val CredentialBannerShape = RoundedCornerShape(8.dp)
private val CredentialBadgeShape = RoundedCornerShape(4.dp)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CredentialCardItem(
    credential: Credential,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    linkedWorkflowCount: Int = 0,
    linkedPreconditionCount: Int = 0,
    isMissingPlugin: Boolean = false,
    isP2pActionBusy: Boolean = false,
    onP2pPing: () -> Unit = {},
    onP2pHello: () -> Unit = {},
    onP2pRotateSecret: () -> Unit = {},
    onP2pRepair: () -> Unit = {},
    onP2pDeliveryPolicy: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    OutlinedCard(
        modifier =
            modifier
                .fillMaxWidth()
                .clickable(onClick = onEdit),
        shape = CredentialCardShape,
        colors = CardDefaults.outlinedCardColors(containerColor = cs.surface),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(36.dp)
                                .background(cs.primaryContainer.copy(alpha = 0.7f), CredentialIconShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    Column {
                        Text(
                            text = credential.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = credential.type.replace("_", " "),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            fontSize = 11.sp,
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit",
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete",
                            tint = cs.error,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            if (isMissingPlugin) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(cs.tertiaryContainer.copy(alpha = 0.65f), CredentialBannerShape)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = cs.tertiary,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "Plugin not installed (${credential.type})",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onTertiaryContainer,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Usage Badges
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isMissingPlugin) {
                    Row(
                        modifier =
                            Modifier
                                .background(cs.tertiaryContainer, CredentialBadgeShape)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null, tint = cs.onTertiaryContainer, modifier = Modifier.size(11.dp))
                        Text(
                            text = "Missing Plugin",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onTertiaryContainer,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
                val wfBg = if (linkedWorkflowCount > 0) cs.primaryContainer.copy(alpha = 0.8f) else cs.surfaceContainerLow
                val wfFg = if (linkedWorkflowCount > 0) cs.onPrimaryContainer else cs.onSurfaceVariant
                Row(
                    modifier =
                        Modifier
                            .background(wfBg, CredentialBadgeShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Default.AccountTree, contentDescription = null, tint = wfFg, modifier = Modifier.size(11.dp))
                    Text(
                        text =
                            if (linkedWorkflowCount > 0) {
                                "$linkedWorkflowCount Workflow${if (linkedWorkflowCount > 1) "s" else ""}"
                            } else {
                                "No Workflows"
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = wfFg,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                val pcBg = if (linkedPreconditionCount > 0) cs.secondaryContainer.copy(alpha = 0.8f) else cs.surfaceContainerLow
                val pcFg = if (linkedPreconditionCount > 0) cs.onSecondaryContainer else cs.onSurfaceVariant
                Row(
                    modifier =
                        Modifier
                            .background(pcBg, CredentialBadgeShape)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Default.Shield, contentDescription = null, tint = pcFg, modifier = Modifier.size(11.dp))
                    Text(
                        text =
                            if (linkedPreconditionCount > 0) {
                                "$linkedPreconditionCount Precondition${if (linkedPreconditionCount > 1) "s" else ""}"
                            } else {
                                "No Preconditions"
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = pcFg,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            if (credential.type == CredentialType.P2P_PEER) {
                val username = credential.dataMap["username"].orEmpty().trim()
                if (username.isNotBlank()) {
                    Text(
                        text = "@$username",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.primary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val ep = credential.dataMap["primaryEndpoint"].orEmpty().ifBlank { credential.dataMap["fallbackEndpoint"].orEmpty() }
                val kv = credential.dataMap["keyVersion"].orEmpty().ifBlank { "1" }
                if (ep.isNotBlank()) {
                    Text(
                        text = "Endpoint: $ep (v$kv)",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    OutlinedButton(onClick = onP2pPing, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.heightIn(min = 30.dp)) {
                        Text("Ping", fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = onP2pHello, enabled = !isP2pActionBusy, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.heightIn(min = 30.dp)) {
                        if (isP2pActionBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.8.dp)
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        Text("Hello", fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = onP2pRotateSecret, enabled = !isP2pActionBusy, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.heightIn(min = 30.dp)) {
                        Text("Rotate Secret", fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = onP2pRepair, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.heightIn(min = 30.dp)) {
                        Text("Re-pair QR", fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = onP2pDeliveryPolicy, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp), modifier = Modifier.heightIn(min = 30.dp)) {
                        Text("Queue Rules", fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun LinkedCompanionsSection(context: android.content.Context) {
    val linkedCompanionsState = rememberLinkedCompanionsState()
    if (linkedCompanionsState != null) {
        LinkedCompanionsCard(
            state = linkedCompanionsState,
            context = context,
        )
    }
}

@Composable
private fun CredentialHealthcheckSection(
    credentialType: String,
    credentialDataMap: Map<String, String>,
) {
    var showTerminalSheet by remember { mutableStateOf(false) }
    var lastReport by remember(credentialType, credentialDataMap) {
        mutableStateOf<dev.zophop.domain.engine.CredentialHealthcheckReport?>(null)
    }

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Service Healthcheck",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Button(
                onClick = { showTerminalSheet = true },
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Terminal,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(if (lastReport == null) "Check Health" else "Open Diagnostic Terminal")
            }
            lastReport?.let { report ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (report.ok) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = if (report.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "${report.summary} (${report.latencyMs}ms)",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (report.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }

    if (showTerminalSheet) {
        CredentialHealthcheckTerminalSheet(
            credentialType = credentialType,
            credentialDataMap = credentialDataMap,
            onCompleted = { lastReport = it },
            onDismiss = { showTerminalSheet = false },
        )
    }
}

private fun resolveHealthcheckProtocol(
    upperType: String,
    credentialDataMap: Map<String, String>,
): TerminalProtocol =
    when (upperType) {
        CredentialType.SMTP_AUTH -> TerminalProtocol.SMTP
        CredentialType.RELAY_AUTH -> TerminalProtocol.WSS
        CredentialType.TELEGRAM_AUTH, CredentialType.TELEGRAM_BOT -> TerminalProtocol.TELEGRAM
        "PING" -> TerminalProtocol.PING
        else -> {
            val url =
                credentialDataMap["serverUrl"]
                    ?: credentialDataMap["baseUrl"]
                    ?: credentialDataMap["url"]
                    ?: credentialDataMap["styleUrl"]
                    ?: ""
            if (url.trim().startsWith("http://", ignoreCase = true)) TerminalProtocol.HTTP else TerminalProtocol.HTTPS
        }
    }

private fun resolveHealthcheckTargetHost(
    upperType: String,
    credentialDataMap: Map<String, String>,
): String =
    credentialDataMap["serverUrl"]
        ?: credentialDataMap["relayUrl"]
        ?: credentialDataMap["host"]
        ?: credentialDataMap["smtpHost"]
        ?: credentialDataMap["styleUrl"]
        ?: credentialDataMap["url"]
        ?: upperType

private fun mapProbeLogLevel(line: String): TerminalLogLevel =
    when {
        line.contains("PASS:") -> TerminalLogLevel.SUCCESS
        line.contains("FAIL:") -> TerminalLogLevel.ERROR
        line.contains("> ") || line.contains("GET ") || line.contains("TCP ") || line.contains("TLS ") ->
            TerminalLogLevel.COMMAND
        else -> TerminalLogLevel.STDOUT
    }

@Composable
fun CredentialHealthcheckTerminalSheet(
    credentialType: String,
    credentialDataMap: Map<String, String>,
    onCompleted: ((dev.zophop.domain.engine.CredentialHealthcheckReport) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val upperType = credentialType.uppercase(java.util.Locale.ROOT)
    val protocol = remember(upperType, credentialDataMap) { resolveHealthcheckProtocol(upperType, credentialDataMap) }
    val targetHost = remember(upperType, credentialDataMap) { resolveHealthcheckTargetHost(upperType, credentialDataMap) }
    val commandLine = "zophop-probe --protocol ${protocol.badge.lowercase(java.util.Locale.ROOT)} --type $upperType"

    var runTrigger by remember { mutableIntStateOf(1) }
    var isRunning by remember { mutableStateOf(true) }
    var entries by remember { mutableStateOf<List<TerminalLogLine>>(emptyList()) }
    var report by remember { mutableStateOf<dev.zophop.domain.engine.CredentialHealthcheckReport?>(null) }

    LaunchedEffect(runTrigger) {
        if (runTrigger <= 0) return@LaunchedEffect
        isRunning = true
        report = null
        entries = emptyList()
        val res =
            dev.zophop.domain.engine.CredentialHealthChecker.checkHealthWithLogs(
                type = credentialType,
                dataMap = credentialDataMap,
                onLog = { line ->
                    entries = entries + TerminalLogLine(text = line, level = mapProbeLogLevel(line))
                },
            )
        report = res
        isRunning = false
        onCompleted?.invoke(res)
    }

    val stats =
        buildList {
            add(TerminalStatItem("PROTOCOL", protocol.badge, TerminalLogLevel.COMMAND))
            report?.let {
                add(
                    TerminalStatItem(
                        label = "STATUS",
                        value = if (it.ok) "PASS" else "FAIL",
                        level = if (it.ok) TerminalLogLevel.SUCCESS else TerminalLogLevel.ERROR,
                    ),
                )
                add(TerminalStatItem("LATENCY", "${it.latencyMs} ms", TerminalLogLevel.STDOUT))
            } ?: run {
                add(TerminalStatItem("STATUS", "PROBING", TerminalLogLevel.INFO))
                add(TerminalStatItem("LATENCY", "--", TerminalLogLevel.INFO))
            }
        }

    TerminalLogBottomSheet(
        title = "$upperType Healthcheck",
        subtitle = targetHost.ifBlank { null },
        protocol = protocol,
        commandLine = commandLine,
        entries = entries,
        isRunning = isRunning,
        activeLineText = "Probing ${protocol.badge} endpoint...",
        statusBadge = report?.let { it.ok to if (it.ok) "PASS" else "FAIL" },
        stats = stats,
        runAgainLabel = "Run Probe",
        onRunAgain = { runTrigger++ },
        onClear = {
            entries = emptyList()
            report = null
        },
        onDismiss = onDismiss,
    )
}
