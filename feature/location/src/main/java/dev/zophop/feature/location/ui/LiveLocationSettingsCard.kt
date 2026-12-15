package dev.zophop.feature.location.ui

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
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.data.AppSettings
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.feature.location.map.MapLibreStyleResolver

data class LiveLocationPeerSettingItem(
    val peerId: String,
    val displayName: String,
    val isAlwaysOnEnabled: Boolean,
    val isApproximate: Boolean,
    val activeTimedExpiresAtMs: Long = 0L,
)

@OptIn(ExperimentalLayoutApi::class)
@Suppress("LongParameterList", "LongMethod")
@Composable
fun LiveLocationSettingsCard(
    styleCredentialId: String,
    styleUrl: String,
    idleMode: String,
    periodicMinutes: Int,
    minDistanceMeters: Int,
    credentials: List<Credential> = emptyList(),
    peerItems: List<LiveLocationPeerSettingItem> = emptyList(),
    hasBackgroundPermissionWarning: Boolean = false,
    onSelectStyleCredentialId: (String) -> Unit,
    onSaveStyleUrl: (String) -> Unit,
    onUpdateLongTermConfig: (idleMode: String, periodicMinutes: Int, minDistanceMeters: Int) -> Unit,
    onTogglePeerAlwaysOn: (peerId: String, enabled: Boolean, isApproximate: Boolean) -> Unit = { _, _, _ -> },
    onOpenCredentials: (() -> Unit)? = null,
    onOpenAppSettings: (() -> Unit)? = null,
) {
    var styleUrlInput by remember(styleUrl) { mutableStateOf(styleUrl) }
    var showCredentialMenu by remember { mutableStateOf(false) }

    val compatibleCredentials =
        remember(credentials) {
            credentials.filter {
                CredentialType.isCompatibleWith(it.type, CredentialType.MAPLIBRE_STYLE)
            }
        }
    val selectedCredential =
        remember(compatibleCredentials, styleCredentialId) {
            compatibleCredentials.firstOrNull { it.id == styleCredentialId }
        }
    val isUrlDirty = styleUrlInput.trim() != styleUrl.trim()

    OutlinedCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag("settings_live_location_card"),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Live Location & MapLibre",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Map style, Vault API keys, and Always-On background mode",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // MapLibre Style & Vault Key
            Text(
                text = "MapLibre Style & API Key",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )

            Box(modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { showCredentialMenu = true },
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("live_location_credential_dropdown"),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Key,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = selectedCredential?.name ?: "No Vault credential (Use URL / Default)",
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = Icons.Default.ArrowDropDown,
                        contentDescription = null,
                    )
                }

                DropdownMenu(
                    expanded = showCredentialMenu,
                    onDismissRequest = { showCredentialMenu = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("None (Use inline URL or OpenFreeMap default)") },
                        onClick = {
                            showCredentialMenu = false
                            onSelectStyleCredentialId("")
                        },
                    )
                    compatibleCredentials.forEach { cred ->
                        DropdownMenuItem(
                            text = { Text("${cred.name} (${cred.type})") },
                            onClick = {
                                showCredentialMenu = false
                                onSelectStyleCredentialId(cred.id)
                            },
                        )
                    }
                }
            }

            if (onOpenCredentials != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onOpenCredentials) {
                        Text("Manage in Vault")
                    }
                }
            }

            AnimatedVisibility(visible = selectedCredential == null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = styleUrlInput,
                        onValueChange = { styleUrlInput = it },
                        label = { Text("Custom MapLibre Style URL (Optional)") },
                        placeholder = { Text(MapLibreStyleResolver.DEFAULT_STYLE_URL) },
                        supportingText = {
                            Text("Leave blank to use built-in free OpenFreeMap Liberty style.")
                        },
                        singleLine = true,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .testTag("live_location_style_url_input"),
                    )
                    if (isUrlDirty) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            OutlinedButton(
                                onClick = { onSaveStyleUrl(styleUrlInput.trim()) },
                                modifier = Modifier.testTag("live_location_save_style_url"),
                            ) {
                                Text("Save Style URL")
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // Long-Term ("Always") Idle Behavior
            Text(
                text = "Long-Term (\"Always\") Idle Behavior",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )

            IdleModeOptionRow(
                selected = idleMode != AppSettings.LONG_TERM_IDLE_PASSIVE_AND_PERIODIC,
                title = "On-Demand Only (Recommended)",
                subtitle = "Best battery — shares only when a trusted peer opens the map or requests an update.",
                testTag = "live_location_idle_on_demand",
                onClick = {
                    onUpdateLongTermConfig(
                        AppSettings.LONG_TERM_IDLE_ON_DEMAND,
                        periodicMinutes,
                        minDistanceMeters,
                    )
                },
            )

            IdleModeOptionRow(
                selected = idleMode == AppSettings.LONG_TERM_IDLE_PASSIVE_AND_PERIODIC,
                title = "On-Demand + Periodic Background",
                subtitle = "Also pushes passive & periodic coarse updates every $periodicMinutes min when moved.",
                testTag = "live_location_idle_passive_periodic",
                onClick = {
                    onUpdateLongTermConfig(
                        AppSettings.LONG_TERM_IDLE_PASSIVE_AND_PERIODIC,
                        periodicMinutes,
                        minDistanceMeters,
                    )
                },
            )

            AnimatedVisibility(visible = idleMode == AppSettings.LONG_TERM_IDLE_PASSIVE_AND_PERIODIC) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Periodic check interval",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(15, 30, 60).forEach { minutes ->
                            FilterChip(
                                selected = periodicMinutes == minutes,
                                onClick = {
                                    onUpdateLongTermConfig(
                                        AppSettings.LONG_TERM_IDLE_PASSIVE_AND_PERIODIC,
                                        minutes,
                                        minDistanceMeters,
                                    )
                                },
                                label = { Text("$minutes min") },
                            )
                        }
                    }

                    Text(
                        text = "Minimum movement threshold",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(100, 200, 500).forEach { meters ->
                            FilterChip(
                                selected = minDistanceMeters == meters,
                                onClick = {
                                    onUpdateLongTermConfig(
                                        AppSettings.LONG_TERM_IDLE_PASSIVE_AND_PERIODIC,
                                        periodicMinutes,
                                        meters,
                                    )
                                },
                                label = { Text("$meters m") },
                            )
                        }
                    }
                }
            }

            if (hasBackgroundPermissionWarning) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            text = "Background location permission is missing. Always-On sharing is paused.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        if (onOpenAppSettings != null) {
                            TextButton(onClick = onOpenAppSettings) {
                                Text("Settings")
                            }
                        }
                    }
                }
            }

            if (peerItems.isNotEmpty()) {
                HorizontalDivider()
                Text(
                    text = "Always-On Sharing by Peer",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                peerItems.forEach { peer ->
                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = peer.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                val detail =
                                    when {
                                        peer.isAlwaysOnEnabled && peer.isApproximate ->
                                            "Always-On • Approximate (~1 km)"
                                        peer.isAlwaysOnEnabled ->
                                            "Always-On • Exact"
                                        peer.activeTimedExpiresAtMs > System.currentTimeMillis() ->
                                            "Timed sharing active"
                                        else -> "Not sharing"
                                    }
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = peer.isAlwaysOnEnabled,
                                onCheckedChange = { enabled ->
                                    onTogglePeerAlwaysOn(peer.peerId, enabled, peer.isApproximate)
                                },
                            )
                        }
                        AnimatedVisibility(visible = peer.isAlwaysOnEnabled) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilterChip(
                                    selected = !peer.isApproximate,
                                    onClick = { onTogglePeerAlwaysOn(peer.peerId, true, false) },
                                    label = { Text("Exact") },
                                )
                                FilterChip(
                                    selected = peer.isApproximate,
                                    onClick = { onTogglePeerAlwaysOn(peer.peerId, true, true) },
                                    label = { Text("Approximate (~1 km)") },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IdleModeOptionRow(
    selected: Boolean,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color =
            if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
            },
        modifier =
            Modifier
                .fillMaxWidth()
                .testTag(testTag),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RadioButton(selected = selected, onClick = onClick)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
