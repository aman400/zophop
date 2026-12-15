package dev.zophop.feature.location

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import dev.zophop.data.AppSettings
import dev.zophop.data.ChatRepository
import dev.zophop.data.LiveLocationMode
import dev.zophop.data.LiveLocationPolicyStatus
import dev.zophop.data.PeerLocationPolicyRepository
import dev.zophop.data.PeerLocationSharePolicy
import dev.zophop.data.SettingsRepository
import dev.zophop.domain.model.AppJson
import dev.zophop.feature.location.engine.LiveLocationCoordinator
import dev.zophop.feature.location.engine.LiveLocationGeoUtils
import dev.zophop.feature.location.engine.LiveLocationTransport
import dev.zophop.feature.location.state.LiveLocationStateStore
import dev.zophop.feature.location.worker.LongTermLocationWorker
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pLiveLocationControlPayload
import dev.zophop.plugin.p2p.P2pLiveLocationUpdatePayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LiveLocationCoordinatorAndWorkerTest {
    private class FakeSettingsRepository(
        var current: AppSettings = AppSettings(),
    ) : SettingsRepository {
        override fun getSettings(): AppSettings = current

        override fun saveSettings(settings: AppSettings) {
            current = settings
        }

        override fun setEnabled(enabled: Boolean) {
            current = current.copy(isEnabled = enabled)
        }
    }

    private class FakePolicyRepository : PeerLocationPolicyRepository {
        private val _policies = MutableStateFlow<Map<String, PeerLocationSharePolicy>>(emptyMap())
        override val policies: StateFlow<Map<String, PeerLocationSharePolicy>> = _policies

        override fun getAllPolicies(): Map<String, PeerLocationSharePolicy> = _policies.value

        override fun getPolicy(peerId: String): PeerLocationSharePolicy? = _policies.value[peerId]

        override fun upsertPolicy(policy: PeerLocationSharePolicy) {
            _policies.value =
                if (policy.mode == LiveLocationMode.OFF) {
                    _policies.value - policy.peerId
                } else {
                    _policies.value + (policy.peerId to policy)
                }
        }

        override fun removePolicy(peerId: String) {
            _policies.value = _policies.value - peerId
        }

        override fun updateAllStatuses(status: String) {
            _policies.value = _policies.value.mapValues { (_, p) -> p.copy(status = status) }
        }
    }

    private class FakeChatRepository : ChatRepository {
        override fun getMessagesForChatFlow(chatId: String) = kotlinx.coroutines.flow.flowOf(emptyList<dev.zophop.data.ChatMessageEntity>())

        override fun getChatThreadsFlow() = kotlinx.coroutines.flow.flowOf(emptyList<dev.zophop.data.ChatThreadSummary>())

        override fun getUnreadCountFlow() = kotlinx.coroutines.flow.flowOf(0)

        override suspend fun saveMessage(message: dev.zophop.data.ChatMessageEntity) {}

        override suspend fun getUnreadMessagesForChat(
            chatId: String,
            limit: Int,
        ) = emptyList<dev.zophop.data.ChatMessageEntity>()

        override suspend fun markChatAsRead(chatId: String) {}

        override suspend fun markAllChatsAsRead() {}

        override suspend fun deleteMessage(messageId: String) {}

        override suspend fun deleteChatThread(chatId: String) {}

        override suspend fun clearAllChats() {}
    }

    private class FakeTransport : LiveLocationTransport {
        override suspend fun sendLiveLocationUpdate(
            peerId: String,
            payload: P2pLiveLocationUpdatePayload,
        ): Boolean = true

        override suspend fun sendLiveLocationControl(
            peerId: String,
            topic: String,
            payload: P2pLiveLocationControlPayload,
        ): Boolean = true

        override suspend fun createAndSendLiveLocationAnchorMessage(
            peerId: String,
            chatId: String,
            sessionId: String,
            mode: String,
            expiresAtMs: Long,
            isApproximate: Boolean,
            latitude: Double,
            longitude: Double,
            accuracyMeters: Float,
        ): String = "msg_$sessionId"
    }

    @Test
    fun `applyPrecision snaps coordinates when approximate is true`() {
        val (exactLat, exactLng, exactAcc) = LiveLocationGeoUtils.applyPrecision(37.7749, -122.4194, 12f, false)
        assertEquals(37.7749, exactLat, 0.00001)
        assertEquals(-122.4194, exactLng, 0.00001)
        assertEquals(12f, exactAcc, 0.1f)

        val (approxLat, approxLng, approxAcc) = LiveLocationGeoUtils.applyPrecision(37.7749, -122.4194, 12f, true)
        assertNotEquals(37.7749, approxLat)
        assertNotEquals(-122.4194, approxLng)
        assertTrue(approxAcc >= 1000f)
    }

    @Test
    fun `inbound update and stop signals update LiveLocationStateStore`() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val coordinator =
                LiveLocationCoordinator(
                    context = context,
                    settingsRepository = FakeSettingsRepository(),
                    policyRepository = FakePolicyRepository(),
                    stateStore = LiveLocationStateStore(FakeChatRepository()),
                    transport = FakeTransport(),
                )
            val update =
                P2pLiveLocationUpdatePayload(
                    sessionId = "sess-1",
                    chatId = "p2p:peerA",
                    latitude = 37.7749,
                    longitude = -122.4194,
                    accuracyMeters = 15f,
                    mode = LiveLocationMode.TIMED,
                    expiresAtMs = System.currentTimeMillis() + 600_000L,
                )
            coordinator.handleInboundLocationSignal(
                peerId = "peerA",
                topic = P2pConstants.LIVE_LOCATION_UPDATE_TOPIC,
                body = AppJson.encodeToString(update),
            )
            // Wait briefly for IO coroutine
            val deadline = System.currentTimeMillis() + 2_000L
            while (coordinator.liveSessions.value["sess-1"] == null && System.currentTimeMillis() < deadline) {
                Thread.sleep(20)
            }
            val active = coordinator.liveSessions.value["sess-1"]
            assertTrue(active != null && active.isActive)
            assertEquals(37.7749, active!!.latitude, 0.0001)

            val stop =
                P2pLiveLocationControlPayload(
                    sessionId = "sess-1",
                    chatId = "p2p:peerA",
                    action = "STOP",
                )
            coordinator.handleInboundLocationSignal(
                peerId = "peerA",
                topic = P2pConstants.LIVE_LOCATION_STOP_TOPIC,
                body = AppJson.encodeToString(stop),
            )
            val stopDeadline = System.currentTimeMillis() + 2_000L
            while (coordinator.liveSessions.value["sess-1"]?.isActive == true && System.currentTimeMillis() < stopDeadline) {
                Thread.sleep(20)
            }
            val stopped = coordinator.liveSessions.value["sess-1"]
            assertFalse(stopped!!.isActive)
        }

    @Test
    fun `evaluatePermissionsAndUpdateState flags missing permission when timed policy exists`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val policyRepo = FakePolicyRepository()
        policyRepo.upsertPolicy(
            PeerLocationSharePolicy(
                peerId = "peerA",
                mode = LiveLocationMode.TIMED,
                expiresAtMs = System.currentTimeMillis() + 300_000L,
                sessionId = "sess-perm",
            ),
        )
        val coordinator =
            LiveLocationCoordinator(
                context = context,
                settingsRepository = FakeSettingsRepository(),
                policyRepository = policyRepo,
                stateStore = LiveLocationStateStore(FakeChatRepository()),
                transport = FakeTransport(),
            )
        coordinator.evaluatePermissionsAndUpdateState(notifyIfRevoked = false)
        assertTrue(coordinator.permissionWarningState.value.timedRevoked)
    }

    @Test
    fun `LongTermLocationWorker returns success immediately in ON_DEMAND_ONLY mode`() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val settingsRepo = FakeSettingsRepository(AppSettings(longTermLocationIdleMode = AppSettings.LONG_TERM_IDLE_ON_DEMAND))
            val policyRepo = FakePolicyRepository()
            val coordinator =
                LiveLocationCoordinator(
                    context = context,
                    settingsRepository = settingsRepo,
                    policyRepository = policyRepo,
                    stateStore = LiveLocationStateStore(FakeChatRepository()),
                    transport = FakeTransport(),
                )
            val worker =
                TestListenableWorkerBuilder<LongTermLocationWorker>(context)
                    .setWorkerFactory(
                        object : WorkerFactory() {
                            override fun createWorker(
                                appContext: Context,
                                workerClassName: String,
                                workerParameters: WorkerParameters,
                            ): ListenableWorker =
                                LongTermLocationWorker(
                                    appContext,
                                    workerParameters,
                                    settingsRepo,
                                    policyRepo,
                                    coordinator,
                                )
                        },
                    ).build()
            val result = worker.doWork()
            assertEquals(ListenableWorker.Result.success(), result)
        }
}
