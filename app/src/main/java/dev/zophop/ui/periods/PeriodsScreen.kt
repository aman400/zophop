@file:Suppress("MatchingDeclarationName")

package dev.zophop.ui.periods

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.components.BiometricAuthHelper
import dev.zophop.core.ui.miniapp.MiniAppScreenContribution
import dev.zophop.plugin.api.miniapp.MiniAppRegistry
import dev.zophop.plugin.periods.BbtAnalysis
import dev.zophop.plugin.periods.ConceptionProbability
import dev.zophop.plugin.periods.CycleFlag
import dev.zophop.plugin.periods.CyclePhase
import dev.zophop.plugin.periods.CycleTrackingMode
import dev.zophop.plugin.periods.OvulationSource
import dev.zophop.plugin.periods.PeriodDateMath
import dev.zophop.plugin.periods.PeriodRepository
import dev.zophop.plugin.periods.PeriodsMiniAppPlugin
import dev.zophop.worker.PeriodReminderScheduler
import kotlinx.coroutines.launch
import java.util.Calendar

val LocalOpenPeriodLogRequest = androidx.compose.runtime.compositionLocalOf { false }
val LocalConsumePeriodLogRequest = androidx.compose.runtime.staticCompositionLocalOf<() -> Unit> { {} }

class PeriodsScreenContribution(
    private val repository: PeriodRepository,
) : MiniAppScreenContribution {
    override val appId: String = PeriodsMiniAppPlugin.APP_ID
    override val routeId: String = "periods"
    override val title: String = "Cycle Tracker"

    @Composable
    override fun Screen(
        onBack: () -> Unit,
        modifier: Modifier,
    ) {
        PeriodsScreen(
            repository = repository,
            onBack = onBack,
            modifier = modifier,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PeriodsScreen(
    repository: PeriodRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val cycles by repository.cycles.collectAsState()
    val dailyLogs by repository.dailyLogs.collectAsState()
    val settings by repository.settings.collectAsState()
    val predictions by repository.predictions.collectAsState()
    val history by repository.historyEntries.collectAsState()
    val partnerShares by repository.partnerShares.collectAsState()
    val incomingSnapshots by repository.incomingPartnerSnapshots.collectAsState()

    var isHydrated by remember(repository) { mutableStateOf(false) }
    LaunchedEffect(repository) {
        repository.hydrateIfNeeded()
        isHydrated = true
    }

    var unlocked by remember { mutableStateOf(false) }
    val today = remember { repository.todayEpochDay() }
    val todayCivil = remember(today) { PeriodDateMath.civilFromDays(today) }

    var selectedTab by remember { mutableIntStateOf(0) }
    var calYear by remember { mutableIntStateOf(todayCivil.year) }
    var calMonth by remember { mutableIntStateOf(todayCivil.month) }
    var logSheetDay by remember { mutableStateOf<Long?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var showDesktopPermissions by remember { mutableStateOf(false) }
    var showPausePrompt by remember { mutableStateOf(false) }

    val openPeriodLogRequested = LocalOpenPeriodLogRequest.current
    val consumeOpenPeriodLogRequest = LocalConsumePeriodLogRequest.current
    val isReadyForNotificationLog = isHydrated && (!settings.biometricLockEnabled || unlocked)
    LaunchedEffect(openPeriodLogRequested, isReadyForNotificationLog) {
        if (openPeriodLogRequested && isReadyForNotificationLog) {
            selectedTab = 0
            logSheetDay = today
            consumeOpenPeriodLogRequest()
        }
    }

    val activeCycle = remember(cycles) { cycles.maxByOrNull { it.startEpochDay } }

    if (!isHydrated) {
        Scaffold(
            modifier = modifier,
            topBar = {
                TopAppBar(
                    title = { Text("Cycle Tracker") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                )
            },
        ) { padding ->
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.material3.CircularProgressIndicator()
            }
        }
    } else if (settings.biometricLockEnabled && !unlocked) {
        Scaffold(
            modifier = modifier,
            topBar = {
                TopAppBar(
                    title = { Text("Cycle Tracker") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                )
            },
        ) { padding ->
            Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                    Text("Cycle Tracker is locked", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Button(
                        onClick = {
                            BiometricAuthHelper.requestBiometricUnlock(
                                context = context,
                                title = "Unlock Cycle Tracker",
                                subtitle = "Authenticate to view your private cycle data",
                                onSuccess = { unlocked = true },
                            )
                        },
                    ) {
                        Text("Unlock")
                    }
                }
            }
        }
        return
    }

    // First-run onboarding wizard
    if (!settings.onboardingCompleted) {
        CycleOnboardingScreen(
            onComplete = { pastStartDays, avgCycle, avgPeriod, mode, reminders, bioLock ->
                scope.launch {
                    if (!MiniAppRegistry.isEnabled(PeriodsMiniAppPlugin.APP_ID)) {
                        setPeriodsEnabled(context, true)
                    }
                    repository.seedOnboardingCycles(
                        pastPeriods =
                            pastStartDays.map { start ->
                                val inferredEnd = start + avgPeriod - 1L
                                start to if (inferredEnd > today) null else inferredEnd
                            },
                        averageCycleLengthDays = avgCycle,
                        averagePeriodLengthDays = avgPeriod,
                        trackingMode = mode,
                        remindersEnabled = reminders,
                        biometricLockEnabled = bioLock,
                    )
                }
            },
            onBack = onBack,
            modifier = modifier,
        )
        return
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Cycle Tracker") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showDesktopPermissions = true }) {
                        Icon(Icons.Default.Computer, contentDescription = "Desktop Permissions")
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { logSheetDay = today }) {
                Icon(Icons.Default.Add, contentDescription = "Log today")
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Today") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Calendar") })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Insights") })
            }

            when (selectedTab) {
                0 ->
                    TodayTab(
                        today = today,
                        activeCycle = activeCycle,
                        todayLog = dailyLogs[today],
                        predictions = predictions,
                        showFertileWindow = settings.fertileWindowVisible,
                        bbtUnit = settings.bbtUnit,
                        incomingSnapshots = incomingSnapshots,
                        onStartPeriod = { scope.launch { repository.startPeriod(today) } },
                        onEndPeriod = { id -> scope.launch { repository.endPeriod(id, today) } },
                        onLogToday = { logSheetDay = today },
                    )
                1 ->
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item {
                            PeriodCalendarView(
                                year = calYear,
                                month = calMonth,
                                todayEpochDay = today,
                                cycles = cycles,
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
                                onJumpToToday = {
                                    calYear = todayCivil.year
                                    calMonth = todayCivil.month
                                },
                                onDayClick = { day ->
                                    if (day <= today) {
                                        logSheetDay = day
                                    }
                                },
                            )
                        }
                    }
                else ->
                    InsightsTab(
                        predictions = predictions,
                        history = history,
                        dailyLogs = dailyLogs,
                        bbtUnit = settings.bbtUnit,
                        onOpenLog = { day ->
                            if (day <= today) {
                                logSheetDay = day
                            }
                        },
                        onDeleteCycle = { id -> scope.launch { repository.deleteCycle(id) } },
                        onExportCsv = { shareText(context, "Cycle Tracker CSV", repository.exportCsv()) },
                    )
            }
        }
    }

    logSheetDay?.let { targetDay ->
        val cycleForDay =
            remember(cycles, targetDay) {
                cycles.filter { it.startEpochDay <= targetDay }.maxByOrNull { it.startEpochDay }
            }
        PeriodLogSheet(
            epochDay = targetDay,
            initialLog = dailyLogs[targetDay],
            activeCycle = cycleForDay,
            bbtUnit = settings.bbtUnit,
            onSaveLog = { updated ->
                logSheetDay = null
                scope.launch {
                    repository.upsertDailyLog(updated)
                    if (dev.zophop.plugin.periods.PeriodFlowIntensity.startsCycle(updated.flowIntensity)) {
                        repository.logFlowDay(updated.epochDay, updated.flowIntensity)
                    }
                }
            },
            onMarkPeriodStart = {
                logSheetDay = null
                scope.launch { repository.startPeriod(targetDay) }
            },
            onMarkPeriodEnd = { cycleId ->
                logSheetDay = null
                scope.launch { repository.endPeriod(cycleId, targetDay) }
            },
            onConfirmOvulation = { cycleId, ovDay ->
                logSheetDay = null
                scope.launch { repository.confirmOvulation(cycleId, ovDay) }
            },
            onDeleteLog = {
                logSheetDay = null
                scope.launch { repository.deleteDailyLog(targetDay) }
            },
            onPromptPauseForPositiveTest = { showPausePrompt = true },
            onDismiss = { logSheetDay = null },
        )
    }

    if (showSettings) {
        PeriodSettingsSheet(
            settings = settings,
            partnerShares = partnerShares,
            onUpdateSettings = { updated -> scope.launch { repository.updateSettings(updated) } },
            onToggleBiometricLock = { enable ->
                BiometricAuthHelper.requestBiometricUnlock(
                    context = context,
                    title = if (enable) "Enable Biometric Lock" else "Disable Biometric Lock",
                    subtitle = "Confirm your identity to update Cycle Tracker security",
                    onSuccess = {
                        unlocked = true
                        scope.launch { repository.updateSettings(settings.copy(biometricLockEnabled = enable)) }
                    },
                )
            },
            onRevokePartner = { peerId -> scope.launch { repository.revokePartnerShare(peerId) } },
            onExportCsv = { shareText(context, "Cycle Tracker CSV", repository.exportCsv()) },
            onExportJson = { shareText(context, "Cycle Tracker Backup JSON", repository.exportSnapshotJson()) },
            onDisableApp = {
                showSettings = false
                setPeriodsEnabled(context, false)
                PeriodReminderScheduler.cancelAll(context)
                onBack()
            },
            onClearAllData = {
                showSettings = false
                scope.launch { repository.clearAllData() }
            },
            onDismiss = { showSettings = false },
        )
    }

    if (showDesktopPermissions) {
        dev.zophop.ui.p2p.MiniAppCompanionPermissionsSheet(
            appId = PeriodsMiniAppPlugin.APP_ID,
            appDisplayName = "Cycle Tracker",
            onDismiss = { showDesktopPermissions = false },
        )
    }

    if (showPausePrompt) {
        AlertDialog(
            onDismissRequest = { showPausePrompt = false },
            title = { Text("Pause cycle predictions?") },
            text = { Text("You logged a positive pregnancy test. Would you like to pause period and ovulation reminders?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPausePrompt = false
                        scope.launch { repository.updateSettings(settings.copy(trackingMode = CycleTrackingMode.PAUSED)) }
                    },
                ) {
                    Text("Pause")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPausePrompt = false }) { Text("Keep Tracking") }
            },
        )
    }
}

