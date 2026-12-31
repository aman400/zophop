package dev.zophop.plugin.periods

import dev.zophop.domain.model.AppJson

/**
 * Pure-KMP export helper for doctor visits and personal backups.
 */
object PeriodExport {
    fun exportCyclesCsv(
        history: List<CycleHistoryEntry>,
        dailyLogs: Map<Long, DailyCycleLog>,
        bbtUnit: String = BbtUnit.CELSIUS,
    ): String {
        val sb = StringBuilder()
        sb.appendLine(
            "record_type,date,end_date,cycle_length_days,period_length_days,ovulation_date," +
                "follicular_days,luteal_days,flag,flow,lh_test,bbt,cervical_mucus,symptoms,moods," +
                "medications,intimacy,pregnancy_test,notes",
        )
        history
            .sortedBy { it.record.startEpochDay }
            .forEach { entry ->
                val startIso = PeriodDateMath.civilFromDays(entry.record.startEpochDay).toIsoString()
                val endIso = entry.record.endEpochDay?.let { PeriodDateMath.civilFromDays(it).toIsoString() }.orEmpty()
                val ovIso = entry.ovulationDay?.let { PeriodDateMath.civilFromDays(it).toIsoString() }.orEmpty()
                sb.appendLine(
                    listOf(
                        "CYCLE",
                        startIso,
                        endIso,
                        entry.cycleLengthDays?.toString().orEmpty(),
                        entry.periodLengthDays.toString(),
                        ovIso,
                        entry.follicularLengthDays?.toString().orEmpty(),
                        entry.lutealLengthDays?.toString().orEmpty(),
                        entry.flag,
                        "",
                        "",
                        "",
                        "",
                        "",
                        "",
                        "",
                        "",
                        "",
                        csvEscape(entry.record.notes),
                    ).joinToString(","),
                )
            }
        dailyLogs.values
            .sortedBy { it.epochDay }
            .forEach { log ->
                val dateIso = PeriodDateMath.civilFromDays(log.epochDay).toIsoString()
                val bbtStr = log.bbtCelsius?.let { PeriodDateMath.formatTemperature(it, bbtUnit) }.orEmpty()
                sb.appendLine(
                    listOf(
                        "LOG",
                        dateIso,
                        "",
                        "",
                        "",
                        "",
                        "",
                        "",
                        "",
                        log.flowIntensity,
                        log.ovulationTestResult,
                        bbtStr,
                        log.cervicalMucus,
                        csvEscape(log.symptoms.sorted().joinToString(";")),
                        csvEscape(log.moods.sorted().joinToString(";")),
                        csvEscape(log.medications.sorted().joinToString(";")),
                        log.intimacyType,
                        log.pregnancyTestResult,
                        csvEscape(log.notes),
                    ).joinToString(","),
                )
            }
        return sb.toString()
    }

    fun exportSnapshotJson(snapshot: PeriodsBackupSnapshot): String =
        AppJson.encodeToString(snapshot)

    private fun csvEscape(raw: String): String {
        if (raw.isEmpty()) return ""
        val needsQuotes = raw.contains(',') || raw.contains('"') || raw.contains('\n') || raw.contains('\r')
        if (!needsQuotes) return raw
        return "\"" + raw.replace("\"", "\"\"") + "\""
    }
}
