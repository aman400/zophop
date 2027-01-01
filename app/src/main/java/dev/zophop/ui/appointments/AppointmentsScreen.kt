@file:Suppress("MatchingDeclarationName")

package dev.zophop.ui.appointments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.miniapp.MiniAppScreenContribution
import dev.zophop.plugin.appointments.AppointmentRecord
import dev.zophop.plugin.appointments.AppointmentRepository
import dev.zophop.plugin.appointments.AppointmentRsvpStatus
import dev.zophop.plugin.appointments.AppointmentStatus
import dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

class AppointmentsScreenContribution(
    private val repository: AppointmentRepository,
) : MiniAppScreenContribution {
    override val appId: String = AppointmentsMiniAppPlugin.APP_ID
    override val routeId: String = "appointments"
    override val title: String = "Events"

    @Composable
    override fun Screen(
        onBack: () -> Unit,
        modifier: Modifier,
    ) {
        AppointmentsScreen(
            repository = repository,
            onBack = onBack,
            modifier = modifier,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppointmentsScreen(
    repository: AppointmentRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val records by repository.records.collectAsState()
    LaunchedEffect(repository) {
        repository.hydrateIfNeeded()
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var scopeFilter by remember { mutableStateOf("ALL") } // ALL, PERSONAL, SHARED
    var showCreateSheet by remember { mutableStateOf(false) }
    var reschedulingRecord by remember { mutableStateOf<AppointmentRecord?>(null) }
    var detailsRecord by remember { mutableStateOf<AppointmentRecord?>(null) }
    var pendingRsvpConfirm by remember { mutableStateOf<Pair<AppointmentRecord, EventConfirmAction>?>(null) }
    var showDesktopPermissions by remember { mutableStateOf(false) }

    val targetStatus =
        when (selectedTab) {
            1 -> AppointmentStatus.COMPLETED
            2 -> AppointmentStatus.CANCELLED
            else -> AppointmentStatus.UPCOMING
        }

    val filtered =
        remember(records, targetStatus, scopeFilter) {
            records.filter { rec ->
                rec.status == targetStatus &&
                    when (scopeFilter) {
                        "PERSONAL" -> !rec.isShared
                        "SHARED" -> rec.isShared
                        else -> true
                    }
            }
        }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Events") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showDesktopPermissions = true }) {
                        Icon(Icons.Default.Computer, contentDescription = "Desktop Permissions")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreateSheet = true }) {
                Icon(Icons.Default.Add, contentDescription = "New event")
            }
        },
    ) { padding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding),
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Upcoming") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Completed") })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Cancelled") })
            }
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("ALL" to "All", "PERSONAL" to "Personal", "SHARED" to "Shared").forEach { (key, label) ->
                    FilterChip(
                        selected = scopeFilter == key,
                        onClick = { scopeFilter = key },
                        label = { Text(label) },
                    )
                }
            }
            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "No ${targetStatus.lowercase(Locale.getDefault())} events",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(filtered, key = { it.id }, contentType = { "event_card" }) { record ->
                        val isUpcoming = record.status == AppointmentStatus.UPCOMING
                        EventCardContent(
                            title = record.title,
                            startAtMs = record.startAtMs,
                            endAtMs = record.endAtMs,
                            location = record.location,
                            notes = record.notes,
                            recurrenceRule = record.recurrenceRule,
                            status = record.status,
                            rsvpStatus = record.rsvpStatus,
                            showRsvpPill = isUpcoming && record.isShared,
                            showRsvpSelector = isUpcoming && record.isShared && !record.isCreator,
                            showActions = isUpcoming,
                            showRescheduleAction = true,
                            onCardClick = { detailsRecord = record },
                            onSelectRsvp = { rsvp ->
                                when (rsvp) {
                                    AppointmentRsvpStatus.ACCEPTED ->
                                        pendingRsvpConfirm = record to EventConfirmAction.ACCEPT
                                    AppointmentRsvpStatus.DECLINED ->
                                        pendingRsvpConfirm = record to EventConfirmAction.DECLINE
                                    else -> scope.launch { repository.updateRsvp(record.id, rsvp) }
                                }
                            },
                            onReschedule = { reschedulingRecord = record },
                            onMarkDone = {
                                scope.launch { repository.completeOccurrence(record.id) }
                            },
                            onCancel = {
                                scope.launch { repository.cancel(record.id, cancelSeries = true) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }

    pendingRsvpConfirm?.let { (record, action) ->
        EventActionConfirmDialog(
            action = action,
            eventTitle = record.title,
            onConfirm = {
                pendingRsvpConfirm = null
                val rsvp =
                    if (action == EventConfirmAction.ACCEPT) {
                        AppointmentRsvpStatus.ACCEPTED
                    } else {
                        AppointmentRsvpStatus.DECLINED
                    }
                scope.launch { repository.updateRsvp(record.id, rsvp) }
            },
            onDismiss = { pendingRsvpConfirm = null },
        )
    }

    detailsRecord?.let { target ->
        val latest = records.firstOrNull { it.id == target.id } ?: target
        EventDetailsSheet(
            event = EventDetailsData.fromRecord(latest),
            onDismiss = { detailsRecord = null },
            onSelectRsvp = { rsvp -> scope.launch { repository.updateRsvp(latest.id, rsvp) } },
            onReschedule = {
                detailsRecord = null
                reschedulingRecord = latest
            },
            onMarkDone = {
                detailsRecord = null
                scope.launch { repository.completeOccurrence(latest.id) }
            },
            onCancel = {
                detailsRecord = null
                scope.launch { repository.cancel(latest.id, cancelSeries = true) }
            },
            onDelete = {
                detailsRecord = null
                scope.launch { repository.delete(latest.id) }
            },
        )
    }

    if (showCreateSheet) {
        AppointmentEditorSheet(
            title = "New Event",
            confirmLabel = "Schedule",
            onSave = { draft ->
                showCreateSheet = false
                scope.launch {
                    repository.createOrUpdate(
                        AppointmentRecord(
                            id = UUID.randomUUID().toString(),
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
                        ),
                    )
                }
            },
            onDismiss = { showCreateSheet = false },
        )
    }

    reschedulingRecord?.let { target ->
        AppointmentEditorSheet(
            title = "Reschedule Event",
            initialRecord = target,
            confirmLabel = "Update",
            onSave = { draft ->
                reschedulingRecord = null
                scope.launch {
                    repository.reschedule(
                        id = target.id,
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
            onDismiss = { reschedulingRecord = null },
        )
    }

    if (showDesktopPermissions) {
        dev.zophop.ui.p2p.MiniAppCompanionPermissionsSheet(
            appId = AppointmentsMiniAppPlugin.APP_ID,
            appDisplayName = "Events",
            onDismiss = { showDesktopPermissions = false },
        )
    }
}
