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
import dev.zophop.data.PeerLocationPolicyRepository
import dev.zophop.data.PeerLocationSharePolicy
import dev.zophop.data.SettingsRepository
import dev.zophop.domain.model.AppJson
import dev.zophop.feature.location.engine.LiveLocationCoordinator
import dev.zophop.feature.location.engine.LiveLocationGeoUtils
import dev.zophop.feature.location.engine.LiveLocationTransport
import dev.zophop.feature.location.state.LiveLocationState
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
            _policies.value -= peerId
        }

        override fun updateAllStatuses(status: String) {
            _policies.value = _policies.value.mapValues { (_, p) -> p.copy(status = status) }
        }
    }

    private class FakeChatRepository(
        private val recentLocationMessages: List<dev.zophop.data.ChatMessageEntity> = emptyList(),
    ) : ChatRepository {
        override fun getMessagesForChatFlow(chatId: String) = kotlinx.coroutines.flow.flowOf(emptyList<dev.zophop.data.ChatMessageEntity>())

        override fun getChatThreadsFlow() = kotlinx.coroutines.flow.flowOf(emptyList<dev.zophop.data.ChatThreadSummary>())

        override fun getUnreadCountFlow() = kotlinx.coroutines.flow.flowOf(0)

        override suspend fun saveMessage(message: dev.zophop.data.ChatMessageEntity) {}

        override suspend fun getUnreadMessagesForChat(
            chatId: String,
            limit: Int,
        ) = emptyList<dev.zophop.data.ChatMessageEntity>()

        override suspend fun getRecentLocationMessages() = recentLocationMessages

        override suspend fun markChatAsRead(chatId: String) {}

        override suspend fun markAllChatsAsRead() {}

        override suspend fun deleteMessage(messageId: String) {}

        override suspend fun deleteChatThread(chatId: String) {}

        override suspend fun clearAllChats() {}
    }

    private class FakeTransport : LiveLocationTransport {
        val controlTopicsSent = mutableListOf<Pair<String, String>>()
        val updatesSent = mutableListOf<Pair<String, P2pLiveLocationUpdatePayload>>()

        override suspend fun sendLiveLocationUpdate(
            peerId: String,
            payload: P2pLiveLocationUpdatePayload,
        ): Boolean {
            updatesSent += peerId to payload
            return true
        }

        override suspend fun sendLiveLocationControl(
            peerId: String,
            topic: String,
            payload: P2pLiveLocationControlPayload,
        ): Boolean {
            controlTopicsSent += peerId to topic
            return true
        }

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

    @Test
    fun `LiveLocationStateStore persists active sessions across restart and prunes stopped or expired ones`() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val nowMs = System.currentTimeMillis()
            val store1 = LiveLocationStateStore(FakeChatRepository(), context)

            val incomingActive =
                LiveLocationState(
                    sessionId = "incoming-active",
                    chatId = "p2p:peer-a",
                    peerId = "peer-a",
                    isOutgoing = false,
                    mode = LiveLocationMode.TIMED,
                    isActive = true,
                    latitude = 37.7749,
                    longitude = -122.4194,
                    updatedAtMs = nowMs,
                    expiresAtMs = nowMs + 30 * 60_000L,
                )
            val incomingExpired =
                LiveLocationState(
                    sessionId = "incoming-expired",
                    chatId = "p2p:peer-b",
                    peerId = "peer-b",
                    isOutgoing = false,
                    mode = LiveLocationMode.TIMED,
                    isActive = true,
                    updatedAtMs = nowMs - 60_000L,
                    expiresAtMs = nowMs - 1_000L,
                )

            store1.upsertAndPersist(incomingActive)
            store1.upsertAndPersist(incomingExpired)

            // Simulate app restart with a fresh LiveLocationStateStore instance
            val store2 = LiveLocationStateStore(FakeChatRepository(), context)
            assertTrue(store2.sessions.value.containsKey("incoming-active"))
            assertFalse(store2.sessions.value.containsKey("incoming-expired"))
            assertEquals(37.7749, store2.sessions.value["incoming-active"]?.latitude ?: 0.0, 0.0001)

            // Stopping the session removes it from future restarts
            store2.markStopped("incoming-active")
            val store3 = LiveLocationStateStore(FakeChatRepository(), context)
            assertFalse(store3.sessions.value.containsKey("incoming-active"))
        }

    @Test
    fun `LiveLocationCoordinator hydrates active outgoing policy into stateStore on startup`() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val policyRepo = FakePolicyRepository()
            policyRepo.upsertPolicy(
                PeerLocationSharePolicy(
                    peerId = "peer-always",
                    chatId = "p2p:peer-always",
                    mode = LiveLocationMode.ALWAYS,
                    sessionId = "always-sess-1",
                    lastSentLat = 12.9716,
                    lastSentLng = 77.5946,
                    lastSentAtMs = System.currentTimeMillis(),
                ),
            )
            val stateStore = LiveLocationStateStore(FakeChatRepository(), context)
            val coordinator =
                LiveLocationCoordinator(
                    context = context,
                    settingsRepository = FakeSettingsRepository(AppSettings()),
                    policyRepository = policyRepo,
                    stateStore = stateStore,
                    transport = FakeTransport(),
                )

            val restored = coordinator.liveSessions.value["always-sess-1"]
            assertTrue(restored != null && restored.isOutgoing && restored.isEffectivelyActive())
            assertEquals(12.9716, restored?.latitude ?: 0.0, 0.0001)
        }

    @Test
    fun `LiveLocationStateStore hydrates active live location anchor messages from Room on upgrade`() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val nowMs = System.currentTimeMillis()
            val payload =
                dev.zophop.data.ChatRichPayload(
                    latitude = 48.8566,
                    longitude = 2.3522,
                    liveSessionId = "room-anchor-sess-1",
                    liveMode = LiveLocationMode.TIMED,
                    liveExpiresAtMs = nowMs + 20 * 60_000L,
                    isLiveActive = true,
                    locationUpdatedAtMs = nowMs,
                )
            val anchorMsg =
                dev.zophop.data.ChatMessageEntity(
                    id = "anchor-1",
                    chatId = "p2p:peer-paris",
                    chatTitle = "ParisPeer",
                    sender = "ParisPeer",
                    body = "",
                    messageType = dev.zophop.data.ChatMessageType.LOCATION,
                    payloadJson = AppJson.encodeToString(payload),
                    direction = dev.zophop.data.ChatDirection.INCOMING,
                    timestamp = nowMs,
                    isRead = true,
                )
            val store = LiveLocationStateStore(FakeChatRepository(listOf(anchorMsg)), context)
            store.hydrateFromAnchorMessages()

            val restored = store.sessions.value["room-anchor-sess-1"]
            assertTrue(restored != null && !restored.isOutgoing && restored.isEffectivelyActive())
            assertEquals(48.8566, restored?.latitude ?: 0.0, 0.0001)
            assertEquals("peer-paris", restored?.peerId)
        }

    @Test
    fun `LiveLocationCoordinator requestPeerLocationIfMissing requests only when incoming session is absent`() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val transport = FakeTransport()
            val stateStore = LiveLocationStateStore(FakeChatRepository())
            val coordinator =
                LiveLocationCoordinator(
                    context = context,
                    settingsRepository = FakeSettingsRepository(AppSettings()),
                    policyRepository = FakePolicyRepository(),
                    stateStore = stateStore,
                    transport = transport,
                )

            coordinator.requestPeerLocationIfMissing("peer-missing")
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                var attempts = 0
                while (transport.controlTopicsSent.isEmpty() && attempts++ < 20) {
                    kotlinx.coroutines.delay(25)
                }
            }
            assertTrue(transport.controlTopicsSent.any { it.first == "peer-missing" && it.second == P2pConstants.LIVE_LOCATION_REQUEST_TOPIC })

            // When an active incoming session already exists, no request is sent
            stateStore.upsertAndPersist(
                LiveLocationState(
                    sessionId = "existing-incoming",
                    chatId = "p2p:peer-present",
                    peerId = "peer-present",
                    isOutgoing = false,
                    mode = LiveLocationMode.ALWAYS,
                    isActive = true,
                ),
            )
            coordinator.requestPeerLocationIfMissing("peer-present")
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                kotlinx.coroutines.delay(50)
            }
            assertFalse(transport.controlTopicsSent.any { it.first == "peer-present" })
        }

    @Test
    fun `LiveLocationCoordinator responds to on-demand location request with cached fix fallback when GPS unavailable`() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val app = org.robolectric.Shadows.shadowOf(context as android.app.Application)
            app.grantPermissions(
                android.Manifest.permission.ACCESS_FINE_LOCATION,
                android.Manifest.permission.ACCESS_COARSE_LOCATION,
                android.Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            )
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
            val shadowLm = org.robolectric.Shadows.shadowOf(lm)
            shadowLm.setProviderEnabled(android.location.LocationManager.GPS_PROVIDER, false)
            shadowLm.setProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER, false)
            shadowLm.setProviderEnabled("fused", false)
            val policyRepo = FakePolicyRepository()
            policyRepo.upsertPolicy(
                PeerLocationSharePolicy(
                    peerId = "peer-ondemand",
                    chatId = "p2p:peer-ondemand",
                    mode = LiveLocationMode.ALWAYS,
                    sessionId = "always-ondemand-1",
                    lastSentLat = 51.5074,
                    lastSentLng = -0.1278,
                    lastSentAtMs = System.currentTimeMillis() - 30_000L,
                ),
            )
            val transport = FakeTransport()
            val coordinator =
                LiveLocationCoordinator(
                    context = context,
                    settingsRepository = FakeSettingsRepository(AppSettings()),
                    policyRepository = policyRepo,
                    stateStore = LiveLocationStateStore(FakeChatRepository()),
                    transport = transport,
                )

            val reqPayload =
                P2pLiveLocationControlPayload(
                    sessionId = "always-ondemand-1",
                    chatId = "p2p:peer-ondemand",
                    action = "REQUEST",
                )
            coordinator.handleInboundLocationSignal(
                peerId = "peer-ondemand",
                topic = P2pConstants.LIVE_LOCATION_REQUEST_TOPIC,
                body = AppJson.encodeToString(reqPayload),
            )

            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                var attempts = 0
                while (transport.updatesSent.isEmpty() && attempts++ < 40) {
                    kotlinx.coroutines.delay(25)
                }
            }

            assertTrue(transport.updatesSent.any { it.first == "peer-ondemand" })
            val sent = transport.updatesSent.first { it.first == "peer-ondemand" }.second
            assertEquals(51.5074, sent.latitude, 0.0001)
            assertEquals(-0.1278, sent.longitude, 0.0001)
        }
}
