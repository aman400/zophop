package dev.zophop.plugin.periods

import kotlinx.serialization.Serializable

object CycleTrackingMode {
    const val TRACKING = "TRACKING"
    const val TTC = "TTC"
    const val PAUSED = "PAUSED"

    val ALL = listOf(TRACKING, TTC, PAUSED)

    fun displayLabel(mode: String): String =
        when (mode) {
            TTC -> "Trying to Conceive"
            PAUSED -> "Paused"
            else -> "Cycle Tracking"
        }
}

object PeriodFlowIntensity {
    const val NONE = "NONE"
    const val SPOTTING = "SPOTTING"
    const val LIGHT = "LIGHT"
    const val MEDIUM = "MEDIUM"
    const val HEAVY = "HEAVY"

    val ALL = listOf(NONE, SPOTTING, LIGHT, MEDIUM, HEAVY)

    /** Per clinical cycle conventions, spotting alone does NOT start a new cycle. */
    fun startsCycle(flow: String): Boolean =
        flow == LIGHT || flow == MEDIUM || flow == HEAVY

    fun displayLabel(flow: String): String =
        when (flow) {
            SPOTTING -> "Spotting"
            LIGHT -> "Light"
            MEDIUM -> "Medium"
            HEAVY -> "Heavy"
            else -> "None"
        }
}

object CyclePhase {
    const val MENSTRUAL = "MENSTRUAL"
    const val FOLLICULAR = "FOLLICULAR"
    const val OVULATION = "OVULATION"
    const val LUTEAL = "LUTEAL"
    const val UNKNOWN = "UNKNOWN"

    fun displayLabel(phase: String): String =
        when (phase) {
            MENSTRUAL -> "Menstrual"
            FOLLICULAR -> "Follicular"
            OVULATION -> "Ovulation"
            LUTEAL -> "Luteal"
            else -> "Unknown"
        }
}

object ConceptionProbability {
    const val LOW = "LOW"
    const val MEDIUM = "MEDIUM"
    const val HIGH = "HIGH"
    const val PEAK = "PEAK"

    fun displayLabel(level: String): String =
        when (level) {
            PEAK -> "Peak"
            HIGH -> "High"
            MEDIUM -> "Medium"
            else -> "Low"
        }
}

object OvulationSource {
    const val PREDICTED = "PREDICTED"
    const val LH_PEAK = "LH_PEAK"
    const val BBT_SHIFT = "BBT_SHIFT"
    const val CONFIRMED = "CONFIRMED"

    fun displayLabel(source: String): String =
        when (source) {
            CONFIRMED -> "Confirmed"
            BBT_SHIFT -> "Temp Shift"
            LH_PEAK -> "Ovulation Test"
            else -> "Estimated"
        }
}

object CycleFlag {
    const val NORMAL = "NORMAL"
    const val SHORT = "SHORT"
    const val LONG = "LONG"
    const val IRREGULAR = "IRREGULAR"
}

object PeriodSymptom {
    const val CRAMPS = "CRAMPS"
    const val HEADACHE = "HEADACHE"
    const val BLOATING = "BLOATING"
    const val FATIGUE = "FATIGUE"
    const val BACKACHE = "BACKACHE"
    const val NAUSEA = "NAUSEA"
    const val ACNE = "ACNE"
    const val CRAVINGS = "CRAVINGS"
    const val BREAST_TENDERNESS = "BREAST_TENDERNESS"
    const val INSOMNIA = "INSOMNIA"
    const val OVULATION_PAIN = "OVULATION_PAIN"
    const val MOOD_SWINGS = "MOOD_SWINGS"
    const val DIZZINESS = "DIZZINESS"

    val ALL =
        listOf(
            CRAMPS,
            HEADACHE,
            BLOATING,
            FATIGUE,
            BACKACHE,
            NAUSEA,
            ACNE,
            CRAVINGS,
            BREAST_TENDERNESS,
            INSOMNIA,
            OVULATION_PAIN,
            MOOD_SWINGS,
            DIZZINESS,
        )

