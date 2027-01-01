package dev.zophop.p2p

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.data.AppDatabase
import dev.zophop.data.AppSettings
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.PreconditionEntity
import dev.zophop.data.RoomChatRepository
import dev.zophop.data.RoomCredentialRepository
import dev.zophop.data.RoomPreconditionRepository
import dev.zophop.data.RoomWorkflowRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.domain.engine.NodeExecutionStep
import dev.zophop.domain.engine.PreconditionEvaluator
import dev.zophop.domain.engine.PreconditionResult
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.model.Precondition
import dev.zophop.domain.model.PreconditionFailurePolicy
import dev.zophop.domain.model.PreconditionType
import dev.zophop.plugin.p2p.LocalNetworkEndpoints
import dev.zophop.plugin.p2p.P2pClient
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pCrypto
import dev.zophop.plugin.p2p.P2pEnvelope
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pPairingPayload
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pTlsServer
import dev.zophop.ui.TestApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

private class FakeSettingsRepository(
    initial: AppSettings = AppSettings(p2pServerEnabled = true),
) : SettingsRepository {
    private var current: AppSettings = initial

    override fun getSettings(): AppSettings = current

    override fun saveSettings(settings: AppSettings) {
        current = settings
    }

    override fun setEnabled(enabled: Boolean) {
        current = current.copy(isEnabled = enabled)
    }
}

