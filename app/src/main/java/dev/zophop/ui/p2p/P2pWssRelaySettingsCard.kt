package dev.zophop.ui.p2p

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.components.BiometricAuthHelper
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.p2p.P2pServerStatus
import dev.zophop.plugin.p2p.P2pRelayClient

private fun resolveRelayUrlFromCredential(credential: Credential?): String {
    if (credential == null) return ""
    return credential.dataMap["relayUrl"]?.trim()?.takeIf { it.isNotBlank() }
        ?: credential.dataMap["serverUrl"]?.trim()?.takeIf { it.isNotBlank() }
        ?: credential.dataMap["url"]?.trim()?.takeIf { it.isNotBlank() }
        ?: ""
}

@Suppress("LongParameterList", "LongMethod", "UNUSED_PARAMETER")
@Composable
fun P2pWssRelaySettingsCard(
    relayEnabled: Boolean,
    relayUrl: String = "",
    relayToken: String = "",
    serverStatus: P2pServerStatus,
    onToggleRelayEnabled: (Boolean) -> Unit,
    onApplyRelayConfig: (relayUrl: String, relayToken: String) -> Unit = { _, _ -> },
    isLockEnabled: Boolean = false,
    credentials: List<Credential> = emptyList(),
    selectedCredentialId: String = "",
    onSelectCredentialId: (String) -> Unit = {},
    onOpenCredentials: (() -> Unit)? = null,
) {
    var showCredentialMenu by remember { mutableStateOf(false) }

    val compatibleCredentials =
        remember(credentials) {
            credentials.filter {
                CredentialType.isCompatibleWith(it.type, CredentialType.RELAY_AUTH)
            }
        }
    val selectedCredential =
        remember(compatibleCredentials, selectedCredentialId) {
            compatibleCredentials.firstOrNull { it.id == selectedCredentialId }
        }

    val effectiveRelayUrl = resolveRelayUrlFromCredential(selectedCredential)

    val statusText =
        when {
            !relayEnabled -> "Disabled • Direct LAN & VPN endpoints only"
            compatibleCredentials.isEmpty() -> "Enabled • Add a Relay Server credential in Vault"
            effectiveRelayUrl.isBlank() -> "Enabled • Select a Vault Relay credential"
            serverStatus.relayConnected -> "Connected • ${serverStatus.relayUrl}"
            serverStatus.relayLastError.isNotBlank() -> "Reconnecting • ${serverStatus.relayUrl}"
            else -> "Connecting • $effectiveRelayUrl"
        }
    val statusColor =
        if (relayEnabled && serverStatus.relayConnected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }

    OutlinedCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("settings_p2p_wss_relay_card"),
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
                        imageVector = Icons.Default.Sync,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column {
                        Text(
                            text = "WSS Signaling Relay (Optional)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = statusColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Switch(
                    checked = relayEnabled,
                    onCheckedChange = onToggleRelayEnabled,
                    modifier = Modifier.testTag("p2p_wss_relay_switch"),
                )
            }

            if (relayEnabled && serverStatus.relayLastError.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = serverStatus.relayLastError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            AnimatedVisibility(visible = relayEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text =
                            "Maintains a tiny outbound wss:// socket to your VPS for off-LAN / CGNAT call & chat signaling. Configure your Relay URL and token in Vault Credentials.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (compatibleCredentials.isEmpty()) {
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
                                onClick = { showCredentialMenu = true },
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
                                        selectedCredential?.let { cred ->
                                            val url = resolveRelayUrlFromCredential(cred)
                                            if (url.isNotBlank()) "${cred.name} ($url)" else cred.name
                                        } ?: "Select Relay Credential",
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
                                expanded = showCredentialMenu,
                                onDismissRequest = { showCredentialMenu = false },
                            ) {
                                compatibleCredentials.forEach { cred ->
                                    val url = resolveRelayUrlFromCredential(cred)
                                    DropdownMenuItem(
                                        text = { Text(if (url.isNotBlank()) "${cred.name} — $url" else cred.name) },
                                        onClick = {
                                            showCredentialMenu = false
                                            onSelectCredentialId(cred.id)
                                        },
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
