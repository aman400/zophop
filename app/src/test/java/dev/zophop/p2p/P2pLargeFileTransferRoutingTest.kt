package dev.zophop.p2p

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.data.AppDatabase
import dev.zophop.data.AppSettings
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.CredentialRepository
import dev.zophop.data.RoomChatRepository
import dev.zophop.data.RoomCredentialRepository
import dev.zophop.data.RoomPreconditionRepository
import dev.zophop.data.RoomWorkflowRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.domain.engine.PreconditionEvaluator
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.plugin.p2p.ActivePairingValidationResult
import dev.zophop.plugin.p2p.P2pClient
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pCrypto
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pTlsServer
import dev.zophop.ui.TestApp
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

private class RoutingTestSettingsRepository(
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

private class FakeP2pFileTransferHandler : P2pServiceManager.P2pFileTransferHandler {
    data class StartedTransfer(
        val peerId: String,
        val messageId: String,
        val mediaId: String,
        val sizeBytes: Long,
        val transferId: String,
    )

    val started = mutableListOf<StartedTransfer>()
    val pausedMessageIds = mutableListOf<String>()
    val cancelledMessageIds = mutableListOf<String>()
    val sentCancelSignals = mutableListOf<String>()
    var activeIds = mutableSetOf<String>()

    override fun isTransferActiveForMessage(messageId: String): Boolean = messageId in activeIds

    override fun startOutgoingTransfer(
        peerId: String,
        messageId: String,
        mediaId: String,
        fileName: String,
        mimeType: String,
        messageType: String,
        caption: String,
        sizeBytes: Long,
        sha256: String,
        transferId: String,
    ): Boolean {
        started.add(StartedTransfer(peerId, messageId, mediaId, sizeBytes, transferId))
        activeIds.add(messageId)
        return true
    }

    override fun pauseByMessageId(messageId: String): Boolean {
        pausedMessageIds.add(messageId)
        return activeIds.remove(messageId)
    }

    override fun cancelByMessageId(messageId: String) {
        cancelledMessageIds.add(messageId)
        activeIds.remove(messageId)
    }

    override suspend fun sendCancelSignal(
        peerId: String,
        transferId: String,
        mediaId: String,
        messageId: String,
        reason: String,
    ): Result<String> {
        sentCancelSignals.add("$peerId:$messageId:$transferId")
        return Result.success("sent")
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = TestApp::class)
class P2pLargeFileTransferRoutingTest {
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
        ChatMediaStore.clearAllMedia(application)
        dbA.close()
        dbB.close()
    }

    private suspend fun startPeerBServer(
        credRepoB: CredentialRepository,
        idB: P2pIdentity,
        onInboundSignal: suspend (P2pInboundMessage) -> Unit = {},
    ): Pair<P2pTlsServer, Int> {
        val server =
            P2pTlsServer(
                credentialRepository = credRepoB,
                onMessageReceived = { inbound ->
                    onInboundSignal(inbound)
                    0
                },
                pairingValidator = { ActivePairingValidationResult(false, "disabled") },
                allowLoopback = true,
            )
        val port = server.start(idB, requestedPort = 0)
        activeServers.add(server)
        return server to port
    }

    private suspend fun pairLocalAndRemote(
        credRepoA: CredentialRepository,
        credRepoB: CredentialRepository,
        idB: P2pIdentity,
        portB: Int,
        blobServerUrl: String = "",
    ): P2pPeerConfig {
        val idA = P2pIdentityStore.ensureLocalIdentity(credRepoA)
        val secret = P2pCrypto.generateSharedSecret()

        val peerBConfigOnA =
            P2pPeerConfig(
                peerId = idB.peerId,
                name = "Peer B",
                deviceName = "Pixel B",
                primaryEndpoint = if (portB > 0) "https://127.0.0.1:$portB" else "https://127.0.0.1:19999",
                pinSha256 = idB.pinSha256,
                sharedSecret = secret,
                blobServerUrl = blobServerUrl,
                requireHealthCheckOverride = false,
            )
        val savedPeerB = P2pIdentityStore.upsertPeer(credRepoA, peerBConfigOnA)

        val peerAConfigOnB =
            P2pPeerConfig(
                peerId = idA.peerId,
                name = "Peer A",
                deviceName = "Pixel A",
                primaryEndpoint = "https://127.0.0.1:18888",
                pinSha256 = idA.pinSha256,
                sharedSecret = secret,
            )
        P2pIdentityStore.upsertPeer(credRepoB, peerAConfigOnB)
        return P2pIdentityStore.credentialToPeer(savedPeerB)
    }

    private fun buildManager(
        credRepo: CredentialRepository,
        chatRepo: RoomChatRepository,
        wfRepo: RoomWorkflowRepository,
        precRepo: RoomPreconditionRepository,
        settingsRepo: SettingsRepository = RoutingTestSettingsRepository(),
    ): P2pServiceManager {
        val evaluator = PreconditionEvaluator(application, credentialRepository = credRepo)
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
        manager.p2pClient = P2pClient(allowLoopbackEndpoints = true)
        manager.schedulerHook = { _, _ -> }
        manager.blobServerCapabilityChecker = { true }
        return manager
    }

    private fun createLargeFileMessage(
        id: String,
        peerId: String,
        sizeBytes: Long = 5_000_000L,
    ): ChatMessageEntity {
        val payload =
            ChatRichPayload(
                mediaId = "media_$id",
                fileName = "archive_$id.zip",
                mimeType = "application/zip",
                sizeBytes = sizeBytes,
                sha256 = "ab".repeat(32),
                transferStatus = "PREPARING",
            )
        return ChatMessageEntity(
            id = id,
            chatId = "peer_b",
            chatTitle = "Peer B",
            sender = "You",
            body = "",
            topic = P2pConstants.DIRECT_CHAT_TOPIC,
            sourceType = "P2P",
            direction = ChatDirection.OUTGOING,
            isRead = true,
            timestamp = 1_000_000L,
            targetPeerId = peerId,
            deliveryStatus = ChatDeliveryStatus.PENDING,
            messageType = ChatMessageType.FILE,
            payloadJson = ChatRichContentCodec.encodePayload(payload),
        )
    }

    @Test
    fun largeFile_onlinePeerRoutesToWebRtcP2p_withoutBlobServer_andExcludedFromPull() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val credRepoA = RoomCredentialRepository(dbA.credentialDao())
            val credRepoB = RoomCredentialRepository(dbB.credentialDao())
            val wfRepoA = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
            val precRepoA = RoomPreconditionRepository(dbA.preconditionDao())

            val idB = P2pIdentityStore.ensureLocalIdentity(credRepoB)
            val portB = startPeerBServer(credRepoB, idB).second
            val peerB = pairLocalAndRemote(credRepoA, credRepoB, idB = idB, portB = portB)

            val manager = buildManager(credRepoA, chatRepoA, wfRepoA, precRepoA)
            val fakeHandler = FakeP2pFileTransferHandler()
            manager.p2pFileTransferHandler = fakeHandler

            val msg = createLargeFileMessage(id = "large_online_1", peerId = peerB.peerId)
            chatRepoA.saveMessage(msg)

            manager.syncPendingChatMessages(targetPeerId = peerB.peerId, ignoreBackoff = true)

            assertEquals(1, fakeHandler.started.size)
            assertEquals("large_online_1", fakeHandler.started.first().messageId)
            assertEquals("media_large_online_1", fakeHandler.started.first().mediaId)

            val stored = chatRepoA.getMessageById("large_online_1")!!
            val updatedPayload = ChatRichContentCodec.parsePayload(stored.payloadJson)!!
            assertEquals("P2P_WEBRTC", updatedPayload.transferMode)
            assertEquals("NEGOTIATING", updatedPayload.transferStatus)
            assertEquals(ChatDeliveryStatus.QUEUED, stored.deliveryStatus)

            // Large stream transfers must not be counted or packed as inline /p2p/v1/pull envelopes
            assertEquals(0, manager.countDeliverablePendingForPeer(peerB.peerId, isVpnTransport = false))
            assertTrue(manager.buildPullEnvelopesForPeer(peerB.peerId, limit = 10).isEmpty())
        }

    @Test
    fun largeFile_offlinePeerWithoutBlobServer_pausesAndAutoResumesWhenPeerOnline() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val credRepoA = RoomCredentialRepository(dbA.credentialDao())
            val credRepoB = RoomCredentialRepository(dbB.credentialDao())
            val wfRepoA = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
            val precRepoA = RoomPreconditionRepository(dbA.preconditionDao())

            val idB = P2pIdentityStore.ensureLocalIdentity(credRepoB)
            val peerB = pairLocalAndRemote(credRepoA, credRepoB, idB = idB, portB = 0)
            val manager = buildManager(credRepoA, chatRepoA, wfRepoA, precRepoA)
            val fakeHandler = FakeP2pFileTransferHandler()
            manager.p2pFileTransferHandler = fakeHandler

            val msg = createLargeFileMessage(id = "large_pause_1", peerId = peerB.peerId)
            chatRepoA.saveMessage(msg)

            manager.syncPendingChatMessages(targetPeerId = peerB.peerId, ignoreBackoff = true)

            // Should NOT fail permanently; should enter PAUSED waiting for peer
            assertEquals(0, fakeHandler.started.size)
            val pausedMsg = chatRepoA.getMessageById("large_pause_1")!!
            val pausedPayload = ChatRichContentCodec.parsePayload(pausedMsg.payloadJson)!!
            assertEquals("PAUSED", pausedPayload.transferStatus)
            assertEquals("P2P_WEBRTC", pausedPayload.transferMode)
            assertEquals(ChatDeliveryStatus.QUEUED, pausedMsg.deliveryStatus)
            assertTrue(pausedMsg.errorMessage.contains("Paused", ignoreCase = true))

            // Now bring Peer B online and update endpoint -> sync resumes the paused transfer
            val livePortB = startPeerBServer(credRepoB, idB).second
            P2pIdentityStore.upsertPeer(
                credRepoA,
                peerB.copy(primaryEndpoint = "https://127.0.0.1:$livePortB"),
                peerB.credentialId,
            )

            manager.syncPendingChatMessages(targetPeerId = peerB.peerId, ignoreBackoff = true)
            assertEquals(1, fakeHandler.started.size)
            assertEquals(pausedPayload.transferId, fakeHandler.started.first().transferId)
            val resumedPayload = ChatRichContentCodec.parsePayload(chatRepoA.getMessageById("large_pause_1")!!.payloadJson)!!
            assertEquals("NEGOTIATING", resumedPayload.transferStatus)
        }

    @Test
    fun largeFile_offlinePeerWithBlobServer_fallsBackToBlobUpload() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val credRepoA = RoomCredentialRepository(dbA.credentialDao())
            val credRepoB = RoomCredentialRepository(dbB.credentialDao())
            val wfRepoA = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
            val precRepoA = RoomPreconditionRepository(dbA.preconditionDao())

            val idB = P2pIdentityStore.ensureLocalIdentity(credRepoB)
            val peerB =
                pairLocalAndRemote(
                    credRepoA,
                    credRepoB,
                    idB = idB,
                    portB = 0,
                    blobServerUrl = "https://blob.zophop.example",
                )
            credRepoA.saveCredential(
                Credential(
                    id = "blob_1",
                    name = "Blob",
                    type = CredentialType.BLOB_AUTH,
                    dataMap = mapOf("serverUrl" to "https://blob.zophop.example"),
                ),
            )
            val manager = buildManager(credRepoA, chatRepoA, wfRepoA, precRepoA)
            val fakeHandler = FakeP2pFileTransferHandler()
            manager.p2pFileTransferHandler = fakeHandler

            val msg = createLargeFileMessage(id = "large_blob_1", peerId = peerB.peerId)
            chatRepoA.saveMessage(msg)

            manager.syncPendingChatMessages(targetPeerId = peerB.peerId, ignoreBackoff = true)

            assertEquals(0, fakeHandler.started.size)
            val stored = chatRepoA.getMessageById("large_blob_1")!!
            val payload = ChatRichContentCodec.parsePayload(stored.payloadJson)!!
            assertEquals("BLOB_SERVER", payload.transferMode)
            assertEquals("UPLOADING", payload.transferStatus)
            assertEquals(ChatDeliveryStatus.QUEUED, stored.deliveryStatus)
        }

    @Test
    fun largeFile_serverFirstModeWithBlobServer_usesBlobUploadEvenWhenPeerOnline() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val credRepoA = RoomCredentialRepository(dbA.credentialDao())
            val credRepoB = RoomCredentialRepository(dbB.credentialDao())
            val wfRepoA = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
            val precRepoA = RoomPreconditionRepository(dbA.preconditionDao())

            val idB = P2pIdentityStore.ensureLocalIdentity(credRepoB)
            val portB = startPeerBServer(credRepoB, idB) {}.second
            val peerB =
                pairLocalAndRemote(
                    credRepoA,
                    credRepoB,
                    idB = idB,
                    portB = portB,
                    blobServerUrl = "https://blob.zophop.example",
                )
            credRepoA.saveCredential(
                Credential(
                    id = "blob_1",
                    name = "Blob",
                    type = CredentialType.BLOB_AUTH,
                    dataMap = mapOf("serverUrl" to "https://blob.zophop.example"),
                ),
            )
            val settingsRepo = RoutingTestSettingsRepository()
            settingsRepo.saveSettings(
                settingsRepo.getSettings().copy(
                    p2pLargeFileTransferMode = AppSettings.FILE_TRANSFER_MODE_SERVER_FIRST,
                ),
            )
            val manager = buildManager(credRepoA, chatRepoA, wfRepoA, precRepoA, settingsRepo)
            val fakeHandler = FakeP2pFileTransferHandler()
            manager.p2pFileTransferHandler = fakeHandler

            val msg = createLargeFileMessage(id = "large_server_first_1", peerId = peerB.peerId)
            chatRepoA.saveMessage(msg)

            manager.syncPendingChatMessages(targetPeerId = peerB.peerId, ignoreBackoff = true)

            assertEquals(0, fakeHandler.started.size)
            val stored = chatRepoA.getMessageById("large_server_first_1")!!
            val payload = ChatRichContentCodec.parsePayload(stored.payloadJson)!!
            assertEquals("BLOB_SERVER", payload.transferMode)
            assertEquals("UPLOADING", payload.transferStatus)
        }

    @Test
    fun largeFile_serverFirstModeWithoutBlobServer_fallsBackToWebRtcP2p() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val credRepoA = RoomCredentialRepository(dbA.credentialDao())
            val credRepoB = RoomCredentialRepository(dbB.credentialDao())
            val wfRepoA = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
            val precRepoA = RoomPreconditionRepository(dbA.preconditionDao())

            val idB = P2pIdentityStore.ensureLocalIdentity(credRepoB)
            val portB = startPeerBServer(credRepoB, idB) {}.second
            val peerB = pairLocalAndRemote(credRepoA, credRepoB, idB = idB, portB = portB)
            val settingsRepo = RoutingTestSettingsRepository()
            settingsRepo.saveSettings(
                settingsRepo.getSettings().copy(
                    p2pLargeFileTransferMode = AppSettings.FILE_TRANSFER_MODE_SERVER_FIRST,
                ),
            )
            val manager = buildManager(credRepoA, chatRepoA, wfRepoA, precRepoA, settingsRepo)
            val fakeHandler = FakeP2pFileTransferHandler()
            manager.p2pFileTransferHandler = fakeHandler

            val msg = createLargeFileMessage(id = "large_server_first_fallback_1", peerId = peerB.peerId)
            chatRepoA.saveMessage(msg)

            manager.syncPendingChatMessages(targetPeerId = peerB.peerId, ignoreBackoff = true)

            assertEquals(1, fakeHandler.started.size)
            val stored = chatRepoA.getMessageById("large_server_first_fallback_1")!!
            val payload = ChatRichContentCodec.parsePayload(stored.payloadJson)!!
            assertEquals("P2P_WEBRTC", payload.transferMode)
            assertEquals("NEGOTIATING", payload.transferStatus)
        }

    @Test
    fun largeFile_p2pOnlyModeWithBlobServer_pausesInsteadOfBlobUpload() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val credRepoA = RoomCredentialRepository(dbA.credentialDao())
            val credRepoB = RoomCredentialRepository(dbB.credentialDao())
            val wfRepoA = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
            val precRepoA = RoomPreconditionRepository(dbA.preconditionDao())

            val idB = P2pIdentityStore.ensureLocalIdentity(credRepoB)
            val peerB =
                pairLocalAndRemote(
                    credRepoA,
                    credRepoB,
                    idB = idB,
                    portB = 0,
                    blobServerUrl = "https://blob.zophop.example",
                )
            credRepoA.saveCredential(
                Credential(
                    id = "blob_1",
                    name = "Blob",
                    type = CredentialType.BLOB_AUTH,
                    dataMap = mapOf("serverUrl" to "https://blob.zophop.example"),
                ),
            )
            val settingsRepo = RoutingTestSettingsRepository()
            settingsRepo.saveSettings(
                settingsRepo.getSettings().copy(
                    p2pLargeFileTransferMode = AppSettings.FILE_TRANSFER_MODE_P2P_ONLY,
                ),
            )
            val manager = buildManager(credRepoA, chatRepoA, wfRepoA, precRepoA, settingsRepo)
            val fakeHandler = FakeP2pFileTransferHandler()
            manager.p2pFileTransferHandler = fakeHandler

            val msg = createLargeFileMessage(id = "large_p2p_only_1", peerId = peerB.peerId)
            chatRepoA.saveMessage(msg)

            manager.syncPendingChatMessages(targetPeerId = peerB.peerId, ignoreBackoff = true)

            assertEquals(0, fakeHandler.started.size)
            val stored = chatRepoA.getMessageById("large_p2p_only_1")!!
            val payload = ChatRichContentCodec.parsePayload(stored.payloadJson)!!
            assertEquals("P2P_WEBRTC", payload.transferMode)
            assertEquals("PAUSED", payload.transferStatus)
        }

    @Test
    fun largeFile_blobServerUnsupported_pausesInsteadOfBlobUpload() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val credRepoA = RoomCredentialRepository(dbA.credentialDao())
            val credRepoB = RoomCredentialRepository(dbB.credentialDao())
            val wfRepoA = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
            val precRepoA = RoomPreconditionRepository(dbA.preconditionDao())

            val idB = P2pIdentityStore.ensureLocalIdentity(credRepoB)
            val peerB =
                pairLocalAndRemote(
                    credRepoA,
                    credRepoB,
                    idB = idB,
                    portB = 0,
                    blobServerUrl = "https://blob.zophop.example",
                )
            credRepoA.saveCredential(
                Credential(
                    id = "blob_1",
                    name = "Blob",
                    type = CredentialType.BLOB_AUTH,
                    dataMap = mapOf("serverUrl" to "https://blob.zophop.example"),
                ),
            )
            val settingsRepo = RoutingTestSettingsRepository()
            settingsRepo.saveSettings(
                settingsRepo.getSettings().copy(
                    p2pLargeFileTransferMode = AppSettings.FILE_TRANSFER_MODE_SERVER_FIRST,
                ),
            )
            val manager = buildManager(credRepoA, chatRepoA, wfRepoA, precRepoA, settingsRepo)
            manager.blobServerCapabilityChecker = { false }
            val fakeHandler = FakeP2pFileTransferHandler()
            manager.p2pFileTransferHandler = fakeHandler

            val msg = createLargeFileMessage(id = "large_unsupported_1", peerId = peerB.peerId)
            chatRepoA.saveMessage(msg)

            manager.syncPendingChatMessages(targetPeerId = peerB.peerId, ignoreBackoff = true)

            assertEquals(0, fakeHandler.started.size)
            val stored = chatRepoA.getMessageById("large_unsupported_1")!!
            val payload = ChatRichContentCodec.parsePayload(stored.payloadJson)!!
            assertEquals("P2P_WEBRTC", payload.transferMode)
            assertEquals("PAUSED", payload.transferStatus)
        }

    @Test
    fun fileTransferSignalTopic_dispatchesToInboundListenerDirectly() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val credRepoA = RoomCredentialRepository(dbA.credentialDao())
            val credRepoB = RoomCredentialRepository(dbB.credentialDao())
            val wfRepoA = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
            val precRepoA = RoomPreconditionRepository(dbA.preconditionDao())

            val idB = P2pIdentityStore.ensureLocalIdentity(credRepoB)
            val receivedOnB = mutableListOf<P2pInboundMessage>()
            val portB = startPeerBServer(credRepoB, idB) { inbound -> receivedOnB.add(inbound) }.second
            val peerB = pairLocalAndRemote(credRepoA, credRepoB, idB = idB, portB = portB)
            val managerA = buildManager(credRepoA, chatRepoA, wfRepoA, precRepoA)

            val receivedSignals = mutableListOf<P2pInboundMessage>()
            managerA.setInboundFileTransferSignalListener { inbound -> receivedSignals.add(inbound) }

            val sendRes = managerA.sendFileTransferSignalToPeer(peerB.peerId, """{"kind":"OFFER_INIT","transferId":"tx99"}""")
            assertTrue("Expected signal delivery success, got $sendRes", sendRes.isSuccess)
            assertEquals(1, receivedOnB.size)
            assertEquals(P2pConstants.FILE_TRANSFER_SIGNAL_TOPIC, receivedOnB.first().topic)

            // Verify handleInboundMessage routes FILE_TRANSFER_SIGNAL_TOPIC to listener without creating a chat message
            managerA.handleInboundMessage(
                P2pInboundMessage(
                    messageId = "sig_1",
                    peerId = peerB.peerId,
                    peerName = "Peer B",
                    peerIp = "127.0.0.1",
                    vpnInterface = "",
                    topic = P2pConstants.FILE_TRANSFER_SIGNAL_TOPIC,
                    body = """{"kind":"OFFER_INIT"}""",
                    timestamp = 1234L,
                    keyVersion = 1,
                    credentialId = peerB.credentialId,
                ),
            )
            assertEquals(1, receivedSignals.size)
            assertFalse(chatRepoA.getMessageById("sig_1") != null)
            assertNotNull(receivedSignals.firstOrNull())
        }

    @Test
    fun pauseAndCancelLargeFileTransfer_updatesStatusClearsProgressOnCancelAndNotifiesPeer() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val credRepoA = RoomCredentialRepository(dbA.credentialDao())
            val credRepoB = RoomCredentialRepository(dbB.credentialDao())
            val wfRepoA = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
            val precRepoA = RoomPreconditionRepository(dbA.preconditionDao())

            val idB = P2pIdentityStore.ensureLocalIdentity(credRepoB)
            val peerB = pairLocalAndRemote(credRepoA, credRepoB, idB = idB, portB = 0)
            val manager = buildManager(credRepoA, chatRepoA, wfRepoA, precRepoA)
            val fakeHandler = FakeP2pFileTransferHandler()
            manager.p2pFileTransferHandler = fakeHandler

            // 1. Pause a P2P transfer when coordinator doesn't hold an active session -> persists PAUSED & preserves partial chunks
            val activeBlobOrP2pPayload =
                ChatRichPayload(
                    mediaId = "media_pause_cancel_1",
                    fileName = "backup.tar",
                    mimeType = "application/x-tar",
                    sizeBytes = 10_000_000L,
                    transferId = "tx_pc_1",
                    transferMode = "P2P_WEBRTC",
                    transferStatus = "UPLOADING",
                    bytesTransferred = 4_000_000L,
                    completedChunks = 4,
                    totalChunks = 10,
                )
            val msg =
                ChatMessageEntity(
                    id = "msg_pc_1",
                    chatId = "peer_b",
                    chatTitle = "Peer B",
                    sender = "You",
                    body = "",
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    isRead = true,
                    timestamp = 1_000_000L,
                    targetPeerId = peerB.peerId,
                    deliveryStatus = ChatDeliveryStatus.QUEUED,
                    messageType = ChatMessageType.FILE,
                    payloadJson = ChatRichContentCodec.encodePayload(activeBlobOrP2pPayload),
                )
            chatRepoA.saveMessage(msg)

            manager.pauseChatTransfer("msg_pc_1")
            val pausedStored = chatRepoA.getMessageById("msg_pc_1")!!
            val pausedPayload = ChatRichContentCodec.parsePayload(pausedStored.payloadJson)!!
            assertEquals("PAUSED", pausedPayload.transferStatus)
            assertEquals(4, pausedPayload.completedChunks)
            assertEquals(4_000_000L, pausedPayload.bytesTransferred)
            assertEquals(ChatDeliveryStatus.FAILED, pausedStored.deliveryStatus)
            assertTrue(pausedStored.errorMessage.contains("Paused", ignoreCase = true))

            // 2. Cancel transfer -> sets CANCELLED, zeroes progress (no stuck 40%), deletes partial cache, sends peer CANCEL signal
            val (partFile, stateFile) = ChatMediaStore.getPartFiles(application, "media_pause_cancel_1")!!
            partFile.parentFile?.mkdirs()
            partFile.writeText("partial")
            stateFile.writeText("state")
            assertTrue(partFile.exists())
            assertTrue(stateFile.exists())

            manager.cancelQueuedChatMessage("msg_pc_1")
            // Give fire-and-forget serviceScope.launch for sendCancelSignal a brief beat to run
            kotlinx.coroutines.delay(kotlin.time.Duration.parse("50ms"))

            val cancelledStored = chatRepoA.getMessageById("msg_pc_1")!!
            val cancelledPayload = ChatRichContentCodec.parsePayload(cancelledStored.payloadJson)!!
            assertEquals("CANCELLED", cancelledPayload.transferStatus)
            assertEquals(0, cancelledPayload.completedChunks)
            assertEquals(0L, cancelledPayload.bytesTransferred)
            assertEquals(ChatDeliveryStatus.FAILED, cancelledStored.deliveryStatus)
            assertTrue(cancelledStored.errorMessage.contains("cancelled", ignoreCase = true))
            assertFalse(partFile.exists())
            assertFalse(stateFile.exists())
            assertTrue(fakeHandler.cancelledMessageIds.contains("msg_pc_1"))
            assertTrue(fakeHandler.sentCancelSignals.any { it.contains("msg_pc_1") })
        }
}
