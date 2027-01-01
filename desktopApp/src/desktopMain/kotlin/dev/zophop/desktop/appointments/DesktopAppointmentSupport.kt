package dev.zophop.desktop.appointments

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notes
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.core.ui.miniapp.ChatMiniAppCardRenderer
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.MiniAppStorageRepository
import dev.zophop.desktop.DesktopNotificationAction
import dev.zophop.desktop.DesktopNotificationManager
import dev.zophop.desktop.DesktopNotificationPayload
import dev.zophop.desktop.DesktopNotificationType
import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.api.miniapp.MiniAppStorage
import dev.zophop.plugin.appointments.AppointmentCardPayload
import dev.zophop.plugin.appointments.AppointmentRecord
import dev.zophop.plugin.appointments.AppointmentRepository
import dev.zophop.plugin.appointments.AppointmentRsvpStatus
import dev.zophop.plugin.appointments.AppointmentStatus
import dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

class DesktopMiniAppStorageAdapter(
    override val appId: String,
    private val repository: MiniAppStorageRepository,
) : MiniAppStorage {
    override suspend fun get(key: String): String? = repository.get(appId, key)

    override suspend fun put(
        key: String,
        valueJson: String,
    ) = repository.put(appId, key, valueJson)

    override suspend fun delete(key: String) = repository.delete(appId, key)

    override suspend fun clear() = repository.clearForApp(appId)

    override suspend fun listKeys(prefix: String): List<String> = repository.listKeys(appId, prefix)
}

class DesktopAppointmentReminderScheduler(
    private val notificationManager: DesktopNotificationManager,
    private val onReminderFired: ((String) -> Unit)? = null,
) {
    private val executor =
        Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "zophop-desktop-appointments").apply { isDaemon = true }
        }
    private val scheduledTasks = ConcurrentHashMap<String, ScheduledFuture<*>>()

    fun schedule(
        record: AppointmentRecord,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        cancel(record.id)
        val triggerAtMs = record.effectiveReminderTriggerAtMs(nowMs) ?: return
        val delayMs = triggerAtMs - nowMs
        if (delayMs <= 0L) return
        val future =
            executor.schedule(
                {
                    onReminderFired?.invoke(record.id)
                    notificationManager.notifyWithActions(buildNotificationPayload(record))
                },
                delayMs,
                TimeUnit.MILLISECONDS,
            )
        scheduledTasks[record.id] = future
    }

    fun cancel(appointmentId: String) {
        scheduledTasks.remove(appointmentId)?.cancel(false)
    }

    fun buildNotificationPayload(record: AppointmentRecord): DesktopNotificationPayload {
        val timeText = SimpleDateFormat("EEE, MMM d · h:mm a", Locale.getDefault()).format(Date(record.startAtMs))
        val body =
            buildList {
                add(timeText)
                if (record.location.isNotBlank()) add(record.location)
                if (record.chatTitle.isNotBlank()) add("Chat: ${record.chatTitle}")
            }.joinToString(" • ")
        return DesktopNotificationPayload(
            id = "appt_${record.id}",
            title = record.title,
            body = body,
            type = DesktopNotificationType.SYSTEM,
            chatId = record.chatId,
            actions =
                listOf(
                    DesktopNotificationAction(
                        id = "$ACTION_MARK_DONE_PREFIX${record.id}",
                        label = "Mark Done",
                    ),
                    DesktopNotificationAction(
                        id = "$ACTION_SNOOZE_10M_PREFIX${record.id}",
                        label = "Snooze 10m",
                    ),
                ),
        )
    }

    companion object {
        const val ACTION_MARK_DONE_PREFIX = "appt_done:"
        const val ACTION_SNOOZE_10M_PREFIX = "appt_snooze10:"
    }
}

