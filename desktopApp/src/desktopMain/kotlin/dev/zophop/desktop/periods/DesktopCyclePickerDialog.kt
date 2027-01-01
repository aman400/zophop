package dev.zophop.desktop.periods

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.periods.CyclePartnerCardPayload
import dev.zophop.plugin.periods.CyclePhase
import dev.zophop.plugin.periods.PartnerShareScope
import dev.zophop.plugin.periods.PeriodDateMath
import dev.zophop.plugin.periods.PeriodRepository
import kotlinx.coroutines.launch

private val DesktopPeriodRose = Color(0xFFE11D48)

@Composable
internal fun DesktopCyclePickerDialog(
    repository: PeriodRepository,
    chatId: String,
    onPicked: (payloadJson: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var selectedScope by remember { mutableStateOf(PartnerShareScope.SUMMARY_ONLY) }
    var previewPayload by remember { mutableStateOf<CyclePartnerCardPayload?>(null) }

    LaunchedEffect(repository, selectedScope) {
        repository.hydrateIfNeeded()
        previewPayload = repository.buildSanitizedCardPayload(shareId = chatId, scope = selectedScope)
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
            modifier = Modifier.widthIn(min = 480.dp, max = 560.dp).padding(16.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(DesktopPeriodRose.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Spa,
                            contentDescription = null,
                            tint = DesktopPeriodRose,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Share Cycle Summary",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Pick what to include in this chat",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 460.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PartnerShareScope.SHAREABLE.forEach { option ->
                            val isSelected = selectedScope == option
                            val subtitle =
                                if (option == PartnerShareScope.INCLUDE_OVULATION) {
                                    "Phase, cycle day, next period, ovulation & fertile window"
                                } else {
                                    "Phase, cycle day & next period estimate only"
                                }
                            val borderColor =
                                if (isSelected) {
                                    DesktopPeriodRose.copy(alpha = 0.6f)
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color =
                                    if (isSelected) {
                                        DesktopPeriodRose.copy(alpha = 0.08f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerLow
                                    },
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .border(1.dp, borderColor, RoundedCornerShape(14.dp))
                                        .clickable { selectedScope = option },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = { selectedScope = option },
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(Modifier.width(2.dp))
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = PartnerShareScope.displayLabel(option),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    previewPayload?.let { preview ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "PREVIEW",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            DesktopCyclePreviewCard(
                                payload = preview,
                                today = repository.todayEpochDay(),
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "Notes, symptoms, moods, morning temp, ovulation tests, intimacy & pregnancy tests are never shared.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Spacer(Modifier.width(10.dp))
                    Button(
                        onClick = {
                            scope.launch {
                                val payload = repository.buildSanitizedCardPayload(shareId = chatId, scope = selectedScope)
                                onPicked(AppJson.encodeToString(payload))
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = DesktopPeriodRose),
                    ) {
                        Text("Send Cycle Summary")
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopCyclePreviewCard(
    payload: CyclePartnerCardPayload,
    today: Long,
) {
    val accent =
        when (payload.currentPhase) {
            CyclePhase.MENSTRUAL -> Color(0xFFE11D48)
            CyclePhase.OVULATION -> Color(0xFFD97706)
            CyclePhase.LUTEAL -> Color(0xFF0D9488)
            CyclePhase.FOLLICULAR -> Color(0xFF2563EB)
            else -> Color(0xFFE11D48)
        }
    val phaseLabel = CyclePhase.displayLabel(payload.currentPhase)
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
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth(),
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
                    Text("Cycle Update", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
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
            }
        }
    }
}
