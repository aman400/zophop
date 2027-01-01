package dev.zophop.ui.p2p

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dagger.hilt.android.EntryPointAccessors
import dev.zophop.p2p.handlers.CompanionSyncHandler
import dev.zophop.plugin.api.miniapp.CompanionPermissionRegistry
import dev.zophop.plugin.api.miniapp.CompanionPermissionSpec
import dev.zophop.plugin.p2p.CompanionCapability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun companionPermissionIcon(iconKey: String): ImageVector =
    when (iconKey) {
        "chat" -> Icons.AutoMirrored.Filled.Chat
        "send" -> Icons.AutoMirrored.Filled.Send
        "workflow" -> Icons.Default.AccountTree
        "media" -> Icons.Default.PermMedia
        "call" -> Icons.Default.Call
        "videocam" -> Icons.Default.Videocam
        "history" -> Icons.Default.History
        "location" -> Icons.Default.LocationOn
        "lock" -> Icons.Default.Lock
        "settings" -> Icons.Default.Settings
        "apps" -> Icons.Default.Apps
        "spa" -> Icons.Default.Spa
        "event" -> Icons.Default.Event
        "edit" -> Icons.Default.Edit
        "share" -> Icons.Default.Share
        "photo_library" -> Icons.Default.PhotoLibrary
        "cloud_upload" -> Icons.Default.CloudUpload
        else -> Icons.Default.Extension
    }

/**
 * Reusable per-mini-app Desktop Companion permission management sheet.
 * Allows users to grant or revoke granular desktop permissions for [appId]
 * across each linked desktop companion directly from inside the mini app.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MiniAppCompanionPermissionsSheet(
    appId: String,
    appDisplayName: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val hub =
        remember(context) {
            EntryPointAccessors
                .fromApplication(context.applicationContext, CompanionUiEntryPoint::class.java)
                .companionHubManager()
        }
    val allDevices by hub.devicesFlow.collectAsState(initial = emptyList())
    val onlinePeerIds by hub.onlinePeerIds.collectAsState()
    val activeDevices = remember(allDevices) { allDevices.filter { !it.isRevoked } }

    val specs =
        remember(appId) {
            CompanionCapability.ensureCoreRegistered()
            CompanionPermissionRegistry.permissionsForApp(appId)
        }

    var pendingCapsByPeer by remember { mutableStateOf<Map<String, Set<String>>>(emptyMap()) }
    var syncingKeysByPeer by remember { mutableStateOf<Map<String, Set<String>>>(emptyMap()) }

    val togglePermission: (String, String, Set<String>) -> Unit = { peerId, capKey, baseCaps ->
        val currentCaps = pendingCapsByPeer[peerId] ?: baseCaps
        val nextCaps = if (capKey in currentCaps) currentCaps - capKey else currentCaps + capKey
        pendingCapsByPeer = pendingCapsByPeer + (peerId to nextCaps)
        syncingKeysByPeer = syncingKeysByPeer + (peerId to (syncingKeysByPeer[peerId].orEmpty() + capKey))
        scope.launch {
            val result =
                withContext(Dispatchers.IO) {
                    runCatching { hub.updateCompanionCapabilities(peerId, nextCaps) }
                }
            pendingCapsByPeer = pendingCapsByPeer - peerId
            val remainingKeys = syncingKeysByPeer[peerId].orEmpty() - capKey
            syncingKeysByPeer =
                if (remainingKeys.isEmpty()) {
                    syncingKeysByPeer - peerId
                } else {
                    syncingKeysByPeer + (peerId to remainingKeys)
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

    val cs = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = cs.surface,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 580.dp)
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "$appDisplayName • Desktop Permissions",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Control what linked desktop companions can access in $appDisplayName.",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }

            if (specs.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = cs.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "This mini app does not declare any desktop companion permissions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else if (activeDevices.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = cs.surfaceContainerLow,
                    border = BorderStroke(0.5.dp, cs.outlineVariant.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "No linked desktop companions",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "Pair a desktop companion in Settings → Linked Companions to manage per-app access.",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    activeDevices.forEach { device ->
                        val decodedCaps =
                            remember(device.capabilitiesJson) {
                                CompanionSyncHandler.parseCapabilities(device.capabilitiesJson)
                            }
                        val resolvedCaps = pendingCapsByPeer[device.desktopPeerId] ?: decodedCaps
                        val isOnline = device.desktopPeerId in onlinePeerIds
                        val syncingKeys = syncingKeysByPeer[device.desktopPeerId].orEmpty()

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(horizontal = 4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Computer,
                                    contentDescription = null,
                                    tint = if (isOnline) cs.primary else cs.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = device.deviceName.ifBlank { device.desktopPeerId.take(10) },
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = if (isOnline) "Online" else "Offline",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = cs.surfaceContainerLow,
                                border = BorderStroke(0.5.dp, cs.outlineVariant.copy(alpha = 0.6f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    specs.forEachIndexed { index, spec ->
                                        MiniAppPermissionToggleRow(
                                            spec = spec,
                                            enabled = spec.key in resolvedCaps,
                                            isSyncing = spec.key in syncingKeys,
                                            onToggle = {
                                                togglePermission(device.desktopPeerId, spec.key, decodedCaps)
                                            },
                                        )
                                        if (index < specs.lastIndex) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 56.dp, end = 14.dp),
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

@Composable
private fun MiniAppPermissionToggleRow(
    spec: CompanionPermissionSpec,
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
            color = if (enabled) cs.primaryContainer.copy(alpha = 0.7f) else cs.surfaceContainerHighest,
            modifier = Modifier.size(34.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = companionPermissionIcon(spec.iconKey),
                    contentDescription = null,
                    tint = if (enabled) cs.onPrimaryContainer else cs.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                modifier = Modifier.graphicsLayer { alpha = if (isSyncing) 0.3f else 1f },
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
