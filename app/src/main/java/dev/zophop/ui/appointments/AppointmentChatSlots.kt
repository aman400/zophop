package dev.zophop.ui.appointments

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.core.ui.miniapp.ChatAttachmentPickResult
import dev.zophop.core.ui.miniapp.ChatAttachmentSourcePlugin
import dev.zophop.core.ui.miniapp.ChatMiniAppCardRenderer
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.appointments.AppointmentCardPayload
import dev.zophop.plugin.appointments.AppointmentRecord
import dev.zophop.plugin.appointments.AppointmentRepository
import dev.zophop.plugin.appointments.AppointmentRsvpStatus
import dev.zophop.plugin.appointments.AppointmentStatus
import dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private val EVENT_DATE_TIME_FMT =
    ThreadLocal.withInitial { SimpleDateFormat("EEE, MMM d · h:mm a", Locale.getDefault()) }
private val EVENT_TIME_FMT =
    ThreadLocal.withInitial { SimpleDateFormat("h:mm a", Locale.getDefault()) }
private val EVENT_MONTH_FMT =
    ThreadLocal.withInitial { SimpleDateFormat("MMM", Locale.getDefault()) }
private val EVENT_DAY_FMT =
    ThreadLocal.withInitial { SimpleDateFormat("d", Locale.getDefault()) }
private val EVENT_WEEKDAY_FMT =
    ThreadLocal.withInitial { SimpleDateFormat("EEEE", Locale.getDefault()) }

