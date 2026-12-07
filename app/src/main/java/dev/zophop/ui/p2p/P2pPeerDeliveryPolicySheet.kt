package dev.zophop.ui.p2p

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.components.NoSwipeBottomSheet
import dev.zophop.data.PreconditionEntity
import dev.zophop.domain.model.PreconditionFailurePolicy
import dev.zophop.domain.model.PreconditionType
import dev.zophop.plugin.p2p.P2pPeerConfig

@Composable
fun P2pPeerDeliveryPolicyBottomSheet(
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
    val hasCustomRules =
        requireVpnOverride != null ||
            requireHealthCheckOverride != null ||
            maxAutoRetriesOverride != null ||
            selectedPreconditionIds.isNotEmpty()

    NoSwipeBottomSheet(
        onDismissRequest = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            DeliveryPolicySheetHeader(
                peerTitle = peerTitle,
                hasCustomRules = hasCustomRules,
                onResetToGlobal = {
                    requireVpnOverride = null
                    requireHealthCheckOverride = null
                    selectedPreconditionIds = emptySet()
                    maxAutoRetriesOverride = null
                },
                onDismiss = onDismiss,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Column(
                modifier =
                    Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DeliveryPolicyStatusBanner(
                    peerTitle = peerTitle,
                    hasCustomRules = hasCustomRules,
                )

                DeliveryRulesCard(
                    requireVpnOverride = requireVpnOverride,
                    globalRequireVpn = globalRequireVpn,
                    onSelectVpn = { requireVpnOverride = it },
                    requireHealthCheckOverride = requireHealthCheckOverride,
                    globalRequireHealthCheck = globalRequireHealthCheck,
                    onSelectHealthCheck = { requireHealthCheckOverride = it },
                    maxAutoRetriesOverride = maxAutoRetriesOverride,
                    globalMaxAutoRetries = globalMaxAutoRetries,
                    onSelectMaxAutoRetries = { maxAutoRetriesOverride = it },
                )

                PreconditionsSelectionCard(
                    availablePreconditions = availablePreconditions,
                    selectedPreconditionIds = selectedPreconditionIds,
                    globalPreconditionIds = globalPreconditionIds,
                    onTogglePrecondition = { precId ->
                        selectedPreconditionIds =
                            if (precId in selectedPreconditionIds) {
                                selectedPreconditionIds - precId
                            } else {
                                selectedPreconditionIds + precId
                            }
                    },
                )
            }

            DeliveryPolicySheetBottomBar(
                onDismiss = onDismiss,
                onSave = {
                    onSave(
                        requireVpnOverride,
                        requireHealthCheckOverride,
                        selectedPreconditionIds.toList(),
                        maxAutoRetriesOverride,
                    )
                },
            )
        }
    }
}

