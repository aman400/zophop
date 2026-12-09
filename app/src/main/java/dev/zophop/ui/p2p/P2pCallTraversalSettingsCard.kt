package dev.zophop.ui.p2p

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.zophop.data.DeliveryNode
import dev.zophop.feature.calls.domain.IceServerConfigParser

@Suppress("LongParameterList", "LongMethod")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun P2pCallTraversalSettingsCard(
    iceEnabled: Boolean,
    stunUrls: String,
    turnUrl: String,
    turnUsername: String,
    turnPassword: String,
    forceRelay: Boolean,
    wakeNodeId: String,
    availableNodes: List<DeliveryNode>,
    onToggleIceEnabled: (Boolean) -> Unit,
    onApplyIceConfig: (stunUrls: String, turnUrl: String, username: String, password: String, forceRelay: Boolean) -> Unit,
    onSelectWakeNodeId: (String) -> Unit,
) {
    var stunInput by remember(stunUrls) { mutableStateOf(stunUrls) }
    var turnUrlInput by remember(turnUrl) { mutableStateOf(turnUrl) }
    var turnUserInput by remember(turnUsername) { mutableStateOf(turnUsername) }
    var turnPassInput by remember(turnPassword) { mutableStateOf(turnPassword) }
    var forceRelayInput by remember(forceRelay) { mutableStateOf(forceRelay) }

    val validation = remember(stunInput, turnUrlInput) { IceServerConfigParser.validate(stunInput, turnUrlInput) }
    val hasTurnUri = IceServerConfigParser.parseUrlList(turnUrlInput).any(IceServerConfigParser::isValidTurnUrl)
    val configDirty =
        stunInput.trim() != stunUrls.trim() ||
            turnUrlInput.trim() != turnUrl.trim() ||
            turnUserInput.trim() != turnUsername.trim() ||
            turnPassInput != turnPassword ||
            forceRelayInput != forceRelay

    OutlinedCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("settings_p2p_call_traversal_card"),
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
                        imageVector = Icons.Default.Call,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column {
                        Text(
                            text = "P2P Voice Calls (STUN/TURN & Wake)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text =
                                if (iceEnabled) {
                                    "STUN/TURN NAT traversal enabled for off-LAN WebRTC media"
                                } else {
                                    "Direct LAN & VPN only (no external ICE servers contacted)"
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Switch(
                    checked = iceEnabled,
                    onCheckedChange = onToggleIceEnabled,
                    modifier = Modifier.testTag("p2p_call_ice_switch"),
                )
            }

            AnimatedVisibility(visible = iceEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = stunInput,
                        onValueChange = { stunInput = it },
                        label = { Text("STUN Servers (comma-separated)") },
                        placeholder = { Text("stun:stun.l.google.com:19302") },
                        singleLine = false,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = turnUrlInput,
                        onValueChange = { turnUrlInput = it },
                        label = { Text("Optional TURN Relay URI") },
                        placeholder = { Text("turn:turn.example.com:3478?transport=udp") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = turnUserInput,
                            onValueChange = { turnUserInput = it },
                            label = { Text("TURN Username") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = turnPassInput,
                            onValueChange = { turnPassInput = it },
                            label = { Text("TURN Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Force TURN Relay",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "Route media strictly through TURN to mask peer IP addresses",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = forceRelayInput && hasTurnUri,
                            enabled = hasTurnUri,
                            onCheckedChange = { forceRelayInput = it },
                        )
                    }

                    if (!validation.isValid) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = validation.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }

                    if (configDirty) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            OutlinedButton(
                                enabled = validation.isValid,
                                onClick = {
                                    onApplyIceConfig(
                                        stunInput,
                                        turnUrlInput,
                                        turnUserInput,
                                        turnPassInput,
                                        forceRelayInput && hasTurnUri,
                                    )
                                },
                            ) {
                                Text("Apply STUN/TURN Config")
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.NotificationsActive,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Column {
                    Text(
                        text = "Call Wake Ping Relay (Optional)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "When direct invite fails, send an ntfy/Gotify wake ping and retry",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            val enabledNodes = availableNodes.filter { it.isEnabled && it.serverUrl.isNotBlank() }
            if (enabledNodes.isEmpty()) {
                Text(
                    text = "No enabled ntfy/Gotify nodes configured. Add a node on the Workflows tab to enable call wake pings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = wakeNodeId.isBlank(),
                        onClick = { onSelectWakeNodeId("") },
                        label = { Text("Disabled") },
                    )
                    enabledNodes.forEach { node ->
                        FilterChip(
                            selected = wakeNodeId == node.id,
                            onClick = { onSelectWakeNodeId(node.id) },
                            label = { Text(node.name.ifBlank { node.serverType }) },
                        )
                    }
                }
            }
        }
    }
}
