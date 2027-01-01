package dev.zophop.plugin.periods

import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.api.miniapp.InMemoryMiniAppStorage
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PeriodsCoreTest {
    @Test
    fun dateMath_roundTripsAndLeapYears() {
        val samples =
            listOf(
                PeriodDateMath.CivilDate(1970, 1, 1),
                PeriodDateMath.CivilDate(2000, 2, 29),
                PeriodDateMath.CivilDate(2024, 2, 29),
                PeriodDateMath.CivilDate(2026, 12, 31),
                PeriodDateMath.CivilDate(2028, 2, 29),
            )
        samples.forEach { date ->
            val day = date.toEpochDay()
            assertEquals(date, PeriodDateMath.civilFromDays(day))
        }
        assertTrue(PeriodDateMath.isLeapYear(2000))
        assertTrue(PeriodDateMath.isLeapYear(2024))
        assertFalse(PeriodDateMath.isLeapYear(1900))
        assertEquals(29, PeriodDateMath.daysInMonth(2024, 2))
        assertEquals(28, PeriodDateMath.daysInMonth(2025, 2))
        val grid = PeriodDateMath.monthGridDays(2026, 12)
        assertEquals(0, grid.size % 7)
        assertEquals(31, grid.filterNotNull().size)
        val f = PeriodDateMath.celsiusToFahrenheit(37.0)
        assertEquals(98.6, f)
        assertEquals(37.0, PeriodDateMath.fahrenheitToCelsius(98.6))
    }

    @Test
    fun predictionEngine_handlesEmptyAndLearnsAveragesWithOutlierFiltering() {
        val (emptyPred, emptyHistory) =
            PeriodPredictionEngine.analyze(emptyList(), emptyMap(), PeriodSettings(), todayEpochDay = 20_000L)
        assertFalse(emptyPred.hasHistory)
        assertTrue(emptyHistory.isEmpty())

        // Cycles: 28d, 30d, 75d (outlier ignored), 29d
        val cycles =
            listOf(
                PeriodCycleRecord("c1", startEpochDay = 1000, endEpochDay = 1004),
                PeriodCycleRecord("c2", startEpochDay = 1028, endEpochDay = 1032),
                PeriodCycleRecord("c3", startEpochDay = 1058, endEpochDay = 1061),
                PeriodCycleRecord("c4", startEpochDay = 1133, endEpochDay = 1138),
                PeriodCycleRecord("c5", startEpochDay = 1162, endEpochDay = null),
            )
        val (pred, history) =
            PeriodPredictionEngine.analyze(cycles, emptyMap(), PeriodSettings(), todayEpochDay = 1170)
        assertTrue(pred.hasHistory)
        assertEquals(29, pred.learnedCycleLengthDays) // avg(28, 30, 29)
        assertEquals(5, pred.learnedPeriodLengthDays) // avg(5, 5, 4, 6)
        assertEquals(5, history.size)
        assertEquals(CycleFlag.LONG, history.first { it.record.id == "c3" }.flag)
    }

    @Test
    fun predictionEngine_ovulationPriorityAndBbtThreeOverSix() {
        val start = 20_000L
        val cycles = listOf(PeriodCycleRecord("c1", startEpochDay = start, endEpochDay = start + 4))
        // 6 pre-shift readings <= 36.4, then 3 readings >= 36.6
        val bbtLogs =
            buildMap<Long, DailyCycleLog> {
                listOf(36.3, 36.35, 36.4, 36.32, 36.38, 36.36, 36.65, 36.7, 36.72).forEachIndexed { idx, temp ->
                    val d = start + 8 + idx
                    put(d, DailyCycleLog(epochDay = d, bbtCelsius = temp))
                }
                put(
                    start + 12,
                    get(start + 12)!!.copy(ovulationTestResult = OvulationTestResult.PEAK),
                )
            }
        val (bbtPred, _) =
            PeriodPredictionEngine.analyze(cycles, bbtLogs, PeriodSettings(), todayEpochDay = start + 18)
        assertEquals(OvulationSource.BBT_SHIFT, bbtPred.ovulationSource)
        assertEquals(start + 13, bbtPred.ovulationDay)
        assertEquals(36.4, bbtPred.bbtAnalysis.coverlineCelsius)

        // Confirmed overrides BBT shift
        val confirmedCycles =
            listOf(PeriodCycleRecord("c1", startEpochDay = start, endEpochDay = start + 4, confirmedOvulationEpochDay = start + 14))
        val (confPred, _) =
            PeriodPredictionEngine.analyze(confirmedCycles, bbtLogs, PeriodSettings(), todayEpochDay = start + 18)
        assertEquals(OvulationSource.CONFIRMED, confPred.ovulationSource)
        assertEquals(start + 14, confPred.ovulationDay)
        assertEquals(ConceptionProbability.PEAK, PeriodPredictionEngine.conceptionProbabilityFor(start + 13, start + 14))
        assertEquals(ConceptionProbability.MEDIUM, PeriodPredictionEngine.conceptionProbabilityFor(start + 10, start + 14))
    }

    @Test
    fun repository_spottingDoesNotStartCycleAndFlowMergesWithinThreeDays() = runTest {
        val storage = InMemoryMiniAppStorage(PeriodsMiniAppPlugin.APP_ID)
        val day = 20_500L
        val repo =
            PeriodRepository(
                storage = storage,
                nowMs = { day * PeriodDateMath.MS_PER_DAY },
                tzOffsetSeconds = { 0 },
            )
        repo.logFlowDay(day, PeriodFlowIntensity.SPOTTING)
        assertEquals(0, repo.cycles.value.size)

        val c = repo.startPeriod(day)
        repo.endPeriod(c.id, day + 4)
        // Flow 2 days after end merges into same cycle
        repo.logFlowDay(day + 6, PeriodFlowIntensity.LIGHT)
        assertEquals(1, repo.cycles.value.size)
        assertEquals(day + 6, repo.cycles.value.first().endEpochDay)
    }

    @Test
    fun partnerSync_neverLeaksPrivateClinicalFieldsAndSupportsRevoke() = runTest {
        val storage = InMemoryMiniAppStorage(PeriodsMiniAppPlugin.APP_ID)
        val day = 20_500L
        val sent = mutableListOf<Pair<String, String>>()
        val repo =
            PeriodRepository(
                storage = storage,
                nowMs = { day * PeriodDateMath.MS_PER_DAY },
                tzOffsetSeconds = { 0 },
            )
        repo.syncHook =
            object : PeriodSyncHook {
                override suspend fun onSendEnvelope(peerId: String, envelopeJson: String): Boolean {
                    sent.add(peerId to envelopeJson)
                    return true
                }
            }
        repo.startPeriod(day - 10)
        repo.upsertDailyLog(
            DailyCycleLog(
                epochDay = day,
                flowIntensity = PeriodFlowIntensity.HEAVY,
                symptoms = setOf(PeriodSymptom.CRAMPS),
                moods = setOf(PeriodMood.ANXIOUS),
                medications = setOf(PeriodMedication.PAIN_RELIEF),
                ovulationTestResult = OvulationTestResult.PEAK,
                bbtCelsius = 36.85,
                cervicalMucus = CervicalMucusType.EGG_WHITE,
                intimacyType = IntimacyType.UNPROTECTED,
                pregnancyTestResult = PregnancyTestResult.FAINT,
                notes = "SECRET_PRIVATE_NOTE",
            ),
        )
        repo.upsertPartnerShare(
            PartnerShareConfig(
                peerId = "peer_partner",
                displayName = "Partner",
                shareScope = PartnerShareScope.SUMMARY_ONLY,
                enabled = true,
            ),
        )
        assertTrue(sent.isNotEmpty())
        val raw = sent.last().second
        assertFalse(raw.contains("SECRET_PRIVATE_NOTE"))
        assertFalse(raw.contains("CRAMPS"))
        assertFalse(raw.contains("36.85"))
        assertFalse(raw.contains("UNPROTECTED"))
        assertFalse(raw.contains("FAINT"))
        val decoded = AppJson.decodeFromString<CycleSyncEnvelope>(raw)
        assertNull(decoded.ovulationDay)
        assertNull(decoded.fertileWindowStartDay)

        repo.applyRemoteEnvelope("peer_partner", decoded)
        assertEquals(1, repo.incomingPartnerSnapshots.value.size)

        repo.revokePartnerShare("peer_partner")
        val revokeDecoded = AppJson.decodeFromString<CycleSyncEnvelope>(sent.last().second)
        assertEquals(CycleSyncAction.REVOKE, revokeDecoded.action)
        repo.applyRemoteEnvelope("peer_partner", revokeDecoded)
        assertTrue(repo.incomingPartnerSnapshots.value.isEmpty())
    }

    @Test
    fun backupAndCsvExport_roundTrip() = runTest {
        val storage = InMemoryMiniAppStorage(PeriodsMiniAppPlugin.APP_ID)
        val day = 20_500L
        val repo =
            PeriodRepository(
                storage = storage,
                nowMs = { day * PeriodDateMath.MS_PER_DAY },
                tzOffsetSeconds = { 0 },
            )
        repo.seedOnboardingCycles(
            pastPeriods = listOf((day - 35) to (day - 31), (day - 7) to (day - 3)),
            averageCycleLengthDays = 28,
            averagePeriodLengthDays = 5,
            trackingMode = CycleTrackingMode.TTC,
        )
        val csv = repo.exportCsv()
        assertTrue(csv.startsWith("record_type,date,end_date"))
        assertTrue(csv.contains("CYCLE,"))

        val backupJson = PeriodsBackupInterceptor.exportJson(storage)
        assertNotNull(backupJson)
        val restoredStorage = InMemoryMiniAppStorage(PeriodsMiniAppPlugin.APP_ID)
        PeriodsBackupInterceptor.importJson(restoredStorage, backupJson, schemaVersion = 1)
        val restoredRepo =
            PeriodRepository(
                storage = restoredStorage,
                nowMs = { day * PeriodDateMath.MS_PER_DAY },
                tzOffsetSeconds = { 0 },
            )
        restoredRepo.hydrateIfNeeded()
        assertEquals(2, restoredRepo.cycles.value.size)
        assertTrue(restoredRepo.settings.value.onboardingCompleted)
    }
}