    fun displayLabel(symptom: String): String =
        when (symptom) {
            CRAMPS -> "Cramps"
            HEADACHE -> "Headache"
            BLOATING -> "Bloating"
            FATIGUE -> "Fatigue"
            BACKACHE -> "Backache"
            NAUSEA -> "Nausea"
            ACNE -> "Acne"
            CRAVINGS -> "Cravings"
            BREAST_TENDERNESS -> "Tenderness"
            INSOMNIA -> "Insomnia"
            OVULATION_PAIN -> "Ovulation pain"
            MOOD_SWINGS -> "Mood swings"
            DIZZINESS -> "Dizziness"
            else -> symptom.lowercase().replaceFirstChar { it.uppercase() }
        }
}

object PeriodMood {
    const val CALM = "CALM"
    const val HAPPY = "HAPPY"
    const val SENSITIVE = "SENSITIVE"
    const val ANXIOUS = "ANXIOUS"
    const val IRRITABLE = "IRRITABLE"
    const val LOW_ENERGY = "LOW_ENERGY"
    const val FOCUSED = "FOCUSED"

    val ALL = listOf(CALM, HAPPY, SENSITIVE, ANXIOUS, IRRITABLE, LOW_ENERGY, FOCUSED)

    fun displayLabel(mood: String): String =
        when (mood) {
            CALM -> "Calm"
            HAPPY -> "Happy"
            SENSITIVE -> "Sensitive"
            ANXIOUS -> "Anxious"
            IRRITABLE -> "Irritable"
            LOW_ENERGY -> "Low energy"
            FOCUSED -> "Focused"
            else -> mood.lowercase().replaceFirstChar { it.uppercase() }
        }
}

object PeriodMedication {
    const val PAIN_RELIEF = "PAIN_RELIEF"
    const val PRENATAL = "PRENATAL"
    const val IRON = "IRON"
    const val SUPPLEMENTS = "SUPPLEMENTS"
    const val HORMONAL_BC = "HORMONAL_BC"

    val ALL = listOf(PAIN_RELIEF, PRENATAL, IRON, SUPPLEMENTS, HORMONAL_BC)

    fun displayLabel(med: String): String =
        when (med) {
            PAIN_RELIEF -> "Pain relief"
            PRENATAL -> "Prenatal"
            IRON -> "Iron"
            SUPPLEMENTS -> "Supplements"
            HORMONAL_BC -> "Birth control"
            else -> med.lowercase().replaceFirstChar { it.uppercase() }
        }
}

object OvulationTestResult {
    const val NONE = "NONE"
    const val NEGATIVE = "NEGATIVE"
    const val HIGH = "HIGH"
    const val PEAK = "PEAK"

    val ALL = listOf(NONE, NEGATIVE, HIGH, PEAK)

    fun displayLabel(result: String): String =
        when (result) {
            NEGATIVE -> "Negative"
            HIGH -> "High"
            PEAK -> "Peak"
            else -> "None"
        }
}

object CervicalMucusType {
    const val NONE = "NONE"
    const val DRY = "DRY"
    const val STICKY = "STICKY"
    const val CREAMY = "CREAMY"
    const val WATERY = "WATERY"
    const val EGG_WHITE = "EGG_WHITE"

    val ALL = listOf(NONE, DRY, STICKY, CREAMY, WATERY, EGG_WHITE)

    fun displayLabel(type: String): String =
        when (type) {
            DRY -> "Dry"
            STICKY -> "Sticky"
            CREAMY -> "Creamy"
            WATERY -> "Watery"
            EGG_WHITE -> "Egg white"
            else -> "None"
        }
}

object IntimacyType {
    const val NONE = "NONE"
    const val PROTECTED = "PROTECTED"
    const val UNPROTECTED = "UNPROTECTED"

    val ALL = listOf(NONE, PROTECTED, UNPROTECTED)

    fun displayLabel(type: String): String =
        when (type) {
            PROTECTED -> "Protected"
            UNPROTECTED -> "Unprotected"
            else -> "None"
        }
}

object PregnancyTestResult {
    const val NONE = "NONE"
    const val NEGATIVE = "NEGATIVE"
    const val FAINT = "FAINT"
    const val POSITIVE = "POSITIVE"

    val ALL = listOf(NONE, NEGATIVE, FAINT, POSITIVE)

    fun displayLabel(result: String): String =
        when (result) {
            NEGATIVE -> "Negative"
            FAINT -> "Faint line"
            POSITIVE -> "Positive"
            else -> "None"
        }
}

