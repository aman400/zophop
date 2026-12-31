@file:Suppress("MatchingDeclarationName")

package dev.zophop.ui.appointments

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.zophop.plugin.appointments.AppointmentRecord
import dev.zophop.plugin.appointments.AppointmentRecurrenceRule
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class AppointmentDraft(
    val title: String,
    val startAtMs: Long,
    val endAtMs: Long,
    val location: String,
    val notes: String,
    val reminderOffsetMinutes: Int,
    val recurrenceRule: String,
    val recurrenceEndAtMs: Long,
)

private val REMINDER_OPTIONS =
    listOf(
        0 to "At time",
        10 to "10m",
        15 to "15m",
        30 to "30m",
        60 to "1h",
        1440 to "1d",
        -1 to "None",
    )

private val DURATION_OPTIONS =
    listOf(
        0 to "No end",
        30 to "30m",
        60 to "1h",
        90 to "1.5h",
        120 to "2h",
    )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppointmentEditorSheet(
    title: String,
    initialRecord: AppointmentRecord? = null,
    confirmLabel: String = "Save",
    onSave: (AppointmentDraft) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState =
        rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden },
        )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetGesturesEnabled = false,
        dragHandle = null,
        sheetMaxWidth = Dp.Unspecified,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        AppointmentEditorForm(
            heading = title,
            initialRecord = initialRecord,
            confirmLabel = confirmLabel,
            onSave = onSave,
            onDismiss = onDismiss,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.95f)
                    .navigationBarsPadding()
                    .imePadding(),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppointmentEditorForm(
    heading: String,
    initialRecord: AppointmentRecord? = null,
    confirmLabel: String = "Save",
    onSave: (AppointmentDraft) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val defaultStart =
        remember(initialRecord) {
            initialRecord?.startAtMs ?: (System.currentTimeMillis() + 3_600_000L)
        }
    val defaultDurationMinutes =
        remember(initialRecord) {
            val start = initialRecord?.startAtMs ?: 0L
            val end = initialRecord?.endAtMs ?: 0L
            if (end > start) ((end - start) / 60_000L).toInt() else 30
        }

    var apptTitle by remember(initialRecord) { mutableStateOf(initialRecord?.title.orEmpty()) }
    var location by remember(initialRecord) { mutableStateOf(initialRecord?.location.orEmpty()) }
    var notes by remember(initialRecord) { mutableStateOf(initialRecord?.notes.orEmpty()) }
    var startAtMs by remember(initialRecord) { mutableLongStateOf(defaultStart) }
    var durationMinutes by remember(initialRecord) { mutableIntStateOf(defaultDurationMinutes) }
    var reminderOffsetMinutes by remember(initialRecord) {
        mutableIntStateOf(initialRecord?.reminderOffsetMinutes ?: 15)
    }
    var recurrenceRule by remember(initialRecord) {
        mutableStateOf(initialRecord?.recurrenceRule ?: AppointmentRecurrenceRule.NONE)
    }
    val isReschedule = initialRecord != null
    val canSave = apptTitle.isNotBlank()

    val submitDraft: () -> Unit = {
        val trimmedTitle = apptTitle.trim()
        if (trimmedTitle.isNotBlank()) {
            val endMs = if (durationMinutes > 0) startAtMs + durationMinutes * 60_000L else 0L
            onSave(
                AppointmentDraft(
                    title = trimmedTitle,
                    startAtMs = startAtMs,
                    endAtMs = endMs,
                    location = location.trim(),
                    notes = notes.trim(),
                    reminderOffsetMinutes = reminderOffsetMinutes,
                    recurrenceRule = recurrenceRule,
                    recurrenceEndAtMs = initialRecord?.recurrenceEndAtMs ?: 0L,
                ),
            )
        }
    }

    val dateFormatter = remember { SimpleDateFormat("EEE, MMM d, yyyy", Locale.getDefault()) }
    val timeFormatter = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }

    Column(modifier = modifier.fillMaxWidth()) {
        // Header bar
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close",
                )
            }
            Text(
                text = heading,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = submitDraft,
                enabled = canSave,
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.padding(end = 4.dp),
            ) {
                Text(confirmLabel)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        // Scrollable modern grouped content
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Title field
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedTextField(
                    value = apptTitle,
                    onValueChange = { apptTitle = it },
                    placeholder = { Text("Add title") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Event,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    },
                    textStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    singleLine = true,
                    enabled = !isReschedule,
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                            disabledBorderColor = Color.Transparent,
                        ),
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                )
            }

            // Date, Time & Duration card
            SectionCard(title = "Date & Time") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PickerTile(
                        icon = Icons.Default.CalendarToday,
                        label = "Date",
                        value = dateFormatter.format(Date(startAtMs)),
                        onClick = {
                            val cal = Calendar.getInstance().apply { timeInMillis = startAtMs }
                            DatePickerDialog(
                                context,
                                { _, year, month, day ->
                                    cal.set(Calendar.YEAR, year)
                                    cal.set(Calendar.MONTH, month)
                                    cal.set(Calendar.DAY_OF_MONTH, day)
                                    startAtMs = cal.timeInMillis
                                },
                                cal.get(Calendar.YEAR),
                                cal.get(Calendar.MONTH),
                                cal.get(Calendar.DAY_OF_MONTH),
                            ).show()
                        },
                        modifier = Modifier.weight(1.3f),
                    )
                    PickerTile(
                        icon = Icons.Default.Schedule,
                        label = "Time",
                        value = timeFormatter.format(Date(startAtMs)),
                        onClick = {
                            val cal = Calendar.getInstance().apply { timeInMillis = startAtMs }
                            TimePickerDialog(
                                context,
                                { _, hour, minute ->
                                    cal.set(Calendar.HOUR_OF_DAY, hour)
                                    cal.set(Calendar.MINUTE, minute)
                                    cal.set(Calendar.SECOND, 0)
                                    cal.set(Calendar.MILLISECOND, 0)
                                    startAtMs = cal.timeInMillis
                                },
                                cal.get(Calendar.HOUR_OF_DAY),
                                cal.get(Calendar.MINUTE),
                                false,
                            ).show()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    modifier = Modifier.padding(vertical = 4.dp),
                )
                Text(
                    text = "Duration",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    DURATION_OPTIONS.forEach { (mins, label) ->
                        ModernChip(
                            label = label,
                            selected = durationMinutes == mins,
                            onClick = { durationMinutes = mins },
                        )
                    }
                }
            }

            // Reminder & Repeat card
            SectionCard(title = "Alerts & Schedule") {
                IconSectionLabel(
                    icon = Icons.Default.NotificationsActive,
                    text = "Remind me before",
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    REMINDER_OPTIONS.forEach { (offset, label) ->
                        ModernChip(
                            label = label,
                            selected = reminderOffsetMinutes == offset,
                            onClick = { reminderOffsetMinutes = offset },
                        )
                    }
                }
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                    modifier = Modifier.padding(vertical = 4.dp),
                )
                IconSectionLabel(
                    icon = Icons.Default.Repeat,
                    text = "Repeat",
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AppointmentRecurrenceRule.ALL.forEach { rule ->
                        val label =
                            if (rule == AppointmentRecurrenceRule.NONE) {
                                "Once"
                            } else {
                                rule.lowercase(Locale.getDefault()).replaceFirstChar { it.uppercase() }
                            }
                        ModernChip(
                            label = label,
                            selected = recurrenceRule.equals(rule, ignoreCase = true),
                            onClick = { recurrenceRule = rule },
                        )
                    }
                }
            }

            // Location & Notes card
            SectionCard(title = "Details") {
                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    placeholder = { Text("Add location or link") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    singleLine = true,
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                        ),
                    modifier = Modifier.fillMaxWidth(),
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    placeholder = { Text("Add notes or agenda") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Notes,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    minLines = 2,
                    maxLines = 5,
                    colors =
                        OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                        ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = 6.dp),
        )
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun PickerTile(
    icon: ImageVector,
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier =
            modifier
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            Column {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun IconSectionLabel(
    icon: ImageVector,
    text: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ModernChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
        shape = RoundedCornerShape(12.dp),
        colors =
            FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ),
    )
}