@Composable
private fun TodayTab(
    today: Long,
    activeCycle: dev.zophop.plugin.periods.PeriodCycleRecord?,
    todayLog: dev.zophop.plugin.periods.DailyCycleLog?,
    predictions: dev.zophop.plugin.periods.CyclePredictions,
    showFertileWindow: Boolean,
    bbtUnit: String,
    incomingSnapshots: List<dev.zophop.plugin.periods.SharedCycleSnapshot>,
    onStartPeriod: () -> Unit,
    onEndPeriod: (String) -> Unit,
    onLogToday: () -> Unit,
) {
    val canShowOvulation = showFertileWindow && !predictions.isPaused && predictions.hasHistory
    val ovulationDay = predictions.ovulationDay

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "hero_status", contentType = "hero_status") {
            CycleStatusHeroCard(
                today = today,
                activeCycle = activeCycle,
                predictions = predictions,
                onStartPeriod = onStartPeriod,
                onEndPeriod = onEndPeriod,
                onLogToday = onLogToday,
            )
        }

        if (canShowOvulation && ovulationDay != null) {
            item(key = "ovulation_summary", contentType = "ovulation_summary") {
                OvulationSummaryCard(
                    predictions = predictions,
                    ovulationDay = ovulationDay,
                    onLogToday = onLogToday,
                )
            }
        }

        item(key = "today_log_summary", contentType = "today_log_summary") {
            TodayLogSummaryCard(
                todayLog = todayLog,
                bbtUnit = bbtUnit,
                onLogToday = onLogToday,
            )
        }

        items(
            items = incomingSnapshots,
            key = { "partner_${it.peerId}" },
            contentType = { "partner_snapshot" },
        ) { snap ->
            PartnerSummaryCard(snap)
        }
    }
}

