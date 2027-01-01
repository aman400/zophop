package dev.zophop.desktop.periods

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.miniapp.ChatMiniAppCardRenderer
import dev.zophop.data.ChatMessageEntity
import dev.zophop.desktop.DesktopNotificationManager
import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.periods.CyclePartnerCardPayload
import dev.zophop.plugin.periods.CyclePhase
import dev.zophop.plugin.periods.PartnerShareScope
import dev.zophop.plugin.periods.PeriodDateMath
import dev.zophop.plugin.periods.PeriodsMiniAppPlugin
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

class DesktopPeriodReminderScheduler(
    private val notificationManager: DesktopNotificationManager,
) {
    private val executor =
        Executors.newSingleThreadScheduledExecutor { runnable ->
            Thread(runnable, "zophop-desktop-periods").apply { isDaemon = true }
        }
    private val tasks = ConcurrentHashMap<String, ScheduledFuture<*>>()

    fun scheduleNextPeriod(
        triggerAtMs: Long,
        daysBefore: Int,
        discreet: Boolean,
    ) {
        val title = if (discreet) "Daily check-in" else "Upcoming period reminder"
        val body =
            if (discreet) {
                "Open Cycle Tracker to review your log."
            } else {
                "Your next cycle is expected in $daysBefore day${if (daysBefore == 1) "" else "s"}."
            }
        scheduleOnce("period", triggerAtMs, title, body)
    }

    fun scheduleLateCheckIn(
        triggerAtMs: Long,
        discreet: Boolean,
    ) {
        val title = if (discreet) "Daily check-in" else "Cycle check-in"
        val body = if (discreet) "Open Cycle Tracker to review your log." else "Your cycle may be starting soon."
        scheduleOnce("late", triggerAtMs, title, body)
    }

    fun scheduleOvulation(
        triggerAtMs: Long,
        discreet: Boolean,
    ) {
        val title = if (discreet) "Daily check-in" else "Fertile window reminder"
        val body = if (discreet) "Open Cycle Tracker." else "Your estimated fertile window begins today."
        scheduleOnce("ovulation", triggerAtMs, title, body)
    }

    fun scheduleDailyLog(
        hour: Int,
        minute: Int,
        discreet: Boolean,
    ) {
        cancel("daily")
        val cal =
            Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
                set(Calendar.MINUTE, minute.coerceIn(0, 59))
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }
        val initialDelayMs = (cal.timeInMillis - System.currentTimeMillis()).coerceAtLeast(1_000L)
        val title = if (discreet) "Daily check-in" else "Log today's cycle update"
        val body = if (discreet) "Tap to add today's entry." else "Record your temperature, flow, or symptoms."
        tasks["daily"] =
            executor.scheduleAtFixedRate(
                { notificationManager.notifySystem(title, body) },
                initialDelayMs,
                TimeUnit.DAYS.toMillis(1),
                TimeUnit.MILLISECONDS,
            )
    }

    fun cancelAll() {
        tasks.values.forEach { it.cancel(false) }
        tasks.clear()
    }

    private fun cancel(key: String) {
        tasks.remove(key)?.cancel(false)
    }

    private fun scheduleOnce(
        key: String,
        triggerAtMs: Long,
        title: String,
        body: String,
    ) {
        cancel(key)
        val delayMs = triggerAtMs - System.currentTimeMillis()
        if (delayMs <= 0L) return
        tasks[key] =
            executor.schedule(
                { notificationManager.notifySystem(title, body) },
                delayMs,
                TimeUnit.MILLISECONDS,
            )
    }
}

class DesktopPeriodCardRenderer : ChatMiniAppCardRenderer {
    override val appId: String = PeriodsMiniAppPlugin.APP_ID