@Composable
private fun DeliveryPolicySheetHeader(
    peerTitle: String,
    hasCustomRules: Boolean,
    onResetToGlobal: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Schedule,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Queue & Precondition Rules",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = peerTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (hasCustomRules) {
                TextButton(onClick = onResetToGlobal) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Reset")
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DeliveryPolicyStatusBanner(
    peerTitle: String,
    hasCustomRules: Boolean,
) {
    Surface(
        color =
            if (hasCustomRules) {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            },
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text =
                if (hasCustomRules) {
                    "Custom rules active for $peerTitle. Offline messages queue and retry automatically when conditions pass."
                } else {
                    "Using global defaults. Customize any rule below just for $peerTitle."
                },
            style = MaterialTheme.typography.bodySmall,
            color =
                if (hasCustomRules) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun DeliveryRulesCard(
    requireVpnOverride: Boolean?,
    globalRequireVpn: Boolean,
    onSelectVpn: (Boolean?) -> Unit,
    requireHealthCheckOverride: Boolean?,
    globalRequireHealthCheck: Boolean,
    onSelectHealthCheck: (Boolean?) -> Unit,
    maxAutoRetriesOverride: Int?,
    globalMaxAutoRetries: Int,
    onSelectMaxAutoRetries: (Int?) -> Unit,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RuleSection(
                title = "Network Path",
                subtitle = "Require VPN tunnel or allow local Wi-Fi/LAN.",
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = requireVpnOverride == null,
                        onClick = { onSelectVpn(null) },
                        label = { Text("Default (${if (globalRequireVpn) "VPN" else "Any"})") },
                    )
                    FilterChip(
                        selected = requireVpnOverride == true,
                        onClick = { onSelectVpn(true) },
                        label = { Text("VPN Only") },
                    )
                    FilterChip(
                        selected = requireVpnOverride == false,
                        onClick = { onSelectVpn(false) },
                        label = { Text("Any Network") },
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            RuleSection(
                title = "Reachability Check",
                subtitle = "Ping peer before flushing queued messages.",
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = requireHealthCheckOverride == null,
                        onClick = { onSelectHealthCheck(null) },
                        label = { Text("Default (${if (globalRequireHealthCheck) "On" else "Off"})") },
                    )
                    FilterChip(
                        selected = requireHealthCheckOverride == true,
                        onClick = { onSelectHealthCheck(true) },
                        label = { Text("Check First") },
                    )
                    FilterChip(
                        selected = requireHealthCheckOverride == false,
                        onClick = { onSelectHealthCheck(false) },
                        label = { Text("Send Directly") },
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            RuleSection(
                title = "Auto-Retry Attempts",
                subtitle = "Maximum automatic retries while peer is unreachable.",
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = maxAutoRetriesOverride == null,
                        onClick = { onSelectMaxAutoRetries(null) },
                        label = { Text("Default ($globalMaxAutoRetries)") },
                    )
                    listOf(0 to "Manual", 3 to "3x", 5 to "5x", 10 to "10x").forEach { (count, label) ->
                        FilterChip(
                            selected = maxAutoRetriesOverride == count,
                            onClick = { onSelectMaxAutoRetries(count) },
                            label = { Text(label) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RuleSection(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        content()
    }
}

@Composable
private fun PreconditionsSelectionCard(
    availablePreconditions: List<PreconditionEntity>,
    selectedPreconditionIds: Set<String>,
    globalPreconditionIds: List<String>,
    onTogglePrecondition: (String) -> Unit,
) {
    val badgeText =
        when {
            selectedPreconditionIds.isNotEmpty() -> "${selectedPreconditionIds.size} custom"
            globalPreconditionIds.isNotEmpty() -> "Global (${globalPreconditionIds.size})"
            else -> "None"
        }

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Preconditions",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text =
                            when {
                                selectedPreconditionIds.isNotEmpty() ->
                                    "Messages wait until selected conditions pass."
                                globalPreconditionIds.isNotEmpty() ->
                                    "Inheriting ${globalPreconditionIds.size} global condition(s). Pick below to override."
                                else ->
                                    "Optional conditions that must pass before sending."
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            if (availablePreconditions.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No preconditions saved yet. Create one in the Preconditions tab to attach here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    availablePreconditions.forEach { prec ->
                        val checked = prec.id in selectedPreconditionIds
                        Surface(
                            onClick = { onTogglePrecondition(prec.id) },
                            shape = RoundedCornerShape(10.dp),
                            color =
                                if (checked) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                            border =
                                if (checked) {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                                } else {
                                    null
                                },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { onTogglePrecondition(prec.id) },
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = prec.name.ifBlank { formatPreconditionType(prec.type) },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${formatPreconditionType(prec.type)} • ${formatFailurePolicy(prec.onFailureAction)}",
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

@Composable
private fun DeliveryPolicySheetBottomBar(
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 6.dp,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = onSave,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Save Rules")
                }
            }
        }
    }
}

private fun formatPreconditionType(rawType: String): String =
    when (rawType.uppercase().trim()) {
        PreconditionType.INTERNET_CHECK.name -> "Internet"
        PreconditionType.VPN_CHECK.name -> "VPN"
        PreconditionType.HEALTH_CHECK.name -> "Endpoint Health"
        PreconditionType.SIM_CHECK.name -> "SIM"
        PreconditionType.GPS_CHECK.name -> "Location"
        PreconditionType.BATTERY_CHECK.name -> "Battery"
        PreconditionType.CHAINED_CHECK.name -> "Chained"
        else -> rawType.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
    }

private fun formatFailurePolicy(rawAction: String): String =
    when (rawAction.uppercase().trim()) {
        PreconditionFailurePolicy.FAIL_IMMEDIATELY -> "Fail immediately"
        PreconditionFailurePolicy.RETRY -> "Auto-retry"
        PreconditionFailurePolicy.QUEUE -> "Queue & retry"
        else -> rawAction.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
    }
