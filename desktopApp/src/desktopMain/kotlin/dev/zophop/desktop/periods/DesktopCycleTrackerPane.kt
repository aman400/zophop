package dev.zophop.desktop.periods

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Mood
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.desktop.DesktopAppContainer
import dev.zophop.plugin.api.miniapp.MiniAppRegistry
import dev.zophop.plugin.periods.BbtUnit
import dev.zophop.plugin.periods.CervicalMucusType
import dev.zophop.plugin.periods.ConceptionProbability
import dev.zophop.plugin.periods.CycleHistoryEntry
import dev.zophop.plugin.periods.CyclePhase
import dev.zophop.plugin.periods.CyclePredictions
import dev.zophop.plugin.periods.CycleTrackingMode
import dev.zophop.plugin.periods.DailyCycleLog
import dev.zophop.plugin.periods.IntimacyType
import dev.zophop.plugin.periods.OvulationSource
import dev.zophop.plugin.periods.OvulationTestResult
import dev.zophop.plugin.periods.PartnerShareConfig
import dev.zophop.plugin.periods.PartnerShareScope
import dev.zophop.plugin.periods.PeriodCycleRecord
import dev.zophop.plugin.periods.PeriodDateMath
import dev.zophop.plugin.periods.PeriodFlowIntensity
import dev.zophop.plugin.periods.PeriodMedication
import dev.zophop.plugin.periods.PeriodMood
import dev.zophop.plugin.periods.PeriodRepository
import dev.zophop.plugin.periods.PeriodSettings
import dev.zophop.plugin.periods.PeriodSymptom
import dev.zophop.plugin.periods.PeriodsMiniAppPlugin
import dev.zophop.plugin.periods.PregnancyTestResult
import kotlinx.coroutines.launch

private val Rose = Color(0xFFE11D48)
private val PredictedRose = Color(0xFFFDA4AF)
private val FertileTeal = Color(0xFF0D9488)
private val OvulationAmber = Color(0xFFD97706)
private val WeekdayHeaders = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

