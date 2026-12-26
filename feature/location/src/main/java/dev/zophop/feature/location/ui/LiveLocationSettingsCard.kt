package dev.zophop.feature.location.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.zophop.data.AppSettings

@OptIn(ExperimentalLayoutApi::class)
@Suppress("LongParameterList", "LongMethod")
@Composable
fun LiveLocationSettingsCard(
    idleMode: String,
    periodicMinutes: Int,
    minDistanceMeters: Int,
    peerItems: List<LiveLocationPeerSettingItem> = emptyList(),
    hasBackgroundPermissionWarning: Boolean = false,
    onUpdateLongTermConfig: (idleMode: String, periodicMinutes: Int, minDistanceMeters: Int) -> Unit,
    onTogglePeerAlwaysOn: (peerId: String, enabled: Boolean, isApproximate: Boolean) -> Unit = { _, _, _ -> },
    onOpenAppSettings: (() -> Unit)? = null,
) {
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
                        text = "Live Location",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Always-On background mode and per-peer sharing",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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

data class LiveLocationPeerSettingItem(
    val peerId: String,
    val displayName: String,
    val isAlwaysOnEnabled: Boolean,
    val isApproximate: Boolean,
    val activeTimedExpiresAtMs: Long = 0L,
)
