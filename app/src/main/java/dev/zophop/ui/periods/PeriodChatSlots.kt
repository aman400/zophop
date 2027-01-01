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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.miniapp.ChatAttachmentPickResult
import dev.zophop.core.ui.miniapp.ChatAttachmentSourcePlugin
import dev.zophop.core.ui.miniapp.ChatMiniAppCardRenderer
import dev.zophop.data.ChatMessageEntity
import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.api.miniapp.MiniAppRegistry
import dev.zophop.plugin.periods.CyclePartnerCardPayload
import dev.zophop.plugin.periods.CyclePhase
import dev.zophop.plugin.periods.PartnerShareScope
import dev.zophop.plugin.periods.PeriodDateMath
import dev.zophop.plugin.periods.PeriodRepository
import dev.zophop.plugin.periods.PeriodsMiniAppPlugin
import kotlinx.coroutines.launch

private val FollicularBlueColor = Color(0xFF2563EB)

private fun phaseAccentColor(phase: String): Color =
    when (phase) {
        CyclePhase.MENSTRUAL -> PeriodRoseColor
        CyclePhase.OVULATION -> OvulationAmberColor
        CyclePhase.LUTEAL -> FertileTealColor
        CyclePhase.FOLLICULAR -> FollicularBlueColor
        else -> PeriodRoseColor
    }

private fun phaseSupportHint(phase: String): String =
    when (phase) {
        CyclePhase.MENSTRUAL -> "Rest, warmth, and extra comfort can help during this phase."
        CyclePhase.FOLLICULAR -> "Energy and focus often gradually rise during the follicular phase."
        CyclePhase.OVULATION -> "Estimated peak fertility window around ovulation."
        CyclePhase.LUTEAL -> "The next cycle is approaching; energy may gradually wind down."
        else -> "Shared cycle status snapshot."
    }

private fun formatNextPeriodRange(
    startDay: Long,
    endDay: Long?,
): String {
    val startText = PeriodDateMath.civilFromDays(startDay).formatShort()
    return if (endDay != null && endDay >= startDay) {
        "$startText – ${PeriodDateMath.civilFromDays(endDay).formatShort()}"
    } else {
        startText
    }
}

private fun countdownLabel(
    nextPeriodStartDay: Long?,
    todayDay: Long,
): String? {
    val start = nextPeriodStartDay ?: return null
    val diff = (start - todayDay).toInt()
    return when {
        diff > 1 -> "Next period in $diff days"
        diff == 1 -> "Next period tomorrow"
        diff == 0 -> "Expected to start today"
        diff == -1 -> "1 day past estimate"
        else -> "${-diff} days past estimate"
    }
}

class PeriodAttachmentSourcePlugin(
    private val repository: PeriodRepository,
) : ChatAttachmentSourcePlugin {
    override val id: String = "periods_attach"
    override val appId: String = PeriodsMiniAppPlugin.APP_ID
    override val label: String = "Cycle"
    override val priority: Int = 5

    override fun isAvailable(chatId: String): Boolean =
        MiniAppRegistry.isEnabled(PeriodsMiniAppPlugin.APP_ID)

    @Composable
    override fun Icon(modifier: Modifier) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = PeriodRoseColor.copy(alpha = 0.14f),
            border = androidx.compose.foundation.BorderStroke(0.5.dp, PeriodRoseColor.copy(alpha = 0.25f)),
            modifier = modifier.size(56.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Spa,
                    contentDescription = "Cycle Tracker",
                    tint = PeriodRoseColor,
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
        var selectedScope by remember { mutableStateOf(PartnerShareScope.SUMMARY_ONLY) }
        var previewPayload by remember { mutableStateOf<CyclePartnerCardPayload?>(null) }

        LaunchedEffect(repository, selectedScope) {
            repository.hydrateIfNeeded()
            previewPayload = repository.buildSanitizedCardPayload(shareId = chatId, scope = selectedScope)
        }

        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(PeriodRoseColor.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Spa,
                            contentDescription = null,
                            tint = PeriodRoseColor,
                            modifier = Modifier.size(22.dp),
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
                                PeriodRoseColor.copy(alpha = 0.6f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                            }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color =
                                if (isSelected) {
                                    PeriodRoseColor.copy(alpha = 0.08f)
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
                                Spacer(modifier = Modifier.width(2.dp))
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
                            modifier = Modifier.padding(horizontal = 2.dp),
                        )
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CycleShareCardContent(
                                    payload = preview,
                                    todayDay = repository.todayEpochDay(),
                                    onClick = {},
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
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

            HorizontalDivider()
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f).height(46.dp),
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                val payload = repository.buildSanitizedCardPayload(shareId = chatId, scope = selectedScope)
                                onResult(
                                    ChatAttachmentPickResult.CustomCard(
                                        appId = PeriodsMiniAppPlugin.APP_ID,
                                        cardType = PeriodsMiniAppPlugin.CARD_TYPE_CYCLE_SHARE,
                                        title = "Cycle Update",
                                        payloadJson = AppJson.encodeToString(payload),
                                    ),
                                )
                            }
                        },
                        modifier = Modifier.weight(1f).height(46.dp),
                    ) {
                        Text("Share")
                    }
                }
            }
        }
    }
}

