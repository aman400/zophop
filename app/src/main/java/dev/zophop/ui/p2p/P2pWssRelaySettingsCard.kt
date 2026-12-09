package dev.zophop.ui.p2p

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.components.BiometricAuthHelper
import dev.zophop.p2p.P2pServerStatus
import dev.zophop.plugin.p2p.P2pRelayClient

@Suppress("LongParameterList", "LongMethod")
@Composable
fun P2pWssRelaySettingsCard(
    relayEnabled: Boolean,
    relayUrl: String,
    relayToken: String,
    serverStatus: P2pServerStatus,
    onToggleRelayEnabled: (Boolean) -> Unit,
    onApplyRelayConfig: (relayUrl: String, relayToken: String) -> Unit,
    isLockEnabled: Boolean = false,
) {
    val context = LocalContext.current
    var urlInput by remember(relayUrl) { mutableStateOf(relayUrl) }
    var tokenInput by remember(relayToken) { mutableStateOf(relayToken) }

    val trimmedUrl = urlInput.trim()
    val isUrlValid = trimmedUrl.isBlank() || P2pRelayClient.isValidRelayUrl(trimmedUrl)
    val configDirty =
        trimmedUrl != relayUrl.trim() ||
            tokenInput.trim() != relayToken.trim()

    val statusText =
        when {
            !relayEnabled -> "Disabled • Direct LAN & VPN endpoints only"
            relayUrl.isBlank() -> "Enabled • Enter your wss:// relay URL below"
            serverStatus.relayConnected -> "Connected • ${serverStatus.relayUrl}"
            serverStatus.relayLastError.isNotBlank() -> "Reconnecting • ${serverStatus.relayUrl}"
            else -> "Connecting • $relayUrl"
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
                horizontalArrangement = Arrangement.SpaceBetween,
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
                            "Maintains a tiny outbound wss:// socket to your VPS for off-LAN / CGNAT call & chat signaling without Tailscale or 3rd-party push apps. Payloads remain end-to-end encrypted.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("WSS Relay URL") },
                        placeholder = { Text("wss://turn.yourdomain.com/p2p/v1/relay") },
                        keyboardOptions =
                            KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                autoCorrectEnabled = false,
                            ),
                        isError = !isUrlValid,
                        supportingText =
                            if (!isUrlValid) {
                                { Text("Enter a valid wss:// or https:// URL") }
                            } else {
                                null
                            },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    ProtectedRelaySecretField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = "Optional Relay Auth Token",
                        visibilityContentDescription = "Toggle Relay Auth Token Visibility",
                        isLockEnabled = isLockEnabled,
                        unlockTitle = "Unlock Relay Auth Token",
                        unlockSubtitle = "Authenticate using biometrics or device lock to view WSS relay token.",
                        modifier = Modifier.fillMaxWidth(),
                        fieldTestTag = "p2p_wss_relay_token_field",
                    )

                    if (configDirty) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            OutlinedButton(
                                enabled = isUrlValid,
                                onClick = {
                                    val applyConfig = {
                                        val normalized =
                                            if (trimmedUrl.isBlank()) {
                                                ""
                                            } else {
                                                P2pRelayClient.normalizeRelayUrl(trimmedUrl) ?: trimmedUrl
                                            }
                                        urlInput = normalized
                                        onApplyRelayConfig(normalized, tokenInput.trim())
                                    }
                                    if (isLockEnabled && relayToken.isNotBlank()) {
                                        BiometricAuthHelper.requestBiometricUnlock(
                                            context = context,
                                            title = "Update WSS Relay Token",
                                            subtitle = "Authenticate using biometrics or device lock to update saved relay settings.",
                                            onSuccess = applyConfig,
                                            onError = { message ->
                                                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                                            },
                                        )
                                    } else {
                                        applyConfig()
                                    }
                                },
                            ) {
                                Text("Apply Relay Config")
                            }
                        }
                    }
                }
            }
        }
    }
}
