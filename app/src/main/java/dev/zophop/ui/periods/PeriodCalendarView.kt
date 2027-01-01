package dev.zophop.ui.periods

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.plugin.periods.CyclePredictions
import dev.zophop.plugin.periods.DailyCycleLog
import dev.zophop.plugin.periods.OvulationTestResult
import dev.zophop.plugin.periods.PeriodCycleRecord
import dev.zophop.plugin.periods.PeriodDateMath
import dev.zophop.plugin.periods.PeriodFlowIntensity

private val WEEKDAY_LABELS = listOf("S", "M", "T", "W", "T", "F", "S")
val PeriodRoseColor = Color(0xFFE11D48)
val PeriodPredictedColor = Color(0xFFFDA4AF)
val FertileTealColor = Color(0xFF0D9488)
val OvulationAmberColor = Color(0xFFD97706)

@Composable
fun PeriodCalendarView(
    year: Int,
    month: Int,
    todayEpochDay: Long,
    cycles: List<PeriodCycleRecord>,
    dailyLogs: Map<Long, DailyCycleLog>,
    predictions: CyclePredictions,
    showFertileWindow: Boolean,
    showCycleDayNumbers: Boolean,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onJumpToToday: () -> Unit,
    onDayClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cells = remember(year, month) { PeriodDateMath.monthGridDays(year, month) }
    val todayCivil = remember(todayEpochDay) { PeriodDateMath.civilFromDays(todayEpochDay) }
    val isCurrentMonth = todayCivil.year == year && todayCivil.month == month
    val sortedCycles = remember(cycles) { cycles.sortedBy { it.startEpochDay } }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(onClick = onPreviousMonth) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "${PeriodDateMath.monthName(month)} $year",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!isCurrentMonth) {
                    TextButton(onClick = onJumpToToday) {
                        Text("Today")
                    }
                }
                IconButton(onClick = onNextMonth) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            WEEKDAY_LABELS.forEach { label ->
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
                        Box(modifier = Modifier.weight(1f).aspectRatio(1f))
                    } else {
                        val visualState =
                            computeDayVisualState(
                                day = day,
                                todayEpochDay = todayEpochDay,
                                sortedCycles = sortedCycles,
                                log = dailyLogs[day],
                                predictions = predictions,
                                showFertileWindow = showFertileWindow,
                                showCycleDayNumbers = showCycleDayNumbers,
                            )
                        CalendarDayCell(
                            state = visualState,
                            onClick = { onDayClick(day) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        ) {
            CalendarLegendDot(PeriodRoseColor, "Period")
            CalendarLegendDot(PeriodPredictedColor, "Predicted")
            if (showFertileWindow) {
                CalendarLegendDot(FertileTealColor, "Fertile")
                CalendarLegendDot(OvulationAmberColor, "Ovulation")
            }
        }
    }
}

private data class CalendarDayVisualState(
    val dayNumber: Int,
    val isToday: Boolean,
    val isFuture: Boolean,
    val isLoggedPeriod: Boolean,
    val isPredictedPeriod: Boolean,
    val isOvulation: Boolean,
    val isFertile: Boolean,
    val cycleDayNumber: Int?,
    val hasDot: Boolean,
    val hasLhPeak: Boolean,
)