object BbtUnit {
    const val CELSIUS = "CELSIUS"
    const val FAHRENHEIT = "FAHRENHEIT"
}

object PartnerShareScope {
    const val NONE = "NONE"
    const val SUMMARY_ONLY = "SUMMARY_ONLY"
    const val INCLUDE_OVULATION = "INCLUDE_OVULATION"

    val SHAREABLE = listOf(SUMMARY_ONLY, INCLUDE_OVULATION)

    fun displayLabel(scope: String): String =
        when (scope) {
            SUMMARY_ONLY -> "Summary only"
            INCLUDE_OVULATION -> "Summary + ovulation"
            else -> "Off"
        }
}

object CycleSyncAction {
    const val UPSERT_SNAPSHOT = "UPSERT_SNAPSHOT"
    const val REVOKE = "REVOKE"
}

@Serializable
data class PeriodCycleRecord(
    val id: String,
    val startEpochDay: Long,
    val endEpochDay: Long? = null,
    val confirmedOvulationEpochDay: Long? = null,
    val notes: String = "",
    val updatedAtMs: Long = 0L,
) {
    val isOpen: Boolean
        get() = endEpochDay == null

    fun periodLengthDays(fallbackLength: Int): Int {
        val end = endEpochDay ?: return fallbackLength.coerceAtLeast(1)
        return (end - startEpochDay + 1L).toInt().coerceAtLeast(1)
    }
}

@Serializable
data class DailyCycleLog(
    val epochDay: Long,
    val flowIntensity: String = PeriodFlowIntensity.NONE,
    val symptoms: Set<String> = emptySet(),
    val moods: Set<String> = emptySet(),
    val medications: Set<String> = emptySet(),
    val ovulationTestResult: String = OvulationTestResult.NONE,
    val bbtCelsius: Double? = null,
    val cervicalMucus: String = CervicalMucusType.NONE,
    val intimacyType: String = IntimacyType.NONE,
    val pregnancyTestResult: String = PregnancyTestResult.NONE,
    val notes: String = "",
    val updatedAtMs: Long = 0L,
) {
    val hasAnyContent: Boolean
        get() =
            flowIntensity != PeriodFlowIntensity.NONE ||
                symptoms.isNotEmpty() ||
                moods.isNotEmpty() ||
                medications.isNotEmpty() ||
                ovulationTestResult != OvulationTestResult.NONE ||
                bbtCelsius != null ||
                cervicalMucus != CervicalMucusType.NONE ||
                intimacyType != IntimacyType.NONE ||
                pregnancyTestResult != PregnancyTestResult.NONE ||
                notes.isNotBlank()
}

@Serializable
data class PartnerShareConfig(
    val peerId: String,
    val displayName: String,
    val chatId: String = "",
    val shareScope: String = PartnerShareScope.SUMMARY_ONLY,
    val enabled: Boolean = true,
    val lastSharedAtMs: Long = 0L,
)

@Serializable
data class SharedCycleSnapshot(
    val peerId: String,
    val partnerName: String,
    val currentPhase: String = CyclePhase.UNKNOWN,
    val currentCycleDay: Int? = null,
    val nextPeriodStartDay: Long? = null,
    val nextPeriodEndDay: Long? = null,
    val ovulationDay: Long? = null,
    val fertileWindowStartDay: Long? = null,
    val fertileWindowEndDay: Long? = null,
    val shareScope: String = PartnerShareScope.SUMMARY_ONLY,
    val updatedAtMs: Long = 0L,
)

@Serializable
data class PeriodSettings(
    val trackingMode: String = CycleTrackingMode.TRACKING,
    val onboardingCompleted: Boolean = false,
    val averageCycleLengthDays: Int = 28,
    val averagePeriodLengthDays: Int = 5,
    val lutealPhaseLengthDays: Int = 14,
    val remindersEnabled: Boolean = true,
    val remindDaysBefore: Int = 2,
    val lateReminderEnabled: Boolean = true,
    val ovulationReminderEnabled: Boolean = false,
    val dailyLogReminderEnabled: Boolean = false,
    val dailyLogReminderHour: Int = 8,
    val reminderHour: Int = 9,
    val reminderMinute: Int = 0,
    val discreetNotifications: Boolean = true,
    val fertileWindowVisible: Boolean = true,
    val showCycleDayOnCalendar: Boolean = true,
    val autoLearnFromHistory: Boolean = true,
    val biometricLockEnabled: Boolean = false,
    val bbtUnit: String = BbtUnit.CELSIUS,
)

