package dev.zophop.ui.p2p

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dagger.hilt.android.EntryPointAccessors
import dev.zophop.data.CompanionDeviceEntity
import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.p2p.CompanionCapability
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.QrCodeCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinkedCompanionsCard(
    modifier: Modifier = Modifier,
) {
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
    val subtitleText =
        if (activeCount > 0) {
            "$activeCount / ${P2pConstants.MAX_ACTIVE_COMPANION_DEVICES} linked desktop${if (activeCount == 1) "" else "s"} • Companion sync"
        } else {
            "Link macOS, Windows, or Linux to sync messages & calls"
        }

    OutlinedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier =
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { isExpanded = !isExpanded }
                            .padding(vertical = 2.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Computer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = "Linked Desktops (Companion)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = { isExpanded = !isExpanded }, modifier = Modifier.size(30.dp)) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (isExpanded) "Collapse" else "Expand",
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        if (activeCount >= P2pConstants.MAX_ACTIVE_COMPANION_DEVICES) {
                            Toast.makeText(
                                context,
                                "Limit of ${P2pConstants.MAX_ACTIVE_COMPANION_DEVICES} linked desktops reached. Remove one first.",
                                Toast.LENGTH_LONG,
                            ).show()
                            return@Button
                        }
                        scope.launch {
                            val session = p2pService.createPairingSession(role = P2pConstants.PAIRING_ROLE_COMPANION)
                            val uri = session.payload.toQrUri()
                            pairingUri = uri
                            pairingQrBitmap =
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
                            showQrDialog = true
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Link Desktop", style = MaterialTheme.typography.labelMedium)
                }
            }

            AnimatedVisibility(visible = isExpanded || devices.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (devices.isEmpty()) {
                        Text(
                            text = "No companion desktops linked yet. Tap \"Link Desktop\" and paste or scan the pairing URI in ZopHop Desktop Companion Mode.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        devices.forEach { device ->
                            CompanionDeviceRow(
                                device = device,
                                isOnline = device.desktopPeerId in onlinePeerIds && !device.isRevoked,
                                showCaps = expandedDeviceId == device.desktopPeerId,
                                onToggleExpand = {
                                    expandedDeviceId =
                                        if (expandedDeviceId == device.desktopPeerId) null else device.desktopPeerId
                                },
                                onRemoveClick = { deviceToRemove = device },
                                onUpdateCapabilities = { next ->
                                    scope.launch {
                                        hub.updateCompanionCapabilities(device.desktopPeerId, next)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showQrDialog) {
        AlertDialog(
            onDismissRequest = { showQrDialog = false },
            title = { Text("Link Desktop Companion") },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    pairingQrBitmap?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Companion Pairing QR Code",
                            modifier =
                                Modifier
                                    .size(210.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White)
                                    .padding(8.dp),
                        )
                    }
                    Text(
                        text = "Copy this pairing URI into ZopHop Desktop → Settings → Companion Mode. You will verify a 6-digit code before access is granted.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(pairingUri))
                            Toast.makeText(context, "Companion pairing URI copied", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy Pairing URI")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQrDialog = false }) {
                    Text("Done")
                }
            },
        )
    }

    pendingApproval?.let { pending ->
        AlertDialog(
            onDismissRequest = { /* Require explicit Approve/Decline */ },
            title = { Text("Approve Companion Desktop?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "\"${pending.deviceName}\" (${pending.platform}) wants to link as a Companion device.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "CONFIRMATION CODE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "${pending.sasCode.take(3)} ${pending.sasCode.drop(3)}",
                                style = MaterialTheme.typography.headlineMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                    Text(
                        text = "Verify this 6-digit code matches what is shown on your computer before approving.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            val result = hub.approvePendingCompanion()
                            if (result.isSuccess) {
                                Toast.makeText(context, "Linked ${pending.deviceName}", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, result.exceptionOrNull()?.message ?: "Failed to approve", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                ) {
                    Text("Approve")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { scope.launch { hub.rejectPendingCompanion() } },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Decline")
                }
            },
        )
    }

    deviceToRemove?.let { dev ->
        AlertDialog(
            onDismissRequest = { deviceToRemove = null },
            title = { Text("Remove Companion Desktop?") },
            text = {
                Text(
                    "\"${dev.deviceName.ifBlank { dev.desktopPeerId }}\" will immediately lose access to synced messages, workflow sinks, and calls.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch { hub.removeCompanionDevice(dev.desktopPeerId) }
                        deviceToRemove = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { deviceToRemove = null }) {
                    Text("Cancel")
                }
            },
        )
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
    val caps =
        remember(device.capabilitiesJson) {
            runCatching {
                AppJson.decodeFromString<List<String>>(device.capabilitiesJson).toSet()
            }.getOrDefault(CompanionCapability.DEFAULT_CAPABILITIES)
        }
    val dotColor =
        when {
            device.isRevoked -> MaterialTheme.colorScheme.error
            isOnline -> Color(0xFF16A34A)
            else -> MaterialTheme.colorScheme.outline
        }
    val statusText =
        when {
            device.isRevoked -> "Revoked"
            isOnline -> "Online"
            else -> "Offline"
        }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable(onClick = onToggleExpand),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(dotColor))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.deviceName.ifBlank { device.desktopPeerId.take(10) },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${device.platform.ifBlank { "DESKTOP" }} • $statusText",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (device.isRevoked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onRemoveClick, modifier = Modifier.size(30.dp)) {
                    Icon(
                        imageVector = if (device.isRevoked) Icons.Default.DeleteOutline else Icons.Default.LinkOff,
                        contentDescription = "Remove companion",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (showCaps && !device.isRevoked) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Text(
                    text = "Permissions",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