private fun computeDayVisualState(
    day: Long,
    todayEpochDay: Long,
    sortedCycles: List<PeriodCycleRecord>,
    log: DailyCycleLog?,
    predictions: CyclePredictions,
    showFertileWindow: Boolean,
    showCycleDayNumbers: Boolean,
): CalendarDayVisualState {
    val isLoggedPeriod =
        sortedCycles.any { rec ->
            val end = rec.endEpochDay ?: (rec.startEpochDay + predictions.learnedPeriodLengthDays.toLong() - 1L)
            day in rec.startEpochDay..end
        } ||
            (log != null && PeriodFlowIntensity.startsCycle(log.flowIntensity))
    val predStart = predictions.nextPeriodStartDay
    val predEnd = predictions.nextPeriodEndDay
    val isPredictedPeriod =
        !isLoggedPeriod && !predictions.isPaused && predStart != null && predEnd != null && day in predStart..predEnd
    val isOvulation =
        showFertileWindow &&
            !predictions.isPaused &&
            (predictions.ovulationDay == day || sortedCycles.any { it.confirmedOvulationEpochDay == day })
    val fertStart = predictions.fertileWindowStartDay
    val fertEnd = predictions.fertileWindowEndDay
    val isFertile =
        showFertileWindow &&
            !predictions.isPaused &&
            !isLoggedPeriod &&
            fertStart != null &&
            fertEnd != null &&
            day in fertStart..fertEnd
    val cycleDayNumber =
        if (showCycleDayNumbers) {
            sortedCycles
                .lastOrNull { it.startEpochDay <= day }
                ?.let { (day - it.startEpochDay + 1L).toInt() }
                ?.takeIf { it in 1..60 }
        } else {
            null
        }
    return CalendarDayVisualState(
        dayNumber = PeriodDateMath.civilFromDays(day).day,
        isToday = day == todayEpochDay,
        isFuture = day > todayEpochDay,
        isLoggedPeriod = isLoggedPeriod,
        isPredictedPeriod = isPredictedPeriod,
        isOvulation = isOvulation,
        isFertile = isFertile,
        cycleDayNumber = cycleDayNumber,
        hasDot = log.hasIndicatorDot(),
        hasLhPeak = log?.ovulationTestResult == OvulationTestResult.PEAK,
    )
}

private fun DailyCycleLog?.hasIndicatorDot(): Boolean =
    this != null &&
        (
            symptoms.isNotEmpty() ||
                moods.isNotEmpty() ||
                bbtCelsius != null ||
                ovulationTestResult != OvulationTestResult.NONE ||
                notes.isNotBlank() ||
                flowIntensity == PeriodFlowIntensity.SPOTTING
        )

@Composable
private fun CalendarDayCell(
    state: CalendarDayVisualState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor =
        when {
            state.isLoggedPeriod -> PeriodRoseColor.copy(alpha = 0.22f)
            state.isPredictedPeriod -> PeriodPredictedColor.copy(alpha = 0.25f)
            state.isOvulation -> OvulationAmberColor.copy(alpha = 0.24f)
            state.isFertile -> FertileTealColor.copy(alpha = 0.16f)
            else -> Color.Transparent
        }
    val textColor =
        when {
            state.isLoggedPeriod -> PeriodRoseColor
            state.isOvulation -> OvulationAmberColor
            state.isFertile -> FertileTealColor
            state.isFuture -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
            else -> MaterialTheme.colorScheme.onSurface
        }
    Box(
        modifier =
            modifier
                .aspectRatio(1f)
                .padding(2.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(bgColor)
                .then(
                    if (state.isToday) {
                        Modifier.border(
                            width = 1.5.dp,
                            color = MaterialTheme.colorScheme.primary,
                            shape = RoundedCornerShape(10.dp),
                        )
                    } else {
                        Modifier
                    },
                ).clickable(enabled = !state.isFuture, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = state.dayNumber.toString(),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (state.isToday || state.isLoggedPeriod || state.isOvulation) FontWeight.Bold else FontWeight.Normal,
                color = textColor,
            )
            state.cycleDayNumber?.let { num ->
                Text(
                    text = "D$num",
                    fontSize = 8.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.hasDot) {
                Spacer(modifier = Modifier.height(1.dp))
                Box(
                    modifier =
                        Modifier
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(if (state.hasLhPeak) OvulationAmberColor else MaterialTheme.colorScheme.primary),
                )
            }
        }
    }
}

@Composable
private fun CalendarLegendDot(
    color: Color,
    label: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
