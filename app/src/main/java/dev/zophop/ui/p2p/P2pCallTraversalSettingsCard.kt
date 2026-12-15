package dev.zophop.ui.p2p

import android.widget.Toast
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
import androidx.compose.foundation.text.KeyboardOptions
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
import dev.zophop.domain.model.CredentialType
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
    credentials: List<dev.zophop.domain.model.Credential>,
    onToggleIceEnabled: (Boolean) -> Unit,
    onApplyIceConfig: (stunUrls: String, turnUrl: String, username: String, password: String, forceRelay: Boolean) -> Unit,
    onSelectWakeNodeId: (String) -> Unit,
    isLockEnabled: Boolean = false,
    selectedTurnCredentialId: String = "",
    onSelectTurnCredentialId: (String) -> Unit = {},
    onOpenCredentials: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var stunInput by remember(stunUrls) { mutableStateOf(stunUrls) }
    var turnUrlInput by remember(turnUrl) { mutableStateOf(turnUrl) }
    var turnUserInput by remember(turnUsername) { mutableStateOf(turnUsername) }
    var turnPassInput by remember(turnPassword) { mutableStateOf(turnPassword) }
    var forceRelayInput by remember(forceRelay) { mutableStateOf(forceRelay) }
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

    val validation = remember(stunInput, turnUrlInput) { IceServerConfigParser.validate(stunInput, turnUrlInput) }
    val hasTurnUri = IceServerConfigParser.parseUrlList(turnUrlInput).any(IceServerConfigParser::isValidTurnUrl)
    val missingTurnCredentials = hasTurnUri && (turnUserInput.isBlank() || turnPassInput.isBlank())
    val turnSecretsModified =
        turnUrlInput.trim() != turnUrl.trim() ||
            turnUserInput.trim() != turnUsername.trim() ||
            turnPassInput != turnPassword
    val configDirty =
        stunInput.trim() != stunUrls.trim() ||
            turnSecretsModified ||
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
                    OutlinedTextField(
                        value = stunInput,
                        onValueChange = { stunInput = it },
                        label = { Text("STUN Servers (comma-separated)") },
                        placeholder = { Text("stun:stun.l.google.com:19302") },
                        keyboardOptions =
                            KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                autoCorrectEnabled = false,
                            ),
                        singleLine = false,
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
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
                                        selectedTurnCred?.let { "TURN Vault: ${it.name}" }
                                            ?: "TURN Credential: Manual / Custom",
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
                                DropdownMenuItem(
                                    text = { Text("Manual / Custom") },
                                    onClick = {
                                        showTurnCredMenu = false
                                        onSelectTurnCredentialId("")
                                    },
                                )
                                compatibleTurnCreds.forEach { cred ->
                                    DropdownMenuItem(
                                        text = { Text("${cred.name} (${cred.type})") },
                                        onClick = {
                                            showTurnCredMenu = false
                                            onSelectTurnCredentialId(cred.id)
                                        },
                                    )
                                }
                            }
                        }
                        if (onOpenCredentials != null) {
                            Spacer(modifier = Modifier.width(8.dp))
                            TextButton(onClick = onOpenCredentials) {
                                Text("Vault")
                            }
                        }
                    }

                    if (selectedTurnCred != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Using Vault credential '${selectedTurnCred.name}' for TURN relay server",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }

                    OutlinedTextField(
                        value = turnUrlInput,
                        onValueChange = { turnUrlInput = it },
                        label = { Text("Optional TURN Relay URI") },
                        placeholder = { Text("turns:turn.example.com:5349?transport=tcp") },
                        keyboardOptions =
                            KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                autoCorrectEnabled = false,
                            ),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (selectedTurnCred == null) {
                        OutlinedTextField(
                            value = turnUserInput,
                            onValueChange = { turnUserInput = it },
                            label = { Text("TURN Username") },
                            keyboardOptions =
                                KeyboardOptions(
                                    keyboardType = KeyboardType.Text,
                                    autoCorrectEnabled = false,
                                ),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        ProtectedRelaySecretField(
                            value = turnPassInput,
                            onValueChange = { turnPassInput = it },
                            label = "TURN Password",
                            visibilityContentDescription = "Toggle TURN Password Visibility",
                            isLockEnabled = isLockEnabled,
                            unlockTitle = "Unlock TURN Password",
                            unlockSubtitle = "Authenticate using biometrics or device lock to view TURN password.",
                            modifier = Modifier.fillMaxWidth(),
                            fieldTestTag = "p2p_turn_password_field",
                        )
                    }

                    if (missingTurnCredentials) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "TURN relay URI configured without username & password — private coturn servers require credentials.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(10.dp),
                            )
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
                                    val applyConfig = {
                                        onApplyIceConfig(
                                            stunInput,
                                            turnUrlInput,
                                            turnUserInput,
                                            turnPassInput,
                                            forceRelayInput && hasTurnUri,
                                        )
                                    }
                                    if (isLockEnabled && turnPassword.isNotBlank() && turnSecretsModified) {
                                        BiometricAuthHelper.requestBiometricUnlock(
                                            context = context,
                                            title = "Update TURN Credentials",
                                            subtitle = "Authenticate using biometrics or device lock to update saved TURN server settings.",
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
        }
    }
}
