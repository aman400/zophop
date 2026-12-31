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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.zophop.plugin.periods.BbtUnit
import dev.zophop.plugin.periods.CycleTrackingMode
import dev.zophop.plugin.periods.PartnerShareConfig
import dev.zophop.plugin.periods.PartnerShareScope
import dev.zophop.plugin.periods.PeriodSettings

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "Cycle Tracker Settings",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }

            Text("Tracking Mode", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CycleTrackingMode.ALL.forEach { mode ->
                    FilterChip(
                        selected = settings.trackingMode == mode,
                        onClick = { onUpdateSettings(settings.copy(trackingMode = mode)) },
                        label = { Text(CycleTrackingMode.displayLabel(mode)) },
                    )
                }
            }

            HorizontalDivider()
            StepperRow(
                label = "Cycle length (days)",
                value = settings.averageCycleLengthDays,
                range = 21..45,
                onChange = { onUpdateSettings(settings.copy(averageCycleLengthDays = it)) },
            )
            StepperRow(
                label = "Period length (days)",
                value = settings.averagePeriodLengthDays,
                range = 2..10,
                onChange = { onUpdateSettings(settings.copy(averagePeriodLengthDays = it)) },
            )
            StepperRow(
                label = "Luteal phase (days)",
                value = settings.lutealPhaseLengthDays,
                range = 10..17,
                onChange = { onUpdateSettings(settings.copy(lutealPhaseLengthDays = it)) },
            )
            SwitchRow(
                title = "Auto-learn from history",
                checked = settings.autoLearnFromHistory,
                onCheckedChange = { onUpdateSettings(settings.copy(autoLearnFromHistory = it)) },
            )

            HorizontalDivider()
            Text("Display", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            SwitchRow(
                title = "Show fertile window & ovulation",
                checked = settings.fertileWindowVisible,
                onCheckedChange = { onUpdateSettings(settings.copy(fertileWindowVisible = it)) },
            )
            SwitchRow(
                title = "Show cycle day numbers on calendar",
                checked = settings.showCycleDayOnCalendar,
                onCheckedChange = { onUpdateSettings(settings.copy(showCycleDayOnCalendar = it)) },
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("BBT Unit", style = MaterialTheme.typography.bodyMedium)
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

            HorizontalDivider()
            Text("Reminders", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            SwitchRow(
                title = "Period reminders",
                checked = settings.remindersEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(remindersEnabled = it)) },
            )
            if (settings.remindersEnabled) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 2, 3, 5).forEach { days ->
                        FilterChip(
                            selected = settings.remindDaysBefore == days,
                            onClick = { onUpdateSettings(settings.copy(remindDaysBefore = days)) },
                            label = { Text("${days}d before") },
                        )
                    }
                }
                SwitchRow(
                    title = "Late check-in reminder",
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
                title = "Daily morning log reminder",
                checked = settings.dailyLogReminderEnabled,
                onCheckedChange = { onUpdateSettings(settings.copy(dailyLogReminderEnabled = it)) },
            )
            SwitchRow(
                title = "Discreet notification wording",
                subtitle = "Shows generic check-in text on lock screen",
                checked = settings.discreetNotifications,
                onCheckedChange = { onUpdateSettings(settings.copy(discreetNotifications = it)) },
            )

            HorizontalDivider()
            Text("Privacy & Security", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            SwitchRow(
                title = "Biometric app lock",
                subtitle = "Require fingerprint, face, or PIN to open",
                checked = settings.biometricLockEnabled,
                onCheckedChange = onToggleBiometricLock,
            )

            if (partnerShares.isNotEmpty()) {
                HorizontalDivider()
                Text("Active Partner Sharing", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                partnerShares.forEach { share ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(share.displayName.ifBlank { share.peerId }, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                PartnerShareScope.displayLabel(share.shareScope),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { onRevokePartner(share.peerId) }) {
                            Text("Revoke")
                        }
                    }
                }
            }

            HorizontalDivider()
            Text("Data & App", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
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
            Button(
                onClick = { showClearConfirm = true },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Clear All Data")
            }
            Spacer(modifier = Modifier.height(16.dp))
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
    range: IntRange,
    onChange: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton(
                onClick = { if (value > range.first) onChange(value - 1) },
                enabled = value > range.first,
            ) {
                Text("−")
            }
            Text("$value", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 8.dp))
            OutlinedButton(
                onClick = { if (value < range.last) onChange(value + 1) },
                enabled = value < range.last,
            ) {
                Text("+")
            }
        }
    }
}
