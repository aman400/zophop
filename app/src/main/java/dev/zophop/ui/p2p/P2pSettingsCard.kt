package dev.zophop.ui.p2p

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeviceHub
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.p2p.P2pServerStatus
import dev.zophop.plugin.p2p.P2pConstants

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun P2pListenerSettingsCard(
    p2pEnabled: Boolean,
    listenPort: Int,
    networkMode: String,
    serverStatus: P2pServerStatus,
    onToggleEnabled: (Boolean) -> Unit,
    onApplyPort: (Int) -> Unit,
    onSelectNetworkMode: (String) -> Unit,
    onRefreshEndpoints: () -> Unit,
    onOpenPairing: () -> Unit,
    onRotateDeviceCert: () -> Unit,
) {
    var portInput by remember(listenPort) { mutableStateOf(listenPort.toString()) }
    val parsedPort = portInput.toIntOrNull()
    val isPortValid = parsedPort != null && parsedPort in P2pConstants.MIN_PORT..P2pConstants.MAX_PORT

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                        imageVector = Icons.Default.DeviceHub,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column {
                        Text(
                            text = "Peer-to-Peer (P2P) Mesh Listener",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text =
                                if (serverStatus.isRunning) {
                                    "Active • SPKI-pinned TLS on port ${serverStatus.port}"
                                } else {
                                    "Stopped • Auto-starts if a P2P Trigger workflow is active"
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color =
                                if (serverStatus.isRunning) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                        )
                    }
                }
                Switch(
                    checked = p2pEnabled,
                    onCheckedChange = onToggleEnabled,
                )
            }

            if (serverStatus.lastError.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = serverStatus.lastError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Peer ID: ${serverStatus.peerId.ifBlank { "Generating..." }} (v${serverStatus.keyVersion})",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                        )
                        IconButton(onClick = onRefreshEndpoints, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh Endpoints", modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(
                        text = "VPN Endpoint: ${serverStatus.vpnEndpoint.ifBlank { "No Tailscale/WireGuard IP detected" }}",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "LAN Endpoint: ${serverStatus.lanEndpoint.ifBlank { "No LAN IP detected" }}",
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = portInput,
                    onValueChange = { portInput = it.filter(Char::isDigit).take(5) },
                    label = { Text("TLS Port (1024-65535)") },
                    isError = !isPortValid,
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = { parsedPort?.let(onApplyPort) },
                    enabled = isPortValid && parsedPort != listenPort,
                ) {
                    Text("Apply")
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = !networkMode.equals(P2pConstants.MODE_VPN_ONLY, ignoreCase = true),
                    onClick = { onSelectNetworkMode(P2pConstants.MODE_VPN_AND_LAN) },
                    label = { Text("Mesh VPN + LAN") },
                )
                FilterChip(
                    selected = networkMode.equals(P2pConstants.MODE_VPN_ONLY, ignoreCase = true),
                    onClick = { onSelectNetworkMode(P2pConstants.MODE_VPN_ONLY) },
                    label = { Text("Strict VPN-Only") },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onOpenPairing,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Pair Device")
                }
                OutlinedButton(
                    onClick = onRotateDeviceCert,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Rotate Key")
                }
            }
        }
    }
}