@Composable
private fun CycleStatusHeroCard(
    today: Long,
    activeCycle: dev.zophop.plugin.periods.PeriodCycleRecord?,
    predictions: dev.zophop.plugin.periods.CyclePredictions,
    onStartPeriod: () -> Unit,
    onEndPeriod: (String) -> Unit,
    onLogToday: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = PeriodRoseColor.copy(alpha = 0.10f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.Spa, contentDescription = null, tint = PeriodRoseColor)
                Text(
                    text = cycleHeroTitle(predictions),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
            val (subtitleText, isAlert) = cycleHeroSubtitle(predictions)
            Text(
                text = subtitleText,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isAlert) PeriodRoseColor else MaterialTheme.colorScheme.onSurface,
            )
            if (predictions.isStaleOpenPeriod) {
                Text(
                    "Your open period is longer than usual — tap End Period if it has finished.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (activeCycle != null && activeCycle.isOpen && today >= activeCycle.startEpochDay) {
                    Button(onClick = { onEndPeriod(activeCycle.id) }) {
                        Text("End Period")
                    }
                } else if (!predictions.isPaused) {
                    Button(onClick = onStartPeriod) {
                        Text("Start Period")
                    }
                }
                OutlinedButton(onClick = onLogToday) {
                    Text("Log Today")
                }
            }
        }
    }
}

