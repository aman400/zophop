package dev.zophop.desktop.appointments

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.appointments.AppointmentRecord
import dev.zophop.plugin.appointments.AppointmentRepository
import dev.zophop.plugin.appointments.AppointmentRsvpStatus
import dev.zophop.plugin.appointments.AppointmentStatus
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
internal fun DesktopEventPickerDialog(
    repository: AppointmentRepository,
    chatId: String,
    chatTitle: String,
    peerId: String,
    canCreate: Boolean = true,
    canViewExisting: Boolean = true,
    onPicked: (title: String, payloadJson: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val allRecords by repository.records.collectAsState()
    LaunchedEffect(repository, canViewExisting) {
        if (canViewExisting) {
            repository.hydrateIfNeeded()
        }
    }
    val upcoming =
        remember(allRecords, canViewExisting) {
            if (!canViewExisting) {
                emptyList()
            } else {
                allRecords
                    .filter { it.status == AppointmentStatus.UPCOMING }
                    .sortedBy { it.startAtMs }
            }
        }
    var selectedTab by remember(canCreate, canViewExisting) {
        mutableIntStateOf(if (canCreate) 0 else 1)
    }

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
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF4F46E5).copy(alpha = 0.14f),
                        modifier = Modifier.size(34.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Event,
                                contentDescription = null,
                                tint = Color(0xFF4F46E5),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Share Event",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Create a new event or share an existing one in $chatTitle",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                if (canCreate && canViewExisting) {
                    PrimaryTabRow(selectedTabIndex = selectedTab) {
                        Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Create New") })
                        Tab(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            text = { Text("Share Existing (${upcoming.size})") },
                        )
                    }
                } else {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                }

                if (canCreate && (selectedTab == 0 || !canViewExisting)) {
                    DesktopEventEditorContent(
                        title = "Share Event",
                        initialRecord = null,
                        confirmLabel = "Send Event",
                        showHeader = false,
                        onSave = { title, startMs, endMs, reminderMin, recurrence, location, notes ->
                            val record =
                                AppointmentRecord(
                                    id = UUID.randomUUID().toString(),
                                    chatId = chatId,
                                    chatTitle = chatTitle,
                                    peerId = peerId,
                                    title = title,
                                    location = location,
                                    notes = notes,
                                    startAtMs = startMs,
                                    endAtMs = endMs,
                                    reminderOffsetMinutes = reminderMin,
                                    recurrenceRule = recurrence,
                                    status = AppointmentStatus.UPCOMING,
                                    rsvpStatus = AppointmentRsvpStatus.ACCEPTED,
                                    isCreator = true,
                                )
                            scope.launch {
                                val saved = repository.createOrUpdate(record, syncToPeer = false)
                                val cardJson = AppJson.encodeToString(saved.toCardPayload())
                                onPicked(saved.title, cardJson)
                            }
                        },
                        onDismiss = onDismiss,
                    )
                } else {
                    if (upcoming.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 260.dp, max = 420.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Event,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                    modifier = Modifier.size(34.dp),
                                )
                                Text(
                                    text = "No upcoming events to share",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        val monthFmt = remember { SimpleDateFormat("MMM", Locale.getDefault()) }
                        val dayFmt = remember { SimpleDateFormat("d", Locale.getDefault()) }
                        val dateFmt = remember { SimpleDateFormat("EEE, MMM d · h:mm a", Locale.getDefault()) }
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 260.dp, max = 440.dp),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(upcoming, key = { it.id }) { record ->
                                val monthStr = monthFmt.format(Date(record.startAtMs)).uppercase(Locale.getDefault())
                                val dayStr = dayFmt.format(Date(record.startAtMs))
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .clickable {
                                                scope.launch {
                                                    val linked =
                                                        repository.linkToChat(
                                                            id = record.id,
                                                            chatId = chatId,
                                                            chatTitle = chatTitle.ifBlank { record.chatTitle },
                                                            peerId = peerId,
                                                            messageId = record.messageId,
                                                        ) ?: record
                                                    onPicked(linked.title, AppJson.encodeToString(linked.toCardPayload()))
                                                }
                                            },
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Column(
                                            modifier =
                                                Modifier
                                                    .width(48.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            Box(
                                                modifier =
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .background(MaterialTheme.colorScheme.primary)
                                                        .padding(vertical = 2.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    text = monthStr,
                                                    color = Color.White,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                            Text(
                                                text = dayStr,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(vertical = 3.dp),
                                            )
                                        }
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Text(
                                                text = record.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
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
                                                    text = dateFmt.format(Date(record.startAtMs)),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            if (record.location.isNotBlank()) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.LocationOn,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(13.dp),
                                                    )
                                                    Text(
                                                        text = record.location,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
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
            }
        }
    }
}
