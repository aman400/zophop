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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.desktop.DesktopAppContainer
import dev.zophop.plugin.api.miniapp.MiniAppRegistry
import dev.zophop.plugin.periods.BbtUnit
import dev.zophop.plugin.periods.CervicalMucusType
import dev.zophop.plugin.periods.ConceptionProbability
import dev.zophop.plugin.periods.CyclePhase
import dev.zophop.plugin.periods.CycleTrackingMode
import dev.zophop.plugin.periods.DailyCycleLog
import dev.zophop.plugin.periods.OvulationSource
import dev.zophop.plugin.periods.OvulationTestResult
import dev.zophop.plugin.periods.PeriodDateMath
import dev.zophop.plugin.periods.PeriodFlowIntensity
import dev.zophop.plugin.periods.PeriodSymptom
import dev.zophop.plugin.periods.PeriodsMiniAppPlugin
import kotlinx.coroutines.launch

private val Rose = Color(0xFFE11D48)
private val PredictedRose = Color(0xFFFDA4AF)
private val FertileTeal = Color(0xFF0D9488)
private val OvulationAmber = Color(0xFFD97706)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopCycleTrackerPane(container: DesktopAppContainer) {
    val repo = container.periodsRepository
    val scope = rememberCoroutineScope()
    val cycles by repo.cycles.collectAsState()
    val dailyLogs by repo.dailyLogs.collectAsState()
    val settings by repo.settings.collectAsState()
    val predictions by repo.predictions.collectAsState()
    val history by repo.historyEntries.collectAsState()
    val incomingSnapshots by repo.incomingPartnerSnapshots.collectAsState()

    var enabled by remember { mutableStateOf(MiniAppRegistry.isEnabled(PeriodsMiniAppPlugin.APP_ID)) }
    val today = remember { repo.todayEpochDay() }
    val todayCivil = remember(today) { PeriodDateMath.civilFromDays(today) }
    var calYear by remember { mutableIntStateOf(todayCivil.year) }
    var calMonth by remember { mutableIntStateOf(todayCivil.month) }
    var editingDay by remember { mutableStateOf<Long?>(null) }

    var isHydrated by remember(repo) { mutableStateOf(false) }
    LaunchedEffect(repo) {
        repo.hydrateIfNeeded()
        isHydrated = true
    }

    if (!isHydrated) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            androidx.compose.material3.CircularProgressIndicator()
        }
        return
    }

    if (!enabled) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Card(modifier = Modifier.padding(32.dp)) {
                Column(
                    modifier = Modifier.padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Default.Spa, contentDescription = null, tint = Rose, modifier = Modifier.size(44.dp))
                    Text("Cycle Tracker is Disabled", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "Disabled by default for privacy. Enable Cycle Tracker to start tracking periods and ovulation locally with encrypted storage.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Button(
                        onClick = {
                            container.setDesktopPeriodsEnabled(true)
                            enabled = true
                        },
                    ) {
                        Text("Enable Cycle Tracker")
                    }
                }
            }
        }
        return
    }

    if (!settings.onboardingCompleted) {
        var mode by remember { mutableStateOf(CycleTrackingMode.TRACKING) }
        var avgCycle by remember { mutableIntStateOf(28) }
        var avgPeriod by remember { mutableIntStateOf(5) }
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Card(modifier = Modifier.padding(32.dp)) {
                Column(modifier = Modifier.padding(28.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Set Up Cycle Tracker", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(CycleTrackingMode.TRACKING, CycleTrackingMode.TTC).forEach { opt ->
                            FilterChip(
                                selected = mode == opt,
                                onClick = { mode = opt },
                                label = { Text(CycleTrackingMode.displayLabel(opt)) },
                            )
                        }
                    }
                    Text("Typical cycle length: ${avgCycle}d   •   Period length: ${avgPeriod}d")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { if (avgCycle > 21) avgCycle-- }) { Text("Cycle −") }
                        OutlinedButton(onClick = { if (avgCycle < 45) avgCycle++ }) { Text("Cycle +") }
                        OutlinedButton(onClick = { if (avgPeriod > 2) avgPeriod-- }) { Text("Period −") }
                        OutlinedButton(onClick = { if (avgPeriod < 10) avgPeriod++ }) { Text("Period +") }
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                repo.seedOnboardingCycles(
                                    pastPeriods = emptyList(),
                                    averageCycleLengthDays = avgCycle,
                                    averagePeriodLengthDays = avgPeriod,
                                    trackingMode = mode,
                                )
                            }
                        },
                    ) {
                        Text("Start Tracking")
                    }
                }
            }
        }
        return
    }

    val activeCycle = remember(cycles) { cycles.maxByOrNull { it.startEpochDay } }

    Row(modifier = Modifier.fillMaxSize().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        // Left column: Status + Ovulation + Partner summary + Controls
        LazyColumn(modifier = Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Rose.copy(alpha = 0.10f)), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Spa, contentDescription = null, tint = Rose)
                            Text(
                                text =
                                    when {
                                        predictions.isPaused -> "Tracking Paused"
                                        !predictions.hasHistory -> "Ready to Track"
                                        else -> "Day ${predictions.currentCycleDay ?: "-"} • ${CyclePhase.displayLabel(predictions.currentPhase)}"
                                    },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        if (!predictions.isPaused && predictions.daysUntilNextPeriod != null && predictions.nextPeriodStartDay != null) {
                            Text(
                                if (predictions.isOverdue) {
                                    "Period is ${predictions.overdueDays}d past estimate."
                                } else {
                                    "Next period in ${predictions.daysUntilNextPeriod}d (${PeriodDateMath.civilFromDays(predictions.nextPeriodStartDay!!).formatShort()})"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (activeCycle != null && activeCycle.isOpen && today >= activeCycle.startEpochDay) {
                                Button(onClick = { scope.launch { repo.endPeriod(activeCycle.id, today) } }) {
                                    Text("End Period")
                                }
                            } else if (!predictions.isPaused) {
                                Button(onClick = { scope.launch { repo.startPeriod(today) } }) {
                                    Text("Start Period")
                                }
                            }
                            OutlinedButton(onClick = { editingDay = today }) { Text("Log Today") }
                        }
                    }
                }
            }

            if (settings.fertileWindowVisible && !predictions.isPaused && predictions.ovulationDay != null) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "Ovulation (${OvulationSource.displayLabel(predictions.ovulationSource)})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text("Date: ${PeriodDateMath.civilFromDays(predictions.ovulationDay!!).formatShort()}")
                            if (predictions.fertileWindowStartDay != null && predictions.fertileWindowEndDay != null) {
                                Text(
                                    "Fertile: ${PeriodDateMath.civilFromDays(predictions.fertileWindowStartDay!!).formatShort()} – " +
                                        PeriodDateMath.civilFromDays(predictions.fertileWindowEndDay!!).formatShort(),
                                    color = FertileTeal,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Text(
                                "Conception chance today: ${ConceptionProbability.displayLabel(predictions.conceptionProbability)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Settings", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Discreet notifications", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = settings.discreetNotifications,
                                onCheckedChange = { scope.launch { repo.updateSettings(settings.copy(discreetNotifications = it)) } },
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Show fertile window", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = settings.fertileWindowVisible,
                                onCheckedChange = { scope.launch { repo.updateSettings(settings.copy(fertileWindowVisible = it)) } },
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                container.setDesktopPeriodsEnabled(false)
                                enabled = false
                            },
                        ) {
                            Text("Disable Cycle Tracker")
                        }
                    }
                }
            }

            items(incomingSnapshots, key = { "snap_${it.peerId}" }) { snap ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("${snap.partnerName}'s Shared Summary", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text("${CyclePhase.displayLabel(snap.currentPhase)}" + (snap.currentCycleDay?.let { " • Day $it" }.orEmpty()))
                    }
                }
            }
        }

        // Right column: Calendar + History
        LazyColumn(modifier = Modifier.weight(1.3f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = {
                                val (y, m) = PeriodDateMath.addMonths(calYear, calMonth, -1)
                                calYear = y
                                calMonth = m
                            }) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
                            }
                            Text("${PeriodDateMath.monthName(calMonth)} $calYear", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            IconButton(onClick = {
                                val (y, m) = PeriodDateMath.addMonths(calYear, calMonth, 1)
                                calYear = y
                                calMonth = m
                            }) {
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                            }
                        }
                        val cells = remember(calYear, calMonth) { PeriodDateMath.monthGridDays(calYear, calMonth) }
                        cells.chunked(7).forEach { week ->
                            Row(modifier = Modifier.fillMaxWidth()) {
                                week.forEach { day ->
                                    if (day == null) {
                                        Box(modifier = Modifier.weight(1f).aspectRatio(1.1f))
                                    } else {
                                        val isPeriod =
                                            cycles.any { rec ->
                                                val end = rec.endEpochDay ?: (rec.startEpochDay + predictions.learnedPeriodLengthDays - 1L)
                                                day in rec.startEpochDay..end
                                            }
                                        val isPredicted =
                                            !isPeriod &&
                                                !predictions.isPaused &&
                                                predictions.nextPeriodStartDay != null &&
                                                predictions.nextPeriodEndDay != null &&
                                                day in predictions.nextPeriodStartDay!!..predictions.nextPeriodEndDay!!
                                        val isOv = settings.fertileWindowVisible && !predictions.isPaused && predictions.ovulationDay == day
                                        val isFertile =
                                            settings.fertileWindowVisible &&
                                                !predictions.isPaused &&
                                                predictions.fertileWindowStartDay != null &&
                                                predictions.fertileWindowEndDay != null &&
                                                day in predictions.fertileWindowStartDay!!..predictions.fertileWindowEndDay!!
                                        val bg =
                                            when {
                                                isPeriod -> Rose.copy(alpha = 0.22f)
                                                isPredicted -> PredictedRose.copy(alpha = 0.25f)
                                                isOv -> OvulationAmber.copy(alpha = 0.25f)
                                                isFertile -> FertileTeal.copy(alpha = 0.16f)
                                                else -> Color.Transparent
                                            }
                                        val isFuture = day > today
                                        Box(
                                            modifier =
                                                Modifier
                                                    .weight(1f)
                                                    .aspectRatio(1.1f)
                                                    .padding(2.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(bg)
                                                    .then(
                                                        if (day == today) {
                                                            Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                                                        } else {
                                                            Modifier
                                                        },
                                                    ).clickable(enabled = !isFuture) { editingDay = day },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = PeriodDateMath.civilFromDays(day).day.toString(),
                                                fontSize = 13.sp,
                                                fontWeight = if (day == today || isPeriod) FontWeight.Bold else FontWeight.Normal,
                                                color =
                                                    if (isFuture && !isPeriod && !isOv && !isFertile) {
                                                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurface
                                                    },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Text("Cycle History", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            items(history, key = { it.record.id }) { entry ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            val startStr = PeriodDateMath.civilFromDays(entry.record.startEpochDay).formatMedium()
                            val endStr = entry.record.endEpochDay?.let { PeriodDateMath.civilFromDays(it).formatShort() } ?: "Ongoing"
                            Text("$startStr – $endStr", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text("Period ${entry.periodLengthDays}d" + (entry.cycleLengthDays?.let { " • Cycle ${it}d" }.orEmpty()), style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = { scope.launch { repo.deleteCycle(entry.record.id) } }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete cycle")
                        }
                    }
                }
            }
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "Predictions are statistical estimates only — not medical advice or contraception.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    editingDay?.let { day ->
        val existing = dailyLogs[day]
        var flow by remember(day) { mutableStateOf(existing?.flowIntensity ?: PeriodFlowIntensity.NONE) }
        var lh by remember(day) { mutableStateOf(existing?.ovulationTestResult ?: OvulationTestResult.NONE) }
        var mucus by remember(day) { mutableStateOf(existing?.cervicalMucus ?: CervicalMucusType.NONE) }
        var symptoms by remember(day) { mutableStateOf(existing?.symptoms ?: emptySet()) }
        var bbtText by remember(day) {
            mutableStateOf(
                existing?.bbtCelsius?.let { c ->
                    if (settings.bbtUnit == BbtUnit.FAHRENHEIT) PeriodDateMath.celsiusToFahrenheit(c).toString() else c.toString()
                }.orEmpty(),
            )
        }
        var notes by remember(day) { mutableStateOf(existing?.notes.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editingDay = null },
            title = { Text(PeriodDateMath.civilFromDays(day).formatMedium()) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PeriodFlowIntensity.ALL.forEach { opt ->
                            FilterChip(selected = flow == opt, onClick = { flow = opt }, label = { Text(PeriodFlowIntensity.displayLabel(opt)) })
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OvulationTestResult.ALL.forEach { opt ->
                            FilterChip(selected = lh == opt, onClick = { lh = opt }, label = { Text("LH: ${OvulationTestResult.displayLabel(opt)}") })
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CervicalMucusType.ALL.forEach { opt ->
                            FilterChip(selected = mucus == opt, onClick = { mucus = opt }, label = { Text(CervicalMucusType.displayLabel(opt)) })
                        }
                    }
                    OutlinedTextField(value = bbtText, onValueChange = { bbtText = it }, label = { Text("BBT") }, singleLine = true)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        PeriodSymptom.ALL.take(6).forEach { opt ->
                            val sel = opt in symptoms
                            FilterChip(
                                selected = sel,
                                onClick = { symptoms = if (sel) symptoms - opt else symptoms + opt },
                                label = { Text(PeriodSymptom.displayLabel(opt)) },
                            )
                        }
                    }
                    OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Private notes") })
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        editingDay = null
                        val parsed = bbtText.trim().toDoubleOrNull()
                        val c = parsed?.let { if (settings.bbtUnit == BbtUnit.FAHRENHEIT) PeriodDateMath.fahrenheitToCelsius(it) else it }
                        scope.launch {
                            repo.upsertDailyLog(
                                DailyCycleLog(
                                    epochDay = day,
                                    flowIntensity = flow,
                                    ovulationTestResult = lh,
                                    cervicalMucus = mucus,
                                    bbtCelsius = c,
                                    symptoms = symptoms,
                                    notes = notes.trim(),
                                ),
                            )
                            if (PeriodFlowIntensity.startsCycle(flow)) {
                                repo.logFlowDay(day, flow)
                            }
                        }
                    },
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editingDay = null }) { Text("Cancel") } },
        )
    }
}
