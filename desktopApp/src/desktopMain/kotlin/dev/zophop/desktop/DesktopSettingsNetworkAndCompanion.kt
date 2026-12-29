package dev.zophop.desktop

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
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.data.AppSettings
import dev.zophop.domain.model.CredentialType
import dev.zophop.feature.calls.domain.IceServerConfigParser
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DesktopNetworkAndRelaySettingsCard(
    container: DesktopAppContainer,
    onOpenCredentials: (() -> Unit)? = null,
) {
    val initial = remember { container.settingsRepository.getSettings() }
    val relayState by container.relayClient.state.collectAsState()
    val mdnsPeers by container.mdnsManager.discoveredPeers.collectAsState()
    val companionState by container.companionClient.state.collectAsState()
    val credentials by container.credentialRepository.getAllCredentialsFlow().collectAsState(initial = emptyList())
    val isCompanion = companionState.operatingMode == AppSettings.DESKTOP_MODE_COMPANION

    var allowInsecureHttp by remember { mutableStateOf(initial.allowInsecureHttp) }
    var relayEnabled by remember { mutableStateOf(initial.p2pRelayEnabled) }
    var selectedRelayCredentialId by remember { mutableStateOf(initial.p2pRelayCredentialId) }
    var iceEnabled by remember { mutableStateOf(initial.p2pCallIceEnabled) }
    var selectedTurnCredentialId by remember { mutableStateOf(initial.p2pCallTurnCredentialId) }
    var forceRelay by remember { mutableStateOf(initial.p2pCallForceRelay) }
    var wakeNodeId by remember { mutableStateOf(initial.p2pCallWakeNodeId) }
    var showRelayMenu by remember { mutableStateOf(false) }
    var showTurnMenu by remember { mutableStateOf(false) }

    val compatibleRelayCreds =
        remember(credentials) {
            credentials.filter {
                CredentialType.isCompatibleWith(it.type, CredentialType.RELAY_AUTH)
            }
        }
    val selectedRelayCred =
        remember(compatibleRelayCreds, selectedRelayCredentialId) {
            compatibleRelayCreds.firstOrNull { it.id == selectedRelayCredentialId }
        }
    val selectedTurnCred =
        remember(compatibleRelayCreds, selectedTurnCredentialId) {
            compatibleRelayCreds.firstOrNull { it.id == selectedTurnCredentialId }
        }
    val ntfyCredentials =
        remember(credentials) {
            credentials.filter { it.type.equals(CredentialType.NTFY_AUTH, ignoreCase = true) }
        }
    val effectiveRelayUrl = resolveRelayUrlFromCredential(selectedRelayCred)
    val hasTurnUri =
        IceServerConfigParser
            .parseUrlList(resolveRelayUrlFromCredential(selectedTurnCred))
            .any(IceServerConfigParser::isValidTurnUrl)

    LaunchedEffect(initial) {
        selectedRelayCredentialId = container.settingsRepository.getSettings().p2pRelayCredentialId
        selectedTurnCredentialId = container.settingsRepository.getSettings().p2pCallTurnCredentialId
    }

    val relayStatusText =
        when {
            !relayEnabled -> "Disabled • Direct LAN & VPN endpoints only"
            compatibleRelayCreds.isEmpty() -> "Enabled • Add a Relay Server credential in Vault"
            effectiveRelayUrl.isBlank() -> "Enabled • Select a Vault Relay credential"
            relayState.isConnected -> "Connected • $effectiveRelayUrl"
            else -> "Connecting • $effectiveRelayUrl"
        }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("WSS Relay, mDNS & Call Traversal", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "LAN mDNS Peers Discovered: ${mdnsPeers.size} • Relay: ${if (relayState.isConnected) "Connected" else "Disconnected"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            if (isCompanion) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "Companion Mode: Relay & call traversal settings are synced from your linked Android phone as Vault credentials and may be updated on the next sync.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Allow Private/Local HTTP (Self-Hosted)")
                Switch(
                    checked = allowInsecureHttp,
                    onCheckedChange = { checked ->
                        allowInsecureHttp = checked
                        val cur = container.settingsRepository.getSettings()
                        container.settingsRepository.saveSettings(cur.copy(allowInsecureHttp = checked))
                    },
                )
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("WSS Signaling Relay", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        relayStatusText,
                        style = MaterialTheme.typography.bodySmall,
                        color =
                            if (relayEnabled && relayState.isConnected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                    )
                }
                Switch(
                    checked = relayEnabled,
                    onCheckedChange = { checked ->
                        relayEnabled = checked
                        val cur = container.settingsRepository.getSettings()
                        container.settingsRepository.saveSettings(cur.copy(p2pRelayEnabled = checked))
                        container.configureRelayFromSettings()
                    },
                )
            }

            AnimatedVisibility(visible = relayEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Configure your Relay URL and bearer token in Vault Credentials (no manual override).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (compatibleRelayCreds.isEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                "No Relay Server credential found in Vault yet.",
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
                                onClick = { showRelayMenu = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text =
                                        selectedRelayCred?.let { cred ->
                                            val url = resolveRelayUrlFromCredential(cred)
                                            if (url.isNotBlank()) "${cred.name} ($url)" else cred.name
                                        } ?: "Select Relay Credential",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(20.dp))
                            }
                            DropdownMenu(
                                expanded = showRelayMenu,
                                onDismissRequest = { showRelayMenu = false },
                            ) {
                                compatibleRelayCreds.forEach { cred ->
                                    val url = resolveRelayUrlFromCredential(cred)
                                    DropdownMenuItem(
                                        text = { Text(if (url.isNotBlank()) "${cred.name} — $url" else cred.name) },
                                        onClick = {
                                            showRelayMenu = false
                                            selectedRelayCredentialId = cred.id
                                            val cur = container.settingsRepository.getSettings()
                                            container.settingsRepository.saveSettings(cur.copy(p2pRelayCredentialId = cred.id))
                                            container.configureRelayFromSettings()
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Call STUN/TURN Traversal", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (iceEnabled) {
                            selectedTurnCred?.let { "Using ${it.name}" } ?: "Enabled • Select a Vault STUN/TURN credential"
                        } else {
                            "Disabled • Direct peer connection only"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = iceEnabled,
                    onCheckedChange = { checked ->
                        iceEnabled = checked
                        val cur = container.settingsRepository.getSettings()
                        container.settingsRepository.saveSettings(cur.copy(p2pCallIceEnabled = checked))
                    },
                )
            }

            AnimatedVisibility(visible = iceEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Configure STUN/TURN servers, username, and password in Vault Credentials (no manual override).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (compatibleRelayCreds.isEmpty()) {
                        if (onOpenCredentials != null) {
                            OutlinedButton(
                                onClick = onOpenCredentials,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Add STUN/TURN Credential in Vault")
                            }
                        }
                    } else {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { showTurnMenu = true },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text =
                                        selectedTurnCred?.let { cred ->
                                            val url = resolveRelayUrlFromCredential(cred)
                                            if (url.isNotBlank()) "${cred.name} ($url)" else cred.name
                                        } ?: "Select STUN/TURN Credential",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(20.dp))
                            }
                            DropdownMenu(
                                expanded = showTurnMenu,
                                onDismissRequest = { showTurnMenu = false },
                            ) {
                                compatibleRelayCreds.forEach { cred ->
                                    val url = resolveRelayUrlFromCredential(cred)
                                    DropdownMenuItem(
                                        text = { Text(if (url.isNotBlank()) "${cred.name} — $url" else cred.name) },
                                        onClick = {
                                            showTurnMenu = false
                                            selectedTurnCredentialId = cred.id
                                            val cur = container.settingsRepository.getSettings()
                                            container.settingsRepository.saveSettings(cur.copy(p2pCallTurnCredentialId = cred.id))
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
                            Text("Force TURN Relay for Calls", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                "Route media strictly through TURN to mask peer IP addresses",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = forceRelay && hasTurnUri,
                            enabled = hasTurnUri,
                            onCheckedChange = { checked ->
                                forceRelay = checked
                                val cur = container.settingsRepository.getSettings()
                                container.settingsRepository.saveSettings(cur.copy(p2pCallForceRelay = checked))
                            },
                        )
                    }
                }
            }

            HorizontalDivider()

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Call Wake Ping Relay (Optional)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "When direct invite fails, use an ntfy credential to wake the peer and retry",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (ntfyCredentials.isEmpty()) {
                    Text(
                        "No ntfy credentials found. Add an ntfy credential in Vault to enable call wake pings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(
                            selected = wakeNodeId.isBlank(),
                            onClick = {
                                wakeNodeId = ""
                                val cur = container.settingsRepository.getSettings()
                                container.settingsRepository.saveSettings(cur.copy(p2pCallWakeNodeId = ""))
                            },
                            label = { Text("Disabled") },
                        )
                        ntfyCredentials.forEach { cred ->
                            FilterChip(
                                selected = wakeNodeId == cred.id,
                                onClick = {
                                    wakeNodeId = cred.id
                                    val cur = container.settingsRepository.getSettings()
                                    container.settingsRepository.saveSettings(cur.copy(p2pCallWakeNodeId = cred.id))
                                },
                                label = { Text(cred.name.ifBlank { "ntfy Relay" }) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DesktopChatPreferencesCard(container: DesktopAppContainer) {
    val initial = remember { container.settingsRepository.getSettings() }
    var smartActionsEnabled by remember { mutableStateOf(initial.enableSmartChatActions) }
    var enterToSend by remember { mutableStateOf(container.settingsStorage.getBoolean("desktop_enter_to_send", true)) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Chat Preferences", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Smart Chat Actions", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        "Show Copy OTP, Open Maps, Save Contact, Calendar, and Link chips",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = smartActionsEnabled,
                    onCheckedChange = { enabled ->
                        smartActionsEnabled = enabled
                        val cur = container.settingsRepository.getSettings()
                        container.settingsRepository.saveSettings(cur.copy(enableSmartChatActions = enabled))
                    },
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Enter Key Sends Message", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        "When off, Enter inserts a new line and Ctrl/⌘+Enter sends",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = enterToSend,
                    onCheckedChange = { enabled ->
                        enterToSend = enabled
                        container.settingsStorage.putBoolean("desktop_enter_to_send", enabled)
                    },
                )
            }
        }
    }
}

@Composable
internal fun DesktopNotificationsSettingsCard(container: DesktopAppContainer) {
    val soundsEnabled by container.notificationManager.soundsEnabled.collectAsState()
    var testNotice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(container) {
        container.notificationManager.updateSoundsEnabled(
            container.settingsRepository.getSettings().enableInChatSounds,
        )
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Notifications", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color =
                        if (soundsEnabled) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                ) {
                    Text(
                        text = if (soundsEnabled) "Sounds On" else "Sounds Off",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color =
                            if (soundsEnabled) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Notification & call sounds", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Text(
                        if (soundsEnabled) {
                            "Enabled — chimes and call ringtones will play (banners always shown)"
                        } else {
                            "Muted — chimes and call ringtones are silenced (banners still shown)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = soundsEnabled,
                    onCheckedChange = { enabled ->
                        val cur = container.settingsRepository.getSettings()
                        container.settingsRepository.saveSettings(cur.copy(enableInChatSounds = enabled))
                        container.notificationManager.updateSoundsEnabled(enabled)
                    },
                )
            }
            OutlinedButton(
                onClick = {
                    container.notificationManager.sendTestNotification()
                    testNotice = "Test notification sent"
                },
            ) {
                Text("Send Test Notification")
            }
            testNotice?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DesktopCompanionModeCard(
    container: DesktopAppContainer,
    onOpenPairDialog: () -> Unit,
    onReplaceCompanion: (String) -> Unit,
) {
    val compState by container.companionClient.state.collectAsState()
    val scope = rememberCoroutineScope()
    var showSwitchConfirm by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var isSyncRequestInFlight by remember { mutableStateOf(false) }

    val isCompanion = compState.operatingMode == AppSettings.DESKTOP_MODE_COMPANION
    val linkedName = compState.primaryDeviceName.ifBlank { compState.primaryPeerId.take(8) }
    val statusLabel =
        when (compState.status) {
            CompanionConnectionStatus.PAIRING_PENDING_APPROVAL -> "Waiting for approval on phone"
            CompanionConnectionStatus.SYNCING -> "Syncing…"
            CompanionConnectionStatus.CONNECTED_LAN -> "Synced via LAN"
            CompanionConnectionStatus.CONNECTED_RELAY -> "Synced via Relay"
            CompanionConnectionStatus.REVOKED -> "Unlinked / revoked on phone"
            CompanionConnectionStatus.OFFLINE -> "Phone offline"
            CompanionConnectionStatus.DISCONNECTED -> "Independent mode"
        }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Operating Mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (isCompanion) {
                            "Companion Mode • Linked to $linkedName"
                        } else {
                            "Independent Mode • Standalone device"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color =
                        when (compState.status) {
                            CompanionConnectionStatus.CONNECTED_LAN,
                            CompanionConnectionStatus.CONNECTED_RELAY,
                            -> MaterialTheme.colorScheme.primaryContainer
                            CompanionConnectionStatus.REVOKED -> MaterialTheme.colorScheme.errorContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerHighest
                        },
                ) {
                    Text(
                        text = if (isCompanion) statusLabel else "Standalone",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            if (isCompanion && compState.pendingSasCode.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "VERIFY CODE ON PHONE",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            "${compState.pendingSasCode.take(3)} ${compState.pendingSasCode.drop(3)}",
                            style = MaterialTheme.typography.headlineSmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            if (isCompanion && compState.lastError.isNotBlank()) {
                Text(compState.lastError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            statusNotice?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isCompanion) {
                    Button(
                        enabled = !isSyncRequestInFlight,
                        onClick = {
                            if (isSyncRequestInFlight) return@Button
                            isSyncRequestInFlight = true
                            statusNotice = "Requesting sync from phone…"
                            scope.launch {
                                try {
                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        container.companionClient.sendPresencePing()
                                        container.companionClient.requestInitialOrCatchUpSync(force = true)
                                    }
                                    statusNotice = "Requested sync from phone."
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    statusNotice = "Sync request failed: ${e.message.orEmpty()}"
                                } finally {
                                    isSyncRequestInFlight = false
                                }
                            }
                        },
                    ) {
                        Text(if (isSyncRequestInFlight) "Syncing…" else "Sync Now")
                    }
                    if (compState.findMyDeviceRinging) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val res = container.companionClient.stopRingingPrimaryDevice()
                                    statusNotice =
                                        if (res.isSuccess) {
                                            "Stopped ringing on phone."
                                        } else {
                                            "Could not stop alarm: ${res.exceptionOrNull()?.message.orEmpty()}"
                                        }
                                }
                            },
                            colors =
                                ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError,
                                ),
                        ) {
                            Icon(Icons.Default.NotificationsOff, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Stop Ringing")
                        }
                    } else {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    val res = container.companionClient.ringPrimaryDevice()
                                    statusNotice =
                                        if (res.isSuccess) {
                                            "Ringing your Android phone…"
                                        } else {
                                            "Could not ring phone: ${res.exceptionOrNull()?.message.orEmpty()}"
                                        }
                                }
                            },
                        ) {
                            Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Ring Phone")
                        }
                    }
                    OutlinedButton(onClick = { onReplaceCompanion(linkedName) }) {
                        Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Replace Companion")
                    }
                    OutlinedButton(onClick = { showSwitchConfirm = true }) {
                        Text("Switch to Independent")
                    }
                } else {
                    Button(onClick = onOpenPairDialog) {
                        Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Link to Android Phone")
                    }
                }
            }
            if (!isCompanion) {
                Text(
                    "To enable Companion Mode: on Android open Vault → Linked Desktops → Link Desktop, copy the pairing URI, and paste it in the \"Paste Peer URI\" tab of the Pair dialog.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showSwitchConfirm) {
        AlertDialog(
            onDismissRequest = { showSwitchConfirm = false },
            title = { Text("Switch to Independent Mode?") },
            text = {
                Text(
                    "Switching unlinks \"$linkedName\" and immediately wipes all cached companion data (messages, media, profile images, and synced peers). Your standalone Independent database is untouched.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSwitchConfirm = false
                        scope.launch {
                            container.companionClient.unlinkAndSwitchToIndependentMode(wipeCompanionData = true)
                        }
                    },
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                ) {
                    Text("Wipe & Switch")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSwitchConfirm = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}
