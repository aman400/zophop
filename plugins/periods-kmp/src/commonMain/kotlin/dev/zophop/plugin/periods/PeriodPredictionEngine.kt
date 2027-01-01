package dev.zophop.plugin.periods

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure, deterministic cycle & ovulation prediction engine supporting:
 * - Rolling average learning with outlier filtering ([21, 60] days)
 * - Short / Long / Irregular cycle classification & prediction range
 * - Multi-signal ovulation detection: CONFIRMED > BBT_SHIFT (3-over-6 rule) > LH_PEAK > PREDICTED
 * - Luteal & follicular phase length learning
 * - Conception probability mapping (O-5..O+1)
 * - PAUSED mode suppression
 */
object PeriodPredictionEngine {
    const val MIN_VALID_CYCLE_DAYS = 21
    const val MAX_VALID_CYCLE_DAYS = 60
    const val SHORT_CYCLE_THRESHOLD = 21
    const val LONG_CYCLE_THRESHOLD = 35
    const val IRREGULAR_VARIABILITY_THRESHOLD = 4
    const val PERIOD_MERGE_GAP_DAYS = 3L
    const val BBT_SHIFT_DELTA_CELSIUS = 0.2
    private const val RECENT_CYCLES_WINDOW = 6

    fun analyze(
        cycles: List<PeriodCycleRecord>,
        dailyLogs: Map<Long, DailyCycleLog>,
        settings: PeriodSettings,
        todayEpochDay: Long,
    ): Pair<CyclePredictions, List<CycleHistoryEntry>> {
        val sorted = cycles.sortedBy { it.startEpochDay }
        val defaultCycleLen = settings.averageCycleLengthDays.coerceIn(MIN_VALID_CYCLE_DAYS, 45)
        val defaultPeriodLen = settings.averagePeriodLengthDays.coerceIn(2, 10)
        val defaultLutealLen = settings.lutealPhaseLengthDays.coerceIn(10, 17)

        if (sorted.isEmpty()) {
            val empty =
                CyclePredictions(
                    isPaused = settings.trackingMode == CycleTrackingMode.PAUSED,
                    hasHistory = false,
                    learnedCycleLengthDays = defaultCycleLen,
                    learnedPeriodLengthDays = defaultPeriodLen,
                    learnedLutealLengthDays = defaultLutealLen,
                )
            return empty to emptyList()
        }

        // Compute inter-cycle gaps and period durations
        val rawIntervals = mutableListOf<Int>()
        for (i in 0 until sorted.lastIndex) {
            val gap = (sorted[i + 1].startEpochDay - sorted[i].startEpochDay).toInt()
            if (gap in MIN_VALID_CYCLE_DAYS..MAX_VALID_CYCLE_DAYS) {
                rawIntervals.add(gap)
            }
        }
        val recentIntervals = rawIntervals.takeLast(RECENT_CYCLES_WINDOW)
        val learnedCycleLen =
            if (settings.autoLearnFromHistory && recentIntervals.isNotEmpty()) {
                recentIntervals.average().roundToInt().coerceIn(MIN_VALID_CYCLE_DAYS, 45)
            } else {
                defaultCycleLen
            }

        val variabilityDays =
            if (recentIntervals.size >= 2) {
                (recentIntervals.max() - recentIntervals.min()).coerceAtLeast(0)
            } else {
                0
            }
        val isIrregular = variabilityDays >= IRREGULAR_VARIABILITY_THRESHOLD

        val closedPeriodLengths =
            sorted
                .filter { it.endEpochDay != null }
                .map { it.periodLengthDays(defaultPeriodLen) }
                .filter { it in 1..14 }
                .takeLast(RECENT_CYCLES_WINDOW)
        val learnedPeriodLen =
            if (settings.autoLearnFromHistory && closedPeriodLengths.isNotEmpty()) {
                closedPeriodLengths.average().roundToInt().coerceIn(2, 10)
            } else {
                defaultPeriodLen
            }

        // Learn luteal phase from past closed cycles with confirmed ovulation or BBT shift
        val learnedLutealSamples = mutableListOf<Int>()
        val historyEntries = ArrayList<CycleHistoryEntry>(sorted.size)
        for (i in sorted.indices) {
            val rec = sorted[i]
            val nextStart = sorted.getOrNull(i + 1)?.startEpochDay
            val cycleLen = nextStart?.let { (it - rec.startEpochDay).toInt() }
            val periodLen = rec.periodLengthDays(learnedPeriodLen)
            val cycleLogsEnd = (nextStart ?: (todayEpochDay + 1L)) - 1L
            val bbt = detectBbtShift(dailyLogs, rec.startEpochDay, cycleLogsEnd)
            val lhPeakDay = findLatestLhPeakDay(dailyLogs, rec.startEpochDay, cycleLogsEnd)
            val ovulationDay =
                rec.confirmedOvulationEpochDay
                    ?: bbt.detectedShiftDay
                    ?: lhPeakDay?.let { it + 1L }
            val follicularLen = ovulationDay?.let { (it - rec.startEpochDay).toInt().takeIf { d -> d in 6..45 } }
            val lutealLen =
                if (nextStart != null && ovulationDay != null) {
                    (nextStart - ovulationDay).toInt().takeIf { d -> d in 10..17 }
                } else {
                    null
                }
            if (lutealLen != null) {
                learnedLutealSamples.add(lutealLen)
            }
            val flag =
                when {
                    cycleLen == null -> CycleFlag.NORMAL
                    cycleLen < SHORT_CYCLE_THRESHOLD -> CycleFlag.SHORT
                    cycleLen > LONG_CYCLE_THRESHOLD -> CycleFlag.LONG
                    isIrregular && abs(cycleLen - learnedCycleLen) >= IRREGULAR_VARIABILITY_THRESHOLD ->
                        CycleFlag.IRREGULAR
                    else -> CycleFlag.NORMAL
                }
            historyEntries.add(
                CycleHistoryEntry(
                    record = rec,
                    periodLengthDays = periodLen,
                    cycleLengthDays = cycleLen,
                    ovulationDay = ovulationDay,
                    follicularLengthDays = follicularLen,
                    lutealLengthDays = lutealLen,
                    flag = flag,
                ),
            )
        }

        val learnedLutealLen =
            if (settings.autoLearnFromHistory && learnedLutealSamples.isNotEmpty()) {
                learnedLutealSamples.takeLast(RECENT_CYCLES_WINDOW).average().roundToInt().coerceIn(10, 17)
            } else {
                defaultLutealLen
            }

        val latest = sorted.last()
        val activeBbt = detectBbtShift(dailyLogs, latest.startEpochDay, todayEpochDay + 1L)

        if (settings.trackingMode == CycleTrackingMode.PAUSED) {
            return CyclePredictions(
                isPaused = true,
                hasHistory = true,
                learnedCycleLengthDays = learnedCycleLen,
                learnedPeriodLengthDays = learnedPeriodLen,
                learnedLutealLengthDays = learnedLutealLen,
                cycleVariabilityDays = variabilityDays,
                isIrregular = isIrregular,
                bbtAnalysis = activeBbt,
            ) to historyEntries.reversed()
        }

        val currentCycleDay = (todayEpochDay - latest.startEpochDay + 1L).toInt().takeIf { it >= 1 }
        val activeLhPeakDay = findLatestLhPeakDay(dailyLogs, latest.startEpochDay, todayEpochDay + 1L)

        // Multi-signal ovulation priority: CONFIRMED > BBT_SHIFT > LH_PEAK > PREDICTED
        val calendarNextStart = latest.startEpochDay + learnedCycleLen.toLong()
        val (ovulationDay, ovulationSource, nextStartDay) =
            when {
                latest.confirmedOvulationEpochDay != null -> {
                    val ov = latest.confirmedOvulationEpochDay
                    Triple(ov, OvulationSource.CONFIRMED, ov + learnedLutealLen.toLong())
                }
                activeBbt.detectedShiftDay != null -> {
                    val ov = activeBbt.detectedShiftDay
                    Triple(ov, OvulationSource.BBT_SHIFT, ov + learnedLutealLen.toLong())
                }
                activeLhPeakDay != null -> {
                    val ov = activeLhPeakDay + 1L
                    Triple(ov, OvulationSource.LH_PEAK, ov + learnedLutealLen.toLong())
                }
                else -> {
                    val ov = calendarNextStart - learnedLutealLen.toLong()
                    Triple(ov, OvulationSource.PREDICTED, calendarNextStart)
                }
            }

        val halfSpread = if (isIrregular) max(2, variabilityDays / 2) else 0
        val earliestNext = nextStartDay - halfSpread.toLong()
        val latestNext = nextStartDay + halfSpread.toLong()
        val nextEndDay = nextStartDay + learnedPeriodLen.toLong() - 1L
        val fertileStart = ovulationDay - 5L
        val fertileEnd = ovulationDay + 1L

        val daysUntilNext = (nextStartDay - todayEpochDay).toInt()
        val daysUntilOv = (ovulationDay - todayEpochDay).toInt()
        val isOverdue = todayEpochDay > nextStartDay
        val overdueDays = if (isOverdue) (todayEpochDay - nextStartDay).toInt() else 0
        val isInFertile = todayEpochDay in fertileStart..fertileEnd

        val staleThreshold = max(learnedPeriodLen + 2, 10)
        val isStaleOpen =
            latest.isOpen && (todayEpochDay - latest.startEpochDay + 1L) > staleThreshold

        val activePeriodEnd = latest.endEpochDay ?: (latest.startEpochDay + learnedPeriodLen.toLong() - 1L)
        val phase =
            when {
                todayEpochDay in latest.startEpochDay..activePeriodEnd -> CyclePhase.MENSTRUAL
                todayEpochDay in (ovulationDay - 1L)..(ovulationDay + 1L) -> CyclePhase.OVULATION
                todayEpochDay < ovulationDay -> CyclePhase.FOLLICULAR
                else -> CyclePhase.LUTEAL
            }

        val conception = conceptionProbabilityFor(todayEpochDay, ovulationDay)

        val predictions =
            CyclePredictions(
                isPaused = false,
                hasHistory = true,
                currentCycleDay = currentCycleDay,
                currentPhase = phase,
                conceptionProbability = conception,
                nextPeriodStartDay = nextStartDay,
                earliestNextPeriodStartDay = earliestNext,
                latestNextPeriodStartDay = latestNext,
                nextPeriodEndDay = nextEndDay,
                ovulationDay = ovulationDay,
                ovulationSource = ovulationSource,
                fertileWindowStartDay = fertileStart,
                fertileWindowEndDay = fertileEnd,
                daysUntilNextPeriod = daysUntilNext,
                daysUntilOvulation = daysUntilOv,
                isInFertileWindow = isInFertile,
                isOverdue = isOverdue,
                overdueDays = overdueDays,
                isStaleOpenPeriod = isStaleOpen,
                isIrregular = isIrregular,
                learnedCycleLengthDays = learnedCycleLen,
                learnedPeriodLengthDays = learnedPeriodLen,
                learnedLutealLengthDays = learnedLutealLen,
                cycleVariabilityDays = variabilityDays,
                bbtAnalysis = activeBbt,
            )
        return predictions to historyEntries.reversed()
    }

