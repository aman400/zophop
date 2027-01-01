package dev.zophop.plugin.periods

import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.api.miniapp.MiniAppEvent
import dev.zophop.plugin.api.miniapp.MiniAppEventBus
import dev.zophop.plugin.api.miniapp.MiniAppStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface PeriodReminderHook {
    fun onScheduleNextPeriod(
        triggerAtMs: Long,
        daysBefore: Int,
        discreet: Boolean,
    )

    fun onScheduleLateCheckIn(
        triggerAtMs: Long,
        discreet: Boolean,
    )

    fun onScheduleOvulation(
        triggerAtMs: Long,
        discreet: Boolean,
    )

    fun onScheduleDailyLog(
        hour: Int,
        minute: Int,
        discreet: Boolean,
    )

    fun onCancelAll()

    object NoOp : PeriodReminderHook {
        override fun onScheduleNextPeriod(triggerAtMs: Long, daysBefore: Int, discreet: Boolean) {}

        override fun onScheduleLateCheckIn(triggerAtMs: Long, discreet: Boolean) {}

        override fun onScheduleOvulation(triggerAtMs: Long, discreet: Boolean) {}

        override fun onScheduleDailyLog(hour: Int, minute: Int, discreet: Boolean) {}

        override fun onCancelAll() {}
    }
}

interface PeriodSyncHook {
    suspend fun onSendEnvelope(
        peerId: String,
        envelopeJson: String,
    ): Boolean

    object NoOp : PeriodSyncHook {
        override suspend fun onSendEnvelope(
            peerId: String,
            envelopeJson: String,
        ): Boolean = false
    }
}

/**
 * Pure-KMP repository storing encrypted Cycle Tracker data inside [MiniAppStorage].
 * Mirrors [dev.zophop.plugin.appointments.AppointmentRepository].
 */
