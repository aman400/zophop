@file:Suppress("MatchingDeclarationName")

package dev.zophop.ui.appointments

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.plugin.appointments.AppointmentRecord
import dev.zophop.plugin.appointments.AppointmentRsvpStatus
import dev.zophop.plugin.appointments.AppointmentStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class EventDetailsData(
    val title: String,
    val startAtMs: Long,
    val endAtMs: Long,
    val location: String,
    val notes: String,
    val reminderOffsetMinutes: Int,
    val recurrenceRule: String,
    val status: String,
    val rsvpStatus: String,
    val chatTitle: String = "",
    val isShared: Boolean = false,
    val isIncoming: Boolean = false,
    val canMutate: Boolean = false,
    val isRecurring: Boolean = false,
) {
    companion object {
        fun fromRecord(
            record: AppointmentRecord,
            isIncoming: Boolean = !record.isCreator,
        ): EventDetailsData =
            EventDetailsData(
                title = record.title,
                startAtMs = record.startAtMs,
                endAtMs = record.endAtMs,
                location = record.location,
                notes = record.notes,
                reminderOffsetMinutes = record.reminderOffsetMinutes,
                recurrenceRule = record.recurrenceRule,
                status = record.status,
                rsvpStatus = record.rsvpStatus,
                chatTitle = record.chatTitle,
                isShared = record.isShared,
                isIncoming = isIncoming,
                canMutate = true,
                isRecurring = record.isRecurring,
            )
    }
}

private val DETAIL_FULL_DATE_FMT =
    ThreadLocal.withInitial { SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.getDefault()) }
private val DETAIL_TIME_FMT =
    ThreadLocal.withInitial { SimpleDateFormat("h:mm a", Locale.getDefault()) }
private val DETAIL_MONTH_FMT =
    ThreadLocal.withInitial { SimpleDateFormat("MMM", Locale.getDefault()) }
