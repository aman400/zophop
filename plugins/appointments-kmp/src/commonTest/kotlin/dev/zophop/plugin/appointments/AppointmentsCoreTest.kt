package dev.zophop.plugin.appointments

import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.api.miniapp.InMemoryMiniAppStorage
import dev.zophop.plugin.api.miniapp.P2pMiniAppEnvelope
import dev.zophop.plugin.api.miniapp.RealInterceptorChain
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppointmentsCoreTest {
    @Test
    fun recurrence_monthlyClampsEndOfMonthAndHandlesLeapYears() {
        // 2024-01-31T09:30:00Z
        val jan31 = 1_706_693_400_000L
        val end = jan31 + 3_600_000L
        val next =
            AppointmentRecurrence.computeNextOccurrence(
                startAtMs = jan31,
                endAtMs = end,
                reminderOffsetMinutes = 15,
                rule = AppointmentRecurrenceRule.MONTHLY,
            )
        assertNotNull(next)
        // 2024 is a leap year: Jan 31 -> Feb 29 (29 days later)
        assertEquals(jan31 + 29L * 86_400_000L, next.startAtMs)
        assertEquals(next.startAtMs + 3_600_000L, next.endAtMs)
        assertEquals(next.startAtMs - 15 * 60_000L, next.reminderAtMs)
    }

    @Test
    fun recurrence_respectsEndAtMs() {
        val start = 1_700_000_000_000L
        val next =
            AppointmentRecurrence.computeNextOccurrence(
                startAtMs = start,
                endAtMs = 0L,
                reminderOffsetMinutes = 10,
                rule = AppointmentRecurrenceRule.DAILY,
                recurrenceEndAtMs = start + 1_000L,
            )
        assertNull(next)
    }

    @Test
    fun repository_completeRecurringAdvancesAndRescheduleResetsRsvp() =
        runTest {
            var clock = 1_700_000_000_000L
            val storage = InMemoryMiniAppStorage(AppointmentsMiniAppPlugin.APP_ID)
            val scheduled = mutableListOf<String>()
            val cancelled = mutableListOf<String>()
            val envelopes = mutableListOf<Pair<String, String>>()

            val repo = AppointmentRepository(storage = storage, nowMs = { clock })
            repo.reminderHook =
                object : AppointmentReminderHook {
                    override fun onSchedule(record: AppointmentRecord) {
                        scheduled.add(record.id)
                    }

                    override fun onCancel(appointmentId: String) {
                        cancelled.add(appointmentId)
                    }
                }
            repo.syncHook =
                object : AppointmentSyncHook {
                    override suspend fun onSendEnvelope(
                        peerId: String,
                        envelopeJson: String,
                    ): Boolean {
                        envelopes.add(peerId to envelopeJson)
                        return true
                    }
                }

            val created =
                repo.createOrUpdate(
                    AppointmentRecord(
                        id = "appt-1",
                        peerId = "peer-1",
                        chatId = "p2p:peer-1",
                        title = "Standup",
                        startAtMs = clock + 3_600_000L,
                        endAtMs = clock + 5_400_000L,
                        reminderOffsetMinutes = 15,
                        recurrenceRule = AppointmentRecurrenceRule.DAILY,
                        isCreator = false,
                        rsvpStatus = AppointmentRsvpStatus.ACCEPTED,
                    ),
                )
            assertEquals(AppointmentStatus.UPCOMING, created.status)
            assertEquals(1, scheduled.size)

            clock += 1_000L
            val advanced = repo.completeOccurrence("appt-1")
            assertNotNull(advanced)
            assertEquals(AppointmentStatus.UPCOMING, advanced.status)
            assertEquals(created.startAtMs + 86_400_000L, advanced.startAtMs)
            assertEquals(1, envelopes.size)

            clock += 1_000L
            val rescheduled =
                repo.reschedule(
                    id = "appt-1",
                    startAtMs = clock + 7_200_000L,
                    endAtMs = clock + 9_000_000L,
                    reminderOffsetMinutes = 30,
                    recurrenceRule = AppointmentRecurrenceRule.WEEKLY,
                    recurrenceEndAtMs = 0L,
                    location = "Room 4",
                    notes = "Bring laptop",
                )
            assertNotNull(rescheduled)
            assertEquals(AppointmentRsvpStatus.PENDING, rescheduled.rsvpStatus)
            assertEquals("Room 4", rescheduled.location)

            clock += 1_000L
            val cancelledRec = repo.cancel("appt-1", cancelSeries = true)
            assertNotNull(cancelledRec)
            assertEquals(AppointmentStatus.CANCELLED, cancelledRec.status)
            assertTrue("appt-1" in cancelled)
        }

    @Test
    fun backupAndEnvelopeInterceptors_roundTrip() =
        runTest {
            val storage = InMemoryMiniAppStorage(AppointmentsMiniAppPlugin.APP_ID)
            val repo = AppointmentRepository(storage = storage, nowMs = { 10_000L })
            AppointmentsMiniAppPlugin.activeRepository = repo

            val record =
                AppointmentRecord(
                    id = "appt-sync",
                    peerId = "peer-a",
                    title = "Dentist",
                    startAtMs = 2_000_000L,
                    status = AppointmentStatus.UPCOMING,
                    rsvpStatus = AppointmentRsvpStatus.PENDING,
                    updatedAtMs = 10_000L,
                )
            repo.createOrUpdate(record)

            val backupJson = AppointmentsBackupInterceptor.exportJson(storage)
            assertNotNull(backupJson)

            val restoredStorage = InMemoryMiniAppStorage(AppointmentsMiniAppPlugin.APP_ID)
            AppointmentsBackupInterceptor.importJson(restoredStorage, backupJson, schemaVersion = 1)
            val restoredRepo = AppointmentRepository(storage = restoredStorage, nowMs = { 20_000L })
            assertNotNull(restoredRepo.getById("appt-sync"))

            val rsvpEnvelope =
                AppJson.encodeToString(
                    record.copy(
                        rsvpStatus = AppointmentRsvpStatus.ACCEPTED,
                        updatedAtMs = 20_000L,
                    ).toSyncEnvelope(AppointmentSyncAction.RSVP_UPDATE),
                )
            val handled =
                RealInterceptorChain.execute(
                    interceptors = AppointmentsMiniAppPlugin.p2pEnvelopeInterceptors(),
                    request =
                        P2pMiniAppEnvelope(
                            appId = AppointmentsMiniAppPlugin.APP_ID,
                            peerId = "peer-a",
                            payloadJson = rsvpEnvelope,
                            direction = "INBOUND",
                        ),
                    terminalHandler = { false },
                )
            assertTrue(handled)
            assertEquals(AppointmentRsvpStatus.ACCEPTED, repo.getById("appt-sync")?.rsvpStatus)

            // Reject updates from an unrelated peer
            val spoofEnvelope =
                AppJson.encodeToString(
                    record.copy(
                        rsvpStatus = AppointmentRsvpStatus.DECLINED,
                        updatedAtMs = 30_000L,
                    ).toSyncEnvelope(AppointmentSyncAction.RSVP_UPDATE),
                )
            repo.applyRemoteEnvelope(
                peerId = "peer-evil",
                envelope = AppJson.decodeFromString(spoofEnvelope),
            )
            assertEquals(AppointmentRsvpStatus.ACCEPTED, repo.getById("appt-sync")?.rsvpStatus)

            // Fired reminders must not reappear as pending
            assertEquals(1, repo.getPendingReminders(nowMs = 10_000L).size)
            assertEquals(0, repo.getPendingReminders(nowMs = 1_200_000L).size)
            repo.markReminderFired("appt-sync")
            assertEquals(0, repo.getPendingReminders(nowMs = 10_000L).size)
            AppointmentsMiniAppPlugin.activeRepository = null
        }
}