class PeriodRepository(
    private val storage: MiniAppStorage,
    private val nowMs: () -> Long = ::periodCurrentEpochMillis,
    private val tzOffsetSeconds: () -> Int = ::periodCurrentTimeZoneOffsetSeconds,
    private val eventBus: MiniAppEventBus = MiniAppEventBus.global,
) {
    private val mutex = Mutex()
    private var hydrated = false

    private val _cycles = MutableStateFlow<List<PeriodCycleRecord>>(emptyList())
    val cycles: StateFlow<List<PeriodCycleRecord>> = _cycles.asStateFlow()

    private val _dailyLogs = MutableStateFlow<Map<Long, DailyCycleLog>>(emptyMap())
    val dailyLogs: StateFlow<Map<Long, DailyCycleLog>> = _dailyLogs.asStateFlow()

    private val _settings = MutableStateFlow(PeriodSettings())
    val settings: StateFlow<PeriodSettings> = _settings.asStateFlow()

    private val _predictions = MutableStateFlow(CyclePredictions())
    val predictions: StateFlow<CyclePredictions> = _predictions.asStateFlow()

    private val _historyEntries = MutableStateFlow<List<CycleHistoryEntry>>(emptyList())
    val historyEntries: StateFlow<List<CycleHistoryEntry>> = _historyEntries.asStateFlow()

    private val _partnerShares = MutableStateFlow<List<PartnerShareConfig>>(emptyList())
    val partnerShares: StateFlow<List<PartnerShareConfig>> = _partnerShares.asStateFlow()

    private val _incomingPartnerSnapshots = MutableStateFlow<List<SharedCycleSnapshot>>(emptyList())
    val incomingPartnerSnapshots: StateFlow<List<SharedCycleSnapshot>> = _incomingPartnerSnapshots.asStateFlow()

    @kotlin.concurrent.Volatile
    var reminderHook: PeriodReminderHook = PeriodReminderHook.NoOp

    @kotlin.concurrent.Volatile
    var syncHook: PeriodSyncHook = PeriodSyncHook.NoOp

    @kotlin.concurrent.Volatile
    var isEnabledProvider: () -> Boolean = { true }

    @kotlin.concurrent.Volatile
    var localDisplayNameProvider: () -> String = { "" }

    fun todayEpochDay(): Long = PeriodDateMath.todayEpochDay(nowMs(), tzOffsetSeconds())

    suspend fun hydrateIfNeeded() {
        mutex.withLock {
            if (hydrated) return
            val loadedCycles =
                storage
                    .listKeys(KEY_CYCLE_PREFIX)
                    .mapNotNull { key ->
                        val raw = storage.get(key) ?: return@mapNotNull null
                        runCatching { AppJson.decodeFromString<PeriodCycleRecord>(raw) }.getOrNull()
                    }.sortedBy { it.startEpochDay }

            val loadedLogs =
                storage
                    .listKeys(KEY_LOG_PREFIX)
                    .mapNotNull { key ->
                        val raw = storage.get(key) ?: return@mapNotNull null
                        runCatching { AppJson.decodeFromString<DailyCycleLog>(raw) }.getOrNull()
                    }.associateBy { it.epochDay }

            val loadedSettings =
                storage.get(KEY_SETTINGS)?.let { raw ->
                    runCatching { AppJson.decodeFromString<PeriodSettings>(raw) }.getOrNull()
                } ?: PeriodSettings()

            val loadedShares =
                storage
                    .listKeys(KEY_PARTNER_PREFIX)
                    .mapNotNull { key ->
                        val raw = storage.get(key) ?: return@mapNotNull null
                        runCatching { AppJson.decodeFromString<PartnerShareConfig>(raw) }.getOrNull()
                    }.sortedBy { it.displayName.lowercase() }

            val loadedIncoming =
                storage
                    .listKeys(KEY_INCOMING_PREFIX)
                    .mapNotNull { key ->
                        val raw = storage.get(key) ?: return@mapNotNull null
                        runCatching { AppJson.decodeFromString<SharedCycleSnapshot>(raw) }.getOrNull()
                    }.sortedByDescending { it.updatedAtMs }

            _cycles.value = loadedCycles
            _dailyLogs.value = loadedLogs
            _settings.value = loadedSettings
            _partnerShares.value = loadedShares
            _incomingPartnerSnapshots.value = loadedIncoming
            recomputeLocked()
            hydrated = true
        }
    }

    /**
     * Reloads cycle state from [storage] after a backup restore and refreshes reminders if enabled.
     */
    suspend fun rehydrateFromStorage() {
        mutex.withLock {
            hydrated = false
        }
        hydrateIfNeeded()
        if (isEnabledProvider()) {
            rescheduleReminders()
        }
    }

    suspend fun startPeriod(
        epochDay: Long = todayEpochDay(),
        notes: String = "",
        id: String = generateId("cycle", epochDay),
    ): PeriodCycleRecord {
        hydrateIfNeeded()
        val now = nowMs()
        val existingSorted = _cycles.value.sortedBy { it.startEpochDay }

        // Period merge rule: if starting within <= 3 days of the previous period's end, extend it
        val mergeCandidate =
            existingSorted.lastOrNull { rec ->
                val refEnd = rec.endEpochDay ?: rec.startEpochDay
                epochDay >= rec.startEpochDay && (epochDay - refEnd) in 0..PeriodPredictionEngine.PERIOD_MERGE_GAP_DAYS
            }
        if (mergeCandidate != null) {
            val merged =
                mergeCandidate.copy(
                    endEpochDay = maxOf(mergeCandidate.endEpochDay ?: epochDay, epochDay),
                    notes = if (notes.isNotBlank()) notes else mergeCandidate.notes,
                    updatedAtMs = now,
                )
            upsertCycle(merged)
            return merged
        }

        // Auto-close any older open cycle to prevent overlapping open periods
        existingSorted
            .filter { it.isOpen && it.startEpochDay < epochDay }
            .forEach { open ->
                val inferredEnd =
                    minOf(
                        open.startEpochDay + _settings.value.averagePeriodLengthDays.toLong() - 1L,
                        epochDay - 1L,
                    ).coerceAtLeast(open.startEpochDay)
                saveCycleInternal(open.copy(endEpochDay = inferredEnd, updatedAtMs = now))
            }

        val record =
            PeriodCycleRecord(
                id = id,
                startEpochDay = epochDay,
                endEpochDay = null,
                notes = notes,
                updatedAtMs = now,
            )
        saveCycleInternal(record)
        onStateChanged(eventType = "period_started")
        return record
    }

    suspend fun endPeriod(
        cycleId: String,
        endEpochDay: Long = todayEpochDay(),
    ): PeriodCycleRecord? {
        hydrateIfNeeded()
        val current = _cycles.value.firstOrNull { it.id == cycleId } ?: return null
        val clampedEnd = endEpochDay.coerceAtLeast(current.startEpochDay)
        val updated = current.copy(endEpochDay = clampedEnd, updatedAtMs = nowMs())
        saveCycleInternal(updated)
        onStateChanged(eventType = "period_ended")
        return updated
    }

    suspend fun upsertCycle(record: PeriodCycleRecord): PeriodCycleRecord {
        hydrateIfNeeded()
        val normalized = record.copy(updatedAtMs = nowMs())
        saveCycleInternal(normalized)
        onStateChanged(eventType = "period_cycle_upserted")
        return normalized
    }

    suspend fun deleteCycle(cycleId: String) {
        hydrateIfNeeded()
        storage.delete(keyForCycle(cycleId))
        _cycles.value = _cycles.value.filterNot { it.id == cycleId }
        onStateChanged(eventType = "period_cycle_deleted")
    }

    suspend fun confirmOvulation(
        cycleId: String,
        ovulationEpochDay: Long?,
    ): PeriodCycleRecord? {
        hydrateIfNeeded()
        val current = _cycles.value.firstOrNull { it.id == cycleId } ?: return null
        val updated =
            current.copy(
                confirmedOvulationEpochDay = ovulationEpochDay,
                updatedAtMs = nowMs(),
            )
        saveCycleInternal(updated)
        onStateChanged(eventType = "period_ovulation_updated")
        return updated
    }

    /**
     * Logs a day's flow intensity following clinical cycle rules:
     * - [PeriodFlowIntensity.SPOTTING] never starts or splits a cycle.
     * - [PeriodFlowIntensity.LIGHT]/[MEDIUM]/[HEAVY] extends a cycle within <= 3 days or starts a new one.
     */
    suspend fun logFlowDay(
        epochDay: Long,
        flowIntensity: String,
    ): DailyCycleLog {
        hydrateIfNeeded()
        val existingLog = _dailyLogs.value[epochDay] ?: DailyCycleLog(epochDay = epochDay)
        val saved = upsertDailyLog(existingLog.copy(flowIntensity = flowIntensity))
        if (PeriodFlowIntensity.startsCycle(flowIntensity)) {
            val coveredByExisting =
                _cycles.value.any { rec ->
                    val end = rec.endEpochDay ?: (rec.startEpochDay + _settings.value.averagePeriodLengthDays.toLong())
                    epochDay in rec.startEpochDay..end
                }
            if (!coveredByExisting) {
                startPeriod(epochDay = epochDay)
            }
        }
        return saved
    }

    suspend fun upsertDailyLog(log: DailyCycleLog): DailyCycleLog {
        hydrateIfNeeded()
        val normalized = log.copy(updatedAtMs = nowMs())
        if (!normalized.hasAnyContent) {
            storage.delete(keyForLog(normalized.epochDay))
            _dailyLogs.value = _dailyLogs.value - normalized.epochDay
        } else {
            storage.put(keyForLog(normalized.epochDay), AppJson.encodeToString(normalized))
            _dailyLogs.value = _dailyLogs.value + (normalized.epochDay to normalized)
        }
        onStateChanged(eventType = "period_log_updated")
        return normalized
    }

    suspend fun deleteDailyLog(epochDay: Long) {
        hydrateIfNeeded()
        storage.delete(keyForLog(epochDay))
        _dailyLogs.value = _dailyLogs.value - epochDay
        onStateChanged(eventType = "period_log_deleted")
    }

    suspend fun updateSettings(newSettings: PeriodSettings): PeriodSettings {
        hydrateIfNeeded()
        val clamped =
            newSettings.copy(
                averageCycleLengthDays = newSettings.averageCycleLengthDays.coerceIn(21, 45),
                averagePeriodLengthDays = newSettings.averagePeriodLengthDays.coerceIn(2, 10),
                lutealPhaseLengthDays = newSettings.lutealPhaseLengthDays.coerceIn(10, 17),
                remindDaysBefore = newSettings.remindDaysBefore.coerceIn(0, 7),
                reminderHour = newSettings.reminderHour.coerceIn(0, 23),
                reminderMinute = newSettings.reminderMinute.coerceIn(0, 59),
                dailyLogReminderHour = newSettings.dailyLogReminderHour.coerceIn(0, 23),
            )
        storage.put(KEY_SETTINGS, AppJson.encodeToString(clamped))
        _settings.value = clamped
        onStateChanged(eventType = "period_settings_updated")
        return clamped
    }

    suspend fun seedOnboardingCycles(
        pastPeriods: List<Pair<Long, Long?>>,
        averageCycleLengthDays: Int,
        averagePeriodLengthDays: Int,
        trackingMode: String,
        remindersEnabled: Boolean = true,
        biometricLockEnabled: Boolean = false,
    ) {
        hydrateIfNeeded()
        val now = nowMs()
        pastPeriods
            .sortedBy { it.first }
            .forEachIndexed { idx, (start, end) ->
                val clampedEnd = end?.takeIf { it >= start }
                val rec =
                    PeriodCycleRecord(
                        id = generateId("onboard_$idx", start),
                        startEpochDay = start,
                        endEpochDay = clampedEnd,
                        updatedAtMs = now,
                    )
                saveCycleInternal(rec)
            }
        updateSettings(
            _settings.value.copy(
                trackingMode = trackingMode,
                onboardingCompleted = true,
                averageCycleLengthDays = averageCycleLengthDays,
                averagePeriodLengthDays = averagePeriodLengthDays,
                remindersEnabled = remindersEnabled,
                biometricLockEnabled = biometricLockEnabled,
            ),
        )
    }

    suspend fun upsertPartnerShare(config: PartnerShareConfig): PartnerShareConfig {
        hydrateIfNeeded()
        val normalized = config.copy(lastSharedAtMs = nowMs())
        storage.put(keyForPartner(normalized.peerId), AppJson.encodeToString(normalized))
        _partnerShares.value =
            (_partnerShares.value.filterNot { it.peerId == normalized.peerId } + normalized)
                .sortedBy { it.displayName.lowercase() }
        if (normalized.enabled && normalized.shareScope != PartnerShareScope.NONE) {
            sendSnapshotToPartner(normalized)
        } else {
            sendRevokeToPartner(normalized.peerId)
        }
        return normalized
    }

    suspend fun revokePartnerShare(peerId: String) {
        hydrateIfNeeded()
        storage.delete(keyForPartner(peerId))
        _partnerShares.value = _partnerShares.value.filterNot { it.peerId == peerId }
        sendRevokeToPartner(peerId)
    }

    suspend fun syncEnabledPartners() {
        hydrateIfNeeded()
        if (!isEnabledProvider()) return
        _partnerShares.value
            .filter { it.enabled && it.shareScope != PartnerShareScope.NONE }
            .forEach { sendSnapshotToPartner(it) }
    }

    fun buildSanitizedCardPayload(
        shareId: String,
        scope: String,
    ): CyclePartnerCardPayload {
        val preds = _predictions.value
        val includeOv = scope == PartnerShareScope.INCLUDE_OVULATION
        return CyclePartnerCardPayload(
            shareId = shareId,
            partnerName = localDisplayNameProvider(),
            currentPhase = if (preds.isPaused) CyclePhase.UNKNOWN else preds.currentPhase,
            currentCycleDay = if (preds.isPaused) null else preds.currentCycleDay,
            nextPeriodStartDay = if (preds.isPaused) null else preds.nextPeriodStartDay,
            nextPeriodEndDay = if (preds.isPaused) null else preds.nextPeriodEndDay,
            ovulationDay = if (includeOv && !preds.isPaused) preds.ovulationDay else null,
            fertileWindowStartDay = if (includeOv && !preds.isPaused) preds.fertileWindowStartDay else null,
            fertileWindowEndDay = if (includeOv && !preds.isPaused) preds.fertileWindowEndDay else null,
            shareScope = scope,
            updatedAtMs = nowMs(),
        )
    }

    fun buildSanitizedSyncEnvelope(
        shareId: String,
        scope: String,
        action: String = CycleSyncAction.UPSERT_SNAPSHOT,
    ): CycleSyncEnvelope {
        if (action == CycleSyncAction.REVOKE) {
            return CycleSyncEnvelope(
                action = CycleSyncAction.REVOKE,
                shareId = shareId,
                partnerName = localDisplayNameProvider(),
                shareScope = PartnerShareScope.NONE,
                updatedAtMs = nowMs(),
            )
        }
        val card = buildSanitizedCardPayload(shareId = shareId, scope = scope)
        return CycleSyncEnvelope(
            action = CycleSyncAction.UPSERT_SNAPSHOT,
            shareId = card.shareId,
            partnerName = card.partnerName,
            currentPhase = card.currentPhase,
            currentCycleDay = card.currentCycleDay,
            nextPeriodStartDay = card.nextPeriodStartDay,
            nextPeriodEndDay = card.nextPeriodEndDay,
            ovulationDay = card.ovulationDay,
            fertileWindowStartDay = card.fertileWindowStartDay,
            fertileWindowEndDay = card.fertileWindowEndDay,
            shareScope = card.shareScope,
            updatedAtMs = card.updatedAtMs,
        )
    }

    suspend fun applyRemoteEnvelope(
        peerId: String,
        envelope: CycleSyncEnvelope,
    ) {
        hydrateIfNeeded()
        if (envelope.action == CycleSyncAction.REVOKE) {
            storage.delete(keyForIncoming(peerId))
            _incomingPartnerSnapshots.value =
                _incomingPartnerSnapshots.value.filterNot { it.peerId == peerId }
            return
        }
        val snapshot =
            SharedCycleSnapshot(
                peerId = peerId,
                partnerName = envelope.partnerName.ifBlank { "Partner" },
                currentPhase = envelope.currentPhase,
                currentCycleDay = envelope.currentCycleDay,
                nextPeriodStartDay = envelope.nextPeriodStartDay,
                nextPeriodEndDay = envelope.nextPeriodEndDay,
                ovulationDay = envelope.ovulationDay,
                fertileWindowStartDay = envelope.fertileWindowStartDay,
                fertileWindowEndDay = envelope.fertileWindowEndDay,
                shareScope = envelope.shareScope,
                updatedAtMs = envelope.updatedAtMs.takeIf { it > 0L } ?: nowMs(),
            )
        storage.put(keyForIncoming(peerId), AppJson.encodeToString(snapshot))
        _incomingPartnerSnapshots.value =
            (_incomingPartnerSnapshots.value.filterNot { it.peerId == peerId } + snapshot)
                .sortedByDescending { it.updatedAtMs }
    }

    fun rescheduleReminders() {
        val currentSettings = _settings.value
        val preds = _predictions.value
        reminderHook.onCancelAll()
        if (!isEnabledProvider() || currentSettings.trackingMode == CycleTrackingMode.PAUSED) {
            return
        }
        val now = nowMs()
        val tz = tzOffsetSeconds()
        if (currentSettings.remindersEnabled && preds.nextPeriodStartDay != null) {
            val reminderDay = preds.nextPeriodStartDay - currentSettings.remindDaysBefore.toLong()
            val triggerMs =
                PeriodDateMath.localTimeToEpochMs(
                    epochDay = reminderDay,
                    hour = currentSettings.reminderHour,
                    minute = currentSettings.reminderMinute,
                    tzOffsetSeconds = tz,
                )
            if (triggerMs > now) {
                reminderHook.onScheduleNextPeriod(
                    triggerAtMs = triggerMs,
                    daysBefore = currentSettings.remindDaysBefore,
                    discreet = currentSettings.discreetNotifications,
                )
            }
            if (currentSettings.lateReminderEnabled) {
                val lateDay = preds.nextPeriodStartDay + 1L
                val lateMs =
                    PeriodDateMath.localTimeToEpochMs(
                        epochDay = lateDay,
                        hour = currentSettings.reminderHour,
                        minute = currentSettings.reminderMinute,
                        tzOffsetSeconds = tz,
                    )
                if (lateMs > now) {
                    reminderHook.onScheduleLateCheckIn(
                        triggerAtMs = lateMs,
                        discreet = currentSettings.discreetNotifications,
                    )
                }
            }
        }
        if (currentSettings.ovulationReminderEnabled && preds.fertileWindowStartDay != null) {
            val ovMs =
                PeriodDateMath.localTimeToEpochMs(
                    epochDay = preds.fertileWindowStartDay,
                    hour = currentSettings.reminderHour,
                    minute = currentSettings.reminderMinute,
                    tzOffsetSeconds = tz,
                )
            if (ovMs > now) {
                reminderHook.onScheduleOvulation(
                    triggerAtMs = ovMs,
                    discreet = currentSettings.discreetNotifications,
                )
            }
        }
        if (currentSettings.dailyLogReminderEnabled) {
            reminderHook.onScheduleDailyLog(
                hour = currentSettings.dailyLogReminderHour,
                minute = 0,
                discreet = currentSettings.discreetNotifications,
            )
        }
    }

    fun exportCsv(): String =
        PeriodExport.exportCyclesCsv(
            history = _historyEntries.value,
            dailyLogs = _dailyLogs.value,
            bbtUnit = _settings.value.bbtUnit,
        )

    fun exportSnapshotJson(): String =
        PeriodExport.exportSnapshotJson(
            PeriodsBackupSnapshot(
                schemaVersion = 1,
                cycles = _cycles.value,
                dailyLogs = _dailyLogs.value.values.toList(),
                settings = _settings.value,
                partnerShares = _partnerShares.value,
                incomingPartnerSnapshots = _incomingPartnerSnapshots.value,
            ),
        )

    suspend fun clearAllData() {
        hydrateIfNeeded()
        _partnerShares.value.forEach { sendRevokeToPartner(it.peerId) }
        storage.clear()
        _cycles.value = emptyList()
        _dailyLogs.value = emptyMap()
        _settings.value = PeriodSettings()
        _partnerShares.value = emptyList()
        _incomingPartnerSnapshots.value = emptyList()
        recomputeLocked()
        reminderHook.onCancelAll()
    }

    private suspend fun saveCycleInternal(record: PeriodCycleRecord) {
        storage.put(keyForCycle(record.id), AppJson.encodeToString(record))
        _cycles.value =
            (_cycles.value.filterNot { it.id == record.id } + record)
                .sortedBy { it.startEpochDay }
    }

    private suspend fun onStateChanged(eventType: String) {
        recomputeLocked()
        rescheduleReminders()
        syncEnabledPartners()
        eventBus.tryPublish(
            MiniAppEvent.Custom(
                sourceAppId = PeriodsMiniAppPlugin.APP_ID,
                eventType = eventType,
                payloadJson = "{}",
                timestampMs = nowMs(),
            ),
        )
    }

    private fun recomputeLocked() {
        val (preds, history) =
            PeriodPredictionEngine.analyze(
                cycles = _cycles.value,
                dailyLogs = _dailyLogs.value,
                settings = _settings.value,
                todayEpochDay = todayEpochDay(),
            )
        _predictions.value = preds
        _historyEntries.value = history
    }

    private suspend fun sendSnapshotToPartner(partner: PartnerShareConfig) {
        val envelope =
            buildSanitizedSyncEnvelope(
                shareId = partner.peerId,
                scope = partner.shareScope,
                action = CycleSyncAction.UPSERT_SNAPSHOT,
            )
        runCatching {
            syncHook.onSendEnvelope(
                peerId = partner.peerId,
                envelopeJson = AppJson.encodeToString(envelope),
            )
        }
    }

    private suspend fun sendRevokeToPartner(peerId: String) {
        val envelope =
            buildSanitizedSyncEnvelope(
                shareId = peerId,
                scope = PartnerShareScope.NONE,
                action = CycleSyncAction.REVOKE,
            )
        runCatching {
            syncHook.onSendEnvelope(
                peerId = peerId,
                envelopeJson = AppJson.encodeToString(envelope),
            )
        }
    }

    private fun generateId(prefix: String, epochDay: Long): String =
        "${prefix}_${epochDay}_${nowMs()}"

    companion object {
        const val KEY_CYCLE_PREFIX = "cycle:"
        const val KEY_LOG_PREFIX = "log:"
        const val KEY_PARTNER_PREFIX = "partner:"
        const val KEY_INCOMING_PREFIX = "shared_partner:"
        const val KEY_SETTINGS = "settings"

        fun keyForCycle(id: String): String = "$KEY_CYCLE_PREFIX$id"

        fun keyForLog(epochDay: Long): String = "$KEY_LOG_PREFIX$epochDay"

        fun keyForPartner(peerId: String): String = "$KEY_PARTNER_PREFIX$peerId"

        fun keyForIncoming(peerId: String): String = "$KEY_INCOMING_PREFIX$peerId"
    }
}