private class ControllablePreconditionEvaluator(
    context: Context,
) : PreconditionEvaluator(context) {
    val evaluatedIdsHistory = mutableListOf<List<String>>()
    var nextResult: PreconditionResult = PreconditionResult.Passed()

    override suspend fun evaluateAllWithDeadline(
        preconditions: List<Precondition>,
        queueDeadlineMs: Long?,
        onStepUpdate: ((List<NodeExecutionStep>) -> Unit)?,
        singleAttemptQueueProbe: Boolean,
    ): PreconditionResult {
        assertTrue("Background chat sync must probe preconditions without sleeping loops", singleAttemptQueueProbe)
        evaluatedIdsHistory.add(preconditions.map { it.id })
        return nextResult
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = TestApp::class)
class P2pChatQueueAndPullIntegrationTest {
    private lateinit var application: Application
    private lateinit var dbA: AppDatabase
    private lateinit var dbB: AppDatabase
    private val activeServers = mutableListOf<P2pTlsServer>()

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        dbA =
            Room
                .inMemoryDatabaseBuilder(application, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        dbB =
            Room
                .inMemoryDatabaseBuilder(application, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }

    @After
    fun tearDown() {
        activeServers.forEach { it.stop() }
        activeServers.clear()
        dbA.close()
        dbB.close()
    }

    @Test
    fun relayConfigAndDirectSend_resolvesVaultRelayCredentialWhenInlineUrlIsBlank() =
        runBlocking {
            val chatRepo = RoomChatRepository(dbA.chatDao())
            val credRepo = RoomCredentialRepository(dbA.credentialDao())
            val precRepo = RoomPreconditionRepository(dbA.preconditionDao())
            val wfRepo = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
            val evaluator = ControllablePreconditionEvaluator(application)

            credRepo.saveCredential(
                dev.zophop.domain.model.Credential(
                    id = "relay_vault_1",
                    name = "Prod Relay",
                    type = dev.zophop.domain.model.CredentialType.RELAY_AUTH,
                    dataMap =
                        mapOf(
                            "serverUrl" to "wss://relay.example.invalid/p2p/v1/relay",
                            "token" to "vault-relay-token",
                        ),
                ),
            )
            val settings =
                AppSettings(
                    p2pServerEnabled = true,
                    p2pRelayEnabled = true,
                    p2pRelayUrl = "",
                    p2pRelayToken = "",
                    p2pRelayCredentialId = "relay_vault_1",
                )
            val settingsRepo = FakeSettingsRepository(settings)
            val manager =
                P2pServiceManager(
                    context = application,
                    settingsRepository = settingsRepo,
                    credentialRepository = credRepo,
                    workflowRepository = wfRepo,
                    workflowEngine = WorkflowEngine(evaluator, credRepo),
                    chatRepository = chatRepo,
                    preconditionRepository = precRepo,
                    preconditionEvaluator = evaluator,
                )

            val (resolvedUrl, resolvedToken) = manager.resolveWssRelayConfig(settings)
            assertEquals("wss://relay.example.invalid/p2p/v1/relay", resolvedUrl)
            assertEquals("vault-relay-token", resolvedToken)

            val idLocal = P2pIdentityStore.ensureLocalIdentity(credRepo, defaultDeviceName = "Phone A")
            val idDesktop = P2pIdentityStore.ensureLocalIdentity(RoomCredentialRepository(dbB.credentialDao()), defaultDeviceName = "Desktop")
            val peer =
                P2pPeerConfig(
                    name = "Desktop",
                    peerId = idDesktop.peerId,
                    deviceName = idDesktop.deviceName,
                    primaryEndpoint = "https://127.0.0.1:1",
                    pinSha256 = idDesktop.pinSha256,
                    sharedSecret = P2pCrypto.generateSharedSecret(),
                    keyVersion = 1,
                )
            P2pIdentityStore.upsertPeer(credRepo, peer)

            // Direct HTTPS to 127.0.0.1:1 fails, so sendDirectChatMessage must fall through to the Vault WSS relay URL
            // (instead of returning null and reporting only the direct HTTPS error).
            val result =
                manager.sendDirectChatMessage(
                    peer = peer,
                    body = """{"eventType":"FIND_MY_DEVICE_STATE"}""",
                    topic = P2pConstants.COMPANION_EVENT_TOPIC,
                    timeoutSecondsOverride = 2L,
                )
            assertTrue(result.isFailure)
            val errorMsg = result.exceptionOrNull()?.message.orEmpty()
            assertTrue(
                "Expected WSS relay attempt error from Vault credential, got: $errorMsg",
                errorMsg.contains("WSS relay", ignoreCase = true) || errorMsg.contains("relay", ignoreCase = true),
            )
            assertFalse("Local identity should stay intact", idLocal.peerId.isBlank())
        }

    @Test
    fun queueAndRetry_preconditionGatingCoalescesBatchBacksOffExhaustsAndManualRetries() =
        runBlocking {
            val chatRepo = RoomChatRepository(dbA.chatDao())
            val credRepo = RoomCredentialRepository(dbA.credentialDao())
            val precRepo = RoomPreconditionRepository(dbA.preconditionDao())
            val wfRepo = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
            val settingsRepo =
                FakeSettingsRepository(
                    AppSettings(
                        p2pServerEnabled = true,
                        p2pChatRequireVpn = true,
                        p2pChatRequireHealthCheck = false,
                        p2pChatPreconditionIds = listOf("prec_vault_1"),
                        p2pChatMaxAutoRetries = 2,
                        p2pChatRetryIntervalSeconds = 15,
                        p2pChatQueueTimeoutMinutes = 60,
                    ),
                )
            val evaluator = ControllablePreconditionEvaluator(application)

            // Vault precondition configured with RETRY: P2pServiceManager must convert to non-blocking single-probe
            precRepo.savePrecondition(
                PreconditionEntity(
                    id = "prec_vault_1",
                    name = "VPN & Battery Check",
                    type = PreconditionType.VPN_CHECK.name,
                    isEnabled = true,
                    onFailureAction = PreconditionFailurePolicy.RETRY,
                    maxRetries = 5,
                    retryIntervalSeconds = 10,
                ),
            )

            val idLocal = P2pIdentityStore.ensureLocalIdentity(credRepo, defaultDeviceName = "Phone A")
            val sharedSecret = P2pCrypto.generateSharedSecret()

            // Spin up a loopback peer server on B so when preconditions pass, delivery succeeds
            val repoB = RoomCredentialRepository(dbB.credentialDao())
            val chatRepoB = RoomChatRepository(dbB.chatDao())
            val idB = P2pIdentityStore.ensureLocalIdentity(repoB, defaultDeviceName = "Phone B")
            P2pIdentityStore.upsertPeer(
                repoB,
                P2pPeerConfig(
                    name = "Phone A",
                    peerId = idLocal.peerId,
                    deviceName = "Phone A",
                    primaryEndpoint = "https://127.0.0.1:1",
                    pinSha256 = idLocal.pinSha256,
                    sharedSecret = sharedSecret,
                    keyVersion = 1,
                ),
            )
            val serverB =
                P2pTlsServer(
                    credentialRepository = repoB,
                    onMessageReceived = { inbound ->
                        chatRepoB.saveMessageIfAbsent(
                            ChatMessageEntity(
                                id = inbound.messageId,
                                chatId = "phone a",
                                chatTitle = "Phone A",
                                sender = "Phone A",
                                body = inbound.body,
                                topic = inbound.topic,
                                sourceType = "P2P",
                                direction = ChatDirection.INCOMING,
                                isRead = false,
                                timestamp = inbound.timestamp,
                                targetPeerId = inbound.peerId,
                            ),
                        )
                        1
                    },
                    allowLoopback = true,
                ).also { activeServers.add(it) }
            val portB = serverB.start(idB, requestedPort = 0)

            P2pIdentityStore.upsertPeer(
                credRepo,
                P2pPeerConfig(
                    name = "Phone B",
                    peerId = idB.peerId,
                    deviceName = "Phone B",
                    primaryEndpoint = "https://127.0.0.1:$portB",
                    pinSha256 = idB.pinSha256,
                    sharedSecret = sharedSecret,
                    keyVersion = 1,
                ),
            )

            val nowCounter = AtomicInteger(0)
            var currentNowMs = 10_000_000L
            val scheduledDelays = mutableListOf<Long>()

            val manager =
                P2pServiceManager(
                    context = application,
                    settingsRepository = settingsRepo,
                    credentialRepository = credRepo,
                    workflowRepository = wfRepo,
                    workflowEngine = WorkflowEngine(evaluator, credRepo),
                    chatRepository = chatRepo,
                    preconditionRepository = precRepo,
                    preconditionEvaluator = evaluator,
                ).apply {
                    currentTimeMsProvider = { currentNowMs + nowCounter.get() }
                    schedulerHook = { _, delayMs -> scheduledDelays.add(delayMs) }
                    p2pClient = P2pClient(allowLoopbackEndpoints = true)
                }

            // Seed 3 outgoing messages to same peer while VPN + Vault precondition fail
            evaluator.nextResult = PreconditionResult.Failed(reason = "VPN not connected", shouldQueue = true)
            for (idx in 1..3) {
                chatRepo.saveMessage(
                    ChatMessageEntity(
                        id = "batch_msg_$idx",
                        chatId = "phone b",
                        chatTitle = "Phone B",
                        sender = "You",
                        body = "Queued msg $idx",
                        topic = P2pConstants.DIRECT_CHAT_TOPIC,
                        sourceType = "P2P",
                        direction = ChatDirection.OUTGOING,
                        deliveryStatus = ChatDeliveryStatus.PENDING,
                        isRead = true,
                        timestamp = currentNowMs + idx,
                        targetPeerId = idB.peerId,
                    ),
                )
            }

            // Attempt 1: Coalesced batch checks preconditions ONCE for all 3 messages
            val summary1 = manager.syncPendingChatMessages(targetPeerId = idB.peerId, ignoreBackoff = true)
            assertEquals(1, evaluator.evaluatedIdsHistory.size)
            assertEquals(listOf("p2p_chat_auto_vpn", "prec_vault_1"), evaluator.evaluatedIdsHistory.single())
            assertEquals(3, summary1.remainingQueuedCount)
            assertEquals(1, scheduledDelays.size)
            assertEquals(15_000L, scheduledDelays.last())

            val afterAttempt1 = chatRepo.getMessagesForChatFlow("phone b").first()
            assertEquals(3, afterAttempt1.size)
            afterAttempt1.forEach { msg ->
                assertEquals(ChatDeliveryStatus.QUEUED, msg.deliveryStatus)
                assertEquals(1, msg.retryAttemptCount)
                assertEquals(currentNowMs + 15_000L, msg.nextRetryAtMs)
                assertTrue(msg.errorMessage.contains("Queued (attempt 1/2)"))
            }

            // Before backoff elapses, non-forced sync does not evaluate or re-attempt
            currentNowMs += 5_000L
            manager.syncPendingChatMessages(targetPeerId = idB.peerId, ignoreBackoff = false)
            assertEquals(1, evaluator.evaluatedIdsHistory.size)

            // Attempt 2 after backoff (attempt 2/2 -> next delay = 30s)
            currentNowMs += 15_000L
            manager.syncPendingChatMessages(targetPeerId = idB.peerId, ignoreBackoff = false)
            assertEquals(2, evaluator.evaluatedIdsHistory.size)
            val afterAttempt2 = chatRepo.getMessagesForChatFlow("phone b").first()
            afterAttempt2.forEach { msg ->
                assertEquals(ChatDeliveryStatus.QUEUED, msg.deliveryStatus)
                assertEquals(2, msg.retryAttemptCount)
                assertEquals(currentNowMs + 30_000L, msg.nextRetryAtMs)
            }

            // Attempt 3: exceeds p2pChatMaxAutoRetries = 2 -> transitions to FAILED for manual retry
            currentNowMs += 35_000L
            val summaryExhausted = manager.syncPendingChatMessages(targetPeerId = idB.peerId, ignoreBackoff = false)
            assertEquals(0, summaryExhausted.remainingQueuedCount)
            val afterExhaustion = chatRepo.getMessagesForChatFlow("phone b").first()
            afterExhaustion.forEach { msg ->
                assertEquals(ChatDeliveryStatus.FAILED, msg.deliveryStatus)
                assertTrue(msg.errorMessage.contains("Not delivered after 2 auto retries"))
            }

            // Now VPN connects & peer policy overrides requireVpn=false for loopback test delivery!
            evaluator.nextResult = PreconditionResult.Passed()
            manager.updatePeerDeliveryPolicy(
                peerId = idB.peerId,
                requireVpnOverride = false,
                requireHealthCheckOverride = null,
                preconditionIds = listOf("prec_vault_1"),
                maxAutoRetriesOverride = null,
            )
            manager.retryChatMessage("batch_msg_1")
            // Wait for async serviceScope sync to finish delivery
            val deadlineWait = System.currentTimeMillis() + 5_000L
            while (
                chatRepo.getMessageById("batch_msg_1")?.deliveryStatus != ChatDeliveryStatus.DELIVERED &&
                System.currentTimeMillis() < deadlineWait
            ) {
                kotlinx.coroutines.delay(25.milliseconds)
            }

            val deliveredMsg1 = chatRepo.getMessageById("batch_msg_1")!!
            assertEquals(ChatDeliveryStatus.DELIVERED, deliveredMsg1.deliveryStatus)
            assertEquals("", deliveredMsg1.errorMessage)
            val receivedOnB = chatRepoB.getMessagesForChatFlow("phone a").first()
            assertEquals(listOf("Queued msg 1"), receivedOnB.map { it.body })
        }

    @Test
    fun pullOnPing_peerBReachesPeerA_pullsQueuedMessageStoresIdempotentlyAndMarksDeliveredOnA() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val credRepoA = RoomCredentialRepository(dbA.credentialDao())
            val wfRepoA = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
            val settingsRepoA = FakeSettingsRepository()

            val chatRepoB = RoomChatRepository(dbB.chatDao())
            val credRepoB = RoomCredentialRepository(dbB.credentialDao())
            val wfRepoB = RoomWorkflowRepository(dbB.workflowDao(), dbB.preconditionDao())
            val settingsRepoB = FakeSettingsRepository()

            val idA = P2pIdentityStore.ensureLocalIdentity(credRepoA, defaultDeviceName = "Phone A")
            val idB = P2pIdentityStore.ensureLocalIdentity(credRepoB, defaultDeviceName = "Phone B")
            val sharedSecret = P2pCrypto.generateSharedSecret()

            P2pIdentityStore.upsertPeer(
                credRepoA,
                P2pPeerConfig(
                    name = "Phone B",
                    peerId = idB.peerId,
                    deviceName = "Phone B",
                    primaryEndpoint = "https://127.0.0.1:1",
                    pinSha256 = idB.pinSha256,
                    sharedSecret = sharedSecret,
                    keyVersion = 1,
                ),
            )

            val managerA =
                P2pServiceManager(
                    context = application,
                    settingsRepository = settingsRepoA,
                    credentialRepository = credRepoA,
                    workflowRepository = wfRepoA,
                    workflowEngine = WorkflowEngine(PreconditionEvaluator(application), credRepoA),
                    chatRepository = chatRepoA,
                ).apply {
                    p2pClient = P2pClient(allowLoopbackEndpoints = true)
                }

            // Queue a message on A addressed to B (e.g., queued when VPN was off 10 minutes ago)
            val tenMinutesAgoMs = System.currentTimeMillis() - 600_000L
            chatRepoA.saveMessage(
                ChatMessageEntity(
                    id = "pull_ping_msg_1",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "You",
                    body = "Queued 10m ago on A",
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.QUEUED,
                    retryAttemptCount = 2,
                    nextRetryAtMs = System.currentTimeMillis() + 60_000L,
                    queueDeadlineMs = System.currentTimeMillis() + 3_600_000L,
                    errorMessage = "Queued (attempt 2/5) • VPN offline",
                    isRead = true,
                    timestamp = tenMinutesAgoMs,
                    targetPeerId = idB.peerId,
                ),
            )

            // Expose A's queue through a loopback P2pTlsServer wired directly to A's repository + managerA.buildPullEnvelopesForPeer
            val serverA =
                P2pTlsServer(
                    credentialRepository = credRepoA,
                    onMessageReceived = { 0 },
                    allowLoopback = true,
                    onCountPendingForPeer = { peerId, isVpnTransport ->
                        managerA.countDeliverablePendingForPeer(peerId, isVpnTransport)
                    },
                    onPullPendingForPeer = { peerId, limit, isVpnTransport ->
                        managerA.buildPullEnvelopesForPeer(peerId, limit, isVpnTransport)
                    },
                    onPullAckFromPeer = { peerId, messageIds ->
                        chatRepoA.markPeerMessagesDelivered(peerId, messageIds)
                    },
                ).also { activeServers.add(it) }
            val portA = serverA.start(idA, requestedPort = 0)

            val aOnB =
                P2pIdentityStore.upsertPeer(
                    credRepoB,
                    P2pPeerConfig(
                        name = "Phone A",
                        peerId = idA.peerId,
                        deviceName = "Phone A",
                        primaryEndpoint = "https://127.0.0.1:$portA",
                        pinSha256 = idA.pinSha256,
                        sharedSecret = sharedSecret,
                        keyVersion = 1,
                    ),
                ).let { P2pIdentityStore.credentialToPeer(it) }

            val managerB =
                P2pServiceManager(
                    context = application,
                    settingsRepository = settingsRepoB,
                    credentialRepository = credRepoB,
                    workflowRepository = wfRepoB,
                    workflowEngine = WorkflowEngine(PreconditionEvaluator(application), credRepoB),
                    chatRepository = chatRepoB,
                ).apply {
                    p2pClient = P2pClient(allowLoopbackEndpoints = true)
                }

            // Peer B pings Peer A -> sees pendingMessageCount == 1 -> automatically pulls, decrypts, stores, and ACKs!
            val pingResult = managerB.pingPeer(aOnB, pullPending = true)
            assertTrue("Ping failed: ${pingResult.exceptionOrNull()}", pingResult.isSuccess)
            assertEquals(1, pingResult.getOrNull()?.first?.pendingMessageCount)

            val receivedOnB = chatRepoB.getMessagesForChatFlow("p2p:${idA.peerId}").first()
            assertEquals(1, receivedOnB.size)
            assertEquals("pull_ping_msg_1", receivedOnB.single().id)
            assertEquals("Queued 10m ago on A", receivedOnB.single().body)
            assertEquals(tenMinutesAgoMs, receivedOnB.single().timestamp)

            // Peer A's queued message was marked DELIVERED by /p2p/v1/pull-ack
            val updatedOnA = chatRepoA.getMessageById("pull_ping_msg_1")!!
            assertEquals(ChatDeliveryStatus.DELIVERED, updatedOnA.deliveryStatus)
            assertEquals("", updatedOnA.errorMessage)
            assertEquals(0, chatRepoA.countQueuedOutgoingMessagesForPeer(idB.peerId))

            // Second ping reports 0 pending and never duplicates message on B
            val secondPing = managerB.pingPeer(aOnB, pullPending = true)
            assertEquals(0, secondPing.getOrNull()?.first?.pendingMessageCount)
            assertEquals(1, chatRepoB.getMessagesForChatFlow("p2p:${idA.peerId}").first().size)
        }

    @Test
    fun pullOnPing_blockedWhenRequireVpnTrueOverNonVpnOrWhenVaultPreconditionFails() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val credRepoA = RoomCredentialRepository(dbA.credentialDao())
            val precRepoA = RoomPreconditionRepository(dbA.preconditionDao())
            val wfRepoA = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
            val settingsRepoA =
                FakeSettingsRepository(
                    AppSettings(
                        p2pServerEnabled = true,
                        p2pChatRequireVpn = true,
                        p2pChatPreconditionIds = listOf("prec_pull_gate"),
                    ),
                )
            val evaluatorA = ControllablePreconditionEvaluator(application)
            precRepoA.savePrecondition(
                PreconditionEntity(
                    id = "prec_pull_gate",
                    name = "Pull Gate Check",
                    type = PreconditionType.VPN_CHECK.name,
                    isEnabled = true,
                    onFailureAction = PreconditionFailurePolicy.QUEUE,
                ),
            )

            val idA = P2pIdentityStore.ensureLocalIdentity(credRepoA, defaultDeviceName = "Phone A")
            val idB = P2pIdentityStore.ensureLocalIdentity(RoomCredentialRepository(dbB.credentialDao()), defaultDeviceName = "Phone B")
            val sharedSecret = P2pCrypto.generateSharedSecret()

            P2pIdentityStore.upsertPeer(
                credRepoA,
                P2pPeerConfig(
                    name = "Phone B",
                    peerId = idB.peerId,
                    deviceName = "Phone B",
                    primaryEndpoint = "https://100.64.0.2:8443",
                    pinSha256 = idB.pinSha256,
                    sharedSecret = sharedSecret,
                ),
            )

            val managerA =
                P2pServiceManager(
                    context = application,
                    settingsRepository = settingsRepoA,
                    credentialRepository = credRepoA,
                    workflowRepository = wfRepoA,
                    workflowEngine = WorkflowEngine(evaluatorA, credRepoA),
                    chatRepository = chatRepoA,
                    preconditionRepository = precRepoA,
                    preconditionEvaluator = evaluatorA,
                )

            chatRepoA.saveMessage(
                ChatMessageEntity(
                    id = "vpn_gated_pull_msg",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "You",
                    body = "Sensitive VPN-only payload",
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.QUEUED,
                    isRead = true,
                    timestamp = System.currentTimeMillis(),
                    targetPeerId = idB.peerId,
                ),
            )

            // 1. Even if precondition passes, non-VPN transport (isVpnTransport=false) MUST NOT expose or return VPN-only messages
            evaluatorA.nextResult = PreconditionResult.Passed()
            assertEquals(0, managerA.countDeliverablePendingForPeer(idB.peerId, isVpnTransport = false))
            assertTrue(managerA.buildPullEnvelopesForPeer(idB.peerId, 50, isVpnTransport = false).isEmpty())

            // Over live loopback TLS server (isVpnTransport=false), ping reports 0 pending and /pull returns empty list
            val serverA =
                P2pTlsServer(
                    credentialRepository = credRepoA,
                    onMessageReceived = { 0 },
                    allowLoopback = true,
                    onCountPendingForPeer = { peerId, isVpn ->
                        managerA.countDeliverablePendingForPeer(peerId, isVpn)
                    },
                    onPullPendingForPeer = { peerId, limit, isVpn ->
                        managerA.buildPullEnvelopesForPeer(peerId, limit, isVpn)
                    },
                ).also { activeServers.add(it) }
            val portA = serverA.start(idA, requestedPort = 0)
            val aOnB =
                P2pPeerConfig(
                    name = "Phone A",
                    peerId = idA.peerId,
                    deviceName = idA.deviceName,
                    primaryEndpoint = "https://127.0.0.1:$portA",
                    pinSha256 = idA.pinSha256,
                    sharedSecret = sharedSecret,
                )
            val loopClient = P2pClient(allowLoopbackEndpoints = true)
            val pingRes = loopClient.pingPeer(aOnB, idB)
            assertEquals(0, pingRes.getOrNull()?.first?.pendingMessageCount)
            val pullRes = loopClient.pullPendingMessages(aOnB, idB, limit = 10)
            assertTrue(pullRes.getOrNull()?.envelopes.orEmpty().isEmpty())

            // 2. Over VPN transport (isVpnTransport=true), failing Vault precondition still blocks Pull-on-Ping
            evaluatorA.nextResult = PreconditionResult.Failed(reason = "Battery too low", shouldQueue = true)
            assertEquals(0, managerA.countDeliverablePendingForPeer(idB.peerId, isVpnTransport = true))
            assertTrue(managerA.buildPullEnvelopesForPeer(idB.peerId, 50, isVpnTransport = true).isEmpty())

            // 3. Over VPN transport AND passing Vault precondition -> message becomes deliverable
            evaluatorA.nextResult = PreconditionResult.Passed()
            assertEquals(1, managerA.countDeliverablePendingForPeer(idB.peerId, isVpnTransport = true))
            val envelopes = managerA.buildPullEnvelopesForPeer(idB.peerId, 50, isVpnTransport = true)
            assertEquals(1, envelopes.size)
            assertEquals("vpn_gated_pull_msg", envelopes.single().messageId)
        }

    @Test
    fun processPulledEnvelope_rejectsUnsignedPlaintextOrBadHmacAndClampsFutureTimestamp() =
        runBlocking {
            val chatRepoB = RoomChatRepository(dbB.chatDao())
            val credRepoB = RoomCredentialRepository(dbB.credentialDao())
            val wfRepoB = RoomWorkflowRepository(dbB.workflowDao(), dbB.preconditionDao())
            val settingsRepoB = FakeSettingsRepository()

            val idA = P2pIdentityStore.ensureLocalIdentity(RoomCredentialRepository(dbA.credentialDao()), defaultDeviceName = "Phone A")
            val idB = P2pIdentityStore.ensureLocalIdentity(credRepoB, defaultDeviceName = "Phone B")
            val sharedSecret = P2pCrypto.generateSharedSecret()

            val aOnB =
                P2pIdentityStore.upsertPeer(
                    credRepoB,
                    P2pPeerConfig(
                        name = "Phone A",
                        peerId = idA.peerId,
                        deviceName = "Phone A",
                        primaryEndpoint = "https://100.64.0.10:8443",
                        pinSha256 = idA.pinSha256,
                        sharedSecret = sharedSecret,
                    ),
                ).let { P2pIdentityStore.credentialToPeer(it) }

            val fixedNowMs = 1_700_000_000_000L
            val managerB =
                P2pServiceManager(
                    context = application,
                    settingsRepository = settingsRepoB,
                    credentialRepository = credRepoB,
                    workflowRepository = wfRepoB,
                    workflowEngine = WorkflowEngine(PreconditionEvaluator(application), credRepoB),
                    chatRepository = chatRepoB,
                ).apply {
                    currentTimeMsProvider = { fixedNowMs }
                }

            val bOnA =
                P2pPeerConfig(
                    name = "Phone B",
                    peerId = idB.peerId,
                    deviceName = "Phone B",
                    sharedSecret = sharedSecret,
                )
            val validEnvelope =
                P2pClient.createSignedEncryptedEnvelope(
                    peer = bOnA,
                    localIdentity = idA,
                    messageId = "valid-future-ts-msg",
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    body = "Legit body",
                    messageTimestampMs = fixedNowMs + 86_400_000L * 365L,
                )

            // Reject unsigned
            assertEquals(false, managerB.processPulledEnvelope(validEnvelope.copy(messageId = "unsigned-msg", signature = ""), aOnB, idB))
            // Reject forged HMAC
            assertEquals(false, managerB.processPulledEnvelope(validEnvelope.copy(messageId = "bad-sig-msg", signature = "forged-hmac"), aOnB, idB))
            // Reject plaintext downgrade
            val plaintextDowngrade =
                P2pEnvelope(
                    messageId = "plaintext-msg",
                    senderPeerId = idA.peerId,
                    targetPeerId = idB.peerId,
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    body = "Injected plaintext",
                    encryptedBody = "",
                    isEncrypted = false,
                    timestamp = fixedNowMs,
                    nonce = P2pCrypto.generateNonce(),
                    signature = validEnvelope.signature,
                )
            assertEquals(false, managerB.processPulledEnvelope(plaintextDowngrade, aOnB, idB))

            // Accept valid signed encrypted envelope and clamp its far-future timestamp to <= fixedNowMs + 300_000L
            assertTrue(managerB.processPulledEnvelope(validEnvelope, aOnB, idB))
            val stored = chatRepoB.getMessagesForChatFlow("p2p:${idA.peerId}").first()
            assertEquals(1, stored.size)
            assertEquals("valid-future-ts-msg", stored.single().id)
            assertEquals(fixedNowMs + 300_000L, stored.single().timestamp)
        }

    @Test
    fun clientControlMethods_respectRequireVpnAndChunkLargeBatchUpdates() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val credRepoA = RoomCredentialRepository(dbA.credentialDao())
            val wfRepoA = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
            val settingsRepoA =
                FakeSettingsRepository(
                    AppSettings(
                        p2pServerEnabled = true,
                        p2pChatRequireVpn = true,
                    ),
                )

            val idA = P2pIdentityStore.ensureLocalIdentity(credRepoA, defaultDeviceName = "Phone A")
            val credRepoB = RoomCredentialRepository(dbB.credentialDao())
            val idB = P2pIdentityStore.ensureLocalIdentity(credRepoB, defaultDeviceName = "Phone B")
            val sharedSecret = P2pCrypto.generateSharedSecret()

            // Start a real loopback server on B so LAN/loopback endpoint WOULD succeed if requireVpn were ignored!
            val serverB =
                P2pTlsServer(
                    credentialRepository = credRepoB,
                    onMessageReceived = { 0 },
                    allowLoopback = true,
                ).also { activeServers.add(it) }
            val portB = serverB.start(idB, requestedPort = 0)
            P2pIdentityStore.upsertPeer(
                credRepoB,
                P2pPeerConfig(
                    name = "Phone A",
                    peerId = idA.peerId,
                    deviceName = "Phone A",
                    pinSha256 = idA.pinSha256,
                    sharedSecret = sharedSecret,
                ),
            )
            val bOnA =
                P2pPeerConfig(
                    name = "Phone B",
                    peerId = idB.peerId,
                    deviceName = "Phone B",
                    primaryEndpoint = "https://127.0.0.1:$portB",
                    fallbackEndpoint = "https://192.168.1.44:8443",
                    pinSha256 = idB.pinSha256,
                    sharedSecret = sharedSecret,
                )

            val managerA =
                P2pServiceManager(
                    context = application,
                    settingsRepository = settingsRepoA,
                    credentialRepository = credRepoA,
                    workflowRepository = wfRepoA,
                    workflowEngine = WorkflowEngine(PreconditionEvaluator(application), credRepoA),
                    chatRepository = chatRepoA,
                ).apply {
                    p2pClient = P2pClient(allowLoopbackEndpoints = true)
                }

            // Even though serverB is reachable over loopback, requireVpn=true MUST refuse non-VPN endpoints
            val pingFail = managerA.pingPeer(bOnA, pullPending = false)
            assertTrue(pingFail.isFailure)
            assertTrue(pingFail.exceptionOrNull()?.message?.contains("VPN", ignoreCase = true) == true)
            assertTrue(managerA.sendPeerHello(bOnA).isFailure)

            // Verify RoomChatRepository chunks >999 messageIds without SQLite variable-limit error
            val bulkIds = (1..1_200).map { "bulk-msg-$it" }
            bulkIds.forEachIndexed { index, id ->
                chatRepoA.saveMessage(
                    ChatMessageEntity(
                        id = id,
                        chatId = "phone b",
                        chatTitle = "Phone B",
                        sender = "You",
                        body = "Message $index",
                        topic = P2pConstants.DIRECT_CHAT_TOPIC,
                        sourceType = "P2P",
                        direction = ChatDirection.OUTGOING,
                        deliveryStatus = ChatDeliveryStatus.QUEUED,
                        isRead = true,
                        timestamp = 1_700_000_000_000L + index,
                        targetPeerId = idB.peerId,
                    ),
                )
            }
            val deliveredCount = chatRepoA.markPeerMessagesDelivered(idB.peerId, bulkIds)
            assertEquals(1_200, deliveredCount)
            val readCount = chatRepoA.markMessagesAsReadReceipt(bulkIds)
            assertEquals(1_200, readCount)
        }

    @Test
    fun announceEndpointsToPairedPeers_exchangesIpsAndQrPairingPreservesVpnOverride() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val credRepoA = RoomCredentialRepository(dbA.credentialDao())
            val wfRepoA = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
            val settingsRepoA =
                FakeSettingsRepository(
                    AppSettings(
                        p2pServerEnabled = true,
                        p2pChatRequireVpn = false,
                    ),
                )

            val idA = P2pIdentityStore.ensureLocalIdentity(credRepoA, defaultDeviceName = "Phone A")
            val credRepoB = RoomCredentialRepository(dbB.credentialDao())
            val idB = P2pIdentityStore.ensureLocalIdentity(credRepoB, defaultDeviceName = "Phone B")
            val pairingSecret = P2pCrypto.generateSharedSecret()
            val pairingToken = P2pCrypto.generateNonce()

            val serverB =
                P2pTlsServer(
                    credentialRepository = credRepoB,
                    onMessageReceived = { 0 },
                    pairingValidator = { token ->
                        if (token == pairingToken) {
                            dev.zophop.plugin.p2p.ActivePairingValidationResult(true, sharedSecret = pairingSecret)
                        } else {
                            dev.zophop.plugin.p2p.ActivePairingValidationResult(false)
                        }
                    },
                    allowLoopback = true,
                ).also { activeServers.add(it) }
            val portB = serverB.start(idB, requestedPort = 0)
            val endpointB = "https://127.0.0.1:$portB"

            val managerA =
                P2pServiceManager(
                    context = application,
                    settingsRepository = settingsRepoA,
                    credentialRepository = credRepoA,
                    workflowRepository = wfRepoA,
                    workflowEngine = WorkflowEngine(PreconditionEvaluator(application), credRepoA),
                    chatRepository = chatRepoA,
                ).apply {
                    p2pClient = P2pClient(allowLoopbackEndpoints = true)
                }

            // 1. Offline QR pairing preserves custom MagicDNS VPN override & LAN fallback
            val offlineQrUri =
                P2pPairingPayload(
                    peerId = "offline-peer-vpn",
                    deviceName = "Offline Peer",
                    pinSha256 = idB.pinSha256,
                    vpnEndpoint = "https://phone-b.tailnet.ts.net:8443",
                    lanEndpoint = "https://192.168.1.99:8443",
                    sharedSecret = pairingSecret,
                    pairingToken = pairingToken,
                ).toQrUri()
            val offlinePairRes = managerA.completeQrScanPairing(offlineQrUri, allowOfflineSave = true)
            assertTrue("Offline QR pairing must succeed", offlinePairRes.isSuccess)
            assertEquals("https://phone-b.tailnet.ts.net:8443", offlinePairRes.getOrNull()?.primaryEndpoint)
            assertEquals("https://192.168.1.99:8443", offlinePairRes.getOrNull()?.fallbackEndpoint)

            // 2. Live QR pairing + announceEndpointsToPairedPeers updates remote peer via /hello
            val liveQrUri =
                P2pPairingPayload(
                    peerId = idB.peerId,
                    deviceName = "Phone B",
                    pinSha256 = idB.pinSha256,
                    vpnEndpoint = "https://phone-b.tailnet.ts.net:8443",
                    lanEndpoint = endpointB,
                    sharedSecret = pairingSecret,
                    pairingToken = pairingToken,
                ).toQrUri()
            val pairRes = managerA.completeQrScanPairing(liveQrUri)
            assertTrue("QR pairing must succeed: ${pairRes.exceptionOrNull()}", pairRes.isSuccess)
            val pairedB = pairRes.getOrNull()!!
            assertTrue(
                "Expected VPN primaryEndpoint, got ${pairedB.primaryEndpoint}",
                P2pClient(allowLoopbackEndpoints = true).isVpnEndpointUrl(pairedB.primaryEndpoint),
            )
            // Ensure reachable loopback endpointB is present for the Robolectric /hello test call
            P2pIdentityStore.upsertPeer(
                credRepoA,
                pairedB.copy(fallbackEndpoint = endpointB),
                targetCredentialId = pairedB.credentialId,
            )

            val announced =
                managerA.announceEndpointsToPairedPeers(
                    endpointsOverride =
                        LocalNetworkEndpoints(
                            vpnIp = "100.64.10.1",
                            lanIp = "192.168.1.50",
                            vpnEndpoint = "https://100.64.10.1:8443",
                            lanEndpoint = "https://192.168.1.50:8443",
                        ),
                    force = true,
                )
            assertTrue("Expected at least 1 peer synced, got $announced", announced >= 1)
            val aOnB = P2pIdentityStore.findPeerByPeerId(credRepoB, idA.peerId)
            assertEquals("https://100.64.10.1:8443", aOnB?.primaryEndpoint)
            assertEquals("https://192.168.1.50:8443", aOnB?.fallbackEndpoint)
        }

    @Test
    fun testPairingSessionCloseRespectsExpectedTokenAndExpiryIsConsistent() =
        runBlocking {
            val credRepo = RoomCredentialRepository(dbA.credentialDao())
            val wfRepo = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
            val settingsRepo = FakeSettingsRepository(AppSettings(p2pServerEnabled = false))
            var now = 1_700_000_000_000L
            val manager =
                P2pServiceManager(
                    context = application,
                    settingsRepository = settingsRepo,
                    credentialRepository = credRepo,
                    workflowRepository = wfRepo,
                    workflowEngine = WorkflowEngine(PreconditionEvaluator(application), credRepo),
                    chatRepository = null,
                ).apply {
                    currentTimeMsProvider = { now }
                }

            try {
                val session1 = manager.createPairingSession(ttlMs = 60_000L)
                val session2 = manager.createPairingSession(ttlMs = 60_000L)

                // Closing an older sheet with session1's token must NOT clear session2
                manager.closePairingSession(expectedToken = session1.payload.pairingToken)
                assertTrue(manager.validatePairingToken(session2.payload.pairingToken).isValid)

                // Advancing past expiry reports expired consistently even across multiple endpoint retries
                now += 61_000L
                val firstCheck = manager.validatePairingToken(session2.payload.pairingToken)
                assertFalse(firstCheck.isValid)
                assertEquals("Pairing session expired", firstCheck.errorReason)

                val secondCheck = manager.validatePairingToken(session2.payload.pairingToken)
                assertFalse(secondCheck.isValid)
                assertEquals("Pairing session expired", secondCheck.errorReason)

                // Closing with matching token clears when a fresh session is active
                val session3 = manager.createPairingSession(ttlMs = 60_000L)
                assertTrue(manager.validatePairingToken(session3.payload.pairingToken).isValid)
                manager.closePairingSession(expectedToken = session3.payload.pairingToken)
                val afterClose = manager.validatePairingToken(session3.payload.pairingToken)
                assertFalse(afterClose.isValid)
                assertEquals("No active pairing session", afterClose.errorReason)
            } finally {
                manager.stopServer()
            }
        }

    @Test
    fun duplicateDevicePairingIsRejectedUnlessRepairingSameCredential() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val credRepoA = RoomCredentialRepository(dbA.credentialDao())
            val wfRepoA = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
            val settingsRepoA = FakeSettingsRepository(AppSettings(p2pServerEnabled = false))

            val credRepoB = RoomCredentialRepository(dbB.credentialDao())
            val idB = P2pIdentityStore.ensureLocalIdentity(credRepoB, defaultDeviceName = "Phone B")
            val pairingSecret = P2pCrypto.generateSharedSecret()
            val pairingToken = P2pCrypto.generateNonce()

            val serverB =
                P2pTlsServer(
                    credentialRepository = credRepoB,
                    onMessageReceived = { 0 },
                    pairingValidator = { token ->
                        if (token == pairingToken) {
                            dev.zophop.plugin.p2p.ActivePairingValidationResult(true, sharedSecret = pairingSecret)
                        } else {
                            dev.zophop.plugin.p2p.ActivePairingValidationResult(false)
                        }
                    },
                    allowLoopback = true,
                ).also { activeServers.add(it) }
            val portB = serverB.start(idB, requestedPort = 0)
            val endpointB = "https://127.0.0.1:$portB"

            val managerA =
                P2pServiceManager(
                    context = application,
                    settingsRepository = settingsRepoA,
                    credentialRepository = credRepoA,
                    workflowRepository = wfRepoA,
                    workflowEngine = WorkflowEngine(PreconditionEvaluator(application), credRepoA),
                    chatRepository = chatRepoA,
                ).apply {
                    p2pClient = P2pClient(allowLoopbackEndpoints = true)
                }

            try {
                val qrUriB =
                    P2pPairingPayload(
                        peerId = idB.peerId,
                        deviceName = "Phone B",
                        pinSha256 = idB.pinSha256,
                        lanEndpoint = endpointB,
                        sharedSecret = pairingSecret,
                        pairingToken = pairingToken,
                    ).toQrUri()

                val firstPair = managerA.completeQrScanPairing(qrUriB)
                assertTrue("Initial pairing must succeed: ${firstPair.exceptionOrNull()}", firstPair.isSuccess)
                val pairedB = firstPair.getOrNull()!!
                assertEquals(1, P2pIdentityStore.getAllPeers(credRepoA).size)

                // Duplicate QR pairing without targetCredentialId must fail
                val duplicateQr = managerA.completeQrScanPairing(qrUriB)
                assertTrue("Duplicate QR pairing must be rejected", duplicateQr.isFailure)
                assertTrue(
                    duplicateQr.exceptionOrNull()?.message.orEmpty().contains("already paired", ignoreCase = true),
                )
                assertEquals(1, P2pIdentityStore.getAllPeers(credRepoA).size)

                // Duplicate mDNS PIN pairing without targetCredentialId must also fail
                val mdnsPeerB =
                    dev.zophop.plugin.p2p.DiscoveredMdnsPeer(
                        serviceName = "ZopHop-B",
                        peerId = idB.peerId,
                        deviceName = "Phone B",
                        host = "127.0.0.1",
                        port = portB,
                        pinSha256 = idB.pinSha256,
                        vpnEndpoint = "",
                        lanEndpoint = endpointB,
                    )
                val duplicatePin = managerA.completeMdnsPinPairing(mdnsPeerB, "123456")
                assertTrue("Duplicate PIN pairing must be rejected", duplicatePin.isFailure)
                assertTrue(
                    duplicatePin.exceptionOrNull()?.message.orEmpty().contains("already paired", ignoreCase = true),
                )
                assertEquals(1, P2pIdentityStore.getAllPeers(credRepoA).size)

                // Same-credential Re-pair QR must succeed and keep credential count at 1
                val repairSame =
                    managerA.completeQrScanPairing(
                        rawQrText = qrUriB,
                        targetCredentialId = pairedB.credentialId,
                    )
                assertTrue("Same-credential re-pair must succeed: ${repairSame.exceptionOrNull()}", repairSame.isSuccess)
                assertEquals(pairedB.credentialId, repairSame.getOrNull()?.credentialId)
                assertEquals(1, P2pIdentityStore.getAllPeers(credRepoA).size)

                // Cross-credential re-pair conflict must be rejected
                val otherCred =
                    P2pIdentityStore.upsertPeer(
                        credRepoA,
                        P2pPeerConfig(
                            name = "Other Offline Peer",
                            peerId = "other-offline-peer",
                            deviceName = "Other Phone",
                            primaryEndpoint = "https://100.64.9.9:8443",
                            pinSha256 = "sha256/otherpin=",
                            sharedSecret = "other-secret",
                        ),
                    )
                val crossRepair =
                    managerA.completeQrScanPairing(
                        rawQrText = qrUriB,
                        targetCredentialId = otherCred.id,
                    )
                assertTrue("Cross-credential re-pair must be rejected", crossRepair.isFailure)
                assertEquals(2, P2pIdentityStore.getAllPeers(credRepoA).size)
            } finally {
                managerA.stopServer()
            }
        }
}