private val DETAIL_DAY_FMT =
    ThreadLocal.withInitial { SimpleDateFormat("d", Locale.getDefault()) }

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("LongParameterList")
@Composable
fun EventDetailsSheet(
    event: EventDetailsData,
    onDismiss: () -> Unit,
    onSelectRsvp: ((String) -> Unit)? = null,
    onReschedule: (() -> Unit)? = null,
    onMarkDone: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    val sheetState =
        rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden },
        )
    var pendingConfirm by remember { mutableStateOf<EventConfirmAction?>(null) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetGesturesEnabled = false,
        dragHandle = null,
        sheetMaxWidth = Dp.Unspecified,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        val statusColor =
            when (event.status) {
                AppointmentStatus.COMPLETED -> Color(0xFF16A34A)
                AppointmentStatus.CANCELLED -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.primary
            }
        val rsvpColor =
            when (event.rsvpStatus) {
                AppointmentRsvpStatus.ACCEPTED -> Color(0xFF16A34A)
                AppointmentRsvpStatus.TENTATIVE -> Color(0xFFD97706)
                AppointmentRsvpStatus.DECLINED -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
        val monthStr =
            remember(event.startAtMs) {
                DETAIL_MONTH_FMT.get()!!.format(Date(event.startAtMs)).uppercase(Locale.getDefault())
            }
        val dayStr = remember(event.startAtMs) { DETAIL_DAY_FMT.get()!!.format(Date(event.startAtMs)) }
        val fullDateStr = remember(event.startAtMs) { DETAIL_FULL_DATE_FMT.get()!!.format(Date(event.startAtMs)) }
        val timeRangeStr =
            remember(event.startAtMs, event.endAtMs) {
                val fmt = DETAIL_TIME_FMT.get()!!
                val start = fmt.format(Date(event.startAtMs))
                if (event.endAtMs > event.startAtMs) "$start – ${fmt.format(Date(event.endAtMs))}" else start
            }
        val reminderLabel =
            remember(event.reminderOffsetMinutes) {
                when (event.reminderOffsetMinutes) {
                    -1 -> "No reminder"
                    0 -> "At time of event"
                    60 -> "1 hour before"
                    1440 -> "1 day before"
                    else -> "${event.reminderOffsetMinutes} minutes before"
                }
            }
        val isUpcoming = event.status == AppointmentStatus.UPCOMING

        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
                Text(
                    text = "Event Details",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (onDelete != null) {
                    IconButton(onClick = { pendingConfirm = EventConfirmAction.DELETE }) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Delete event",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(
                        modifier =
                            Modifier
                                .width(64.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .background(statusColor)
                                    .padding(vertical = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = monthStr,
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                            )
                        }
                        Text(
                            text = dayStr,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(vertical = 6.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = event.title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            EventDetailPill(
                                label =
                                    event.status
                                        .lowercase(Locale.getDefault())
                                        .replaceFirstChar { it.uppercase() },
                                tint = statusColor,
                            )
                            if (isUpcoming && event.isShared) {
                                EventDetailPill(
                                    label =
                                        event.rsvpStatus
                                            .lowercase(Locale.getDefault())
                                            .replaceFirstChar { it.uppercase() },
                                    tint = rsvpColor,
                                )
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        EventDetailRow(icon = Icons.Default.Schedule, label = fullDateStr, value = timeRangeStr)
                        EventDetailRow(icon = Icons.Default.NotificationsActive, label = "Reminder", value = reminderLabel)
                        if (event.recurrenceRule.isNotBlank() && !event.recurrenceRule.equals("NONE", ignoreCase = true)) {
                            EventDetailRow(
                                icon = Icons.Default.Repeat,
                                label = "Repeats",
                                value =
                                    event.recurrenceRule
                                        .lowercase(Locale.getDefault())
                                        .replaceFirstChar { it.uppercase() },
                            )
                        }
                        if (event.location.isNotBlank()) {
                            EventDetailRow(icon = Icons.Default.LocationOn, label = "Location", value = event.location)
                        }
                        if (event.notes.isNotBlank()) {
                            EventDetailRow(icon = Icons.Default.Notes, label = "Notes", value = event.notes)
                        }
                        if (event.isShared && event.chatTitle.isNotBlank()) {
                            EventDetailRow(
                                icon = Icons.AutoMirrored.Filled.Chat,
                                label = "Shared in",
                                value = event.chatTitle,
                            )
                        }
                    }
                }

                if (event.canMutate) {
                    if (isUpcoming) {
                        EventDetailsActions(
                            event = event,
                            onSelectRsvp =
                                onSelectRsvp?.let { handler ->
                                    { rsvp ->
                                        when (rsvp) {
                                            AppointmentRsvpStatus.ACCEPTED ->
                                                pendingConfirm = EventConfirmAction.ACCEPT
                                            AppointmentRsvpStatus.DECLINED ->
                                                pendingConfirm = EventConfirmAction.DECLINE
                                            else -> handler(rsvp)
                                        }
                                    }
                                },
                            onReschedule = onReschedule,
                            onMarkDone = onMarkDone,
                            onCancel = onCancel,
                        )
                    } else if (onReschedule != null) {
                        Button(
                            onClick = onReschedule,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Reschedule Event")
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    pendingConfirm?.let { action ->
        EventActionConfirmDialog(
            action = action,
            eventTitle = event.title,
            onConfirm = {
                pendingConfirm = null
                when (action) {
                    EventConfirmAction.ACCEPT -> onSelectRsvp?.invoke(AppointmentRsvpStatus.ACCEPTED)
                    EventConfirmAction.DECLINE -> onSelectRsvp?.invoke(AppointmentRsvpStatus.DECLINED)
                    EventConfirmAction.DELETE -> onDelete?.invoke()
                }
            },
            onDismiss = { pendingConfirm = null },
        )
    }
}

internal enum class EventConfirmAction {
    ACCEPT,
    DECLINE,
    DELETE,
}

@Composable
internal fun EventActionConfirmDialog(
    action: EventConfirmAction,
    eventTitle: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val copy =
        when (action) {
            EventConfirmAction.ACCEPT ->
                EventConfirmCopy("Accept Event", "Accept \"$eventTitle\"?", "Accept", false)
            EventConfirmAction.DECLINE ->
                EventConfirmCopy("Decline Event", "Decline \"$eventTitle\"?", "Decline", true)
            EventConfirmAction.DELETE ->
                EventConfirmCopy(
                    "Delete Event",
                    "Permanently delete \"$eventTitle\"? This cannot be undone.",
                    "Delete",
                    true,
                )
        }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(copy.title) },
        text = { Text(copy.message) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors =
                    if (copy.isDestructive) {
                        ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    } else {
                        ButtonDefaults.buttonColors()
                    },
            ) {
                Text(copy.confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

private data class EventConfirmCopy(
    val title: String,
    val message: String,
    val confirmLabel: String,
    val isDestructive: Boolean,
)

@Composable
private fun EventDetailsActions(
    event: EventDetailsData,
    onSelectRsvp: ((String) -> Unit)?,
    onReschedule: (() -> Unit)?,
    onMarkDone: (() -> Unit)?,
    onCancel: (() -> Unit)?,
) {
    if (event.isIncoming && onSelectRsvp != null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                Triple(AppointmentRsvpStatus.ACCEPTED, "Accept", Color(0xFF16A34A)),
                Triple(AppointmentRsvpStatus.TENTATIVE, "Maybe", Color(0xFFD97706)),
                Triple(AppointmentRsvpStatus.DECLINED, "Decline", MaterialTheme.colorScheme.error),
            ).forEach { (rsvp, label, tint) ->
                val selected = event.rsvpStatus == rsvp
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color =
                        if (selected) {
                            tint.copy(alpha = 0.16f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                    modifier =
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectRsvp(rsvp) },
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) tint else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 10.dp),
                    )
                }
            }
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (onReschedule != null) {
            OutlinedButton(
                onClick = onReschedule,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Reschedule")
            }
        }
        if (onMarkDone != null) {
            Button(
                onClick = onMarkDone,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Mark Done")
            }
        }
    }
    if (onCancel != null) {
        OutlinedButton(
            onClick = onCancel,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text(if (event.isRecurring) "Cancel Series" else "Cancel Event")
        }
    }
}

@Composable
private fun EventDetailRow(
    icon: ImageVector,
    label: String,
    value: String,
) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 2.dp).size(18.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun EventDetailPill(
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
