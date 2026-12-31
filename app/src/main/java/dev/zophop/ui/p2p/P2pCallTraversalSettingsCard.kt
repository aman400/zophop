package dev.zophop.ui.p2p

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.domain.model.CredentialType
import dev.zophop.feature.calls.domain.CallAudioQualityPreset
import dev.zophop.feature.calls.domain.CallVideoQualityPreset
import dev.zophop.feature.calls.domain.IceServerConfigParser

@Suppress("LongParameterList", "LongMethod", "UNUSED_PARAMETER")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun P2pCallTraversalSettingsCard(
    iceEnabled: Boolean,
    stunUrls: String = "",
    turnUrl: String = "",
    turnUsername: String = "",
    turnPassword: String = "",
    forceRelay: Boolean,
    wakeNodeId: String,
    credentials: List<dev.zophop.domain.model.Credential>,
    onToggleIceEnabled: (Boolean) -> Unit,
    onApplyIceConfig: (stunUrls: String, turnUrl: String, username: String, password: String, forceRelay: Boolean) -> Unit,
    onSelectWakeNodeId: (String) -> Unit,
    isLockEnabled: Boolean = false,
    selectedTurnCredentialId: String = "",
    onSelectTurnCredentialId: (String) -> Unit = {},
    videoQuality: String = CallVideoQualityPreset.HD.key,
    audioQuality: String = CallAudioQualityPreset.STANDARD.key,
    onSelectVideoQuality: (String) -> Unit = {},
    onSelectAudioQuality: (String) -> Unit = {},
    autoPipOnScreenShare: Boolean = false,
    onToggleAutoPipOnScreenShare: (Boolean) -> Unit = {},
    onOpenCredentials: (() -> Unit)? = null,
) {
    var showTurnCredMenu by remember { mutableStateOf(false) }

    val compatibleTurnCreds =
        remember(credentials) {
            credentials.filter {
                CredentialType.isCompatibleWith(it.type, CredentialType.RELAY_AUTH)
            }
        }
    val selectedTurnCred =
        remember(compatibleTurnCreds, selectedTurnCredentialId) {
            compatibleTurnCreds.firstOrNull { it.id == selectedTurnCredentialId }
        }
    val credRelayUrl =
        selectedTurnCred?.dataMap?.get("relayUrl")?.trim()?.takeIf { it.isNotBlank() }
            ?: selectedTurnCred?.dataMap?.get("serverUrl")?.trim()?.takeIf { it.isNotBlank() }
            ?: selectedTurnCred?.dataMap?.get("url")?.trim().orEmpty()
    val hasTurnUri = IceServerConfigParser.parseUrlList(credRelayUrl).any(IceServerConfigParser::isValidTurnUrl)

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
                horizontalArrangement = Arrangement.spacedBy(12.dp),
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
                    Text(
                        text = "STUN/TURN servers, relay URI, username, and password are configured via Relay Server Auth credentials in Vault.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (compatibleTurnCreds.isEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "No Relay Server credential found in Vault yet.",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                        if (onOpenCredentials != null) {
                            OutlinedButton(
                                onClick = onOpenCredentials,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Set Up Credential in Vault")
                            }
                        }
                    } else {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { showTurnCredMenu = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Key,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text =
                                        selectedTurnCred?.let { cred ->
                                            if (credRelayUrl.isNotBlank()) "${cred.name} ($credRelayUrl)" else cred.name
                                        } ?: "Select STUN/TURN Credential",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            DropdownMenu(
                                expanded = showTurnCredMenu,
                                onDismissRequest = { showTurnCredMenu = false },
                            ) {
                                compatibleTurnCreds.forEach { cred ->
                                    val cUrl =
                                        cred.dataMap["relayUrl"]?.trim()?.takeIf { it.isNotBlank() }
                                            ?: cred.dataMap["serverUrl"]?.trim()?.takeIf { it.isNotBlank() }
                                            ?: cred.dataMap["url"]?.trim().orEmpty()
                                    DropdownMenuItem(
                                        text = { Text(if (cUrl.isNotBlank()) "${cred.name} — $cUrl" else cred.name) },
                                        onClick = {
                                            showTurnCredMenu = false
                                            onSelectTurnCredentialId(cred.id)
                                        },
                                    )
                                }
                            }
                        }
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
                            checked = forceRelay && hasTurnUri,
                            enabled = hasTurnUri,
                            onCheckedChange = { enabled ->
                                onApplyIceConfig(stunUrls, turnUrl, turnUsername, turnPassword, enabled)
                            },
                        )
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

            val ntfyCredentials = credentials.filter { it.type == "NTFY_AUTH" }
            if (ntfyCredentials.isEmpty()) {
                Text(
                    text = "No ntfy credentials found. Add an ntfy credential in the Vault to enable call wake pings.",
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
                    ntfyCredentials.forEach { cred ->
                        FilterChip(
                            selected = wakeNodeId == cred.id,
                            onClick = { onSelectWakeNodeId(cred.id) },
                            label = { Text(cred.name.ifBlank { "ntfy Relay" }) },
                        )
                    }
                }
            }

            HorizontalDivider()

            val selectedVideoPreset = CallVideoQualityPreset.fromKey(videoQuality)
            val selectedAudioPreset = CallAudioQualityPreset.fromKey(audioQuality)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Call Quality & Data Usage",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Video: ${selectedVideoPreset.dataUsageSummary} • Audio: ${selectedAudioPreset.dataUsageSummary} (per direction)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Video Quality",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CallVideoQualityPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = selectedVideoPreset == preset,
                            onClick = { onSelectVideoQuality(preset.key) },
                            label = { Text(preset.label) },
                        )
                    }
                }
                Text(
                    text = "Audio Bitrate",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CallAudioQualityPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = selectedAudioPreset == preset,
                            onClick = { onSelectAudioQuality(preset.key) },
                            label = { Text(preset.label) },
                        )
                    }
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Auto-minimize (PiP) on screen share",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = "Enter Picture-in-Picture automatically when screen sharing starts",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = autoPipOnScreenShare,
                    onCheckedChange = onToggleAutoPipOnScreenShare,
                )
            }
        }
    }
}