class PeriodCardRenderer : ChatMiniAppCardRenderer {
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
        val todayDay = remember { PeriodDateMath.todayEpochDay() }
        var showDetails by remember { mutableStateOf(false) }

        CycleShareCardContent(
            payload = payload,
            todayDay = todayDay,
            onClick = { showDetails = true },
            modifier = modifier.widthIn(min = 240.dp, max = 310.dp),
        )

        if (showDetails) {
            CycleShareDetailsSheet(
                payload = payload,
                todayDay = todayDay,
                onDismiss = { showDetails = false },
            )
        }
    }
}

@Composable
private fun CycleShareCardContent(
    payload: CyclePartnerCardPayload,
    todayDay: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = phaseAccentColor(payload.currentPhase)
    val phaseLabel = CyclePhase.displayLabel(payload.currentPhase)
    val title = payload.partnerName.takeIf { it.isNotBlank() }?.let { "$it's Cycle" } ?: "Cycle Update"
    val countdown = countdownLabel(payload.nextPeriodStartDay, todayDay)

    Surface(
        modifier =
            modifier
                .clip(RoundedCornerShape(16.dp))
                .border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
                .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CycleCardHeader(title = title, phaseLabel = phaseLabel, accent = accent)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CycleDayBadge(cycleDay = payload.currentCycleDay, accent = accent)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = countdown ?: "$phaseLabel phase",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = phaseSupportHint(payload.currentPhase),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            CycleCardDetailsBlock(payload = payload)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = PartnerShareScope.displayLabel(payload.shareScope),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Details",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = accent,
                    )
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CycleCardHeader(
    title: String,
    phaseLabel: String,
    accent: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            Box(
                modifier = Modifier.size(28.dp).clip(CircleShape).background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Spa, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Surface(shape = RoundedCornerShape(999.dp), color = accent.copy(alpha = 0.14f)) {
            Text(
                text = phaseLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = accent,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

@Composable
private fun CycleDayBadge(
    cycleDay: Int?,
    accent: Color,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.12f),
        modifier = Modifier.size(width = 48.dp, height = 48.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "DAY",
                style = MaterialTheme.typography.labelSmall,
                color = accent.copy(alpha = 0.85f),
            )
            Text(
                text = cycleDay?.toString() ?: "—",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = accent,
            )
        }
    }
}

@Composable
private fun CycleCardDetailsBlock(payload: CyclePartnerCardPayload) {
    val start = payload.nextPeriodStartDay
    val ovDay = payload.ovulationDay
    val fertStart = payload.fertileWindowStartDay
    val fertEnd = payload.fertileWindowEndDay
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (start != null) {
            CycleDetailRow(
                icon = Icons.Default.CalendarToday,
                iconTint = PeriodRoseColor,
                label = "Next period",
                value = formatNextPeriodRange(start, payload.nextPeriodEndDay),
            )
        }
        if (payload.shareScope == PartnerShareScope.INCLUDE_OVULATION && ovDay != null) {
            CycleDetailRow(
                icon = Icons.Default.WbSunny,
                iconTint = OvulationAmberColor,
                label = "Ovulation est.",
                value = PeriodDateMath.civilFromDays(ovDay).formatShort(),
            )
        }
        if (payload.shareScope == PartnerShareScope.INCLUDE_OVULATION && fertStart != null && fertEnd != null) {
            CycleDetailRow(
                icon = Icons.Default.Spa,
                iconTint = FertileTealColor,
                label = "Fertile window",
                value = formatNextPeriodRange(fertStart, fertEnd),
            )
        }
    }
}

@Composable
private fun CycleDetailRow(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CycleShareDetailsSheet(
    payload: CyclePartnerCardPayload,
    todayDay: Long,
    onDismiss: () -> Unit,
) {
    val sheetState =
        rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden },
        )
    val accent = phaseAccentColor(payload.currentPhase)
    val phaseLabel = CyclePhase.displayLabel(payload.currentPhase)
    val title = payload.partnerName.takeIf { it.isNotBlank() }?.let { "$it's Cycle Details" } ?: "Cycle Details"
    val countdown = countdownLabel(payload.nextPeriodStartDay, todayDay)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetGesturesEnabled = false,
        dragHandle = null,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CycleDayBadge(cycleDay = payload.currentCycleDay, accent = accent)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            text = listOfNotNull("$phaseLabel phase", countdown).joinToString(" • "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = accent,
                        )
                    }
                }

                Surface(shape = RoundedCornerShape(12.dp), color = accent.copy(alpha = 0.08f), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = phaseSupportHint(payload.currentPhase),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(12.dp),
                    )
                }

                CycleCardDetailsBlock(payload = payload)

                SharedCycleCalendarGrid(
                    payload = payload,
                    todayDay = todayDay,
                )

                HorizontalDivider()
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Sharing scope: ${PartnerShareScope.displayLabel(payload.shareScope)}. Private notes, symptoms, moods, morning temp, ovulation tests, intimacy, and pregnancy tests are never included.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Text(
                    text = "Dates are statistical estimates only — not medical advice or contraception.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            HorizontalDivider()
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                            .navigationBarsPadding(),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                    ) {
                        Text("Close")
                    }
                }
            }
        }
    }
}

