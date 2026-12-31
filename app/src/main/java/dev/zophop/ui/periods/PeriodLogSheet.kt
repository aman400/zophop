package dev.zophop.ui.periods

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.zophop.plugin.periods.BbtUnit
import dev.zophop.plugin.periods.CervicalMucusType
import dev.zophop.plugin.periods.DailyCycleLog
import dev.zophop.plugin.periods.IntimacyType
import dev.zophop.plugin.periods.OvulationTestResult
import dev.zophop.plugin.periods.PeriodCycleRecord
import dev.zophop.plugin.periods.PeriodDateMath
import dev.zophop.plugin.periods.PeriodFlowIntensity
import dev.zophop.plugin.periods.PeriodMedication
import dev.zophop.plugin.periods.PeriodMood
import dev.zophop.plugin.periods.PeriodSymptom
import dev.zophop.plugin.periods.PregnancyTestResult

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PeriodLogSheet(
    epochDay: Long,
    initialLog: DailyCycleLog?,
    activeCycle: PeriodCycleRecord?,
    bbtUnit: String,
    onSaveLog: (DailyCycleLog) -> Unit,
    onMarkPeriodStart: () -> Unit,
    onMarkPeriodEnd: (String) -> Unit,
    onConfirmOvulation: (String, Long) -> Unit,
    onDeleteLog: () -> Unit,
    onPromptPauseForPositiveTest: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState =
        rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden },
        )
    val dateLabel = remember(epochDay) { PeriodDateMath.civilFromDays(epochDay).formatMedium() }
    val unitSuffix = if (bbtUnit == BbtUnit.FAHRENHEIT) "°F" else "°C"

    var flow by remember { mutableStateOf(initialLog?.flowIntensity ?: PeriodFlowIntensity.NONE) }
    var symptoms by remember { mutableStateOf(initialLog?.symptoms ?: emptySet()) }
    var moods by remember { mutableStateOf(initialLog?.moods ?: emptySet()) }
    var medications by remember { mutableStateOf(initialLog?.medications ?: emptySet()) }
    var lhResult by remember { mutableStateOf(initialLog?.ovulationTestResult ?: OvulationTestResult.NONE) }
    var cervicalMucus by remember { mutableStateOf(initialLog?.cervicalMucus ?: CervicalMucusType.NONE) }
    var intimacy by remember { mutableStateOf(initialLog?.intimacyType ?: IntimacyType.NONE) }
    var pregnancyTest by remember { mutableStateOf(initialLog?.pregnancyTestResult ?: PregnancyTestResult.NONE) }
    var bbtText by remember {
        mutableStateOf(
            initialLog?.bbtCelsius?.let { c ->
                val v = if (bbtUnit == BbtUnit.FAHRENHEIT) PeriodDateMath.celsiusToFahrenheit(c) else c
                v.toString()
            }.orEmpty(),
        )
    }
    var notes by remember { mutableStateOf(initialLog?.notes.orEmpty()) }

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
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    Text(
                        text = dateLabel,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    if (initialLog != null) {
                        TextButton(onClick = onDeleteLog) {
                            Text("Clear")
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                QuickCycleActionsRow(
                    epochDay = epochDay,
                    activeCycle = activeCycle,
                    onMarkPeriodStart = onMarkPeriodStart,
                    onMarkPeriodEnd = onMarkPeriodEnd,
                    onConfirmOvulation = onConfirmOvulation,
                )

                SectionHeader("Flow")
                Text(
                    text = "Spotting is logged without starting a new cycle.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SingleSelectChipRow(
                    options = PeriodFlowIntensity.ALL,
                    selected = flow,
                    labelOf = PeriodFlowIntensity::displayLabel,
                    onSelect = { flow = it },
                )

                HorizontalDivider()
                OvulationFertilitySection(
                    unitSuffix = unitSuffix,
                    bbtUnit = bbtUnit,
                    lhResult = lhResult,
                    onLhChange = { lhResult = it },
                    bbtText = bbtText,
                    onBbtChange = { bbtText = it },
                    cervicalMucus = cervicalMucus,
                    onMucusChange = { cervicalMucus = it },
                    intimacy = intimacy,
                    onIntimacyChange = { intimacy = it },
                    pregnancyTest = pregnancyTest,
                    onPregnancyTestChange = { pregnancyTest = it },
                )

                HorizontalDivider()
                SectionHeader("Mood")
                MultiSelectChipRow(
                    options = PeriodMood.ALL,
                    selected = moods,
                    labelOf = PeriodMood::displayLabel,
                    onToggle = { option -> moods = if (option in moods) moods - option else moods + option },
                )

                SectionHeader("Symptoms")
                MultiSelectChipRow(
                    options = PeriodSymptom.ALL,
                    selected = symptoms,
                    labelOf = PeriodSymptom::displayLabel,
                    onToggle = { option -> symptoms = if (option in symptoms) symptoms - option else symptoms + option },
                )

                SectionHeader("Medications & Supplements")
                MultiSelectChipRow(
                    options = PeriodMedication.ALL,
                    selected = medications,
                    labelOf = PeriodMedication::displayLabel,
                    onToggle = { option -> medications = if (option in medications) medications - option else medications + option },
                )

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Private notes") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            HorizontalDivider()
            androidx.compose.material3.Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp)
                            .navigationBarsPadding(),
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
                            if (pregnancyTest == PregnancyTestResult.POSITIVE) {
                                onPromptPauseForPositiveTest()
                            }
                        },
                        modifier = Modifier.weight(1f).height(46.dp),
                    ) {
                        Text("Save Entry")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickCycleActionsRow(
    epochDay: Long,
    activeCycle: PeriodCycleRecord?,
    onMarkPeriodStart: () -> Unit,
    onMarkPeriodEnd: (String) -> Unit,
    onConfirmOvulation: (String, Long) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = onMarkPeriodStart) {
            Text("Mark Period Start")
        }
        if (activeCycle != null && activeCycle.isOpen && epochDay >= activeCycle.startEpochDay) {
            OutlinedButton(onClick = { onMarkPeriodEnd(activeCycle.id) }) {
                Text("End Period")
            }
        }
        if (activeCycle != null && epochDay >= activeCycle.startEpochDay) {
            OutlinedButton(onClick = { onConfirmOvulation(activeCycle.id, epochDay) }) {
                Text("Confirm Ovulation")
            }
        }
    }
}