private fun cycleHeroTitle(predictions: dev.zophop.plugin.periods.CyclePredictions): String =
    when {
        predictions.isPaused -> "Tracking Paused"
        !predictions.hasHistory -> "Ready to Track"
        else -> "Day ${predictions.currentCycleDay ?: "-"} • ${CyclePhase.displayLabel(predictions.currentPhase)}"
    }

private fun cycleHeroSubtitle(predictions: dev.zophop.plugin.periods.CyclePredictions): Pair<String, Boolean> {
    val earliest = predictions.earliestNextPeriodStartDay
    val latest = predictions.latestNextPeriodStartDay
    val nextStart = predictions.nextPeriodStartDay
    return when {
        predictions.isPaused ->
            "Predictions and reminders are paused. Your history remains safely stored." to false
        !predictions.hasHistory ->
            "Log your period start date to generate cycle and ovulation estimates." to false
        predictions.isOverdue -> {
            val plural = if (predictions.overdueDays == 1) "" else "s"
            "Period is ${predictions.overdueDays} day$plural past estimate." to true
        }
        predictions.isIrregular && earliest != null && latest != null ->
            "Next period window: ${PeriodDateMath.civilFromDays(earliest).formatShort()} – " +
                PeriodDateMath.civilFromDays(latest).formatShort() to false
        predictions.daysUntilNextPeriod != null && nextStart != null ->
            "Next period in ${predictions.daysUntilNextPeriod} days (${PeriodDateMath.civilFromDays(nextStart).formatShort()})" to false
        else -> "" to false
    }
}