private val SHARED_WEEKDAYS = listOf("S", "M", "T", "W", "T", "F", "S")

@Composable
private fun SharedCycleCalendarGrid(
    payload: CyclePartnerCardPayload,
    todayDay: Long,
) {
    val initialDay =
        payload.nextPeriodStartDay
            ?: payload.ovulationDay
            ?: todayDay
    val initialCivil = remember(initialDay) { PeriodDateMath.civilFromDays(initialDay) }
    var year by remember { mutableIntStateOf(initialCivil.year) }
    var month by remember { mutableIntStateOf(initialCivil.month) }
    val cells = remember(year, month) { PeriodDateMath.monthGridDays(year, month) }
    val includeOv = payload.shareScope == PartnerShareScope.INCLUDE_OVULATION

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier =
            Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(14.dp)),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = {
                        val (y, m) = PeriodDateMath.addMonths(year, month, -1)
                        year = y
                        month = m
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
                }
                Text(
                    text = "${PeriodDateMath.monthName(month)} $year",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                IconButton(
                    onClick = {
                        val (y, m) = PeriodDateMath.addMonths(year, month, 1)
                        year = y
                        month = m
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                SHARED_WEEKDAYS.forEach { label ->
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
                        SharedCalendarDayCell(
                            day = day,
                            todayDay = todayDay,
                            payload = payload,
                            includeOvulation = includeOv,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            ) {
                SharedLegendDot(PeriodRoseColor, "Period est.")
                if (includeOv) {
                    SharedLegendDot(FertileTealColor, "Fertile")
                    SharedLegendDot(OvulationAmberColor, "Ovulation")
                }
            }
        }
    }
}

@Composable
private fun SharedCalendarDayCell(
    day: Long?,
    todayDay: Long,
    payload: CyclePartnerCardPayload,
    includeOvulation: Boolean,
    modifier: Modifier = Modifier,
) {
    if (day == null) {
        Box(modifier = modifier.aspectRatio(1f))
        return
    }
    val periodStart = payload.nextPeriodStartDay
    val periodEnd = payload.nextPeriodEndDay ?: periodStart
    val isPeriod = periodStart != null && periodEnd != null && day in periodStart..periodEnd
    val isOv = includeOvulation && payload.ovulationDay == day
    val fertStart = payload.fertileWindowStartDay
    val fertEnd = payload.fertileWindowEndDay
    val isFertile = includeOvulation && !isPeriod && fertStart != null && fertEnd != null && day in fertStart..fertEnd
    val isToday = day == todayDay

    val bg =
        when {
            isPeriod -> PeriodRoseColor.copy(alpha = 0.22f)
            isOv -> OvulationAmberColor.copy(alpha = 0.26f)
            isFertile -> FertileTealColor.copy(alpha = 0.16f)
            else -> Color.Transparent
        }
    val fg =
        when {
            isPeriod -> PeriodRoseColor
            isOv -> OvulationAmberColor
            isFertile -> FertileTealColor
            else -> MaterialTheme.colorScheme.onSurface
        }
    Box(
        modifier =
            modifier
                .aspectRatio(1f)
                .padding(2.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(bg)
                .then(
                    if (isToday) {
                        Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                    } else {
                        Modifier
                    },
                ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = PeriodDateMath.civilFromDays(day).day.toString(),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (isToday || isPeriod || isOv) FontWeight.Bold else FontWeight.Normal,
            color = fg,
        )
    }
}

@Composable
private fun SharedLegendDot(
    color: Color,
    label: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