    @Composable
    override fun Content(
        message: ChatMessageEntity,
        payloadJson: String,
        modifier: Modifier,
    ) {
        val payload =
            remember(payloadJson) {
                runCatching { AppJson.decodeFromString<CyclePartnerCardPayload>(payloadJson) }.getOrNull()
            }
        if (payload == null) {
            Text(message.body.ifBlank { "Cycle update" }, modifier = modifier)
            return
        }
        var showDetails by remember { mutableStateOf(false) }
        val accent =
            when (payload.currentPhase) {
                CyclePhase.MENSTRUAL -> Color(0xFFE11D48)
                CyclePhase.OVULATION -> Color(0xFFD97706)
                CyclePhase.LUTEAL -> Color(0xFF0D9488)
                CyclePhase.FOLLICULAR -> Color(0xFF2563EB)
                else -> Color(0xFFE11D48)
            }
        val title = payload.partnerName.takeIf { it.isNotBlank() }?.let { "$it's Cycle" } ?: "Cycle Update"
        val phaseLabel = CyclePhase.displayLabel(payload.currentPhase)
        val today = remember { PeriodDateMath.todayEpochDay() }
        val countdown =
            payload.nextPeriodStartDay?.let { start ->
                val diff = (start - today).toInt()
                when {
                    diff > 1 -> "Next period in $diff days"
                    diff == 1 -> "Next period tomorrow"
                    diff == 0 -> "Expected to start today"
                    diff == -1 -> "1 day past estimate"
                    else -> "${-diff} days past estimate"
                }
            }

        Surface(
            modifier =
                modifier
                    .widthIn(min = 240.dp, max = 320.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                    .clickable { showDetails = true },
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            modifier = Modifier.size(26.dp).clip(CircleShape).background(accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Default.Spa, contentDescription = null, tint = accent, modifier = Modifier.size(15.dp))
                        }
                        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Surface(shape = RoundedCornerShape(999.dp), color = accent.copy(alpha = 0.14f)) {
                        Text(
                            text = phaseLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(shape = RoundedCornerShape(10.dp), color = accent.copy(alpha = 0.12f), modifier = Modifier.size(44.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text("DAY", style = MaterialTheme.typography.labelSmall, color = accent)
                            Text(payload.currentCycleDay?.toString() ?: "—", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = accent)
                        }
                    }
                    Text(countdown ?: "$phaseLabel phase", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                payload.nextPeriodStartDay?.let { start ->
                    val range =
                        payload.nextPeriodEndDay?.takeIf { it >= start }?.let { end ->
                            "${PeriodDateMath.civilFromDays(start).formatShort()} – ${PeriodDateMath.civilFromDays(end).formatShort()}"
                        } ?: PeriodDateMath.civilFromDays(start).formatShort()
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.CalendarToday, contentDescription = null, tint = Color(0xFFE11D48), modifier = Modifier.size(14.dp))
                        Text("Next period: $range", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (payload.shareScope == PartnerShareScope.INCLUDE_OVULATION) {
                    payload.ovulationDay?.let { ov ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.WbSunny, contentDescription = null, tint = Color(0xFFD97706), modifier = Modifier.size(14.dp))
                            Text("Ovulation est.: ${PeriodDateMath.civilFromDays(ov).formatShort()}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (payload.fertileWindowStartDay != null && payload.fertileWindowEndDay != null) {
                        Text(
                            "Fertile window: ${PeriodDateMath.civilFromDays(payload.fertileWindowStartDay!!).formatShort()} – " +
                                PeriodDateMath.civilFromDays(payload.fertileWindowEndDay!!).formatShort(),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF0D9488),
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(12.dp))
                        Text(PartnerShareScope.displayLabel(payload.shareScope), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("Details →", style = MaterialTheme.typography.labelSmall, color = accent, fontWeight = FontWeight.Medium)
                }
            }
        }

        if (showDetails) {
            AlertDialog(
                onDismissRequest = { showDetails = false },
                title = { Text(title) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("$phaseLabel phase" + (payload.currentCycleDay?.let { " • Day $it" }.orEmpty()), fontWeight = FontWeight.SemiBold)
                        countdown?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        payload.nextPeriodStartDay?.let { start ->
                            Text("Next period: ${PeriodDateMath.civilFromDays(start).formatMedium()}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (payload.shareScope == PartnerShareScope.INCLUDE_OVULATION && payload.ovulationDay != null) {
                            Text("Ovulation est.: ${PeriodDateMath.civilFromDays(payload.ovulationDay!!).formatMedium()}", style = MaterialTheme.typography.bodySmall)
                        }
                        DesktopSharedCycleCalendarGrid(payload = payload, todayDay = today)
                        Text(
                            "Scope: ${PartnerShareScope.displayLabel(payload.shareScope)}. Private notes, symptoms, moods, morning temp, ovulation tests, intimacy, and pregnancy tests are never shared.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                confirmButton = { TextButton(onClick = { showDetails = false }) { Text("Close") } },
            )
        }
    }
}

@Composable
private fun DesktopSharedCycleCalendarGrid(
    payload: CyclePartnerCardPayload,
    todayDay: Long,
) {
    val initialDay = payload.nextPeriodStartDay ?: payload.ovulationDay ?: todayDay
    val initialCivil = remember(initialDay) { PeriodDateMath.civilFromDays(initialDay) }
    var year by remember { mutableIntStateOf(initialCivil.year) }
    var month by remember { mutableIntStateOf(initialCivil.month) }
    val cells = remember(year, month) { PeriodDateMath.monthGridDays(year, month) }
    val includeOv = payload.shareScope == PartnerShareScope.INCLUDE_OVULATION

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(10.dp)),
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(onClick = { val (y, m) = PeriodDateMath.addMonths(year, month, -1); year = y; month = m }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
                }
                Text("${PeriodDateMath.monthName(month)} $year", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                IconButton(onClick = { val (y, m) = PeriodDateMath.addMonths(year, month, 1); year = y; month = m }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                }
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                listOf("S", "M", "T", "W", "T", "F", "S").forEach { d ->
                    Text(d, modifier = Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            cells.chunked(7).forEach { week ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    week.forEach { day ->
                        if (day == null) {
                            Box(modifier = Modifier.weight(1f).aspectRatio(1.1f))
                        } else {
                            val pStart = payload.nextPeriodStartDay
                            val pEnd = payload.nextPeriodEndDay ?: pStart
                            val isPeriod = pStart != null && pEnd != null && day in pStart..pEnd
                            val isOv = includeOv && payload.ovulationDay == day
                            val fStart = payload.fertileWindowStartDay
                            val fEnd = payload.fertileWindowEndDay
                            val isFertile = includeOv && !isPeriod && fStart != null && fEnd != null && day in fStart..fEnd
                            val bg =
                                when {
                                    isPeriod -> Color(0xFFE11D48).copy(alpha = 0.22f)
                                    isOv -> Color(0xFFD97706).copy(alpha = 0.26f)
                                    isFertile -> Color(0xFF0D9488).copy(alpha = 0.16f)
                                    else -> Color.Transparent
                                }
                            Box(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .aspectRatio(1.1f)
                                        .padding(1.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(bg)
                                        .then(
                                            if (day == todayDay) {
                                                Modifier.border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(6.dp))
                                            } else {
                                                Modifier
                                            },
                                        ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = PeriodDateMath.civilFromDays(day).day.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (day == todayDay || isPeriod || isOv) FontWeight.Bold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