@Composable
private fun OvulationSummaryCard(
    predictions: dev.zophop.plugin.periods.CyclePredictions,
    ovulationDay: Long,
    onLogToday: () -> Unit,
) {
    val fertStart = predictions.fertileWindowStartDay
    val fertEnd = predictions.fertileWindowEndDay
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Ovulation & Fertility", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                AssistChip(
                    onClick = onLogToday,
                    label = { Text(OvulationSource.displayLabel(predictions.ovulationSource)) },
                )
            }
            Text(
                "Ovulation: ${PeriodDateMath.civilFromDays(ovulationDay).formatShort()}",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (fertStart != null && fertEnd != null) {
                Text(
                    "Fertile window: ${PeriodDateMath.civilFromDays(fertStart).formatShort()} – " +
                        PeriodDateMath.civilFromDays(fertEnd).formatShort(),
                    style = MaterialTheme.typography.bodySmall,
                    color = FertileTealColor,
                )
            }
            Text(
                "Chance of conception today: ${ConceptionProbability.displayLabel(predictions.conceptionProbability)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun TodayLogSummaryCard(
    todayLog: dev.zophop.plugin.periods.DailyCycleLog?,
    bbtUnit: String,
    onLogToday: () -> Unit,
) {
    val hasContent = todayLog != null && todayLog.hasAnyContent
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Today's Log", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = onLogToday) {
                    Text(if (hasContent) "Edit" else "Add Entry")
                }
            }
            if (!hasContent) {
                EmptyTodayLogContent(onLogToday = onLogToday)
            } else {
                PopulatedTodayLogContent(
                    log = todayLog,
                    bbtUnit = bbtUnit,
                    onLogToday = onLogToday,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyTodayLogContent(onLogToday: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "No entry logged for today yet. Tap below to record flow, ovulation, mood, or symptoms.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("Flow", "Temp / Tests", "Mood", "Symptoms").forEach { prompt ->
                AssistChip(onClick = onLogToday, label = { Text("+ $prompt") })
            }
        }
    }
}

@Composable
private fun PopulatedTodayLogContent(
    log: dev.zophop.plugin.periods.DailyCycleLog,
    bbtUnit: String,
    onLogToday: () -> Unit,
) {
    val fertilityTags =
        buildList {
            if (log.ovulationTestResult != dev.zophop.plugin.periods.OvulationTestResult.NONE) {
                add("Ovulation test: ${dev.zophop.plugin.periods.OvulationTestResult.displayLabel(log.ovulationTestResult)}")
            }
            log.bbtCelsius?.let { c -> add("Temp: ${PeriodDateMath.formatTemperature(c, bbtUnit)}") }
            if (log.cervicalMucus != dev.zophop.plugin.periods.CervicalMucusType.NONE) {
                add("Discharge: ${dev.zophop.plugin.periods.CervicalMucusType.displayLabel(log.cervicalMucus)}")
            }
        }
    val privateTags =
        buildList {
            if (log.intimacyType != dev.zophop.plugin.periods.IntimacyType.NONE) {
                add("Intimacy: ${dev.zophop.plugin.periods.IntimacyType.displayLabel(log.intimacyType)}")
            }
            if (log.pregnancyTestResult != dev.zophop.plugin.periods.PregnancyTestResult.NONE) {
                add("Test: ${dev.zophop.plugin.periods.PregnancyTestResult.displayLabel(log.pregnancyTestResult)}")
            }
        }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (log.flowIntensity != dev.zophop.plugin.periods.PeriodFlowIntensity.NONE) {
            LogCategoryRow(
                label = "Flow",
                items = listOf(dev.zophop.plugin.periods.PeriodFlowIntensity.displayLabel(log.flowIntensity)),
                onClick = onLogToday,
            )
        }
        if (fertilityTags.isNotEmpty()) {
            LogCategoryRow(label = "Fertility & Ovulation", items = fertilityTags, onClick = onLogToday)
        }
        if (log.moods.isNotEmpty()) {
            LogCategoryRow(
                label = "Mood",
                items = log.moods.sorted().map { dev.zophop.plugin.periods.PeriodMood.displayLabel(it) },
                onClick = onLogToday,
            )
        }
        if (log.symptoms.isNotEmpty()) {
            LogCategoryRow(
                label = "Symptoms",
                items = log.symptoms.sorted().map { dev.zophop.plugin.periods.PeriodSymptom.displayLabel(it) },
                onClick = onLogToday,
            )
        }
        if (log.medications.isNotEmpty()) {
            LogCategoryRow(
                label = "Medications",
                items = log.medications.sorted().map { dev.zophop.plugin.periods.PeriodMedication.displayLabel(it) },
                onClick = onLogToday,
            )
        }
        if (privateTags.isNotEmpty()) {
            LogCategoryRow(label = "Private Health", items = privateTags, onClick = onLogToday)
        }
        if (log.notes.isNotBlank()) {
            androidx.compose.material3.Surface(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Notes", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(log.notes, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LogCategoryRow(
    label: String,
    items: List<String>,
    onClick: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items.forEach { tag ->
                AssistChip(onClick = onClick, label = { Text(tag) })
            }
        }
    }
}

