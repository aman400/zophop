package dev.zophop.desktop.appointments

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.plugin.appointments.AppointmentRecord
import dev.zophop.plugin.appointments.AppointmentRecurrenceRule
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val DESKTOP_DURATION_OPTIONS =
    listOf(
        15 to "15m",
        30 to "30m",
        60 to "1h",
        120 to "2h",
        0 to "No end",
    )

private val DESKTOP_REMINDER_OPTIONS =
    listOf(
        0 to "At time",
        5 to "5m",
        15 to "15m",
        30 to "30m",
        60 to "1h",
        1440 to "1d",
    )

private val DESKTOP_QUICK_TIMES =
    listOf(
        LocalTime.of(9, 0) to "9:00 AM",
        LocalTime.of(12, 0) to "12:00 PM",
        LocalTime.of(14, 0) to "2:00 PM",
        LocalTime.of(17, 0) to "5:00 PM",
        LocalTime.of(19, 0) to "7:00 PM",
    )

@Composable
internal fun DesktopEventEditorDialog(
    title: String,
    initialRecord: AppointmentRecord?,
    onSave: (
        title: String,
        startAtMs: Long,
        endAtMs: Long,
        reminderMinutes: Int,
        recurrenceRule: String,
        location: String,
        notes: String,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            modifier = Modifier.widthIn(min = 660.dp, max = 760.dp).padding(16.dp),
        ) {
            DesktopEventEditorContent(
                title = title,
                initialRecord = initialRecord,
                confirmLabel = if (initialRecord == null) "Create Event" else "Save Changes",
                onSave = onSave,
                onDismiss = onDismiss,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DesktopEventEditorContent(
    title: String,
    initialRecord: AppointmentRecord?,
    confirmLabel: String,
    showHeader: Boolean = true,
    onSave: (
        title: String,
        startAtMs: Long,
        endAtMs: Long,
        reminderMinutes: Int,
        recurrenceRule: String,
        location: String,
        notes: String,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    val zone = remember { ZoneId.systemDefault() }
    val initialDateTime =
        remember(initialRecord) {
            val baseMs =
                initialRecord?.startAtMs ?: run {
                    val nextHour = LocalDateTime.now(zone).plusHours(1).withMinute(0).withSecond(0).withNano(0)
                    nextHour.atZone(zone).toInstant().toEpochMilli()
                }
            Instant.ofEpochMilli(baseMs).atZone(zone).toLocalDateTime()
        }
    val initialDurationMinutes =
        remember(initialRecord) {
            val start = initialRecord?.startAtMs ?: 0L
            val end = initialRecord?.endAtMs ?: 0L
            if (end > start) ((end - start) / 60_000L).toInt() else 30
        }

    var eventTitle by remember(initialRecord) { mutableStateOf(initialRecord?.title.orEmpty()) }
    var selectedDate by remember(initialRecord) { mutableStateOf(initialDateTime.toLocalDate()) }
    var displayedMonth by remember(initialRecord) { mutableStateOf(YearMonth.from(initialDateTime.toLocalDate())) }
    var selectedTime by remember(initialRecord) { mutableStateOf(initialDateTime.toLocalTime().withSecond(0).withNano(0)) }
    var durationMinutes by remember(initialRecord) { mutableIntStateOf(initialDurationMinutes) }
    var reminderOffsetMinutes by remember(initialRecord) {
        mutableIntStateOf(initialRecord?.reminderOffsetMinutes ?: 15)
    }
    var recurrence by remember(initialRecord) {
        mutableStateOf(initialRecord?.recurrenceRule ?: AppointmentRecurrenceRule.NONE)
    }
    var location by remember(initialRecord) { mutableStateOf(initialRecord?.location.orEmpty()) }
    var notes by remember(initialRecord) { mutableStateOf(initialRecord?.notes.orEmpty()) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val dateFormatter = remember { DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.getDefault()) }
    val timeFormatter = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
    val startDateTime = LocalDateTime.of(selectedDate, selectedTime)
    val startAtMs = startDateTime.atZone(zone).toInstant().toEpochMilli()
    val endAtMs = if (durationMinutes > 0) startAtMs + durationMinutes * 60_000L else 0L

    val submit: () -> Unit = {
        val trimmedTitle = eventTitle.trim()
        if (trimmedTitle.isBlank()) {
            validationError = "Please enter an event title"
        } else {
            onSave(
                trimmedTitle,
                startAtMs,
                endAtMs,
                reminderOffsetMinutes,
                recurrence,
                location.trim(),
                notes.trim(),
            )
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        if (showHeader) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Event,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val rangeText =
                        if (durationMinutes > 0) {
                            val endTime = selectedTime.plusMinutes(durationMinutes.toLong())
                            "${selectedDate.format(dateFormatter)} · ${selectedTime.format(timeFormatter)} – ${endTime.format(timeFormatter)}"
                        } else {
                            "${selectedDate.format(dateFormatter)} · ${selectedTime.format(timeFormatter)}"
                        }
                    Text(
                        text = rangeText,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }

        // Body
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 540.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // Left: Calendar & Time Picker
            Column(
                modifier = Modifier.weight(1.05f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DesktopCalendarCard(
                    selectedDate = selectedDate,
                    displayedMonth = displayedMonth,
                    onMonthChange = { displayedMonth = it },
                    onDateSelect = { date ->
                        selectedDate = date
                        displayedMonth = YearMonth.from(date)
                    },
                )

                DesktopTimePickerCard(
                    selectedTime = selectedTime,
                    durationMinutes = durationMinutes,
                    onTimeChange = { selectedTime = it },
                    onDurationChange = { durationMinutes = it },
                )
            }

            // Right: Title, Alerts, Repeat, Details
            Column(
                modifier = Modifier.weight(0.95f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = eventTitle,
                    onValueChange = {
                        eventTitle = it
                        validationError = null
                    },
                    label = { Text("Event title") },
                    placeholder = { Text("e.g. Dentist checkup, Team sync") },
                    singleLine = true,
                    isError = validationError != null,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (validationError != null) {
                    Text(
                        text = validationError.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.NotificationsActive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Remind me before",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            DESKTOP_REMINDER_OPTIONS.forEach { (mins, label) ->
                                FilterChip(
                                    selected = reminderOffsetMinutes == mins,
                                    onClick = { reminderOffsetMinutes = mins },
                                    label = { Text(label) },
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Repeat,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Repeat",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(
                                AppointmentRecurrenceRule.NONE to "Once",
                                AppointmentRecurrenceRule.DAILY to "Daily",
                                AppointmentRecurrenceRule.WEEKLY to "Weekly",
                                AppointmentRecurrenceRule.MONTHLY to "Monthly",
                            ).forEach { (rule, label) ->
                                FilterChip(
                                    selected = recurrence.equals(rule, ignoreCase = true),
                                    onClick = { recurrence = rule },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text("Location or link (optional)") },
                    leadingIcon = {
                        Icon(Icons.Default.LocationOn, contentDescription = null)
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes or agenda (optional)") },
                    leadingIcon = {
                        Icon(Icons.AutoMirrored.Filled.Notes, contentDescription = null)
                    },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

        // Footer
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = onDismiss) {
                Text("Cancel")
            }
            Spacer(Modifier.width(10.dp))
            Button(
                onClick = submit,
                enabled = eventTitle.isNotBlank(),
            ) {
                Text(confirmLabel)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopCalendarCard(
    selectedDate: LocalDate,
    displayedMonth: YearMonth,
    onMonthChange: (YearMonth) -> Unit,
    onDateSelect: (LocalDate) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val today = remember { LocalDate.now() }
    val monthTitle =
        remember(displayedMonth) {
            val monthName = displayedMonth.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
            "$monthName ${displayedMonth.year}"
        }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainerLow,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Quick date shortcuts
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.CalendarMonth,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Date",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.weight(1f))
                listOf(
                    today to "Today",
                    today.plusDays(1) to "Tomorrow",
                    today.plusWeeks(1) to "+1 wk",
                ).forEach { (date, label) ->
                    val isSelected = selectedDate == date
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isSelected) cs.primaryContainer else cs.surfaceContainerHighest.copy(alpha = 0.7f),
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onDateSelect(date) },
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            // Month navigation
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = { onMonthChange(displayedMonth.minusMonths(1)) },
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = "Previous month", modifier = Modifier.size(18.dp))
                }
                TextButton(
                    onClick = { onMonthChange(YearMonth.from(today)) },
                ) {
                    Text(
                        text = monthTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = cs.onSurface,
                    )
                }
                IconButton(
                    onClick = { onMonthChange(displayedMonth.plusMonths(1)) },
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(Icons.Default.ChevronRight, contentDescription = "Next month", modifier = Modifier.size(18.dp))
                }
            }

            // Weekday labels (Sun - Sat)
            Row(modifier = Modifier.fillMaxWidth()) {
                listOf("Su", "Mo", "Tu", "We", "Th", "Fr", "Sa").forEach { dayLabel ->
                    Text(
                        text = dayLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Month day grid
            val firstOfMonth = displayedMonth.atDay(1)
            val startOffset = firstOfMonth.dayOfWeek.value % 7 // Sunday = 0 .. Saturday = 6
            val daysInMonth = displayedMonth.lengthOfMonth()
            val totalCells = ((startOffset + daysInMonth + 6) / 7) * 7
            val rows = totalCells / 7

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                for (rowIdx in 0 until rows) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        for (colIdx in 0 until 7) {
                            val cellIndex = rowIdx * 7 + colIdx
                            val dayNum = cellIndex - startOffset + 1
                            if (dayNum in 1..daysInMonth) {
                                val cellDate = displayedMonth.atDay(dayNum)
                                val isSelected = cellDate == selectedDate
                                val isToday = cellDate == today
                                val isPast = cellDate.isBefore(today)
                                Box(
                                    modifier = Modifier.weight(1f).padding(vertical = 1.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier =
                                            Modifier
                                                .size(30.dp)
                                                .clip(CircleShape)
                                                .then(
                                                    when {
                                                        isSelected -> Modifier.background(cs.primary, CircleShape)
                                                        isToday -> Modifier.border(1.dp, cs.primary, CircleShape)
                                                        else -> Modifier
                                                    },
                                                )
                                                .clickable { onDateSelect(cellDate) },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = dayNum.toString(),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight =
                                                if (isSelected || isToday) FontWeight.SemiBold else FontWeight.Normal,
                                            color =
                                                when {
                                                    isSelected -> cs.onPrimary
                                                    isToday -> cs.primary
                                                    isPast -> cs.onSurfaceVariant.copy(alpha = 0.55f)
                                                    else -> cs.onSurface
                                                },
                                        )
                                    }
                                }
                            } else {
                                Spacer(modifier = Modifier.weight(1f).padding(vertical = 1.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopTimePickerCard(
    selectedTime: LocalTime,
    durationMinutes: Int,
    onTimeChange: (LocalTime) -> Unit,
    onDurationChange: (Int) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val isPm = selectedTime.hour >= 12
    val hour12 =
        when (val h = selectedTime.hour % 12) {
            0 -> 12
            else -> h
        }
    val minute = selectedTime.minute

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainerLow,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.AccessTime,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Time & Duration",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                )
            }

            // Hour : Minute + AM/PM stepper controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TimeStepperBox(
                    label = "Hour",
                    valueText = hour12.toString().padStart(2, '0'),
                    onDecrement = { onTimeChange(selectedTime.minusHours(1)) },
                    onIncrement = { onTimeChange(selectedTime.plusHours(1)) },
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = ":",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = cs.onSurfaceVariant,
                )
                TimeStepperBox(
                    label = "Min",
                    valueText = minute.toString().padStart(2, '0'),
                    onDecrement = { onTimeChange(selectedTime.minusMinutes(5)) },
                    onIncrement = { onTimeChange(selectedTime.plusMinutes(5)) },
                    modifier = Modifier.weight(1f),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(false to "AM", true to "PM").forEach { (pmFlag, label) ->
                        val active = isPm == pmFlag
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) cs.primary else cs.surfaceContainerHighest,
                            modifier =
                                Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        if (pmFlag != isPm) {
                                            val newHour = if (pmFlag) selectedTime.hour + 12 else selectedTime.hour - 12
                                            onTimeChange(selectedTime.withHour(newHour.coerceIn(0, 23)))
                                        }
                                    },
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (active) cs.onPrimary else cs.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }

            // Quick time presets
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DESKTOP_QUICK_TIMES.forEach { (presetTime, label) ->
                    FilterChip(
                        selected = selectedTime == presetTime,
                        onClick = { onTimeChange(presetTime) },
                        label = { Text(label) },
                    )
                }
            }

            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))

            Text(
                text = "Duration",
                style = MaterialTheme.typography.labelMedium,
                color = cs.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                DESKTOP_DURATION_OPTIONS.forEach { (mins, label) ->
                    FilterChip(
                        selected = durationMinutes == mins,
                        onClick = { onDurationChange(mins) },
                        label = { Text(label) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TimeStepperBox(
    label: String,
    valueText: String,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                IconButton(onClick = onDecrement, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Default.Remove, contentDescription = "Decrease $label", modifier = Modifier.size(14.dp))
                }
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                IconButton(onClick = onIncrement, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Default.Add, contentDescription = "Increase $label", modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}