class AppointmentAttachmentSourcePlugin(
    private val repository: AppointmentRepository,
) : ChatAttachmentSourcePlugin {
    override val id: String = "appointments_attach"
    override val appId: String = AppointmentsMiniAppPlugin.APP_ID
    override val label: String = "Event"
    override val priority: Int = 10

    @Composable
    override fun Icon(modifier: Modifier) {
        val tint = Color(0xFF4F46E5)
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = tint.copy(alpha = 0.14f),
            border = androidx.compose.foundation.BorderStroke(0.5.dp, tint.copy(alpha = 0.25f)),
            modifier = modifier.size(56.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Event,
                    contentDescription = "Event",
                    tint = tint,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
    }

    @Composable
    override fun PickerContent(
        chatId: String,
        onResult: (ChatAttachmentPickResult) -> Unit,
        onDismiss: () -> Unit,
    ) {
        val scope = rememberCoroutineScope()
        val allRecords by repository.records.collectAsState()
        LaunchedEffect(repository) {
            repository.hydrateIfNeeded()
        }
        val upcoming =
            remember(allRecords) {
                allRecords.filter { it.status == AppointmentStatus.UPCOMING }
            }
        var tab by remember { mutableIntStateOf(0) }
        val peerId = chatId.removePrefix("p2p:").takeIf { chatId.startsWith("p2p:") }.orEmpty()

        Column(modifier = Modifier.fillMaxSize()) {
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Create New") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Share Existing (${upcoming.size})") })
            }
            if (tab == 0) {
                AppointmentEditorForm(
                    heading = "Share Event",
                    confirmLabel = "Send",
                    onSave = { draft ->
                        val record =
                            AppointmentRecord(
                                id = UUID.randomUUID().toString(),
                                chatId = chatId,
                                peerId = peerId,
                                title = draft.title,
                                location = draft.location,
                                notes = draft.notes,
                                startAtMs = draft.startAtMs,
                                endAtMs = draft.endAtMs,
                                reminderOffsetMinutes = draft.reminderOffsetMinutes,
                                recurrenceRule = draft.recurrenceRule,
                                recurrenceEndAtMs = draft.recurrenceEndAtMs,
                                status = AppointmentStatus.UPCOMING,
                                rsvpStatus = AppointmentRsvpStatus.ACCEPTED,
                                isCreator = true,
                            )
                        scope.launch {
                            val saved = repository.createOrUpdate(record, syncToPeer = false)
                            onResult(
                                ChatAttachmentPickResult.CustomCard(
                                    appId = AppointmentsMiniAppPlugin.APP_ID,
                                    cardType = AppointmentsMiniAppPlugin.CARD_TYPE_APPOINTMENT,
                                    title = saved.title,
                                    payloadJson = AppJson.encodeToString(saved.toCardPayload()),
                                ),
                            )
                        }
                    },
                    onDismiss = onDismiss,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                val formatter = EVENT_DATE_TIME_FMT.get()!!
                if (upcoming.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "No upcoming events to share",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier =
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(upcoming, key = { it.id }, contentType = { "event_pick" }) { record ->
                            Card(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            scope.launch {
                                                val linked =
                                                    repository.linkToChat(
                                                        id = record.id,
                                                        chatId = chatId,
                                                        chatTitle = record.chatTitle,
                                                        peerId = peerId,
                                                        messageId = record.messageId,
                                                    ) ?: record
                                                onResult(
                                                    ChatAttachmentPickResult.CustomCard(
                                                        appId = AppointmentsMiniAppPlugin.APP_ID,
                                                        cardType = AppointmentsMiniAppPlugin.CARD_TYPE_APPOINTMENT,
                                                        title = linked.title,
                                                        payloadJson = AppJson.encodeToString(linked.toCardPayload()),
                                                    ),
                                                )
                                            }
                                        },
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text(record.title, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        formatter.format(Date(record.startAtMs)),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

class AppointmentCardRenderer(
    private val repository: AppointmentRepository,
) : ChatMiniAppCardRenderer {
    override val appId: String = AppointmentsMiniAppPlugin.APP_ID

    @Composable
    override fun Content(
        message: ChatMessageEntity,
        payloadJson: String,
        modifier: Modifier,
    ) {
        val scope = rememberCoroutineScope()
        val cardPayload =
            remember(payloadJson) {
                runCatching { AppJson.decodeFromString<AppointmentCardPayload>(payloadJson) }.getOrNull()
            }
        if (cardPayload == null) {
            Text(message.body.ifBlank { "Event" }, modifier = modifier)
            return
        }
        val liveRecordState by
            remember(repository, cardPayload.appointmentId) {
                repository.records
                    .map { list -> list.firstOrNull { it.id == cardPayload.appointmentId } }
                    .distinctUntilChanged()
            }.collectAsState(initial = null)
        val liveRecord = liveRecordState

        // Ensure incoming shared events are persisted locally so reminders and RSVP work.
        LaunchedEffect(cardPayload.appointmentId, message.id) {
            if (liveRecord == null && message.direction == ChatDirection.INCOMING) {
                repository.createOrUpdate(cardPayload.toIncomingRecord(message))
            }
        }

        val isIncoming = message.direction == ChatDirection.INCOMING
        val display =
            resolveEventDisplayData(
                payload = cardPayload,
                liveRecord = liveRecord,
                fallbackChatTitle = message.chatTitle,
                isIncoming = isIncoming,
            )
        val isUpcoming = display.status == AppointmentStatus.UPCOMING

        var showReschedule by remember { mutableStateOf(false) }
        var showDetails by remember { mutableStateOf(false) }
        var pendingConfirm by remember { mutableStateOf<EventConfirmAction?>(null) }

        val recordId = liveRecord?.id
        EventCardContent(
            title = display.title,
            startAtMs = display.startAtMs,
            endAtMs = display.endAtMs,
            location = display.location,
            notes = display.notes,
            recurrenceRule = display.recurrenceRule,
            status = display.status,
            rsvpStatus = display.rsvpStatus,
            showRsvpPill = isUpcoming,
            showRsvpSelector = isUpcoming && recordId != null && isIncoming,
            showActions = isUpcoming && recordId != null,
            showRescheduleAction = recordId != null,
            onCardClick = { showDetails = true },
            onSelectRsvp = { rsvp ->
                when (rsvp) {
                    AppointmentRsvpStatus.ACCEPTED -> pendingConfirm = EventConfirmAction.ACCEPT
                    AppointmentRsvpStatus.DECLINED -> pendingConfirm = EventConfirmAction.DECLINE
                    else -> recordId?.let { id -> scope.launch { repository.updateRsvp(id, rsvp) } }
                }
            },
            onReschedule = { showReschedule = true },
            onMarkDone = {
                recordId?.let { id -> scope.launch { repository.completeOccurrence(id) } }
            },
            onCancel = {
                recordId?.let { id -> scope.launch { repository.cancel(id, cancelSeries = true) } }
            },
            modifier = modifier.widthIn(min = 240.dp, max = 310.dp),
        )

        pendingConfirm?.let { action ->
            EventActionConfirmDialog(
                action = action,
                eventTitle = display.title,
                onConfirm = {
                    pendingConfirm = null
                    val rsvp =
                        if (action == EventConfirmAction.ACCEPT) {
                            AppointmentRsvpStatus.ACCEPTED
                        } else {
                            AppointmentRsvpStatus.DECLINED
                        }
                    recordId?.let { id -> scope.launch { repository.updateRsvp(id, rsvp) } }
                },
                onDismiss = { pendingConfirm = null },
            )
        }

        if (showDetails) {
            EventDetailsSheet(
                event = display,
                onDismiss = { showDetails = false },
                onSelectRsvp =
                    recordId?.let { id -> { rsvp -> scope.launch { repository.updateRsvp(id, rsvp) } } },
                onReschedule =
                    recordId?.let {
                        {
                            showDetails = false
                            showReschedule = true
                        }
                    },
                onMarkDone =
                    recordId?.let { id ->
                        {
                            showDetails = false
                            scope.launch { repository.completeOccurrence(id) }
                        }
                    },
                onCancel =
                    recordId?.let { id ->
                        {
                            showDetails = false
                            scope.launch { repository.cancel(id, cancelSeries = true) }
                        }
                    },
            )
        }

        if (showReschedule && liveRecord != null) {
            AppointmentEditorSheet(
                title = "Reschedule Event",
                initialRecord = liveRecord,
                confirmLabel = "Update",
                onSave = { draft ->
                    showReschedule = false
                    scope.launch {
                        repository.reschedule(
                            id = liveRecord.id,
                            startAtMs = draft.startAtMs,
                            endAtMs = draft.endAtMs,
                            reminderOffsetMinutes = draft.reminderOffsetMinutes,
                            recurrenceRule = draft.recurrenceRule,
                            recurrenceEndAtMs = draft.recurrenceEndAtMs,
                            location = draft.location,
                            notes = draft.notes,
                        )
                    }
                },
                onDismiss = { showReschedule = false },
            )
        }
    }
}

/**
 * Shared calendar-invite card UI used by both the chat timeline bubble and the standalone Events list.
 */
@Suppress("LongParameterList")
@Composable
internal fun EventCardContent(
    title: String,
    startAtMs: Long,
    endAtMs: Long,
    location: String,
    notes: String,
    recurrenceRule: String,
    status: String,
    rsvpStatus: String,
    showRsvpPill: Boolean,
    showRsvpSelector: Boolean,
    showActions: Boolean,
    showRescheduleAction: Boolean = showActions,
    onCardClick: () -> Unit,
    onSelectRsvp: (String) -> Unit,
    onReschedule: () -> Unit,
    onMarkDone: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasRecurrence = recurrenceRule.isNotBlank() && !recurrenceRule.equals("NONE", ignoreCase = true)
    val timeRange =
        remember(startAtMs, endAtMs) {
            val timeFmt = EVENT_TIME_FMT.get()!!
            val startStr = timeFmt.format(Date(startAtMs))
            if (endAtMs > startAtMs) "$startStr – ${timeFmt.format(Date(endAtMs))}" else startStr
        }
    val monthStr =
        remember(startAtMs) {
            EVENT_MONTH_FMT.get()!!.format(Date(startAtMs)).uppercase(Locale.getDefault())
        }
    val dayStr = remember(startAtMs) { EVENT_DAY_FMT.get()!!.format(Date(startAtMs)) }
    val weekdayStr = remember(startAtMs) { EVENT_WEEKDAY_FMT.get()!!.format(Date(startAtMs)) }

    val statusColor =
        when (status) {
            AppointmentStatus.COMPLETED -> Color(0xFF16A34A)
            AppointmentStatus.CANCELLED -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.primary
        }
    val rsvpColor =
        when (rsvpStatus) {
            AppointmentRsvpStatus.ACCEPTED -> Color(0xFF16A34A)
            AppointmentRsvpStatus.TENTATIVE -> Color(0xFFD97706)
            AppointmentRsvpStatus.DECLINED -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }

    Surface(
        modifier =
            modifier
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onCardClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.9f),
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            EventCalendarHeader(
                monthStr = monthStr,
                dayStr = dayStr,
                title = title,
                subtitle = "$weekdayStr · $timeRange",
                recurrenceRule = recurrenceRule.takeIf { hasRecurrence },
                statusColor = statusColor,
            )
            EventDetailsRows(
                location = location,
                notes = notes,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CompactStatusPill(
                    label = status.lowercase(Locale.getDefault()).replaceFirstChar { it.uppercase() },
                    tint = statusColor,
                )
                if (showRsvpPill) {
                    CompactStatusPill(
                        label = rsvpStatus.lowercase(Locale.getDefault()).replaceFirstChar { it.uppercase() },
                        tint = rsvpColor,
                    )
                }
            }
            if (showActions || showRescheduleAction) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                if (showActions && showRsvpSelector) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(
                            Triple(AppointmentRsvpStatus.ACCEPTED, "Accept", Color(0xFF16A34A)),
                            Triple(AppointmentRsvpStatus.TENTATIVE, "Maybe", Color(0xFFD97706)),
                            Triple(AppointmentRsvpStatus.DECLINED, "Decline", MaterialTheme.colorScheme.error),
                        ).forEach { (rsvp, label, tint) ->
                            val selected = rsvpStatus == rsvp
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color =
                                    if (selected) {
                                        tint.copy(alpha = 0.16f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onSelectRsvp(rsvp) },
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) tint else MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 7.dp),
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement =
                        if (showActions) Arrangement.SpaceBetween else Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showRescheduleAction) {
                        CompactActionButton(
                            icon = Icons.Default.Schedule,
                            label = "Reschedule",
                            tint = MaterialTheme.colorScheme.primary,
                            onClick = onReschedule,
                        )
                    }
                    if (showActions) {
                        CompactActionButton(
                            icon = Icons.Default.Check,
                            label = "Done",
                            tint = Color(0xFF16A34A),
                            onClick = onMarkDone,
                        )
                        CompactActionButton(
                            icon = Icons.Default.Close,
                            label = "Cancel",
                            tint = MaterialTheme.colorScheme.error,
                            onClick = onCancel,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EventCalendarHeader(
    monthStr: String,
    dayStr: String,
    title: String,
    subtitle: String,
    recurrenceRule: String?,
    statusColor: Color,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .width(52.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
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
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Schedule,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!recurrenceRule.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Repeat,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text =
                            recurrenceRule
                                .lowercase(Locale.getDefault())
                                .replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun EventDetailsRows(
    location: String,
    notes: String,
) {
    if (location.isBlank() && notes.isBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (location.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = location,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (notes.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Notes,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp).size(14.dp),
                )
                Text(
                    text = notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CompactStatusPill(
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

private fun resolveEventDisplayData(
    payload: AppointmentCardPayload,
    liveRecord: AppointmentRecord?,
    fallbackChatTitle: String,
    isIncoming: Boolean,
): EventDetailsData =
    EventDetailsData(
        title = payload.title,
        startAtMs = liveRecord?.startAtMs ?: payload.startAtMs,
        endAtMs = liveRecord?.endAtMs ?: payload.endAtMs,
        location = liveRecord?.location ?: payload.location,
        notes = liveRecord?.notes ?: payload.notes,
        reminderOffsetMinutes = liveRecord?.reminderOffsetMinutes ?: payload.reminderOffsetMinutes,
        recurrenceRule = liveRecord?.recurrenceRule ?: payload.recurrenceRule,
        status = liveRecord?.status ?: payload.status,
        rsvpStatus = liveRecord?.rsvpStatus ?: payload.rsvpStatus,
        chatTitle = liveRecord?.chatTitle ?: fallbackChatTitle,
        isShared = true,
        isIncoming = isIncoming,
        canMutate = liveRecord != null,
        isRecurring = liveRecord?.isRecurring == true,
    )

private fun AppointmentCardPayload.toIncomingRecord(message: ChatMessageEntity): AppointmentRecord {
    val peerId = message.chatId.removePrefix("p2p:").takeIf { message.chatId.startsWith("p2p:") }.orEmpty()
    return AppointmentRecord(
        id = appointmentId,
        messageId = message.id,
        chatId = message.chatId,
        chatTitle = message.chatTitle,
        peerId = peerId,
        title = title,
        notes = notes,
        location = location,
        startAtMs = startAtMs,
        endAtMs = endAtMs,
        reminderOffsetMinutes = reminderOffsetMinutes,
        recurrenceRule = recurrenceRule,
        recurrenceEndAtMs = recurrenceEndAtMs,
        status = status,
        rsvpStatus = AppointmentRsvpStatus.PENDING,
        isCreator = false,
        updatedAtMs = updatedAtMs,
    )
}

@Composable
private fun CompactActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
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
                .padding(horizontal = 6.dp, vertical = 6.dp),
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
