package dev.zophop.ui.p2p

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import dev.zophop.data.PreconditionEntity
import dev.zophop.plugin.p2p.P2pPeerConfig

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun P2pPeerDeliveryPolicyDialog(
    peer: P2pPeerConfig,
    globalRequireVpn: Boolean,
    globalRequireHealthCheck: Boolean,
    globalPreconditionIds: List<String>,
    globalMaxAutoRetries: Int,
    availablePreconditions: List<PreconditionEntity>,
    onDismiss: () -> Unit,
    onSave: (
        requireVpnOverride: Boolean?,
        requireHealthCheckOverride: Boolean?,
        preconditionIds: List<String>,
        maxAutoRetriesOverride: Int?,
    ) -> Unit,
) {
    var requireVpnOverride by remember(peer.peerId) { mutableStateOf(peer.requireVpnOverride) }
    var requireHealthCheckOverride by remember(peer.peerId) { mutableStateOf(peer.requireHealthCheckOverride) }
    var selectedPreconditionIds by remember(peer.peerId) { mutableStateOf(peer.preconditionIds.toSet()) }
    var maxAutoRetriesOverride by remember(peer.peerId) { mutableStateOf(peer.maxAutoRetriesOverride) }

    val peerTitle = peer.name.ifBlank { peer.deviceName }.ifBlank { peer.peerId }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Queue & Precondition Rules")
                Text(
                    text = peerTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp)
                        .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Messages to this peer queue automatically and flush with exponential backoff + OS network triggers when conditions pass.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Text(
                    text = "VPN Requirement",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = requireVpnOverride == null,
                        onClick = { requireVpnOverride = null },
                        label = { Text("Global (${if (globalRequireVpn) "VPN" else "Any"})") },
                    )
                    FilterChip(
                        selected = requireVpnOverride == true,
                        onClick = { requireVpnOverride = true },
                        label = { Text("Require VPN") },
                    )
                    FilterChip(
                        selected = requireVpnOverride == false,
                        onClick = { requireVpnOverride = false },
                        label = { Text("Allow LAN/Any") },
                    )
                }

                Text(
                    text = "Peer Healthcheck (/health)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = requireHealthCheckOverride == null,
                        onClick = { requireHealthCheckOverride = null },
                        label = { Text("Global (${if (globalRequireHealthCheck) "On" else "Off"})") },
                    )
                    FilterChip(
                        selected = requireHealthCheckOverride == true,
                        onClick = { requireHealthCheckOverride = true },
                        label = { Text("Ping First") },
                    )
                    FilterChip(
                        selected = requireHealthCheckOverride == false,
                        onClick = { requireHealthCheckOverride = false },
                        label = { Text("Direct Send") },
                    )
                }

                Text(
                    text = "Auto-Retry Budget",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = maxAutoRetriesOverride == null,
                        onClick = { maxAutoRetriesOverride = null },
                        label = { Text("Global ($globalMaxAutoRetries)") },
                    )
                    listOf(0 to "Manual", 3 to "3x", 5 to "5x", 10 to "10x").forEach { (count, label) ->
                        FilterChip(
                            selected = maxAutoRetriesOverride == count,
                            onClick = { maxAutoRetriesOverride = count },
                            label = { Text(label) },
                        )
                    }
                }

                HorizontalDivider()

                Text(
                    text = "Attached Vault Preconditions",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text =
                        if (selectedPreconditionIds.isEmpty()) {
                            if (globalPreconditionIds.isEmpty()) {
                                "No custom preconditions selected (none globally)"
                            } else {
                                "Inheriting ${globalPreconditionIds.size} global precondition(s)"
                            }
                        } else {
                            "${selectedPreconditionIds.size} peer-specific precondition(s) active"
                        },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (availablePreconditions.isEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "No saved preconditions in Vault. Create one in the Preconditions tab to attach here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        availablePreconditions.forEach { prec ->
                            val checked = prec.id in selectedPreconditionIds
                            Surface(
                                onClick = {
                                    selectedPreconditionIds =
                                        if (checked) {
                                            selectedPreconditionIds - prec.id
                                        } else {
                                            selectedPreconditionIds + prec.id
                                        }
                                },
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { isChecked ->
                                            selectedPreconditionIds =
                                                if (isChecked) {
                                                    selectedPreconditionIds + prec.id
                                                } else {
                                                    selectedPreconditionIds - prec.id
                                                }
                                        },
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = prec.name.ifBlank { prec.type },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${prec.type} • ${prec.onFailureAction}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(2.dp))
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        requireVpnOverride,
                        requireHealthCheckOverride,
                        selectedPreconditionIds.toList(),
                        maxAutoRetriesOverride,
                    )
                },
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