@Composable
private fun OvulationFertilitySection(
    unitSuffix: String,
    bbtUnit: String,
    lhResult: String,
    onLhChange: (String) -> Unit,
    bbtText: String,
    onBbtChange: (String) -> Unit,
    cervicalMucus: String,
    onMucusChange: (String) -> Unit,
    intimacy: String,
    onIntimacyChange: (String) -> Unit,
    pregnancyTest: String,
    onPregnancyTestChange: (String) -> Unit,
) {
    SectionHeader("Ovulation & Fertility")
    Text("LH / OPK Test", style = MaterialTheme.typography.labelMedium)
    SingleSelectChipRow(OvulationTestResult.ALL, lhResult, OvulationTestResult::displayLabel, onLhChange)

    OutlinedTextField(
        value = bbtText,
        onValueChange = onBbtChange,
        label = { Text("Basal Body Temperature ($unitSuffix)") },
        placeholder = { Text(if (bbtUnit == BbtUnit.FAHRENHEIT) "e.g. 97.8" else "e.g. 36.55") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )

    Text("Cervical Mucus", style = MaterialTheme.typography.labelMedium)
    SingleSelectChipRow(CervicalMucusType.ALL, cervicalMucus, CervicalMucusType::displayLabel, onMucusChange)

    Text("Intimacy (private)", style = MaterialTheme.typography.labelMedium)
    SingleSelectChipRow(IntimacyType.ALL, intimacy, IntimacyType::displayLabel, onIntimacyChange)

    Text("Pregnancy Test (private)", style = MaterialTheme.typography.labelMedium)
    SingleSelectChipRow(PregnancyTestResult.ALL, pregnancyTest, PregnancyTestResult::displayLabel, onPregnancyTestChange)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SingleSelectChipRow(
    options: List<String>,
    selected: String,
    labelOf: (String) -> String,
    onSelect: (String) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { option ->
            FilterChip(
                selected = selected == option,
                onClick = { onSelect(option) },
                label = { Text(labelOf(option)) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MultiSelectChipRow(
    options: List<String>,
    selected: Set<String>,
    labelOf: (String) -> String,
    onToggle: (String) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { option ->
            FilterChip(
                selected = option in selected,
                onClick = { onToggle(option) },
                label = { Text(labelOf(option)) },
            )
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
    )
}