@Composable
private fun PartnerSummaryCard(snap: dev.zophop.plugin.periods.SharedCycleSnapshot) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${snap.partnerName}'s Shared Summary", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "${CyclePhase.displayLabel(snap.currentPhase)}" + (snap.currentCycleDay?.let { " • Day $it" }.orEmpty()),
                style = MaterialTheme.typography.bodyMedium,
            )
            snap.nextPeriodStartDay?.let { start ->
                Text("Next period est.: ${PeriodDateMath.civilFromDays(start).formatShort()}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun InsightsTab(
    predictions: dev.zophop.plugin.periods.CyclePredictions,
    history: List<dev.zophop.plugin.periods.CycleHistoryEntry>,
    dailyLogs: Map<Long, dev.zophop.plugin.periods.DailyCycleLog>,
    bbtUnit: String,
    onOpenLog: (Long) -> Unit,
    onDeleteCycle: (String) -> Unit,
    onExportCsv: () -> Unit,
) {
    val sortedLogs =
        remember(dailyLogs) {
            dailyLogs.values.filter { it.hasAnyContent }.sortedByDescending { it.epochDay }
        }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatCard("Avg Cycle", "${predictions.learnedCycleLengthDays}d", Modifier.weight(1f))
                StatCard("Avg Period", "${predictions.learnedPeriodLengthDays}d", Modifier.weight(1f))
                StatCard("Luteal", "${predictions.learnedLutealLengthDays}d", Modifier.weight(1f))
                StatCard("Variation", "±${predictions.cycleVariabilityDays}d", Modifier.weight(1f))
            }
        }

        if (predictions.bbtAnalysis.readings.size >= 2) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Morning Temp Trend", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        BbtChart(predictions.bbtAnalysis, bbtUnit)
                        predictions.bbtAnalysis.coverlineCelsius?.let { cov ->
                            Text(
                                "Baseline temp: ${PeriodDateMath.formatTemperature(cov, bbtUnit)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        item(key = "header_cycle_history", contentType = "section_header") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Cycle History", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = onExportCsv) { Text("Export CSV") }
            }
        }

        items(
            items = history,
            key = { it.record.id },
            contentType = { "cycle_history" },
        ) { entry ->
            val (dateRangeText, meta) =
                remember(entry) {
                    val startStr = PeriodDateMath.civilFromDays(entry.record.startEpochDay).formatMedium()
                    val endStr = entry.record.endEpochDay?.let { PeriodDateMath.civilFromDays(it).formatShort() } ?: "Ongoing"
                    val metaText =
                        buildList {
                            add("Period ${entry.periodLengthDays}d")
                            entry.cycleLengthDays?.let { add("Cycle ${it}d") }
                            entry.follicularLengthDays?.let { add("Follicular ${it}d") }
                            entry.lutealLengthDays?.let { add("Luteal ${it}d") }
                            if (entry.flag != CycleFlag.NORMAL) add(entry.flag)
                        }.joinToString(" • ")
                    "$startStr – $endStr" to metaText
                }
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(dateRangeText, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { onDeleteCycle(entry.record.id) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete cycle")
                    }
                }
            }
        }

        item(key = "header_past_logs", contentType = "section_header") {
            Text(
                text = "Past Logs",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        if (sortedLogs.isEmpty()) {
            item(key = "empty_past_logs", contentType = "empty_state") {
                Text(
                    text = "No daily logs recorded yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(
                items = sortedLogs,
                key = { "log_${it.epochDay}" },
                contentType = { "daily_log_entry" },
            ) { log ->
                PastLogEntryCard(
                    log = log,
                    bbtUnit = bbtUnit,
                    onClick = { onOpenLog(log.epochDay) },
                )
            }
        }

        item(key = "insights_disclaimer", contentType = "disclaimer") {
            Text(
                text = "Predictions and fertile windows are statistical estimates only — not medical advice and not a reliable form of contraception.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun PastLogEntryCard(
    log: dev.zophop.plugin.periods.DailyCycleLog,
    bbtUnit: String,
    onClick: () -> Unit,
) {
    val summary =
        remember(log, bbtUnit) {
            buildList {
                if (log.flowIntensity != dev.zophop.plugin.periods.PeriodFlowIntensity.NONE) {
                    add(dev.zophop.plugin.periods.PeriodFlowIntensity.displayLabel(log.flowIntensity))
                }
                if (log.ovulationTestResult != dev.zophop.plugin.periods.OvulationTestResult.NONE) {
                    add("LH: ${dev.zophop.plugin.periods.OvulationTestResult.displayLabel(log.ovulationTestResult)}")
                }
                log.bbtCelsius?.let { c -> add(PeriodDateMath.formatTemperature(c, bbtUnit)) }
                if (log.cervicalMucus != dev.zophop.plugin.periods.CervicalMucusType.NONE) {
                    add(dev.zophop.plugin.periods.CervicalMucusType.displayLabel(log.cervicalMucus))
                }
                if (log.moods.isNotEmpty()) add("${log.moods.size} mood${if (log.moods.size == 1) "" else "s"}")
                if (log.symptoms.isNotEmpty()) add("${log.symptoms.size} symptom${if (log.symptoms.size == 1) "" else "s"}")
                if (log.medications.isNotEmpty()) add("${log.medications.size} med${if (log.medications.size == 1) "" else "s"}")
            }.joinToString(" • ")
        }
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = PeriodDateMath.civilFromDays(log.epochDay).formatMedium(),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            if (summary.isNotBlank()) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (log.notes.isNotBlank()) {
                Text(
                    text = log.notes,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun StatCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier) {
        Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun BbtChart(
    analysis: BbtAnalysis,
    @Suppress("UNUSED_PARAMETER") bbtUnit: String,
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val coverColor = OvulationAmberColor
    Canvas(modifier = Modifier.fillMaxWidth().height(110.dp)) {
        val temps = analysis.readings.map { it.second }
        val minT = (temps.minOrNull() ?: 36.0) - 0.1
        val maxT = (temps.maxOrNull() ?: 37.0) + 0.1
        val span = (maxT - minT).coerceAtLeast(0.2)
        val stepX = if (analysis.readings.size > 1) size.width / (analysis.readings.size - 1) else size.width

        analysis.coverlineCelsius?.let { cov ->
            val y = size.height - ((cov - minT) / span).toFloat() * size.height
            drawLine(
                color = coverColor,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 3f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
            )
        }

        val points =
            analysis.readings.mapIndexed { idx, (_, temp) ->
                val x = idx * stepX
                val y = size.height - ((temp - minT) / span).toFloat() * size.height
                Offset(x, y)
            }
        for (i in 0 until points.lastIndex) {
            drawLine(color = lineColor, start = points[i], end = points[i + 1], strokeWidth = 4f)
        }
        points.forEach { pt ->
            drawCircle(color = lineColor, radius = 6f, center = pt)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CycleOnboardingScreen(
    onComplete: (pastStartDays: List<Long>, avgCycle: Int, avgPeriod: Int, mode: String, reminders: Boolean, bioLock: Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var mode by remember { mutableStateOf(CycleTrackingMode.TRACKING) }
    var avgCycle by remember { mutableIntStateOf(28) }
    var avgPeriod by remember { mutableIntStateOf(5) }
    var pastDates by remember { mutableStateOf<List<Long>>(emptyList()) }
    var reminders by remember { mutableStateOf(true) }
    var bioLock by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Set Up Cycle Tracker") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.Spa, contentDescription = null, tint = PeriodRoseColor, modifier = Modifier.size(40.dp))
                    Text("Private Cycle & Ovulation Tracking", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "All data is encrypted on your device. Partner sharing is strictly opt-in, and notifications use discreet wording by default.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                Text("What is your goal?", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(CycleTrackingMode.TRACKING, CycleTrackingMode.TTC).forEach { opt ->
                        FilterChip(
                            selected = mode == opt,
                            onClick = { mode = opt },
                            label = { Text(CycleTrackingMode.displayLabel(opt)) },
                        )
                    }
                }
            }
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Typical cycle length: ${avgCycle}d", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { if (avgCycle > 21) avgCycle-- }) { Text("−") }
                        OutlinedButton(onClick = { if (avgCycle < 45) avgCycle++ }) { Text("+") }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Typical period length: ${avgPeriod}d", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { if (avgPeriod > 2) avgPeriod-- }) { Text("−") }
                        OutlinedButton(onClick = { if (avgPeriod < 10) avgPeriod++ }) { Text("+") }
                    }
                }
            }
            item {
                Text("Past period dates (optional)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "Add 1–3 recent period start dates for immediate predictions, or skip and log later.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    pastDates.sorted().forEach { d ->
                        AssistChip(
                            onClick = { pastDates = pastDates - d },
                            label = { Text("${PeriodDateMath.civilFromDays(d).formatMedium()} ×") },
                        )
                    }
                    if (pastDates.size < 3) {
                        OutlinedButton(
                            onClick = {
                                val cal = Calendar.getInstance()
                                val dialog =
                                    DatePickerDialog(
                                        context,
                                        { _, y, m, d ->
                                            val picked = PeriodDateMath.daysFromCivil(y.toLong(), m + 1, d)
                                            if (picked <= PeriodDateMath.todayEpochDay() && picked !in pastDates) {
                                                pastDates = pastDates + picked
                                            }
                                        },
                                        cal.get(Calendar.YEAR),
                                        cal.get(Calendar.MONTH),
                                        cal.get(Calendar.DAY_OF_MONTH),
                                    )
                                dialog.datePicker.maxDate = System.currentTimeMillis()
                                dialog.show()
                            },
                        ) {
                            Text("Add Date")
                        }
                    }
                }
            }
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Discreet reminders", style = MaterialTheme.typography.bodyMedium)
                    androidx.compose.material3.Switch(checked = reminders, onCheckedChange = { reminders = it })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Require biometric lock", style = MaterialTheme.typography.bodyMedium)
                    androidx.compose.material3.Switch(checked = bioLock, onCheckedChange = { bioLock = it })
                }
            }
            item {
                Button(
                    onClick = { onComplete(pastDates, avgCycle, avgPeriod, mode, reminders, bioLock) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (pastDates.isEmpty()) "Skip Past Dates & Start" else "Start Tracking")
                }
            }
        }
    }
}

fun setPeriodsEnabled(
    context: Context,
    enabled: Boolean,
) {
    MiniAppRegistry.setEnabled(PeriodsMiniAppPlugin.APP_ID, enabled)
    val prefs = context.getSharedPreferences(dev.zophop.ZopHopApplication.MINI_APP_PREFS_NAME, Context.MODE_PRIVATE)
    val enabledSet =
        prefs.getStringSet(dev.zophop.ZopHopApplication.KEY_ENABLED_MINI_APPS, emptySet()).orEmpty().toMutableSet()
    val disabledSet =
        prefs.getStringSet(dev.zophop.ZopHopApplication.KEY_DISABLED_MINI_APPS, emptySet()).orEmpty().toMutableSet()
    if (enabled) {
        enabledSet.add(PeriodsMiniAppPlugin.APP_ID)
        disabledSet.remove(PeriodsMiniAppPlugin.APP_ID)
    } else {
        enabledSet.remove(PeriodsMiniAppPlugin.APP_ID)
        disabledSet.add(PeriodsMiniAppPlugin.APP_ID)
    }
    prefs
        .edit()
        .putStringSet(dev.zophop.ZopHopApplication.KEY_ENABLED_MINI_APPS, enabledSet)
        .putStringSet(dev.zophop.ZopHopApplication.KEY_DISABLED_MINI_APPS, disabledSet)
        .apply()
}

private fun shareText(
    context: Context,
    subject: String,
    body: String,
) {
    val intent =
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
        }
    context.startActivity(Intent.createChooser(intent, subject))
}
