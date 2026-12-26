@file:Suppress("MatchingDeclarationName")

package dev.zophop.ui.p2p

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dagger.hilt.android.EntryPointAccessors
import dev.zophop.data.CompanionDeviceEntity
import dev.zophop.domain.model.AppJson
import dev.zophop.p2p.CompanionHubManager
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.p2p.PendingCompanionApproval
import dev.zophop.plugin.p2p.CompanionCapability
import dev.zophop.plugin.p2p.P2pConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@Stable
class LinkedCompanionsState(
    val hub: CompanionHubManager,
    val p2pService: P2pServiceManager,
    val devices: List<CompanionDeviceEntity>,
    val pendingApproval: PendingCompanionApproval?,
    val onlinePeerIds: Set<String>,
)

@Composable
fun rememberLinkedCompanionsState(): LinkedCompanionsState? {
    val context = LocalContext.current
    val entryPoint =
        remember(context.applicationContext) {
            runCatching {
                EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    CompanionUiEntryPoint::class.java,
                )
            }.getOrNull()
        } ?: return null
    val hub = remember(entryPoint) { entryPoint.companionHubManager() }
    val p2pService = remember(entryPoint) { entryPoint.p2pServiceManager() }
    val devices by hub.devicesFlow.collectAsState(initial = emptyList())
    val pendingApproval by hub.pendingApproval.collectAsState()
    val onlinePeerIds by hub.onlinePeerIds.collectAsState()
    return remember(hub, p2pService, devices, pendingApproval, onlinePeerIds) {
        LinkedCompanionsState(hub, p2pService, devices, pendingApproval, onlinePeerIds)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkedCompanionsCard(
    state: LinkedCompanionsState,
    context: android.content.Context,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val hub = state.hub
    val p2pService = state.p2pService
    val devices = state.devices
    val pendingApproval = state.pendingApproval
    val onlinePeerIds = state.onlinePeerIds

    var isExpanded by rememberSaveable { mutableStateOf(false) }
    var showPairingDialog by remember { mutableStateOf(false) }
    var permissionsDeviceId by remember { mutableStateOf<String?>(null) }
    var deviceToRemove by remember { mutableStateOf<CompanionDeviceEntity?>(null) }
    var pendingCapsByPeer by remember { mutableStateOf<Map<String, Set<String>>>(emptyMap()) }
    var syncingCapKeysByPeer by remember { mutableStateOf<Map<String, Set<String>>>(emptyMap()) }
    var activeSyncCountByPeer by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }

    val dispatchCapsUpdate: (String, Set<String>, Set<String>) -> Unit = { peerId, nextCaps, affectedKeys ->
        pendingCapsByPeer = pendingCapsByPeer + (peerId to nextCaps)
        syncingCapKeysByPeer =
            syncingCapKeysByPeer + (peerId to (syncingCapKeysByPeer[peerId].orEmpty() + affectedKeys))
        activeSyncCountByPeer =
            activeSyncCountByPeer + (peerId to ((activeSyncCountByPeer[peerId] ?: 0) + 1))

        scope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    runCatching { hub.updateCompanionCapabilities(peerId, nextCaps) }
                }
            val remaining = ((activeSyncCountByPeer[peerId] ?: 1) - 1).coerceAtLeast(0)
            if (remaining == 0) {
                activeSyncCountByPeer = activeSyncCountByPeer - peerId
                pendingCapsByPeer = pendingCapsByPeer - peerId
            } else {
                activeSyncCountByPeer = activeSyncCountByPeer + (peerId to remaining)
            }
            val nextKeys = syncingCapKeysByPeer[peerId].orEmpty() - affectedKeys
            syncingCapKeysByPeer =
                if (nextKeys.isEmpty()) {
                    syncingCapKeysByPeer - peerId
                } else {
                    syncingCapKeysByPeer + (peerId to nextKeys)
                }
            if (result.isFailure) {
                Toast
                    .makeText(
                        context,
                        result.exceptionOrNull()?.message ?: "Failed to update permissions",
                        Toast.LENGTH_SHORT,
                    ).show()
            }
        }
    }

    val handleCapabilityToggle: (String, String, Set<String>) -> Unit = { peerId, capKey, baseCaps ->
        val currentCaps = pendingCapsByPeer[peerId] ?: baseCaps
        val nextCaps = if (capKey in currentCaps) currentCaps - capKey else currentCaps + capKey
        dispatchCapsUpdate(peerId, nextCaps, setOf(capKey))
    }

    val handleBatchCapabilities: (String, Set<String>) -> Unit = { peerId, targetCaps ->
        dispatchCapsUpdate(peerId, targetCaps, ALL_CAPABILITY_KEYS)
    }

    val activeCount = devices.count { !it.isRevoked }
    val onlineCount = devices.count { !it.isRevoked && it.desktopPeerId in onlinePeerIds }
    val cs = MaterialTheme.colorScheme
    val subtitleText =
        when {
            activeCount > 0 && onlineCount > 0 ->
                "$onlineCount online • Syncing chats, calls & location"
            activeCount > 0 ->
                "$activeCount linked • Ready to sync when desktop opens"
            else ->
                "Sync chats, calls & location with macOS, Windows, or Linux"
        }

    OutlinedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(0.5.dp, cs.outlineVariant.copy(alpha = 0.7f)),
        colors = CardDefaults.outlinedCardColors(containerColor = cs.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LinkedCompanionsHeader(
                activeCount = activeCount,
                subtitleText = subtitleText,
                isExpanded = isExpanded,
                onToggleExpand = { isExpanded = !isExpanded },
            )

            Button(
                onClick = {
                    if (activeCount >= P2pConstants.MAX_ACTIVE_COMPANION_DEVICES) {
                        Toast
                            .makeText(
                                context,
                                "Limit of ${P2pConstants.MAX_ACTIVE_COMPANION_DEVICES} linked desktops reached. Remove one first.",
                                Toast.LENGTH_LONG,
                            ).show()
                    } else {
                        showPairingDialog = true
                    }
                },
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Link Desktop", fontWeight = FontWeight.SemiBold)
            }

            AnimatedVisibility(visible = isExpanded) {
                LinkedCompanionsListBody(
                    devices = devices,
                    onlinePeerIds = onlinePeerIds,
                    pendingCapsByPeer = pendingCapsByPeer,
                    onManagePermissions = { id -> permissionsDeviceId = id },
                    onRemoveClick = { deviceToRemove = it },
                )
            }
        }
    }

    val permissionsTargetDevice =
        permissionsDeviceId?.let { targetId ->
            devices.firstOrNull { it.desktopPeerId == targetId && !it.isRevoked }
        }
    LaunchedEffect(permissionsDeviceId, permissionsTargetDevice == null) {
        if (permissionsDeviceId != null && permissionsTargetDevice == null) {
            permissionsDeviceId = null
        }
    }
    permissionsTargetDevice?.let { targetDevice ->
        CompanionPermissionsSheet(
            device = targetDevice,
            isOnline = targetDevice.desktopPeerId in onlinePeerIds,
            optimisticCaps = pendingCapsByPeer[targetDevice.desktopPeerId],
            syncingCapKeys = syncingCapKeysByPeer[targetDevice.desktopPeerId].orEmpty(),
            onToggleCapability = { capKey, baseCaps ->
                handleCapabilityToggle(targetDevice.desktopPeerId, capKey, baseCaps)
            },
            onAllowAll = {
                handleBatchCapabilities(targetDevice.desktopPeerId, ALL_CAPABILITY_KEYS)
            },
            onResetDefaults = {
                handleBatchCapabilities(targetDevice.desktopPeerId, CompanionCapability.DEFAULT_CAPABILITIES)
            },
            onDismiss = { permissionsDeviceId = null },
        )
    }

    if (showPairingDialog) {
        CompanionPairingDialog(
            hub = hub,
            p2pService = p2pService,
            activeCompanionCount = activeCount,
            onDismiss = { showPairingDialog = false },
        )
    }

    pendingApproval?.let { pending ->
        CompanionApprovalDialog(
            pending = pending,
            onApprove = {
                scope.launch {
                    val result = hub.approvePendingCompanion()
                    if (result.isSuccess) {
                        Toast.makeText(context, "Linked ${pending.deviceName}", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, result.exceptionOrNull()?.message ?: "Failed to approve", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onDecline = { scope.launch { hub.rejectPendingCompanion() } },
        )
    }

    deviceToRemove?.let { dev ->
        CompanionRemoveDialog(
            device = dev,
            onConfirm = {
                scope.launch { hub.removeCompanionDevice(dev.desktopPeerId) }
                deviceToRemove = null
            },
            onDismiss = { deviceToRemove = null },
        )
    }
}

@Composable
private fun LinkedCompanionsListBody(
    devices: List<CompanionDeviceEntity>,
    onlinePeerIds: Set<String>,
    pendingCapsByPeer: Map<String, Set<String>>,
    onManagePermissions: (String) -> Unit,
    onRemoveClick: (CompanionDeviceEntity) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (devices.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = cs.surface,
                border = BorderStroke(0.5.dp, cs.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "No companion desktops linked yet. Tap \"Link Desktop\" and paste or scan the pairing URI in ZopHop Desktop Companion Mode.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp),
                )
            }
        } else {
            devices.forEach { device ->
                CompanionDeviceRow(
                    device = device,
                    isOnline = device.desktopPeerId in onlinePeerIds && !device.isRevoked,
                    optimisticCaps = pendingCapsByPeer[device.desktopPeerId],
                    onManagePermissions = { onManagePermissions(device.desktopPeerId) },
                    onRemoveClick = { onRemoveClick(device) },
                )
            }
        }
    }
}

@Composable
private fun CompanionRemoveDialog(
    device: CompanionDeviceEntity,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remove Companion Desktop?") },
        text = {
            Text(
                "\"${device.deviceName.ifBlank { device.desktopPeerId }}\" will immediately lose access to synced messages, workflow sinks, and calls.",
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            ) {
                Text("Remove")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun LinkedCompanionsHeader(
    activeCount: Int,
    subtitleText: String,
    isExpanded: Boolean,
    onToggleExpand: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onToggleExpand)
                .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = cs.primaryContainer.copy(alpha = 0.75f),
            modifier = Modifier.size(40.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Computer,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(21.dp),
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Linked Desktops",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (activeCount > 0) cs.primaryContainer else cs.surfaceContainerHighest,
                ) {
                    Text(
                        text = "$activeCount / ${P2pConstants.MAX_ACTIVE_COMPANION_DEVICES}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (activeCount > 0) cs.primary else cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                text = subtitleText,
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier.size(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (isExpanded) "Collapse" else "Expand",
                tint = cs.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CompanionApprovalDialog(
    pending: PendingCompanionApproval,
    onApprove: () -> Unit,
    onDecline: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Dialog(onDismissRequest = { /* Require explicit Approve/Decline */ }) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = cs.surface,
            border = BorderStroke(0.5.dp, cs.outlineVariant.copy(alpha = 0.7f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = cs.primaryContainer,
                    modifier = Modifier.size(52.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.VerifiedUser,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Approve Companion Desktop?",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = "\"${pending.deviceName}\" (${pending.platform}) wants to link and sync with this phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cs.primaryContainer.copy(alpha = 0.75f),
                    border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "VERIFICATION CODE",
                            style = MaterialTheme.typography.labelSmall,
                            letterSpacing = 1.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.onPrimaryContainer.copy(alpha = 0.8f),
                        )
                        Text(
                            text = "${pending.sasCode.take(3)} ${pending.sasCode.drop(3)}",
                            style = MaterialTheme.typography.headlineLarge,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = cs.onPrimaryContainer,
                        )
                    }
                }
                Text(
                    text = "Only approve if this 6-digit code matches what is shown on your computer.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onDecline,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.error),
                        border = BorderStroke(1.dp, cs.error.copy(alpha = 0.5f)),
                        modifier = Modifier.weight(1f).height(46.dp),
                    ) {
                        Text("Decline", fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = onApprove,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(46.dp),
                    ) {
                        Text("Approve", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun CompanionDeviceRow(
    device: CompanionDeviceEntity,
    isOnline: Boolean,
    optimisticCaps: Set<String>?,
    onManagePermissions: () -> Unit,
    onRemoveClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val persistedCaps =
        remember(device.capabilitiesJson) {
            runCatching {
                AppJson.decodeFromString<List<String>>(device.capabilitiesJson).toSet()
            }.getOrDefault(CompanionCapability.DEFAULT_CAPABILITIES)
        }
    val caps = optimisticCaps ?: persistedCaps
    val statusColor =
        when {
            device.isRevoked -> cs.error
            isOnline -> Color(0xFF16A34A)
            else -> cs.outline
        }
    val statusText =
        when {
            device.isRevoked -> "Revoked"
            isOnline -> "Online"
            else -> "Offline"
        }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.surface,
        border = BorderStroke(0.5.dp, cs.outlineVariant.copy(alpha = 0.65f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !device.isRevoked, onClick = onManagePermissions)
                    .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(modifier = Modifier.size(38.dp)) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (device.isRevoked) cs.errorContainer.copy(alpha = 0.6f) else cs.surfaceContainerHighest,
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Computer,
                            contentDescription = null,
                            tint = if (device.isRevoked) cs.error else cs.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Box(
                    modifier =
                        Modifier
                            .size(11.dp)
                            .align(Alignment.BottomEnd)
                            .clip(CircleShape)
                            .background(cs.surface)
                            .padding(1.5.dp)
                            .clip(CircleShape)
                            .background(statusColor),
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = device.deviceName.ifBlank { device.desktopPeerId.take(10) },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text =
                        if (device.isRevoked) {
                            "${device.platform.ifBlank { "DESKTOP" }} • $statusText"
                        } else {
                            "${device.platform.ifBlank { "DESKTOP" }} • $statusText • ${caps.size}/${ALL_CAPABILITY_KEYS.size} permissions"
                        },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (device.isRevoked) cs.error else cs.onSurfaceVariant,
                )
            }
            if (!device.isRevoked) {
                OutlinedButton(
                    onClick = onManagePermissions,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Permissions", fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }
            IconButton(onClick = onRemoveClick, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = if (device.isRevoked) Icons.Default.DeleteOutline else Icons.Default.LinkOff,
                    contentDescription = "Remove companion",
                    tint = cs.error,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompanionPermissionsSheet(
    device: CompanionDeviceEntity,
    isOnline: Boolean,
    optimisticCaps: Set<String>?,
    syncingCapKeys: Set<String>,
    onToggleCapability: (String, Set<String>) -> Unit,
    onAllowAll: () -> Unit,
    onResetDefaults: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var decodedCaps by remember(device.desktopPeerId) { mutableStateOf<Set<String>?>(null) }
    var isSheetSettled by remember(device.desktopPeerId) { mutableStateOf(false) }

    LaunchedEffect(device.desktopPeerId, device.capabilitiesJson) {
        val parsed =
            withContext(Dispatchers.Default) {
                runCatching {
                    AppJson.decodeFromString<List<String>>(device.capabilitiesJson).toSet()
                }.getOrDefault(CompanionCapability.DEFAULT_CAPABILITIES)
            }
        decodedCaps = parsed
    }

    LaunchedEffect(device.desktopPeerId) {
        withTimeoutOrNull(350L) {
            snapshotFlow { sheetState.currentValue }.first { it == SheetValue.Expanded }
        }
        isSheetSettled = true
    }

    val resolvedCaps = optimisticCaps ?: decodedCaps
    val isLoading = resolvedCaps == null || !isSheetSettled
    val isSyncingAny = syncingCapKeys.isNotEmpty()
    val statusPrefix = if (isOnline) "Online" else "Offline"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .animateContentSize(animationSpec = tween(durationMillis = 220))
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = cs.primaryContainer,
                    modifier = Modifier.size(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Computer,
                            contentDescription = null,
                            tint = cs.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = device.deviceName.ifBlank { device.desktopPeerId.take(10) },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text =
                            if (resolvedCaps == null) {
                                "$statusPrefix • Loading permissions…"
                            } else {
                                "$statusPrefix • ${resolvedCaps.size} of ${ALL_CAPABILITY_KEYS.size} enabled"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                Box(
                    modifier = Modifier.height(22.dp).width(78.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    if (isSyncingAny) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.5.dp,
                                color = cs.primary,
                            )
                            Text(
                                text = "Syncing…",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.primary,
                            )
                        }
                    }
                }
            }

            Crossfade(
                targetState = isLoading,
                animationSpec = tween(durationMillis = 180),
                label = "CompanionPermissionsContent",
            ) { loading ->
                if (loading || resolvedCaps == null) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(220.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 2.5.dp,
                                color = cs.primary,
                            )
                            Text(
                                text = "Loading permissions…",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    val baseCaps = decodedCaps ?: CompanionCapability.DEFAULT_CAPABILITIES
                    val allEnabled = resolvedCaps.size >= ALL_CAPABILITY_KEYS.size
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = onAllowAll,
                                enabled = !allEnabled && !isSyncingAny,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Allow All", fontWeight = FontWeight.Medium)
                            }
                            OutlinedButton(
                                onClick = onResetDefaults,
                                enabled = !isSyncingAny,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Reset Defaults", fontWeight = FontWeight.Medium)
                            }
                        }

                        CAPABILITY_GROUPS.forEach { group ->
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = group.title,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.primary,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = cs.surfaceContainerLow,
                                    border = BorderStroke(0.5.dp, cs.outlineVariant.copy(alpha = 0.6f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        group.items.forEachIndexed { index, spec ->
                                            CapabilityRow(
                                                spec = spec,
                                                enabled = spec.key in resolvedCaps,
                                                isSyncing = spec.key in syncingCapKeys,
                                                onToggle = { onToggleCapability(spec.key, baseCaps) },
                                            )
                                            if (index < group.items.lastIndex) {
                                                HorizontalDivider(
                                                    modifier = Modifier.padding(start = 60.dp, end = 14.dp),
                                                    color = cs.outlineVariant.copy(alpha = 0.45f),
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
}

@Composable
private fun CapabilityRow(
    spec: CapabilitySpec,
    enabled: Boolean,
    isSyncing: Boolean,
    onToggle: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(enabled = !isSyncing, onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color =
                if (enabled) {
                    cs.primaryContainer.copy(alpha = 0.7f)
                } else {
                    cs.surfaceContainerHighest
                },
            modifier = Modifier.size(34.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = spec.icon,
                    contentDescription = null,
                    tint = if (enabled) cs.primary else cs.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = spec.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = spec.description,
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier.width(52.dp).height(32.dp),
            contentAlignment = Alignment.Center,
        ) {
            Switch(
                checked = enabled,
                enabled = !isSyncing,
                onCheckedChange = { onToggle() },
                modifier =
                    Modifier.graphicsLayer {
                        alpha = if (isSyncing) 0.3f else 1f
                    },
            )
            if (isSyncing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = cs.primary,
                )
            }
        }
    }
}

@Immutable
private data class CapabilitySpec(
    val key: String,
    val title: String,
    val description: String,
    val icon: ImageVector,
)

@Immutable
private data class CapabilityGroup(
    val title: String,
    val items: List<CapabilitySpec>,
)

private val CAPABILITY_GROUPS =
    listOf(
        CapabilityGroup(
            title = "Messaging & Workflows",
            items =
                listOf(
                    CapabilitySpec(
                        key = CompanionCapability.CHAT_READ,
                        title = "Read Chats",
                        description = "View synced conversations and messages",
                        icon = Icons.AutoMirrored.Filled.Chat,
                    ),
                    CapabilitySpec(
                        key = CompanionCapability.CHAT_SEND,
                        title = "Send Messages",
                        description = "Reply and send messages from desktop",
                        icon = Icons.AutoMirrored.Filled.Send,
                    ),
                    CapabilitySpec(
                        key = CompanionCapability.WORKFLOW_SINK_READ,
                        title = "Workflow Sinks",
                        description = "View workflow message sink threads",
                        icon = Icons.Default.AccountTree,
                    ),
                    CapabilitySpec(
                        key = CompanionCapability.MEDIA_SYNC,
                        title = "Media Sync",
                        description = "Sync photos, videos, and file attachments",
                        icon = Icons.Default.PermMedia,
                    ),
                ),
        ),
        CapabilityGroup(
            title = "Calls & Location",
            items =
                listOf(
                    CapabilitySpec(
                        key = CompanionCapability.CALL_CONTROL,
                        title = "Call Control",
                        description = "Answer, decline, and manage calls",
                        icon = Icons.Default.Call,
                    ),
                    CapabilitySpec(
                        key = CompanionCapability.CALL_MEDIA,
                        title = "Audio/Video Calls",
                        description = "Make and receive encrypted calls",
                        icon = Icons.Default.Videocam,
                    ),
                    CapabilitySpec(
                        key = CompanionCapability.CALL_HISTORY_READ,
                        title = "Call History",
                        description = "View recent incoming and outgoing calls",
                        icon = Icons.Default.History,
                    ),
                    CapabilitySpec(
                        key = CompanionCapability.LOCATION_VIEW,
                        title = "Live Location",
                        description = "View shared live location maps",
                        icon = Icons.Default.LocationOn,
                    ),
                ),
        ),
        CapabilityGroup(
            title = "Security & Settings",
            items =
                listOf(
                    CapabilitySpec(
                        key = CompanionCapability.CREDENTIALS_VIEW,
                        title = "Credentials",
                        description = "View and manage saved Vault credentials",
                        icon = Icons.Default.Lock,
                    ),
                    CapabilitySpec(
                        key = CompanionCapability.SETTINGS_VIEW,
                        title = "Settings",
                        description = "Access synced phone relay and backup settings",
                        icon = Icons.Default.Settings,
                    ),
                ),
        ),
    )

private val ALL_CAPABILITY_KEYS = CAPABILITY_GROUPS.flatMap { g -> g.items.map { it.key } }.toSet()