@Composable
fun DesktopCycleTrackerPane(
    container: DesktopAppContainer,
    onBack: (() -> Unit)? = null,
) {
    val repo = container.periodsRepository
    val scope = rememberCoroutineScope()
    val companionState by container.companionClient.state.collectAsState()
    val canView = companionState.hasCapability(PeriodsMiniAppPlugin.CAP_PERIODS_VIEW)
    val canLog = companionState.hasCapability(PeriodsMiniAppPlugin.CAP_PERIODS_LOG)
    val canShare = companionState.hasCapability(PeriodsMiniAppPlugin.CAP_PERIODS_SHARE)

    if (!canView) {
        Column(modifier = Modifier.fillMaxSize().padding(18.dp)) {
            if (onBack != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Apps")
                    }
                    Text("Cycle Tracker", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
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
                        text = "Cycle Tracker access is restricted",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Grant the \"View Cycle Tracker\" permission on your phone to view cycle data on desktop.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        return
    }

    val cycles by repo.cycles.collectAsState()
    val dailyLogs by repo.dailyLogs.collectAsState()
    val settings by repo.settings.collectAsState()
    val predictions by repo.predictions.collectAsState()
    val history by repo.historyEntries.collectAsState()
    val partnerShares by repo.partnerShares.collectAsState()
    val incomingSnapshots by repo.incomingPartnerSnapshots.collectAsState()

    var enabled by remember { mutableStateOf(MiniAppRegistry.isEnabled(PeriodsMiniAppPlugin.APP_ID)) }
    val today = remember { repo.todayEpochDay() }
    val todayCivil = remember(today) { PeriodDateMath.civilFromDays(today) }
    var calYear by remember { mutableIntStateOf(todayCivil.year) }
    var calMonth by remember { mutableIntStateOf(todayCivil.month) }
    var selectedDay by remember { mutableStateOf(today) }
    var showSettingsDialog by remember { mutableStateOf(false) }

    var isHydrated by remember(repo) { mutableStateOf(false) }
    LaunchedEffect(repo) {
        repo.hydrateIfNeeded()
        isHydrated = true
    }

    if (!isHydrated) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    if (!enabled) {
        DesktopCycleDisabledView(
            onEnable = {
                container.setDesktopPeriodsEnabled(true)
                enabled = true
            },
        )
        return
    }

    if (!settings.onboardingCompleted) {
        if (!canLog) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Grant \"Log & Edit Cycles\" on your phone to set up Cycle Tracker.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return
        }
        DesktopCycleOnboardingView(
            today = today,
            onComplete = { pastPeriods, avgCycle, avgPeriod, mode ->
                scope.launch {
                    repo.seedOnboardingCycles(
                        pastPeriods = pastPeriods,
                        averageCycleLengthDays = avgCycle,
                        averagePeriodLengthDays = avgPeriod,
                        trackingMode = mode,
                    )
                }
            },
        )
        return
    }

    val activeCycle = remember(cycles) { cycles.maxByOrNull { it.startEpochDay } }
    val sortedCycles = remember(cycles) { cycles.sortedBy { it.startEpochDay } }
    val recentLogs = remember(dailyLogs) { dailyLogs.values.sortedByDescending { it.epochDay }.take(8) }

    Column(modifier = Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        DesktopCycleHeader(
            settings = settings,
            predictions = predictions,
            historyCount = history.size,
            onBack = onBack,
            onJumpToday = {
                calYear = todayCivil.year
                calMonth = todayCivil.month
                selectedDay = today
            },
            onOpenSettings = { showSettingsDialog = true },
        )
        if (!canLog) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Read-only mode: grant \"Log & Edit Cycles\" on your phone to log or modify entries.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Left column: Status, Fertility, Today's Check-in, Recent Check-ins, Partner Summaries
            LazyColumn(
                modifier = Modifier.weight(0.95f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    DesktopCycleStatusCard(
                        today = today,
                        activeCycle = activeCycle,
                        predictions = predictions,
                        canLog = canLog,
                        onStartPeriod = { if (canLog) scope.launch { repo.startPeriod(today) } },
                        onEndPeriod = { id -> if (canLog) scope.launch { repo.endPeriod(id, today) } },
                        onSelectToday = {
                            calYear = todayCivil.year
                            calMonth = todayCivil.month
                            selectedDay = today
                        },
                    )
                }

                if (settings.fertileWindowVisible && !predictions.isPaused && predictions.ovulationDay != null) {
                    item {
                        DesktopOvulationCard(predictions = predictions)
                    }
                }

                item {
                    DesktopTodaySummaryCard(
                        todayLog = dailyLogs[today],
                        bbtUnit = settings.bbtUnit,
                        isSelected = selectedDay == today,
                        onEditToday = { selectedDay = today },
                    )
                }

                if (recentLogs.isNotEmpty()) {
                    item {
                        DesktopRecentLogsCard(
                            recentLogs = recentLogs,
                            today = today,
                            selectedDay = selectedDay,
                            bbtUnit = settings.bbtUnit,
                            onSelectDay = { day ->
                                val civil = PeriodDateMath.civilFromDays(day)
                                calYear = civil.year
                                calMonth = civil.month
                                selectedDay = day
                            },
                        )
                    }
                }

                items(incomingSnapshots, key = { "snap_${it.peerId}" }) { snap ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "${snap.partnerName}'s Shared Summary",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                CyclePhase.displayLabel(snap.currentPhase) +
                                    (snap.currentCycleDay?.let { " • Day $it" }.orEmpty()),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            snap.nextPeriodStartDay?.let { nextStart ->
                                Text(
                                    "Next period expected ${PeriodDateMath.civilFromDays(nextStart).formatShort()}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // Center column: Month Calendar + Cycle History
            LazyColumn(
                modifier = Modifier.weight(1.25f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    DesktopCycleCalendarCard(
                        year = calYear,
                        month = calMonth,
                        today = today,
                        selectedDay = selectedDay,
                        sortedCycles = sortedCycles,
                        dailyLogs = dailyLogs,
                        predictions = predictions,
                        showFertileWindow = settings.fertileWindowVisible,
                        showCycleDayNumbers = settings.showCycleDayOnCalendar,
                        onPreviousMonth = {
                            val (y, m) = PeriodDateMath.addMonths(calYear, calMonth, -1)
                            calYear = y
                            calMonth = m
                        },
                        onNextMonth = {
                            val (y, m) = PeriodDateMath.addMonths(calYear, calMonth, 1)
                            calYear = y
                            calMonth = m
                        },
                        onJumpToday = {
                            calYear = todayCivil.year
                            calMonth = todayCivil.month
                            selectedDay = today
                        },
                        onDayClick = { day ->
                            if (day <= today) {
                                selectedDay = day
                            }
                        },
                    )
                }

                item {
                    DesktopCycleHistoryCard(
                        history = history,
                        canLog = canLog,
                        onDeleteCycle = { id -> if (canLog) scope.launch { repo.deleteCycle(id) } },
                    )
                }

                item {
                    Text(
                        "Predictions are statistical estimates only — not medical advice or contraception.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }

            // Right column: Live Selected-Day Check-in Editor
            val cycleForSelectedDay =
                remember(cycles, selectedDay) {
                    cycles.filter { it.startEpochDay <= selectedDay }.maxByOrNull { it.startEpochDay }
                }
            DesktopDayCheckInPanel(
                epochDay = selectedDay,
                today = today,
                initialLog = dailyLogs[selectedDay],
                activeCycle = cycleForSelectedDay,
                bbtUnit = settings.bbtUnit,
                canLog = canLog,
                onSaveLog = { updated ->
                    if (!canLog) return@DesktopDayCheckInPanel
                    scope.launch {
                        repo.upsertDailyLog(updated)
                        if (PeriodFlowIntensity.startsCycle(updated.flowIntensity)) {
                            repo.logFlowDay(updated.epochDay, updated.flowIntensity)
                        }
                    }
                },
                onMarkPeriodStart = { if (canLog) scope.launch { repo.startPeriod(selectedDay) } },
                onMarkPeriodEnd = { id -> if (canLog) scope.launch { repo.endPeriod(id, selectedDay) } },
                onConfirmOvulation = { id, day -> if (canLog) scope.launch { repo.confirmOvulation(id, day) } },
                onDeleteLog = { if (canLog) scope.launch { repo.deleteDailyLog(selectedDay) } },
                onPauseTracking = {
                    if (canLog) {
                        scope.launch {
                            repo.updateSettings(settings.copy(trackingMode = CycleTrackingMode.PAUSED))
                        }
                    }
                },
                modifier = Modifier.weight(1.1f).fillMaxHeight(),
            )
        }
    }

    if (showSettingsDialog) {
        DesktopCycleSettingsDialog(
            settings = settings,
            partnerShares = partnerShares,
            repo = repo,
            canLog = canLog,
            canShare = canShare,
            onUpdateSettings = { updated -> if (canLog) scope.launch { repo.updateSettings(updated) } },
            onRevokePartner = { peerId -> if (canShare) scope.launch { repo.revokePartnerShare(peerId) } },
            onDisable = {
                if (canLog) {
                    container.setDesktopPeriodsEnabled(false)
                    enabled = false
                    showSettingsDialog = false
                }
            },
            onClearAll = {
                if (canLog) {
                    scope.launch {
                        repo.clearAllData()
                        showSettingsDialog = false
                    }
                }
            },
            onDismiss = { showSettingsDialog = false },
        )
    }
}

@Composable
private fun DesktopCycleDisabledView(onEnable: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Card(modifier = Modifier.padding(32.dp).widthIn(max = 460.dp)) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(shape = CircleShape, color = Rose.copy(alpha = 0.12f), modifier = Modifier.size(56.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Spa, contentDescription = null, tint = Rose, modifier = Modifier.size(30.dp))
                    }
                }
                Text("Cycle Tracker is Disabled", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    "Disabled by default for privacy. Enable Cycle Tracker to track periods, ovulation, and daily check-ins locally with encrypted storage.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Button(onClick = onEnable) {
                    Text("Enable Cycle Tracker")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopCycleOnboardingView(
    today: Long,
    onComplete: (List<Pair<Long, Long?>>, Int, Int, String) -> Unit,
) {
    var mode by remember { mutableStateOf(CycleTrackingMode.TRACKING) }
    var avgCycle by remember { mutableIntStateOf(28) }
    var avgPeriod by remember { mutableIntStateOf(5) }
    var lastStartOffsetDays by remember { mutableStateOf<Int?>(null) }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Card(modifier = Modifier.padding(32.dp).widthIn(max = 520.dp)) {
            Column(modifier = Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Default.Spa, contentDescription = null, tint = Rose)
                    Text("Set Up Cycle Tracker", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }

                Text("Goal", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(CycleTrackingMode.TRACKING, CycleTrackingMode.TTC).forEach { opt ->
                        FilterChip(
                            selected = mode == opt,
                            onClick = { mode = opt },
                            label = { Text(CycleTrackingMode.displayLabel(opt)) },
                        )
                    }
                }

                Text(
                    "Typical cycle length: ${avgCycle}d   •   Period length: ${avgPeriod}d",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { if (avgCycle > 21) avgCycle-- }) { Text("Cycle −") }
                    OutlinedButton(onClick = { if (avgCycle < 45) avgCycle++ }) { Text("Cycle +") }
                    OutlinedButton(onClick = { if (avgPeriod > 2) avgPeriod-- }) { Text("Period −") }
                    OutlinedButton(onClick = { if (avgPeriod < 10) avgPeriod++ }) { Text("Period +") }
                }

                Text("When did your last period start? (optional)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val presets = listOf(null to "Skip", 0 to "Today", 7 to "1 week ago", 14 to "2 weeks ago", 21 to "3 weeks ago")
                    presets.forEach { (offset, label) ->
                        FilterChip(
                            selected = lastStartOffsetDays == offset,
                            onClick = { lastStartOffsetDays = offset },
                            label = { Text(label) },
                        )
                    }
                }

                Button(
                    onClick = {
                        val pastPeriods =
                            lastStartOffsetDays?.let { offset ->
                                val start = today - offset.toLong()
                                val end = if (offset >= avgPeriod) start + avgPeriod - 1L else null
                                listOf(start to end)
                            }.orEmpty()
                        onComplete(pastPeriods, avgCycle, avgPeriod, mode)
                    },
                ) {
                    Text("Start Tracking")
                }
            }
        }
    }
}

@Composable
private fun DesktopCycleHeader(
    settings: PeriodSettings,
    predictions: CyclePredictions,
    historyCount: Int,
    onBack: (() -> Unit)?,
    onJumpToday: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Apps")
                    }
                }
                Surface(shape = CircleShape, color = Rose.copy(alpha = 0.14f), modifier = Modifier.size(36.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Spa, contentDescription = null, tint = Rose, modifier = Modifier.size(20.dp))
                    }
                }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Cycle Tracker", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Surface(shape = RoundedCornerShape(999.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                            Text(
                                text = CycleTrackingMode.displayLabel(settings.trackingMode),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Text(
                        text =
                            if (predictions.hasHistory) {
                                "Avg cycle ${predictions.learnedCycleLengthDays}d • Avg period ${predictions.learnedPeriodLengthDays}d • $historyCount logged"
                            } else {
                                "All cycle data stays encrypted on this device"
                            },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onJumpToday) {
                    Icon(Icons.Default.Today, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Today")
                }
                OutlinedButton(onClick = onOpenSettings) {
                    Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Settings & Export")
                }
            }
        }
    }
}