    /**
     * Classic symptothermal 3-over-6 rule:
     * Detects the first day where 3 consecutive BBT readings are each >= 0.2°C above
     * the highest of the preceding 6 readings. Coverline is that preceding-6 maximum.
     */
    fun detectBbtShift(
        dailyLogs: Map<Long, DailyCycleLog>,
        startEpochDay: Long,
        endEpochDay: Long,
    ): BbtAnalysis {
        val readings =
            dailyLogs.values
                .filter { it.epochDay in startEpochDay..endEpochDay && it.bbtCelsius != null }
                .sortedBy { it.epochDay }
                .map { it.epochDay to it.bbtCelsius!! }
        if (readings.size < 9) {
            return BbtAnalysis(readings = readings)
        }
        for (i in 6..(readings.size - 3)) {
            val prevSixMax = (i - 6 until i).maxOf { readings[it].second }
            val threshold = prevSixMax + BBT_SHIFT_DELTA_CELSIUS
            val nextThreeElevated =
                (i until i + 3).all { readings[it].second >= threshold - 1e-6 }
            if (nextThreeElevated) {
                return BbtAnalysis(
                    coverlineCelsius = prevSixMax,
                    detectedShiftDay = readings[i].first - 1L,
                    readings = readings,
                )
            }
        }
        return BbtAnalysis(readings = readings)
    }

    fun conceptionProbabilityFor(
        day: Long,
        ovulationDay: Long,
    ): String {
        val delta = (day - ovulationDay).toInt()
        return when (delta) {
            -2, -1, 0 -> ConceptionProbability.PEAK
            1 -> ConceptionProbability.HIGH
            -5, -4, -3 -> ConceptionProbability.MEDIUM
            else -> ConceptionProbability.LOW
        }
    }

    private fun findLatestLhPeakDay(
        dailyLogs: Map<Long, DailyCycleLog>,
        startEpochDay: Long,
        endEpochDay: Long,
    ): Long? =
        dailyLogs.values
            .filter {
                it.epochDay in startEpochDay..endEpochDay &&
                    it.ovulationTestResult == OvulationTestResult.PEAK
            }.maxByOrNull { it.epochDay }
            ?.epochDay
}
