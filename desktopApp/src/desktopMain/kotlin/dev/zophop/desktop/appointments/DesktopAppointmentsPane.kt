package dev.zophop.desktop.appointments

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val isUpcoming = record.status == AppointmentStatus.UPCOMING
    val hasRecurrence =
        record.recurrenceRule.isNotBlank() &&
            !record.recurrenceRule.equals(AppointmentRecurrenceRule.NONE, ignoreCase = true)

    val timeRange =
        remember(record.startAtMs, record.endAtMs) {
            val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault())
            val startStr = timeFmt.format(Date(record.startAtMs))
            if (record.endAtMs > record.startAtMs) "$startStr – ${timeFmt.format(Date(record.endAtMs))}" else startStr
        }
    val monthStr =
        remember(record.startAtMs) {
            SimpleDateFormat("MMM", Locale.getDefault()).format(Date(record.startAtMs)).uppercase(Locale.getDefault())
        }
    val dayStr =
        remember(record.startAtMs) {
            SimpleDateFormat("d", Locale.getDefault()).format(Date(record.startAtMs))
        }
    val weekdayStr =
        remember(record.startAtMs) {
            SimpleDateFormat("EEEE", Locale.getDefault()).format(Date(record.startAtMs))
        }

    val statusColor =
        when (record.status) {
            AppointmentStatus.COMPLETED -> Color(0xFF16A34A)
            AppointmentStatus.CANCELLED -> cs.error
            else -> cs.primary
        }
    val rsvpColor =
        when (record.rsvpStatus) {
            AppointmentRsvpStatus.ACCEPTED -> Color(0xFF16A34A)
            AppointmentRsvpStatus.TENTATIVE -> Color(0xFFD97706)
            AppointmentRsvpStatus.DECLINED -> cs.error
            else -> cs.onSurfaceVariant
        }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainerLowest,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, cs.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Calendar Badge + Title + Time + Recurrence (matching Android EventCalendarHeader)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier =
                        Modifier
                            .width(52.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(cs.surfaceContainerHigh),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .background(statusColor)
                                .padding(vertical = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = monthStr,
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.6.sp,
                        )
                    }
                    Text(
                        text = dayStr,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = cs.onSurface,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = record.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = cs.onSurface,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = "$weekdayStr · $timeRange",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (hasRecurrence) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Repeat,
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text =
                                    record.recurrenceRule
                                        .lowercase(Locale.getDefault())
                                        .replaceFirstChar { it.uppercase() },
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.primary,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }

            // Location & Notes
            if (record.location.isNotBlank() || record.notes.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (record.location.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = null,
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = record.location,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (record.notes.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Notes,
                                contentDescription = null,
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp).size(14.dp),
                            )
                            Text(
                                text = record.notes,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Status & RSVP Pills
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DesktopEventPill(
                    label =
                        record.status
                            .lowercase(Locale.getDefault())
                            .replaceFirstChar { it.uppercase() },
                    tint = statusColor,
                )
                if (isUpcoming && record.isShared) {
                    DesktopEventPill(
                        label =
                            record.rsvpStatus
                                .lowercase(Locale.getDefault())
                                .replaceFirstChar { it.uppercase() },
                        tint = rsvpColor,
                    )
                }
            }

            // RSVP Selector + Actions
            val showRsvpSelector = isUpcoming && record.isShared && canShare && !record.isCreator
            if (showRsvpSelector || canManage) {
                HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.45f))
                if (showRsvpSelector) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(
                            Triple(AppointmentRsvpStatus.ACCEPTED, "Accept", Color(0xFF16A34A)),
                            Triple(AppointmentRsvpStatus.TENTATIVE, "Maybe", Color(0xFFD97706)),
                            Triple(AppointmentRsvpStatus.DECLINED, "Decline", cs.error),
                        ).forEach { (rsvp, label, tint) ->
                            val selected = record.rsvpStatus == rsvp
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color =
                                    if (selected) {
                                        tint.copy(alpha = 0.16f)
                                    } else {
                                        cs.surfaceContainerHigh
                                    },
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onRsvp(rsvp) },
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) tint else cs.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 7.dp),
                                )
                            }
                        }
                    }
                }
                if (canManage) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement =
                            if (isUpcoming) Arrangement.SpaceBetween else Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isUpcoming) {
                            DesktopEventActionButton(
                                icon = Icons.Default.Schedule,
                                label = "Reschedule",
                                tint = cs.primary,
                                onClick = onEdit,
                            )
                            DesktopEventActionButton(
                                icon = Icons.Default.Check,
                                label = "Done",
                                tint = Color(0xFF16A34A),
                                onClick = onComplete,
                            )
                            DesktopEventActionButton(
                                icon = Icons.Default.Close,
                                label = "Cancel",
                                tint = cs.error,
                                onClick = onCancel,
                            )
                        } else {
                            DesktopEventActionButton(
                                icon = Icons.Default.Delete,
                                label = "Delete",
                                tint = cs.error,
                                onClick = onDelete,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopEventPill(
    label: String,
    tint: Color,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = tint.copy(alpha = 0.14f),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = tint,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun DesktopEventActionButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier =
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = tint,
        )
    }
}
