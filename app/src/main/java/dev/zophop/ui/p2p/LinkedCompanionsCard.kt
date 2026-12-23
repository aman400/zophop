package dev.zophop.ui.p2p

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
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
import dev.zophop.p2p.PendingCompanionApproval
import dev.zophop.plugin.p2p.CompanionCapability
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.QrCodeCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinkedCompanionsCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val entryPoint =
        remember(context.applicationContext) {
            runCatching {
                EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    CompanionUiEntryPoint::class.java,
                )
            }.getOrNull()
        } ?: return
    val hub = remember(entryPoint) { entryPoint.companionHubManager() }
    val p2pService = remember(entryPoint) { entryPoint.p2pServiceManager() }

    val devices by hub.devicesFlow.collectAsState(initial = emptyList())
    val pendingApproval by hub.pendingApproval.collectAsState()
    val onlinePeerIds by hub.onlinePeerIds.collectAsState()

    var isExpanded by rememberSaveable { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }
    var pairingUri by remember { mutableStateOf("") }
    var pairingQrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var expandedDeviceId by remember { mutableStateOf<String?>(null) }
    var deviceToRemove by remember { mutableStateOf<CompanionDeviceEntity?>(null) }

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
                        scope.launch {
                            val session = p2pService.createPairingSession(role = P2pConstants.PAIRING_ROLE_COMPANION)
                            val uri = session.payload.toQrUri()
                            pairingUri = uri
                            pairingQrBitmap = generateCompanionQrBitmap(uri)
                            showQrDialog = true
                        }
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

            AnimatedVisibility(visible = isExpanded || devices.isNotEmpty()) {
                LinkedCompanionsListBody(
                    devices = devices,
                    onlinePeerIds = onlinePeerIds,
                    expandedDeviceId = expandedDeviceId,
                    onToggleDevice = { id -> expandedDeviceId = if (expandedDeviceId == id) null else id },
                    onRemoveClick = { deviceToRemove = it },
                    onUpdateCapabilities = { peerId, next ->
                        scope.launch { hub.updateCompanionCapabilities(peerId, next) }
                    },
                )
            }
        }
    }

    if (showQrDialog) {
        CompanionPairingQrDialog(
            qrBitmap = pairingQrBitmap,
            onCopyUri = {
                clipboard.setText(AnnotatedString(pairingUri))
                Toast.makeText(context, "Companion pairing URI copied", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showQrDialog = false },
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
    expandedDeviceId: String?,
    onToggleDevice: (String) -> Unit,
    onRemoveClick: (CompanionDeviceEntity) -> Unit,
    onUpdateCapabilities: (String, Set<String>) -> Unit,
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
                    showCaps = expandedDeviceId == device.desktopPeerId,
                    onToggleExpand = { onToggleDevice(device.desktopPeerId) },
                    onRemoveClick = { onRemoveClick(device) },
                    onUpdateCapabilities = { next -> onUpdateCapabilities(device.desktopPeerId, next) },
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
        modifier = Modifier.fillMaxWidth(),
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
            modifier =
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onToggleExpand)
                    .padding(vertical = 2.dp),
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
        IconButton(onClick = onToggleExpand, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (isExpanded) "Collapse" else "Expand",
                tint = cs.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CompanionPairingQrDialog(
    qrBitmap: Bitmap?,
    onCopyUri: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismiss) {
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = cs.primaryContainer,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.Computer, contentDescription = null, tint = cs.primary, modifier = Modifier.size(20.dp))
                            }
                        }
                        Column {
                            Text("Link Desktop Companion", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Encrypted SPKI-pinned pairing", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        }
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                qrBitmap?.let { bmp ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color.White,
                        shadowElevation = 2.dp,
                        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.5f)),
                    ) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Companion Pairing QR Code",
                            modifier = Modifier.size(216.dp).padding(12.dp),
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = cs.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PairingStepLine("1", "Open ZopHop Desktop → Settings → Companion Mode")
                        PairingStepLine("2", "Paste the pairing URI or scan this QR code")
                        PairingStepLine("3", "Verify the 6-digit code shown on both devices")
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = onCopyUri,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Copy Pairing URI", fontWeight = FontWeight.SemiBold)
                    }
                    Button(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                    ) {
                        Text("Done", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun PairingStepLine(
    stepNumber: String,
    text: String,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = cs.primaryContainer,
            modifier = Modifier.size(20.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = stepNumber,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = cs.primary,
                    fontSize = 10.sp,
                )
            }
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
        )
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompanionDeviceRow(
    device: CompanionDeviceEntity,
    isOnline: Boolean,
    showCaps: Boolean,
    onToggleExpand: () -> Unit,
    onRemoveClick: () -> Unit,
    onUpdateCapabilities: (Set<String>) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val caps =
        remember(device.capabilitiesJson) {
            runCatching {
                AppJson.decodeFromString<List<String>>(device.capabilitiesJson).toSet()
            }.getOrDefault(CompanionCapability.DEFAULT_CAPABILITIES)
        }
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
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onToggleExpand),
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
                                "${device.platform.ifBlank { "DESKTOP" }} • $statusText • ${caps.size} permissions"
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (device.isRevoked) cs.error else cs.onSurfaceVariant,
                    )
                }
                if (!device.isRevoked) {
                    Icon(
                        imageVector = if (showCaps) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (showCaps) "Hide permissions" else "Manage permissions",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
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
            if (showCaps && !device.isRevoked) {
                HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.5f))
                Text(
                    text = "Permissions",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CAPABILITY_LABELS.forEach { (capKey, label) ->
                        val enabled = capKey in caps
                        FilterChip(
                            selected = enabled,
                            onClick = { onUpdateCapabilities(if (enabled) caps - capKey else caps + capKey) },
                            label = { Text(label, fontSize = 11.sp) },
                        )
                    }
                }
            }
        }
    }
}

private val CAPABILITY_LABELS =
    listOf(
        CompanionCapability.CHAT_READ to "Read Chats",
        CompanionCapability.CHAT_SEND to "Send Messages",
        CompanionCapability.WORKFLOW_SINK_READ to "Workflow Sinks",
        CompanionCapability.MEDIA_SYNC to "Media Sync",
        CompanionCapability.CALL_CONTROL to "Call Control",
        CompanionCapability.CALL_MEDIA to "Audio/Video Calls",
        CompanionCapability.LOCATION_VIEW to "Live Location",
    )

private suspend fun generateCompanionQrBitmap(uri: String): Bitmap? =
    withContext(Dispatchers.Default) {
        QrCodeCodec.encodeMatrix(uri, sizePx = 512)?.let { matrix ->
            Bitmap.createBitmap(
                matrix.argbPixels,
                matrix.width,
                matrix.height,
                Bitmap.Config.ARGB_8888,
            )
        }
    }