@Composable
private fun DesktopCycleStatusCard(
    today: Long,
    activeCycle: PeriodCycleRecord?,
    predictions: CyclePredictions,
    canLog: Boolean,
    onStartPeriod: () -> Unit,
    onEndPeriod: (String) -> Unit,
    onSelectToday: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Rose.copy(alpha = 0.09f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Text(
                    text =
                        when {
                            predictions.isPaused -> "Tracking Paused"
                            !predictions.hasHistory -> "Ready to Track"
                            else -> "Day ${predictions.currentCycleDay ?: "-"}"
                        },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                if (!predictions.isPaused && predictions.hasHistory) {
                    Surface(shape = RoundedCornerShape(999.dp), color = Rose.copy(alpha = 0.16f)) {
                        Text(
                            text = CyclePhase.displayLabel(predictions.currentPhase),
                            style = MaterialTheme.typography.labelMedium,
                            color = Rose,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            if (!predictions.isPaused && predictions.daysUntilNextPeriod != null && predictions.nextPeriodStartDay != null) {
                val nextStart = predictions.nextPeriodStartDay!!
                val nextStr = PeriodDateMath.civilFromDays(nextStart).formatShort()
                Text(
                    text =
                        if (predictions.isOverdue) {
                            "Period is ${predictions.overdueDays} day(s) past estimate ($nextStr)."
                        } else {
                            "Next period in ${predictions.daysUntilNextPeriod} day(s) • $nextStr"
                        },
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else if (!predictions.hasHistory && !predictions.isPaused) {
                Text(
                    "Mark your period start or add today's check-in to start predictions.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (activeCycle != null && activeCycle.isOpen && today >= activeCycle.startEpochDay) {
                    Button(onClick = { onEndPeriod(activeCycle.id) }, enabled = canLog) {
                        Text("Period Ended")
                    }
                } else if (!predictions.isPaused) {
                    Button(onClick = onStartPeriod, enabled = canLog) {
                        Text("Period Started")
                    }
                }
                OutlinedButton(onClick = onSelectToday) {
                    Text("Check In Today")
                }
            }
        }
    }
}

@Composable
private fun DesktopOvulationCard(predictions: CyclePredictions) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Default.FavoriteBorder, contentDescription = null, tint = OvulationAmber, modifier = Modifier.size(18.dp))
                Text(
                    "Ovulation (${OvulationSource.displayLabel(predictions.ovulationSource)})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                "Estimated day: ${PeriodDateMath.civilFromDays(predictions.ovulationDay!!).formatShort()}",
                style = MaterialTheme.typography.bodyMedium,
            )
            val fwStart = predictions.fertileWindowStartDay
            val fwEnd = predictions.fertileWindowEndDay
            if (fwStart != null && fwEnd != null) {
                Text(
                    "Fertile window: ${PeriodDateMath.civilFromDays(fwStart).formatShort()} – ${PeriodDateMath.civilFromDays(fwEnd).formatShort()}",
                    color = FertileTeal,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                )
            }
            Text(
                "Pregnancy chance today: ${ConceptionProbability.displayLabel(predictions.conceptionProbability)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DesktopTodaySummaryCard(
    todayLog: DailyCycleLog?,
    bbtUnit: String,
    isSelected: Boolean,
    onEditToday: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onEditToday),
        colors =
            CardDefaults.cardColors(
                containerColor =
                    if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
            ),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Today's Check-in", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (isSelected) "Editing" else "Tap to edit",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (todayLog == null) {
                Text(
                    "Nothing logged for today yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = formatLogSummaryLine(todayLog, bbtUnit),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun DesktopRecentLogsCard(
    recentLogs: List<DailyCycleLog>,
    today: Long,
    selectedDay: Long,
    bbtUnit: String,
    onSelectDay: (Long) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Recent Check-ins", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            recentLogs.forEach { log ->
                val isSel = log.epochDay == selectedDay
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color =
                        if (isSel) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onSelectDay(log.epochDay) },
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        val dayTitle =
                            if (log.epochDay == today) {
                                "Today (${PeriodDateMath.civilFromDays(log.epochDay).formatShort()})"
                            } else {
                                PeriodDateMath.civilFromDays(log.epochDay).formatMedium()
                            }
                        Text(dayTitle, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            formatLogSummaryLine(log, bbtUnit),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopCycleCalendarCard(
    year: Int,
    month: Int,
    today: Long,
    selectedDay: Long,
    sortedCycles: List<PeriodCycleRecord>,
    dailyLogs: Map<Long, DailyCycleLog>,
    predictions: CyclePredictions,
    showFertileWindow: Boolean,
    showCycleDayNumbers: Boolean,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onJumpToday: () -> Unit,
    onDayClick: (Long) -> Unit,
) {
    val cells = remember(year, month) { PeriodDateMath.monthGridDays(year, month) }
    val todayCivil = remember(today) { PeriodDateMath.civilFromDays(today) }
    val isCurrentMonth = year == todayCivil.year && month == todayCivil.month

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onPreviousMonth) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
                    }
                    Text("${PeriodDateMath.monthName(month)} $year", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!isCurrentMonth) {
                        TextButton(onClick = onJumpToday) { Text("Today") }
                    }
                    IconButton(onClick = onNextMonth) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                WeekdayHeaders.forEach { label ->
                    Text(
                        text = label,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            cells.chunked(7).forEach { week ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    week.forEach { day ->
                        if (day == null) {
                            Box(modifier = Modifier.weight(1f).aspectRatio(1.1f))
                        } else {
                            DesktopCalendarDayCell(
                                day = day,
                                today = today,
                                isSelected = day == selectedDay,
                                sortedCycles = sortedCycles,
                                log = dailyLogs[day],
                                predictions = predictions,
                                showFertileWindow = showFertileWindow,
                                showCycleDayNumbers = showCycleDayNumbers,
                                onClick = { onDayClick(day) },
                                modifier = Modifier.weight(1f).aspectRatio(1.1f),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CalendarLegendItem(Rose, "Period")
                CalendarLegendItem(PredictedRose, "Predicted")
                if (showFertileWindow) {
                    CalendarLegendItem(FertileTeal, "Fertile")
                    CalendarLegendItem(OvulationAmber, "Ovulation")
                }
                CalendarLegendItem(MaterialTheme.colorScheme.primary, "Has log")
            }
        }
    }
}

@Composable
private fun DesktopCalendarDayCell(
    day: Long,
    today: Long,
    isSelected: Boolean,
    sortedCycles: List<PeriodCycleRecord>,
    log: DailyCycleLog?,
    predictions: CyclePredictions,
    showFertileWindow: Boolean,
    showCycleDayNumbers: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isLoggedPeriod =
        sortedCycles.any { rec ->
            val end = rec.endEpochDay ?: (rec.startEpochDay + predictions.learnedPeriodLengthDays - 1L)
            day in rec.startEpochDay..end
        } ||
            (log != null && PeriodFlowIntensity.startsCycle(log.flowIntensity))
    val predStart = predictions.nextPeriodStartDay
    val predEnd = predictions.nextPeriodEndDay
    val isPredicted = !isLoggedPeriod && !predictions.isPaused && predStart != null && predEnd != null && day in predStart..predEnd
    val isOv = showFertileWindow && !predictions.isPaused && predictions.ovulationDay == day
    val fwStart = predictions.fertileWindowStartDay
    val fwEnd = predictions.fertileWindowEndDay
    val isFertile = showFertileWindow && !predictions.isPaused && fwStart != null && fwEnd != null && day in fwStart..fwEnd

    val bg =
        when {
            isLoggedPeriod -> Rose.copy(alpha = 0.22f)
            isPredicted -> PredictedRose.copy(alpha = 0.26f)
            isOv -> OvulationAmber.copy(alpha = 0.26f)
            isFertile -> FertileTeal.copy(alpha = 0.16f)
            else -> Color.Transparent
        }
    val isFuture = day > today
    val cycleDayNum =
        if (showCycleDayNumbers && !isFuture) {
            sortedCycles.lastOrNull { it.startEpochDay <= day }?.let { (day - it.startEpochDay + 1L).toInt() }
        } else {
            null
        }

    Box(
        modifier =
            modifier
                .padding(2.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(bg)
                .then(
                    when {
                        isSelected -> Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                        day == today -> Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                        else -> Modifier
                    },
                ).clickable(enabled = !isFuture, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = PeriodDateMath.civilFromDays(day).day.toString(),
                fontSize = 13.sp,
                fontWeight = if (day == today || isLoggedPeriod || isSelected) FontWeight.Bold else FontWeight.Normal,
                color =
                    if (isFuture && !isPredicted && !isOv && !isFertile) {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (log != null) {
                    Box(modifier = Modifier.size(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                }
                if (cycleDayNum != null && cycleDayNum in 1..45) {
                    Text(
                        text = "D$cycleDayNum",
                        fontSize = 8.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun CalendarLegendItem(
    color: Color,
    label: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DesktopCycleHistoryCard(
    history: List<CycleHistoryEntry>,
    canLog: Boolean,
    onDeleteCycle: (String) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Cycle History", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (history.isEmpty()) {
                Text(
                    "No past cycles recorded yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                history.forEach { entry ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                val startStr = PeriodDateMath.civilFromDays(entry.record.startEpochDay).formatMedium()
                                val endStr = entry.record.endEpochDay?.let { PeriodDateMath.civilFromDays(it).formatShort() } ?: "Ongoing"
                                Text("$startStr – $endStr", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    "Period ${entry.periodLengthDays}d" + (entry.cycleLengthDays?.let { " • Cycle ${it}d" }.orEmpty()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (canLog) {
                                IconButton(onClick = { onDeleteCycle(entry.record.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete cycle")
                                }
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
private fun DesktopDayCheckInPanel(
    epochDay: Long,
    today: Long,
    initialLog: DailyCycleLog?,
    activeCycle: PeriodCycleRecord?,
    bbtUnit: String,
    canLog: Boolean,
    onSaveLog: (DailyCycleLog) -> Unit,
    onMarkPeriodStart: () -> Unit,
    onMarkPeriodEnd: (String) -> Unit,
    onConfirmOvulation: (String, Long) -> Unit,
    onDeleteLog: () -> Unit,
    onPauseTracking: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val unitSuffix = if (bbtUnit == BbtUnit.FAHRENHEIT) "°F" else "°C"
    var flow by remember(epochDay, initialLog) { mutableStateOf(initialLog?.flowIntensity ?: PeriodFlowIntensity.NONE) }
    var symptoms by remember(epochDay, initialLog) { mutableStateOf(initialLog?.symptoms ?: emptySet()) }
    var moods by remember(epochDay, initialLog) { mutableStateOf(initialLog?.moods ?: emptySet()) }
    var medications by remember(epochDay, initialLog) { mutableStateOf(initialLog?.medications ?: emptySet()) }
    var lhResult by remember(epochDay, initialLog) { mutableStateOf(initialLog?.ovulationTestResult ?: OvulationTestResult.NONE) }
    var cervicalMucus by remember(epochDay, initialLog) { mutableStateOf(initialLog?.cervicalMucus ?: CervicalMucusType.NONE) }
    var intimacy by remember(epochDay, initialLog) { mutableStateOf(initialLog?.intimacyType ?: IntimacyType.NONE) }
    var pregnancyTest by remember(epochDay, initialLog) { mutableStateOf(initialLog?.pregnancyTestResult ?: PregnancyTestResult.NONE) }
    var bbtText by remember(epochDay, initialLog, bbtUnit) {
        mutableStateOf(
            initialLog?.bbtCelsius?.let { c ->
                val v = if (bbtUnit == BbtUnit.FAHRENHEIT) PeriodDateMath.celsiusToFahrenheit(c) else c
                v.toString()
            }.orEmpty(),
        )
    }
    var notes by remember(epochDay, initialLog) { mutableStateOf(initialLog?.notes.orEmpty()) }
    var savedBanner by remember(epochDay) { mutableStateOf(false) }

    Card(modifier = modifier) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    val dateTitle = PeriodDateMath.civilFromDays(epochDay).formatMedium()
                    Text(
                        text = if (epochDay == today) "Today · $dateTitle" else dateTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (initialLog != null) "Update check-in" else "Daily check-in",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (initialLog != null && canLog) {
                    TextButton(onClick = onDeleteLog) {
                        Text("Clear")
                    }
                }
            }
            HorizontalDivider()

            // Scrollable form body
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                EditorSection(title = "Quick Actions", icon = Icons.Default.Bolt) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = onMarkPeriodStart, enabled = canLog) { Text("Period Started") }
                        if (activeCycle != null && activeCycle.isOpen && epochDay >= activeCycle.startEpochDay) {
                            OutlinedButton(onClick = { onMarkPeriodEnd(activeCycle.id) }, enabled = canLog) { Text("Period Ended") }
                        }
                        if (activeCycle != null && epochDay >= activeCycle.startEpochDay) {
                            OutlinedButton(onClick = { onConfirmOvulation(activeCycle.id, epochDay) }, enabled = canLog) { Text("Mark Ovulation") }
                        }
                    }
                }

                EditorSection(
                    title = "Period Flow",
                    icon = Icons.Default.WaterDrop,
                    subtitle = "Pick Spotting for just a few drops — it won't start a new period.",
                ) {
                    ChipRow(PeriodFlowIntensity.ALL, flow, PeriodFlowIntensity::displayLabel) { flow = it }
                }

                EditorSection(title = "How You Feel", icon = Icons.Default.Mood) {
                    Text("Mood", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                    MultiChipRow(PeriodMood.ALL, moods, PeriodMood::displayLabel) { opt ->
                        moods = if (opt in moods) moods - opt else moods + opt
                    }
                    Text("Symptoms", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                    MultiChipRow(PeriodSymptom.ALL, symptoms, PeriodSymptom::displayLabel) { opt ->
                        symptoms = if (opt in symptoms) symptoms - opt else symptoms + opt
                    }
                }

                EditorSection(
                    title = "Fertility & Tests",
                    icon = Icons.Default.FavoriteBorder,
                    subtitle = "Optional — kept private on this device",
                ) {
                    Text("Ovulation Test (strip or digital)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                    ChipRow(OvulationTestResult.ALL, lhResult, OvulationTestResult::displayLabel) { lhResult = it }

                    OutlinedTextField(
                        value = bbtText,
                        onValueChange = { bbtText = it },
                        label = { Text("Morning Temp ($unitSuffix)") },
                        supportingText = { Text("Take right when you wake up") },
                        placeholder = { Text(if (bbtUnit == BbtUnit.FAHRENHEIT) "e.g. 97.8" else "e.g. 36.55") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Text("Discharge", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                    ChipRow(CervicalMucusType.ALL, cervicalMucus, CervicalMucusType::displayLabel) { cervicalMucus = it }

                    Text("Sex / Intimacy", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                    ChipRow(IntimacyType.ALL, intimacy, IntimacyType::displayLabel) { intimacy = it }

                    Text("Pregnancy Test", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                    ChipRow(PregnancyTestResult.ALL, pregnancyTest, PregnancyTestResult::displayLabel) { pregnancyTest = it }
                }

                EditorSection(title = "Meds & Notes", icon = Icons.Default.Medication) {
                    Text("Meds & Vitamins", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium)
                    MultiChipRow(PeriodMedication.ALL, medications, PeriodMedication::displayLabel) { opt ->
                        medications = if (opt in medications) medications - opt else medications + opt
                    }
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notes (only you can see this)") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // Sticky footer
            HorizontalDivider()
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (savedBanner) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = FertileTeal, modifier = Modifier.size(16.dp))
                            Text("Saved", style = MaterialTheme.typography.labelMedium, color = FertileTeal)
                        }
                    } else {
                        Spacer(modifier = Modifier.size(1.dp))
                    }
                    Button(
                        enabled = canLog,
                        onClick = {
                            if (!canLog) return@Button
                            val parsedBbt = bbtText.trim().toDoubleOrNull()
                            val bbtCelsius =
                                parsedBbt?.let { v ->
                                    if (bbtUnit == BbtUnit.FAHRENHEIT) PeriodDateMath.fahrenheitToCelsius(v) else v
                                }
                            onSaveLog(
                                DailyCycleLog(
                                    epochDay = epochDay,
                                    flowIntensity = flow,
                                    symptoms = symptoms,
                                    moods = moods,
                                    medications = medications,
                                    ovulationTestResult = lhResult,
                                    bbtCelsius = bbtCelsius,
                                    cervicalMucus = cervicalMucus,
                                    intimacyType = intimacy,
                                    pregnancyTestResult = pregnancyTest,
                                    notes = notes.trim(),
                                ),
                            )
                            savedBanner = true
                            if (pregnancyTest == PregnancyTestResult.POSITIVE) {
                                onPauseTracking()
                            }
                        },
                    ) {
                        Text(if (canLog) "Save Check-in" else "Read-only")
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorSection(
    title: String,
    icon: ImageVector,
    subtitle: String? = null,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(17.dp))
                Column {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (!subtitle.isNullOrBlank()) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipRow(
    options: List<String>,
    selected: String,
    labelOf: (String) -> String,
    onSelect: (String) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { opt ->
            FilterChip(
                selected = selected == opt,
                onClick = { onSelect(opt) },
                label = { Text(labelOf(opt)) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MultiChipRow(
    options: List<String>,
    selected: Set<String>,
    labelOf: (String) -> String,
    onToggle: (String) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { opt ->
            FilterChip(
                selected = opt in selected,
                onClick = { onToggle(opt) },
                label = { Text(labelOf(opt)) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopCycleSettingsDialog(
    settings: PeriodSettings,
    partnerShares: List<PartnerShareConfig>,
    repo: PeriodRepository,
    canLog: Boolean,
    canShare: Boolean,
    onUpdateSettings: (PeriodSettings) -> Unit,
    onRevokePartner: (String) -> Unit,
    onDisable: () -> Unit,
    onClearAll: () -> Unit,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var copiedNotice by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier.widthIn(min = 500.dp, max = 620.dp).heightIn(max = 680.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("Cycle Settings", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            "All data stays encrypted on this device",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }
                HorizontalDivider()

                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val modeHint =
                        when (settings.trackingMode) {
                            CycleTrackingMode.TTC -> "Highlights fertile days, ovulation tests, and morning temp shifts."
                            CycleTrackingMode.PAUSED -> "Pauses cycle predictions and reminders while keeping your history."
                            else -> "Predicts upcoming periods and optional fertile windows."
                        }
                    EditorSection(title = "Tracking Goal", icon = Icons.Default.Spa, subtitle = modeHint) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CycleTrackingMode.ALL.forEach { mode ->
                                FilterChip(
                                    selected = settings.trackingMode == mode,
                                    onClick = { onUpdateSettings(settings.copy(trackingMode = mode)) },
                                    label = { Text(CycleTrackingMode.displayLabel(mode)) },
                                )
                            }
                        }
                    }

                    EditorSection(title = "Cycle & Predictions", icon = Icons.Default.CalendarMonth) {
                        DesktopStepperRow(
                            label = "Typical cycle length",
                            subtitle = "Days from one period start to the next",
                            value = settings.averageCycleLengthDays,
                            range = 21..45,
                            onChange = { onUpdateSettings(settings.copy(averageCycleLengthDays = it)) },
                        )
                        DesktopStepperRow(
                            label = "Typical period length",
                            subtitle = "Days of bleeding per cycle",
                            value = settings.averagePeriodLengthDays,
                            range = 2..10,
                            onChange = { onUpdateSettings(settings.copy(averagePeriodLengthDays = it)) },
                        )
                        DesktopStepperRow(
                            label = "Days after ovulation",
                            subtitle = "Luteal phase (usually 12–16 days)",
                            value = settings.lutealPhaseLengthDays,
                            range = 10..17,
                            onChange = { onUpdateSettings(settings.copy(lutealPhaseLengthDays = it)) },
                        )
                        SettingsToggleRow(
                            label = "Learn from my history",
                            subtitle = "Adjust predictions automatically from past cycles",
                            checked = settings.autoLearnFromHistory,
                            onCheckedChange = { onUpdateSettings(settings.copy(autoLearnFromHistory = it)) },
                        )
                    }

                    EditorSection(title = "Display & Units", icon = Icons.Default.Tune) {
                        SettingsToggleRow(
                            label = "Show fertile window & ovulation",
                            checked = settings.fertileWindowVisible,
                            onCheckedChange = { onUpdateSettings(settings.copy(fertileWindowVisible = it)) },
                        )
                        SettingsToggleRow(
                            label = "Show cycle day numbers on calendar",
                            checked = settings.showCycleDayOnCalendar,
                            onCheckedChange = { onUpdateSettings(settings.copy(showCycleDayOnCalendar = it)) },
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Temperature unit", style = MaterialTheme.typography.bodyMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = settings.bbtUnit == BbtUnit.CELSIUS,
                                    onClick = { onUpdateSettings(settings.copy(bbtUnit = BbtUnit.CELSIUS)) },
                                    label = { Text("Celsius (°C)") },
                                )
                                FilterChip(
                                    selected = settings.bbtUnit == BbtUnit.FAHRENHEIT,
                                    onClick = { onUpdateSettings(settings.copy(bbtUnit = BbtUnit.FAHRENHEIT)) },
                                    label = { Text("Fahrenheit (°F)") },
                                )
                            }
                        }
                    }

                    EditorSection(title = "Reminders", icon = Icons.Default.Notifications) {
                        SettingsToggleRow(
                            label = "Period reminders",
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
                            SettingsToggleRow(
                                label = "Late period check-in",
                                checked = settings.lateReminderEnabled,
                                onCheckedChange = { onUpdateSettings(settings.copy(lateReminderEnabled = it)) },
                            )
                        }
                        SettingsToggleRow(
                            label = "Fertile window reminder",
                            checked = settings.ovulationReminderEnabled,
                            onCheckedChange = { onUpdateSettings(settings.copy(ovulationReminderEnabled = it)) },
                        )
                        SettingsToggleRow(
                            label = "Daily check-in reminder",
                            subtitle = "Morning prompt to log your day",
                            checked = settings.dailyLogReminderEnabled,
                            onCheckedChange = { onUpdateSettings(settings.copy(dailyLogReminderEnabled = it)) },
                        )
                        SettingsToggleRow(
                            label = "Discreet notifications",
                            subtitle = "Shows generic check-in text",
                            checked = settings.discreetNotifications,
                            onCheckedChange = { onUpdateSettings(settings.copy(discreetNotifications = it)) },
                        )
                    }

                    if (partnerShares.isNotEmpty()) {
                        EditorSection(title = "Partner Sharing", icon = Icons.Default.Lock) {
                            partnerShares.forEach { share ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            share.displayName.ifBlank { share.peerId },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Text(
                                            PartnerShareScope.displayLabel(share.shareScope),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    TextButton(onClick = { onRevokePartner(share.peerId) }) {
                                        Text("Revoke", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }

                    EditorSection(title = "Export & Privacy", icon = Icons.Default.FolderOpen) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(repo.exportCsv()))
                                    copiedNotice = "CSV copied to clipboard"
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text("Copy CSV") }
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(repo.exportSnapshotJson()))
                                    copiedNotice = "JSON copied to clipboard"
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text("Copy JSON") }
                        }
                        copiedNotice?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = FertileTeal)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onDisable, modifier = Modifier.weight(1f)) {
                                Text("Disable Cycle Tracker")
                            }
                            OutlinedButton(
                                onClick = { confirmClear = true },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Clear All Data")
                            }
                        }
                    }
                }

                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Button(onClick = onDismiss) { Text("Done") }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear all cycle data?") },
            text = { Text("This permanently deletes all logged cycles, daily check-ins, and settings on this device.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmClear = false
                        onClearAll()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("Delete Everything") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun SettingsToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun DesktopStepperRow(
    label: String,
    subtitle: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilledTonalIconButton(
                onClick = { if (value > range.first) onChange(value - 1) },
                enabled = value > range.first,
                modifier = Modifier.size(30.dp),
            ) {
                Icon(Icons.Default.Remove, contentDescription = "Decrease", modifier = Modifier.size(16.dp))
            }
            Text("${value}d", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            FilledTonalIconButton(
                onClick = { if (value < range.last) onChange(value + 1) },
                enabled = value < range.last,
                modifier = Modifier.size(30.dp),
            ) {
                Icon(Icons.Default.Add, contentDescription = "Increase", modifier = Modifier.size(16.dp))
            }
        }
    }
}

private fun formatLogSummaryLine(
    log: DailyCycleLog,
    bbtUnit: String,
): String {
    val parts =
        buildList {
            if (log.flowIntensity != PeriodFlowIntensity.NONE) {
                add("Flow: ${PeriodFlowIntensity.displayLabel(log.flowIntensity)}")
            }
            if (log.ovulationTestResult != OvulationTestResult.NONE) {
                add("Ovulation test: ${OvulationTestResult.displayLabel(log.ovulationTestResult)}")
            }
            log.bbtCelsius?.let { c ->
                val value = if (bbtUnit == BbtUnit.FAHRENHEIT) PeriodDateMath.celsiusToFahrenheit(c) else c
                val unit = if (bbtUnit == BbtUnit.FAHRENHEIT) "°F" else "°C"
                add("Temp: $value$unit")
            }
            if (log.moods.isNotEmpty()) {
                add(log.moods.joinToString(", ", transform = PeriodMood::displayLabel))
            }
            if (log.symptoms.isNotEmpty()) {
                add(log.symptoms.joinToString(", ", transform = PeriodSymptom::displayLabel))
            }
            if (log.medications.isNotEmpty()) {
                add(log.medications.joinToString(", ", transform = PeriodMedication::displayLabel))
            }
            if (log.notes.isNotBlank()) {
                add("\"${log.notes}\"")
            }
        }
    return if (parts.isEmpty()) "Check-in saved" else parts.joinToString(" • ")
}
