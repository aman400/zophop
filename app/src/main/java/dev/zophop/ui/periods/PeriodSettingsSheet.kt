package dev.zophop.ui.periods

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.zophop.plugin.periods.BbtUnit
import dev.zophop.plugin.periods.CycleTrackingMode
import dev.zophop.plugin.periods.PartnerShareConfig
import dev.zophop.plugin.periods.PartnerShareScope
import dev.zophop.plugin.periods.PeriodSettings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeriodSettingsSheet(
    settings: PeriodSettings,
    partnerShares: List<PartnerShareConfig>,
    onUpdateSettings: (PeriodSettings) -> Unit,
    onToggleBiometricLock: (Boolean) -> Unit,
    onRevokePartner: (String) -> Unit,
    onExportCsv: () -> Unit,
    onExportJson: () -> Unit,
    onDisableApp: () -> Unit,
    onClearAllData: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState =
        rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden },
        )
    var showClearConfirm by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetGesturesEnabled = false,
        dragHandle = null,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingsSheetHeader(onDismiss = onDismiss)

                TrackingModeCard(
                    trackingMode = settings.trackingMode,
                    onSelectMode = { mode -> onUpdateSettings(settings.copy(trackingMode = mode)) },
                )

                CyclePredictionsCard(
                    settings = settings,
                    onUpdateSettings = onUpdateSettings,
                )

                DisplayAndUnitsCard(
                    settings = settings,
                    onUpdateSettings = onUpdateSettings,
                )

                RemindersCard(
                    settings = settings,
                    onUpdateSettings = onUpdateSettings,
                )

                PrivacyAndSharingCard(
                    biometricLockEnabled = settings.biometricLockEnabled,
                    partnerShares = partnerShares,
                    onToggleBiometricLock = onToggleBiometricLock,
                    onRevokePartner = onRevokePartner,
                )

                DataAndAppCard(
                    onExportCsv = onExportCsv,
                    onExportJson = onExportJson,
                    onDisableApp = onDisableApp,
                    onRequestClearAll = { showClearConfirm = true },
                )

                Spacer(modifier = Modifier.height(8.dp))
            }

            HorizontalDivider()
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp)
                            .navigationBarsPadding(),
                ) {
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                    ) {
                        Text("Done")
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear all cycle data?") },
            text = { Text("This permanently deletes all logged periods, daily entries, and revokes partner shares.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        onClearAllData()
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun SettingsSheetHeader(onDismiss: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 16.dp, start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "Cycle Settings",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "All data stays encrypted on this device",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDismiss) {
            Icon(Icons.Default.Close, contentDescription = "Close")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackingModeCard(
    trackingMode: String,
    onSelectMode: (String) -> Unit,
) {
    val modeHint =
        when (trackingMode) {
            CycleTrackingMode.TTC -> "Highlights fertile days, ovulation tests, and morning temp shifts."
            CycleTrackingMode.PAUSED -> "Pauses cycle predictions and reminders while keeping your history."
            else -> "Predicts upcoming periods and optional fertile windows."
        }
    SettingsSectionCard(
        title = "Tracking Goal",
        icon = Icons.Default.Spa,
        subtitle = modeHint,
    ) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CycleTrackingMode.ALL.forEach { mode ->
                FilterChip(
                    selected = trackingMode == mode,
                    onClick = { onSelectMode(mode) },
                    label = { Text(CycleTrackingMode.displayLabel(mode)) },
                )
            }
        }
    }
}

@Composable
private fun CyclePredictionsCard(
    settings: PeriodSettings,
    onUpdateSettings: (PeriodSettings) -> Unit,
) {
    SettingsSectionCard(
        title = "Cycle & Predictions",
        icon = Icons.Default.CalendarMonth,
    ) {
        StepperRow(
            label = "Typical cycle length",
            subtitle = "Days from one period start to the next",
            value = settings.averageCycleLengthDays,
            unit = "d",
            range = 21..45,
            onChange = { onUpdateSettings(settings.copy(averageCycleLengthDays = it)) },
        )
        StepperRow(
            label = "Typical period length",
            subtitle = "Days of bleeding per cycle",
            value = settings.averagePeriodLengthDays,
            unit = "d",
            range = 2..10,
            onChange = { onUpdateSettings(settings.copy(averagePeriodLengthDays = it)) },
        )
        StepperRow(
            label = "Days after ovulation",
            subtitle = "Luteal phase (usually 12–16 days)",
            value = settings.lutealPhaseLengthDays,
            unit = "d",
            range = 10..17,
            onChange = { onUpdateSettings(settings.copy(lutealPhaseLengthDays = it)) },
        )
        SwitchRow(
            title = "Learn from my history",
            subtitle = "Adjust predictions automatically from past cycles",
            checked = settings.autoLearnFromHistory,
            onCheckedChange = { onUpdateSettings(settings.copy(autoLearnFromHistory = it)) },
        )
    }
}

@Composable
private fun DisplayAndUnitsCard(
    settings: PeriodSettings,
    onUpdateSettings: (PeriodSettings) -> Unit,
) {
    SettingsSectionCard(
        title = "Display & Units",
        icon = Icons.Default.Tune,
    ) {
        SwitchRow(
            title = "Show fertile window & ovulation",
            checked = settings.fertileWindowVisible,
            onCheckedChange = { onUpdateSettings(settings.copy(fertileWindowVisible = it)) },
        )
        SwitchRow(
            title = "Show cycle day numbers",
            subtitle = "Display D1, D2… on calendar dates",
            checked = settings.showCycleDayOnCalendar,
            onCheckedChange = { onUpdateSettings(settings.copy(showCycleDayOnCalendar = it)) },
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Temperature unit", style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.bbtUnit == BbtUnit.CELSIUS,
                    onClick = { onUpdateSettings(settings.copy(bbtUnit = BbtUnit.CELSIUS)) },
                    label = { Text("°C") },
                )
                FilterChip(
                    selected = settings.bbtUnit == BbtUnit.FAHRENHEIT,
                    onClick = { onUpdateSettings(settings.copy(bbtUnit = BbtUnit.FAHRENHEIT)) },
                    label = { Text("°F") },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemindersCard(
    settings: PeriodSettings,
    onUpdateSettings: (PeriodSettings) -> Unit,
) {
    SettingsSectionCard(
        title = "Reminders",
        icon = Icons.Default.Notifications,
    ) {
        SwitchRow(
            title = "Period reminders",
            checked = settings.remindersEnabled,
            onCheckedChange = { onUpdateSettings(settings.copy(remindersEnabled = it)) },
        )
        if (settings.remindersEnabled) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(1, 2, 3, 5).forEach { days ->
                    FilterChip(
                        selected = settings.remindDaysBefore == days,
                        onClick = { onUpdateSettings(settings.copy(remindDaysBefore = days)) },
                        label = { Text("${days}d before") },
                    )
                }
            }
            SwitchRow(
                title = "Late period check-in",
                checked = settings.lateReminderEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(lateReminderEnabled = it)) },
            )
        }
        SwitchRow(
            title = "Fertile window reminder",
            checked = settings.ovulationReminderEnabled,
            onCheckedChange = { onUpdateSettings(settings.copy(ovulationReminderEnabled = it)) },
        )
        SwitchRow(
            title = "Daily check-in reminder",
            subtitle = "Morning prompt to log your day",
            checked = settings.dailyLogReminderEnabled,
            onCheckedChange = { onUpdateSettings(settings.copy(dailyLogReminderEnabled = it)) },
        )
        SwitchRow(
            title = "Discreet notifications",
            subtitle = "Shows generic check-in text on lock screen",
            checked = settings.discreetNotifications,
            onCheckedChange = { onUpdateSettings(settings.copy(discreetNotifications = it)) },
        )
    }
}

@Composable
private fun PrivacyAndSharingCard(
    biometricLockEnabled: Boolean,
    partnerShares: List<PartnerShareConfig>,
    onToggleBiometricLock: (Boolean) -> Unit,
    onRevokePartner: (String) -> Unit,
) {
    SettingsSectionCard(
        title = "Privacy & Sharing",
        icon = Icons.Default.Lock,
    ) {
        SwitchRow(
            title = "App lock",
            subtitle = "Require fingerprint, face, or PIN to open",
            checked = biometricLockEnabled,
            onCheckedChange = onToggleBiometricLock,
        )
        if (partnerShares.isNotEmpty()) {
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            Text(
                "Shared Partners",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
            )
            partnerShares.forEach { share ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(share.displayName.ifBlank { share.peerId }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                PartnerShareScope.displayLabel(share.shareScope),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { onRevokePartner(share.peerId) }) {
                            Text("Revoke", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DataAndAppCard(
    onExportCsv: () -> Unit,
    onExportJson: () -> Unit,
    onDisableApp: () -> Unit,
    onRequestClearAll: () -> Unit,
) {
    SettingsSectionCard(
        title = "Data & App",
        icon = Icons.Default.FolderOpen,
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onExportCsv, modifier = Modifier.weight(1f)) {
                Text("Export CSV")
            }
            OutlinedButton(onClick = onExportJson, modifier = Modifier.weight(1f)) {
                Text("Export JSON")
            }
        }
        OutlinedButton(onClick = onDisableApp, modifier = Modifier.fillMaxWidth()) {
            Text("Disable Cycle Tracker")
        }
        OutlinedButton(
            onClick = onRequestClearAll,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Clear All Data")
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    icon: ImageVector,
    subtitle: String? = null,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Column {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (!subtitle.isNullOrBlank()) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            content()
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun StepperRow(
    label: String,
    value: Int,
    unit: String,
    range: IntRange,
    onChange: (Int) -> Unit,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilledTonalIconButton(
                onClick = { if (value > range.first) onChange(value - 1) },
                enabled = value > range.first,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(Icons.Default.Remove, contentDescription = "Decrease", modifier = Modifier.size(16.dp))
            }
            Text(
                "$value$unit",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            FilledTonalIconButton(
                onClick = { if (value < range.last) onChange(value + 1) },
                enabled = value < range.last,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = "Increase", modifier = Modifier.size(16.dp))
            }
        }
    }
}