class DesktopAppointmentCardRenderer(
    private val repository: AppointmentRepository,
    private val companionStateFlow: kotlinx.coroutines.flow.StateFlow<dev.zophop.desktop.DesktopCompanionState>? = null,
) : ChatMiniAppCardRenderer {
    override val appId: String = AppointmentsMiniAppPlugin.APP_ID

    @Composable
    override fun Content(
        message: ChatMessageEntity,
        payloadJson: String,
        modifier: Modifier,
    ) {
        val scope = rememberCoroutineScope()
        val records by repository.records.collectAsState()
        val companionState = companionStateFlow?.collectAsState()?.value
        val canManage = companionState?.hasCapability(AppointmentsMiniAppPlugin.CAP_EVENTS_MANAGE) ?: true
        val canShare = companionState?.hasCapability(AppointmentsMiniAppPlugin.CAP_EVENTS_SHARE) ?: true
        val cardPayload =
            remember(payloadJson) {
                runCatching { AppJson.decodeFromString<AppointmentCardPayload>(payloadJson) }.getOrNull()
            }
        if (cardPayload == null) {
            Text(message.body.ifBlank { "Event" }, modifier = modifier)
            return
        }
        val liveRecord =
            remember(records, cardPayload.appointmentId) {
                records.firstOrNull { it.id == cardPayload.appointmentId }
            }

        LaunchedEffect(cardPayload.appointmentId, message.id) {
            if (liveRecord == null && message.direction == ChatDirection.INCOMING) {
                val peerId = message.chatId.removePrefix("p2p:").takeIf { message.chatId.startsWith("p2p:") }.orEmpty()
                repository.createOrUpdate(
                    AppointmentRecord(
                        id = cardPayload.appointmentId,
                        messageId = message.id,
                        chatId = message.chatId,
                        chatTitle = message.chatTitle,
                        peerId = peerId,
                        title = cardPayload.title,
                        notes = cardPayload.notes,
                        location = cardPayload.location,
                        startAtMs = cardPayload.startAtMs,
                        endAtMs = cardPayload.endAtMs,
                        reminderOffsetMinutes = cardPayload.reminderOffsetMinutes,
                        recurrenceRule = cardPayload.recurrenceRule,
                        recurrenceEndAtMs = cardPayload.recurrenceEndAtMs,
                        status = cardPayload.status,
                        rsvpStatus = AppointmentRsvpStatus.PENDING,
                        isCreator = false,
                        updatedAtMs = cardPayload.updatedAtMs,
                    ),
                )
            }
        }

        val effectiveStatus = liveRecord?.status ?: cardPayload.status
        val effectiveRsvp = liveRecord?.rsvpStatus ?: cardPayload.rsvpStatus
        val effectiveStart = liveRecord?.startAtMs ?: cardPayload.startAtMs
        val effectiveEnd = liveRecord?.endAtMs ?: cardPayload.endAtMs
        val effectiveLocation = liveRecord?.location ?: cardPayload.location
        val effectiveNotes = liveRecord?.notes ?: cardPayload.notes
        val effectiveRule = liveRecord?.recurrenceRule ?: cardPayload.recurrenceRule
        val hasRecurrence = effectiveRule.isNotBlank() && !effectiveRule.equals("NONE", ignoreCase = true)
        val timeFmt = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }
        val timeRange =
            remember(effectiveStart, effectiveEnd) {
                val startStr = timeFmt.format(Date(effectiveStart))
                if (effectiveEnd > effectiveStart) "$startStr – ${timeFmt.format(Date(effectiveEnd))}" else startStr
            }
        val monthStr =
            remember(effectiveStart) {
                SimpleDateFormat("MMM", Locale.getDefault()).format(Date(effectiveStart)).uppercase(Locale.getDefault())
            }
        val dayStr =
            remember(effectiveStart) {
                SimpleDateFormat("d", Locale.getDefault()).format(Date(effectiveStart))
            }
        val weekdayStr =
            remember(effectiveStart) {
                SimpleDateFormat("EEEE", Locale.getDefault()).format(Date(effectiveStart))
            }
        val statusColor =
            when (effectiveStatus) {
                AppointmentStatus.COMPLETED -> Color(0xFF16A34A)
                AppointmentStatus.CANCELLED -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.primary
            }
        val rsvpColor =
            when (effectiveRsvp) {
                AppointmentRsvpStatus.ACCEPTED -> Color(0xFF16A34A)
                AppointmentRsvpStatus.TENTATIVE -> Color(0xFFD97706)
                AppointmentRsvpStatus.DECLINED -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }

        Surface(
            modifier = modifier.widthIn(min = 240.dp, max = 320.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.9f),
            tonalElevation = 1.dp,
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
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
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = cardPayload.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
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
                                text = "$weekdayStr · $timeRange",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (hasRecurrence) {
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
                                        effectiveRule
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
                if (effectiveLocation.isNotBlank() || effectiveNotes.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (effectiveLocation.isNotBlank()) {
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
                                    text = effectiveLocation,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (effectiveNotes.isNotBlank()) {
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
                                    text = effectiveNotes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DesktopStatusPill(
                        label =
                            effectiveStatus
                                .lowercase(Locale.getDefault())
                                .replaceFirstChar { it.uppercase() },
                        tint = statusColor,
                    )
                    if (effectiveStatus == AppointmentStatus.UPCOMING) {
                        DesktopStatusPill(
                            label =
                                effectiveRsvp
                                    .lowercase(Locale.getDefault())
                                    .replaceFirstChar { it.uppercase() },
                            tint = rsvpColor,
                        )
                    }
                }
                val showRsvpRow = message.direction == ChatDirection.INCOMING && canShare
                if (effectiveStatus == AppointmentStatus.UPCOMING && liveRecord != null && (showRsvpRow || canManage)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    if (showRsvpRow) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(
                                Triple(AppointmentRsvpStatus.ACCEPTED, "Accept", Color(0xFF16A34A)),
                                Triple(AppointmentRsvpStatus.TENTATIVE, "Maybe", Color(0xFFD97706)),
                                Triple(AppointmentRsvpStatus.DECLINED, "Decline", MaterialTheme.colorScheme.error),
                            ).forEach { (rsvp, label, tint) ->
                                val selected = effectiveRsvp == rsvp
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
                                            .clickable {
                                                scope.launch { repository.updateRsvp(liveRecord.id, rsvp) }
                                            },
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
                    if (canManage) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            DesktopActionButton(
                                icon = Icons.Default.Check,
                                label = "Done",
                                tint = Color(0xFF16A34A),
                                onClick = { scope.launch { repository.completeOccurrence(liveRecord.id) } },
                            )
                            DesktopActionButton(
                                icon = Icons.Default.Close,
                                label = "Cancel",
                                tint = MaterialTheme.colorScheme.error,
                                onClick = { scope.launch { repository.cancel(liveRecord.id, cancelSeries = true) } },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopStatusPill(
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
private fun DesktopActionButton(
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