data class BbtAnalysis(
    val coverlineCelsius: Double? = null,
    val detectedShiftDay: Long? = null,
    val readings: List<Pair<Long, Double>> = emptyList(),
)

data class CycleHistoryEntry(
    val record: PeriodCycleRecord,
    val periodLengthDays: Int,
    val cycleLengthDays: Int? = null,
    val ovulationDay: Long? = null,
    val follicularLengthDays: Int? = null,
    val lutealLengthDays: Int? = null,
    val flag: String = CycleFlag.NORMAL,
)

data class CyclePredictions(
    val isPaused: Boolean = false,
    val hasHistory: Boolean = false,
    val currentCycleDay: Int? = null,
    val currentPhase: String = CyclePhase.UNKNOWN,
    val conceptionProbability: String = ConceptionProbability.LOW,
    val nextPeriodStartDay: Long? = null,
    val earliestNextPeriodStartDay: Long? = null,
    val latestNextPeriodStartDay: Long? = null,
    val nextPeriodEndDay: Long? = null,
    val ovulationDay: Long? = null,
    val ovulationSource: String = OvulationSource.PREDICTED,
    val fertileWindowStartDay: Long? = null,
    val fertileWindowEndDay: Long? = null,
    val daysUntilNextPeriod: Int? = null,
    val daysUntilOvulation: Int? = null,
    val isInFertileWindow: Boolean = false,
    val isOverdue: Boolean = false,
    val overdueDays: Int = 0,
    val isStaleOpenPeriod: Boolean = false,
    val isIrregular: Boolean = false,
    val learnedCycleLengthDays: Int = 28,
    val learnedPeriodLengthDays: Int = 5,
    val learnedLutealLengthDays: Int = 14,
    val cycleVariabilityDays: Int = 0,
    val bbtAnalysis: BbtAnalysis = BbtAnalysis(),
)

/**
 * Strictly sanitized card payload embedded in `ChatRichPayload.miniAppPayloadJson`.
 * Never includes private notes, symptoms, moods, medications, BBT, LH, cervical mucus,
 * intimacy, or pregnancy test results.
 */
@Serializable
data class CyclePartnerCardPayload(
    val shareId: String,
    val partnerName: String = "",
    val currentPhase: String = CyclePhase.UNKNOWN,
    val currentCycleDay: Int? = null,
    val nextPeriodStartDay: Long? = null,
    val nextPeriodEndDay: Long? = null,
    val ovulationDay: Long? = null,
    val fertileWindowStartDay: Long? = null,
    val fertileWindowEndDay: Long? = null,
    val shareScope: String = PartnerShareScope.SUMMARY_ONLY,
    val updatedAtMs: Long = 0L,
)

/**
 * Strictly sanitized P2P sync envelope exchanged via `P2pMiniAppEnvelope`.
 * Never includes private clinical details or notes.
 */
@Serializable
data class CycleSyncEnvelope(
    val action: String = CycleSyncAction.UPSERT_SNAPSHOT,
    val shareId: String,
    val partnerName: String = "",
    val currentPhase: String = CyclePhase.UNKNOWN,
    val currentCycleDay: Int? = null,
    val nextPeriodStartDay: Long? = null,
    val nextPeriodEndDay: Long? = null,
    val ovulationDay: Long? = null,
    val fertileWindowStartDay: Long? = null,
    val fertileWindowEndDay: Long? = null,
    val shareScope: String = PartnerShareScope.SUMMARY_ONLY,
    val updatedAtMs: Long = 0L,
)

/**
 * Versioned backup payload serialized by `PeriodsBackupInterceptor`.
 */
@Serializable
data class PeriodsBackupSnapshot(
    val schemaVersion: Int = 1,
    val cycles: List<PeriodCycleRecord> = emptyList(),
    val dailyLogs: List<DailyCycleLog> = emptyList(),
    val settings: PeriodSettings = PeriodSettings(),
    val partnerShares: List<PartnerShareConfig> = emptyList(),
    val incomingPartnerSnapshots: List<SharedCycleSnapshot> = emptyList(),
)
