package dev.zophop.desktop.appointments

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.desktop.DesktopAppContainer
import dev.zophop.plugin.appointments.AppointmentRecord
import dev.zophop.plugin.appointments.AppointmentRecurrenceRule
import dev.zophop.plugin.appointments.AppointmentRsvpStatus
import dev.zophop.plugin.appointments.AppointmentStatus
import dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
fun DesktopAppointmentsPane(
    container: DesktopAppContainer,
    onBack: (() -> Unit)? = null,
) {
    val repo = container.appointmentsRepository
    val scope = rememberCoroutineScope()
    val records by repo.records.collectAsState()
    val companionState by container.companionClient.state.collectAsState()

    val canView = companionState.hasCapability(AppointmentsMiniAppPlugin.CAP_EVENTS_VIEW)
    val canManage = companionState.hasCapability(AppointmentsMiniAppPlugin.CAP_EVENTS_MANAGE)
    val canShare = companionState.hasCapability(AppointmentsMiniAppPlugin.CAP_EVENTS_SHARE)

    var isHydrated by remember(repo) { mutableStateOf(false) }
    LaunchedEffect(repo) {
        repo.hydrateIfNeeded()
        isHydrated = true
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var scopeFilter by remember { mutableStateOf("ALL") }
    var showCreateDialog by remember { mutableStateOf(false) }
    var editingRecord by remember { mutableStateOf<AppointmentRecord?>(null) }
    var deletingRecord by remember { mutableStateOf<AppointmentRecord?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Header
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Apps")
                    }
                }
                Icon(
                    imageVector = Icons.Default.Event,
                    contentDescription = null,
                    tint = Color(0xFF4F46E5),
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Events",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Schedule personal or shared reminders with recurrence and RSVP sync",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (canView && canManage) {
                    Button(
                        onClick = { showCreateDialog = true },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("New Event")
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        if (!canView) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(40.dp),
                    )
                    Text(
                        text = "Events access is restricted",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Grant the \"View Events\" permission on your phone to view events on desktop.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            return
        }

        if (!isHydrated) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return
        }

        val targetStatus =
            when (selectedTab) {
                1 -> AppointmentStatus.COMPLETED
                2 -> AppointmentStatus.CANCELLED
                else -> AppointmentStatus.UPCOMING
            }

        val filtered =
            remember(records, targetStatus, scopeFilter) {
                records
                    .filter { rec ->
                        rec.status == targetStatus &&
                            when (scopeFilter) {
                                "PERSONAL" -> !rec.isShared
                                "SHARED" -> rec.isShared
                                else -> true
                            }
                    }.sortedBy { it.startAtMs }
            }

        TabRow(selectedTabIndex = selectedTab) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Upcoming") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Completed") })
            Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Cancelled") })
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf("ALL" to "All", "PERSONAL" to "Personal", "SHARED" to "Shared").forEach { (key, label) ->
                FilterChip(
                    selected = scopeFilter == key,
                    onClick = { scopeFilter = key },
                    label = { Text(label) },
                )
            }
            Spacer(Modifier.weight(1f))
            if (!canManage) {
                Text(
                    text = "Read-only (editing disabled by phone)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Event,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.size(36.dp),
                    )
                    Text(
                        text = "No ${targetStatus.lowercase(Locale.getDefault())} events",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(filtered, key = { it.id }) { record ->
                    DesktopEventCard(
                        record = record,
                        canManage = canManage,
                        canShare = canShare,
                        onEdit = { editingRecord = record },
                        onComplete = {
                            scope.launch { repo.completeOccurrence(record.id, syncToPeer = canShare) }
                        },
                        onCancel = {
                            scope.launch { repo.cancel(record.id, cancelSeries = true, syncToPeer = canShare) }
                        },
                        onDelete = { deletingRecord = record },
                        onRsvp = { nextRsvp ->
                            scope.launch { repo.updateRsvp(record.id, nextRsvp, syncToPeer = canShare) }
                        },
                    )
                }
            }
        }
    }

    if (showCreateDialog && canManage) {
        DesktopEventEditorDialog(
            title = "New Event",
            initialRecord = null,
            onSave = { title, startMs, endMs, reminderMin, recurrence, location, notes ->
                showCreateDialog = false
                scope.launch {
                    repo.createOrUpdate(
                        AppointmentRecord(
                            id = UUID.randomUUID().toString(),
                            title = title,
                            startAtMs = startMs,
                            endAtMs = endMs,
                            reminderOffsetMinutes = reminderMin,
                            recurrenceRule = recurrence,
                            location = location,
                            notes = notes,
                            status = AppointmentStatus.UPCOMING,
                            rsvpStatus = AppointmentRsvpStatus.ACCEPTED,
                            isCreator = true,
                        ),
                    )
                }
            },
            onDismiss = { showCreateDialog = false },
        )
    }

    editingRecord?.let { target ->
        if (canManage) {
            DesktopEventEditorDialog(
                title = "Edit / Reschedule Event",
                initialRecord = target,
                onSave = { title, startMs, endMs, reminderMin, recurrence, location, notes ->
                    editingRecord = null
                    scope.launch {
                        if (title != target.title) {
                            repo.createOrUpdate(
                                target.copy(
                                    title = title,
                                    startAtMs = startMs,
                                    endAtMs = endMs,
                                    reminderOffsetMinutes = reminderMin,
                                    recurrenceRule = recurrence,
                                    location = location,
                                    notes = notes,
                                    updatedAtMs = System.currentTimeMillis(),
                                ),
                                syncToPeer = canShare && target.isShared,
                            )
                        } else {
                            repo.reschedule(
                                id = target.id,
                                startAtMs = startMs,
                                endAtMs = endMs,
                                reminderOffsetMinutes = reminderMin,
                                recurrenceRule = recurrence,
                                recurrenceEndAtMs = target.recurrenceEndAtMs,
                                location = location,
                                notes = notes,
                                syncToPeer = canShare,
                            )
                        }
                    }
                },
                onDismiss = { editingRecord = null },
            )
        }
    }

    deletingRecord?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingRecord = null },
            title = { Text("Delete Event") },
            text = { Text("Permanently remove \"${target.title}\"?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        deletingRecord = null
                        scope.launch { repo.delete(target.id) }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingRecord = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun DesktopEventCard(
    record: AppointmentRecord,
    canManage: Boolean,
    canShare: Boolean,
    onEdit: () -> Unit,
    onComplete: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onRsvp: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val fmt = remember { SimpleDateFormat("EEE, MMM d, yyyy · h:mm a", Locale.getDefault()) }
    val isUpcoming = record.status == AppointmentStatus.UPCOMING
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainerLow,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = record.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (record.isShared) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = cs.secondaryContainer,
                    ) {
                        Text(
                            text = "Shared",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(14.dp), tint = cs.onSurfaceVariant)
                Text(
                    text = fmt.format(Date(record.startAtMs)),
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }

            if (record.recurrenceRule != AppointmentRecurrenceRule.NONE && record.recurrenceRule.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Default.Repeat, contentDescription = null, modifier = Modifier.size(14.dp), tint = cs.onSurfaceVariant)
                    Text(
                        text = "Repeats ${record.recurrenceRule.lowercase(Locale.getDefault())}",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            if (record.location.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(14.dp), tint = cs.onSurfaceVariant)
                    Text(
                        text = record.location,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            if (record.notes.isNotBlank()) {
                Text(
                    text = record.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (isUpcoming && record.isShared && canShare) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        AppointmentRsvpStatus.ACCEPTED to "Accept",
                        AppointmentRsvpStatus.TENTATIVE to "Maybe",
                        AppointmentRsvpStatus.DECLINED to "Decline",
                    ).forEach { (status, label) ->
                        FilterChip(
                            selected = record.rsvpStatus == status,
                            onClick = { onRsvp(status) },
                            label = { Text(label) },
                        )
                    }
                }
            }

            if (canManage) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isUpcoming) {
                        TextButton(onClick = onComplete) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Complete")
                        }
                        TextButton(onClick = onEdit) {
                            Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Edit")
                        }
                        TextButton(
                            onClick = onCancel,
                            colors = ButtonDefaults.textButtonColors(contentColor = cs.error),
                        ) {
                            Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Cancel")
                        }
                    } else {
                        TextButton(
                            onClick = onDelete,
                            colors = ButtonDefaults.textButtonColors(contentColor = cs.error),
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Delete")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopEventEditorDialog(
    title: String,
    initialRecord: AppointmentRecord?,
    onSave: (
        title: String,
        startMs: Long,
        endMs: Long,
        reminderMinutes: Int,
        recurrence: String,
        location: String,
        notes: String,
    ) -> Unit,
    onDismiss: () -> Unit,
) {
    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
    val defaultStartMs = initialRecord?.startAtMs ?: (System.currentTimeMillis() + 3600_000L)
    var eventTitle by remember { mutableStateOf(initialRecord?.title.orEmpty()) }
    var dateTimeText by remember { mutableStateOf(dateFormat.format(Date(defaultStartMs))) }
    var reminderMinutesText by remember { mutableStateOf((initialRecord?.reminderOffsetMinutes ?: 15).toString()) }
    var recurrence by remember { mutableStateOf(initialRecord?.recurrenceRule ?: AppointmentRecurrenceRule.NONE) }
    var location by remember { mutableStateOf(initialRecord?.location.orEmpty()) }
    var notes by remember { mutableStateOf(initialRecord?.notes.orEmpty()) }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = eventTitle,
                    onValueChange = { eventTitle = it; validationError = null },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = dateTimeText,
                    onValueChange = { dateTimeText = it; validationError = null },
                    label = { Text("Date & Time (yyyy-MM-dd HH:mm)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = reminderMinutesText,
                    onValueChange = { reminderMinutesText = it.filter(Char::isDigit) },
                    label = { Text("Remind minutes before") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        AppointmentRecurrenceRule.NONE to "Once",
                        AppointmentRecurrenceRule.DAILY to "Daily",
                        AppointmentRecurrenceRule.WEEKLY to "Weekly",
                        AppointmentRecurrenceRule.MONTHLY to "Monthly",
                    ).forEach { (rule, label) ->
                        FilterChip(
                            selected = recurrence == rule,
                            onClick = { recurrence = rule },
                            label = { Text(label) },
                        )
                    }
                }
                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it },
                    label = { Text("Location (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes (optional)") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (validationError != null) {
                    Text(
                        text = validationError.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmedTitle = eventTitle.trim()
                    val parsedStart = runCatching { dateFormat.parse(dateTimeText.trim())?.time }.getOrNull()
                    if (trimmedTitle.isBlank()) {
                        validationError = "Title is required"
                        return@Button
                    }
                    if (parsedStart == null) {
                        validationError = "Invalid date/time format (expected yyyy-MM-dd HH:mm)"
                        return@Button
                    }
                    val reminderMin = reminderMinutesText.toIntOrNull() ?: 15
                    onSave(
                        trimmedTitle,
                        parsedStart,
                        parsedStart + 3600_000L,
                        reminderMin,
                        recurrence,
                        location.trim(),
                        notes.trim(),
                    )
                },
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
