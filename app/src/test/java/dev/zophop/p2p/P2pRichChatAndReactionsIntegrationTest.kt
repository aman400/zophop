package dev.zophop.p2p

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.data.AppDatabase
import dev.zophop.data.AppSettings
import dev.zophop.data.ChatContactField
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.RoomChatRepository
import dev.zophop.data.RoomCredentialRepository
import dev.zophop.data.RoomWorkflowRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.domain.engine.PreconditionEvaluator
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.feature.calls.domain.CallSignalCodec
import dev.zophop.feature.calls.domain.P2pCallMediaType
import dev.zophop.feature.calls.domain.P2pCallSignalPacket
import dev.zophop.feature.calls.domain.P2pCallSignalType
import dev.zophop.plugin.p2p.P2pClient
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pCrypto
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pTlsServer
import dev.zophop.ui.TestApp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.util.Base64

private class RichTestSettingsRepository(
    initial: AppSettings =
        AppSettings(
            p2pServerEnabled = true,
            p2pChatRequireVpn = false,
            p2pChatRequireHealthCheck = false,
        ),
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

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = TestApp::class)
class P2pRichChatAndReactionsIntegrationTest {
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
        ChatMediaStore.clearAllMedia(application)
    }

    @After
    fun tearDown() {
        activeServers.forEach { it.stop() }
        activeServers.clear()
        dbA.close()
        dbB.close()
        ChatMediaStore.clearAllMedia(application)
    }

    private suspend fun setupPairedManagers(
        chatRepoA: RoomChatRepository,
        chatRepoB: RoomChatRepository,
    ): Pair<Pair<P2pServiceManager, P2pPeerConfig>, Pair<P2pServiceManager, P2pPeerConfig>> {
        val credRepoA = RoomCredentialRepository(dbA.credentialDao())
        val wfRepoA = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
        val credRepoB = RoomCredentialRepository(dbB.credentialDao())
        val wfRepoB = RoomWorkflowRepository(dbB.workflowDao(), dbB.preconditionDao())

        val idA = P2pIdentityStore.ensureLocalIdentity(credRepoA, defaultDeviceName = "Phone A")
        val idB = P2pIdentityStore.ensureLocalIdentity(credRepoB, defaultDeviceName = "Phone B")
        val sharedSecret = P2pCrypto.generateSharedSecret()

        val managerA =
            P2pServiceManager(
                context = application,
                settingsRepository = RichTestSettingsRepository(),
                credentialRepository = credRepoA,
                workflowRepository = wfRepoA,
                workflowEngine = WorkflowEngine(PreconditionEvaluator(application), credRepoA),
                chatRepository = chatRepoA,
            ).apply {
                p2pClient = P2pClient(allowLoopbackEndpoints = true)
                schedulerHook = { _, _ -> }
            }

        val managerB =
            P2pServiceManager(
                context = application,
                settingsRepository = RichTestSettingsRepository(),
                credentialRepository = credRepoB,
                workflowRepository = wfRepoB,
                workflowEngine = WorkflowEngine(PreconditionEvaluator(application), credRepoB),
                chatRepository = chatRepoB,
            ).apply {
                p2pClient = P2pClient(allowLoopbackEndpoints = true)
                schedulerHook = { _, _ -> }
            }

        val serverB =
            P2pTlsServer(
                credentialRepository = credRepoB,
                onMessageReceived = { env ->
                    managerB.handleInboundMessage(env)
                    0
                },
                allowLoopback = true,
                onCountPendingForPeer = { peerId, isVpn -> managerB.countDeliverablePendingForPeer(peerId, isVpn) },
                onPullPendingForPeer = { peerId, limit, isVpn -> managerB.buildPullEnvelopesForPeer(peerId, limit, isVpn) },
                onPullAckFromPeer = { peerId, ids ->
                    chatRepoB.markPeerMessagesDelivered(peerId, ids)
                    chatRepoB.markReactionsSyncedByEventIds(peerId, ids)
                    val delIds =
                        ids
                            .filter { it.startsWith(ChatRichLimits.DELETE_EVENT_ID_PREFIX) }
                            .map { it.removePrefix(ChatRichLimits.DELETE_EVENT_ID_PREFIX) }
                    if (delIds.isNotEmpty()) {
                        chatRepoB.markDeletesSynced(delIds)
                    } else {
                        0
                    }
                },
            ).also { activeServers.add(it) }
        val portB = serverB.start(idB, requestedPort = 0)
        P2pIdentityStore.updateIdentitySettings(credRepoB, listenPort = portB)

        val serverA =
            P2pTlsServer(
                credentialRepository = credRepoA,
                onMessageReceived = { env ->
                    managerA.handleInboundMessage(env)
                    0
                },
                allowLoopback = true,
                onCountPendingForPeer = { peerId, isVpn -> managerA.countDeliverablePendingForPeer(peerId, isVpn) },
                onPullPendingForPeer = { peerId, limit, isVpn -> managerA.buildPullEnvelopesForPeer(peerId, limit, isVpn) },
                onPullAckFromPeer = { peerId, ids ->
                    chatRepoA.markPeerMessagesDelivered(peerId, ids)
                    chatRepoA.markReactionsSyncedByEventIds(peerId, ids)
                    val delIds =
                        ids
                            .filter { it.startsWith(ChatRichLimits.DELETE_EVENT_ID_PREFIX) }
                            .map { it.removePrefix(ChatRichLimits.DELETE_EVENT_ID_PREFIX) }
                    if (delIds.isNotEmpty()) {
                        chatRepoA.markDeletesSynced(delIds)
                    } else {
                        0
                    }
                },
            ).also { activeServers.add(it) }
        val portA = serverA.start(idA, requestedPort = 0)
        P2pIdentityStore.updateIdentitySettings(credRepoA, listenPort = portA)

        val bOnA =
            P2pIdentityStore.upsertPeer(
                credRepoA,
                P2pPeerConfig(
                    name = "Phone B",
                    peerId = idB.peerId,
                    deviceName = "Phone B",
                    primaryEndpoint = "https://127.0.0.1:$portB",
                    pinSha256 = idB.pinSha256,
                    sharedSecret = sharedSecret,
                    keyVersion = 1,
                ),
            ).let { P2pIdentityStore.credentialToPeer(it) }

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

        return (managerA to bOnA) to (managerB to aOnB)
    }

    private suspend fun awaitMessage(
        repo: RoomChatRepository,
        messageId: String,
        timeoutMs: Long = 3_000L,
    ): ChatMessageEntity {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            repo.getMessageById(messageId)?.let { return it }
            kotlinx.coroutines.delay(25)
        }
        return requireNotNull(repo.getMessageById(messageId)) {
            "Timed out waiting for message '$messageId' in repository"
        }
    }

    @Test
    fun richMessages_photoReplyContactLocationAndReactionsSyncOverRealTls() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val chatRepoB = RoomChatRepository(dbB.chatDao())
            val (pairA, pairB) = setupPairedManagers(chatRepoA, chatRepoB)
            val (managerA, bOnA) = pairA
            val (managerB, aOnB) = pairB

            val chatIdOnA = "p2p:${bOnA.peerId}"

            // 1. Peer A sends an initial text message to Peer B
            val firstMsg =
                ChatMessageEntity(
                    id = "msg_text_1",
                    chatId = chatIdOnA,
                    chatTitle = "Phone B",
                    sender = "You",
                    body = "Original message",
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.QUEUED,
                    isRead = true,
                    timestamp = System.currentTimeMillis(),
                    targetPeerId = bOnA.peerId,
                )
            chatRepoA.saveMessage(firstMsg)
            managerA.syncPendingChatMessages(targetPeerId = bOnA.peerId, ignoreBackoff = true)
            assertEquals(ChatDeliveryStatus.DELIVERED, chatRepoA.getMessageById("msg_text_1")?.deliveryStatus)

            // 2. Peer B replies with a 1.2 MB PHOTO quoting msg_text_1
            val photoBytes = ByteArray(1_200_000) { (it * 7 + 13).toByte() }
            val thumbBytes = ByteArray(400) { 0x55 }
            val photoMediaId = "photo_b_to_a"
            assertTrue(ChatMediaStore.saveEncryptedMedia(application, photoMediaId, photoBytes))
            val photoPayload =
                ChatRichPayload(
                    mediaId = photoMediaId,
                    fileName = "lake.jpg",
                    mimeType = "image/jpeg",
                    width = 1280,
                    height = 960,
                    sizeBytes = photoBytes.size.toLong(),
                    sha256 = ChatRichContentCodec.sha256Hex(photoBytes),
                    thumbnailBase64 = Base64.getEncoder().encodeToString(thumbBytes),
                )
            val photoMsg =
                ChatMessageEntity(
                    id = "msg_photo_reply",
                    chatId = "phone a",
                    chatTitle = "Phone A",
                    sender = "You",
                    body = "Lake view",
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.QUEUED,
                    isRead = true,
                    timestamp = System.currentTimeMillis(),
                    targetPeerId = aOnB.peerId,
                    messageType = ChatMessageType.PHOTO,
                    payloadJson = ChatRichContentCodec.encodePayload(photoPayload),
                    replyToMessageId = "msg_text_1",
                    replyToSender = "Phone A",
                    replyToPreview = "Original message",
                    replyToType = ChatMessageType.TEXT,
                )
            chatRepoB.saveMessage(photoMsg)
            managerB.syncPendingChatMessages(targetPeerId = aOnB.peerId, ignoreBackoff = true)
            val afterPhotoSync = chatRepoB.getMessageById("msg_photo_reply")!!
            assertEquals(
                "Photo sync failed with status=${afterPhotoSync.deliveryStatus}, err=${afterPhotoSync.errorMessage}",
                ChatDeliveryStatus.DELIVERED,
                afterPhotoSync.deliveryStatus,
            )

            val receivedOnA = awaitMessage(chatRepoA, "msg_photo_reply")
            assertEquals(ChatMessageType.PHOTO, receivedOnA.messageType)
            assertEquals("Lake view", receivedOnA.body)
            assertEquals("msg_text_1", receivedOnA.replyToMessageId)
            assertEquals("Original message", receivedOnA.replyToPreview)
            // Room does not hold base64 blob of raw 1.2MB photo
            assertFalse(receivedOnA.payloadJson.contains("inlineDataBase64"))
            val decodedPhoto = ChatMediaStore.readDecryptedMedia(application, photoMediaId)
            assertArrayEquals(photoBytes, decodedPhoto)

            // 3. Peer A sends CONTACT & LOCATION
            val contactMsg =
                ChatMessageEntity(
                    id = "msg_contact_1",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "You",
                    body = "",
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.QUEUED,
                    isRead = true,
                    timestamp = System.currentTimeMillis(),
                    targetPeerId = bOnA.peerId,
                    messageType = ChatMessageType.CONTACT,
                    payloadJson =
                        ChatRichContentCodec.encodePayload(
                            ChatRichPayload(
                                displayName = "Dr. Ada",
                                phones = listOf(ChatContactField("Work", "+15559990000")),
                            ),
                        ),
                )
            chatRepoA.saveMessage(contactMsg)
            managerA.syncPendingChatMessages(targetPeerId = bOnA.peerId, ignoreBackoff = true)
            val afterContactSync = chatRepoA.getMessageById("msg_contact_1")!!
            assertEquals(
                "Contact sync failed with status=${afterContactSync.deliveryStatus}, err=${afterContactSync.errorMessage}",
                ChatDeliveryStatus.DELIVERED,
                afterContactSync.deliveryStatus,
            )
            val contactOnB = awaitMessage(chatRepoB, "msg_contact_1")
            assertEquals(ChatMessageType.CONTACT, contactOnB.messageType)
            assertEquals("Dr. Ada", ChatRichContentCodec.parsePayload(contactOnB.payloadJson)?.displayName)

            val locationMsg =
                ChatMessageEntity(
                    id = "msg_loc_1",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "You",
                    body = "Entrance gate",
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.QUEUED,
                    isRead = true,
                    timestamp = System.currentTimeMillis(),
                    targetPeerId = bOnA.peerId,
                    messageType = ChatMessageType.LOCATION,
                    payloadJson =
                        ChatRichContentCodec.encodePayload(
                            ChatRichPayload(
                                latitude = 48.8566,
                                longitude = 2.3522,
                                label = "Paris",
                            ),
                        ),
                )
            chatRepoA.saveMessage(locationMsg)
            managerA.syncPendingChatMessages(targetPeerId = bOnA.peerId, ignoreBackoff = true)
            val afterLocSync = chatRepoA.getMessageById("msg_loc_1")!!
            assertEquals(
                "Location sync failed with status=${afterLocSync.deliveryStatus}, err=${afterLocSync.errorMessage}",
                ChatDeliveryStatus.DELIVERED,
                afterLocSync.deliveryStatus,
            )
            val locOnB = awaitMessage(chatRepoB, "msg_loc_1")
            assertEquals(ChatMessageType.LOCATION, locOnB.messageType)
            assertEquals("Paris", ChatRichContentCodec.parsePayload(locOnB.payloadJson)?.label)

            // 4. Reactions: Peer B reacts "❤️" on msg_text_1 -> synced to A; then toggles off -> removed on A
            managerB.toggleMessageReaction(chatRepoB.getMessageById("msg_text_1")!!, "❤️", aOnB.peerId)
            val addDeadline = System.currentTimeMillis() + 5_000L
            while (
                chatRepoA.getReactionsForChatFlow(chatIdOnA).first().isEmpty() &&
                System.currentTimeMillis() < addDeadline
            ) {
                kotlinx.coroutines.delay(kotlin.time.Duration.parse("25ms"))
            }
            val reactionsOnAAfterAdd = chatRepoA.getReactionsForChatFlow(chatIdOnA).first()
            assertEquals(1, reactionsOnAAfterAdd.size)
            assertEquals("❤️", reactionsOnAAfterAdd.single().emoji)
            assertFalse(reactionsOnAAfterAdd.single().isRemoved)

            // Toggle same emoji on B -> removes it and syncs removal to A
            managerB.toggleMessageReaction(chatRepoB.getMessageById("msg_text_1")!!, "❤️", aOnB.peerId)
            val removeDeadline = System.currentTimeMillis() + 5_000L
            while (
                chatRepoA.getReactionsForChatFlow(chatIdOnA).first().isNotEmpty() &&
                System.currentTimeMillis() < removeDeadline
            ) {
                kotlinx.coroutines.delay(kotlin.time.Duration.parse("25ms"))
            }
            assertTrue(chatRepoA.getReactionsForChatFlow(chatIdOnA).first().isEmpty())
            val tombstoneOnA = dbA.chatDao().getReaction("msg_text_1", bOnA.peerId)!!
            assertTrue(tombstoneOnA.isRemoved)

            // LWW check: stale older add is ignored by RoomChatRepository.upsertReactionIfNewer
            val newerTs = tombstoneOnA.updatedAt
            dbA.chatDao().upsertReactionIfNewer(
                ChatReactionEntity(
                    messageId = "msg_text_1",
                    chatId = chatIdOnA,
                    reactorPeerId = bOnA.peerId,
                    reactorName = "Phone B",
                    emoji = "👍",
                    isRemoved = false,
                    updatedAt = newerTs - 5000L,
                ),
            )
            assertTrue(chatRepoA.getReactionsForChatFlow("phone b").first().isEmpty())
            val afterStale = dbA.chatDao().getReaction("msg_text_1", bOnA.peerId)!!
            assertTrue("Stale reaction update must be ignored by LWW", afterStale.isRemoved)

            // Cascade delete: deleting msg_text_1 cascades to chat_message_reactions
            chatRepoA.deleteMessage("msg_text_1")
            assertNull(dbA.chatDao().getReaction("msg_text_1", bOnA.peerId))
        }

    @Test
    fun offlinePull_queued14MbFilesPaginateByByteBudgetAndReconstructMediaFromStore() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val chatRepoB = RoomChatRepository(dbB.chatDao())
            val (pairA, pairB) = setupPairedManagers(chatRepoA, chatRepoB)
            val (_, bOnA) = pairA
            val (managerB, aOnB) = pairB

            // Queue two 1.4 MiB files on A while offline (total ~2.8 MiB raw -> > 3 MiB Base64 -> pull should paginate!)
            val file1Bytes = ByteArray(1_400_000) { 0x1A }
            val file2Bytes = ByteArray(1_400_000) { 0x2B }
            assertTrue(ChatMediaStore.saveEncryptedMedia(application, "q_file_1", file1Bytes))
            assertTrue(ChatMediaStore.saveEncryptedMedia(application, "q_file_2", file2Bytes))

            val now = System.currentTimeMillis()
            listOf(
                Triple("q_msg_1", "q_file_1", file1Bytes) to "first.pdf",
                Triple("q_msg_2", "q_file_2", file2Bytes) to "second.pdf",
            ).forEachIndexed { idx, (triple, name) ->
                val (msgId, mediaId, bytes) = triple
                chatRepoA.saveMessage(
                    ChatMessageEntity(
                        id = msgId,
                        chatId = "phone b",
                        chatTitle = "Phone B",
                        sender = "You",
                        body = "Queued doc ${idx + 1}",
                        topic = P2pConstants.DIRECT_CHAT_TOPIC,
                        sourceType = "P2P",
                        direction = ChatDirection.OUTGOING,
                        deliveryStatus = ChatDeliveryStatus.QUEUED,
                        isRead = true,
                        timestamp = now + idx * 100L,
                        targetPeerId = bOnA.peerId,
                        messageType = ChatMessageType.FILE,
                        payloadJson =
                            ChatRichContentCodec.encodePayload(
                                ChatRichPayload(
                                    mediaId = mediaId,
                                    fileName = name,
                                    mimeType = "application/pdf",
                                    sizeBytes = bytes.size.toLong(),
                                    sha256 = ChatRichContentCodec.sha256Hex(bytes),
                                ),
                            ),
                    ),
                )
            }

            // Peer B pulls from Peer A via pingPeer(pullPending = true) which loops while hasMore == true
            val pingRes = managerB.pingPeer(aOnB, pullPending = true)
            assertTrue("Pull ping failed: ${pingRes.exceptionOrNull()}", pingRes.isSuccess)

            val receivedOnB = chatRepoB.getMessagesForChatFlow("p2p:${aOnB.peerId}").first()
            assertEquals(2, receivedOnB.size)
            assertEquals(listOf("q_msg_1", "q_msg_2"), receivedOnB.map { it.id })
            assertNotNull(ChatMediaStore.readDecryptedMedia(application, "q_file_1"))
            assertNotNull(ChatMediaStore.readDecryptedMedia(application, "q_file_2"))
            assertArrayEquals(file1Bytes, ChatMediaStore.readDecryptedMedia(application, "q_file_1"))
            assertArrayEquals(file2Bytes, ChatMediaStore.readDecryptedMedia(application, "q_file_2"))

            // Both queued messages on A should now be DELIVERED
            assertEquals(ChatDeliveryStatus.DELIVERED, chatRepoA.getMessageById("q_msg_1")?.deliveryStatus)
            assertEquals(ChatDeliveryStatus.DELIVERED, chatRepoA.getMessageById("q_msg_2")?.deliveryStatus)

            // Deleting media cleans up encrypted store file
            ChatMediaStore.deleteMedia(application, "q_file_1")
            assertNull(ChatMediaStore.readDecryptedMedia(application, "q_file_1"))
        }

    @Test
    fun albumPhotosAndPdfMetadataSyncPreservingOrderAndPageCount() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val chatRepoB = RoomChatRepository(dbB.chatDao())
            val (pairA, pairB) = setupPairedManagers(chatRepoA, chatRepoB)
            val (managerA, bOnA) = pairA
            val (_, aOnB) = pairB

            val now = System.currentTimeMillis()
            val albumId = "trip_album_1"
            for (idx in 0 until 3) {
                val mediaId = "alb_media_$idx"
                val bytes = ByteArray(2048) { (it + idx).toByte() }
                assertTrue(ChatMediaStore.saveEncryptedMedia(application, mediaId, bytes))
                val payload =
                    ChatRichPayload(
                        mediaId = mediaId,
                        fileName = "trip_$idx.jpg",
                        mimeType = "image/jpeg",
                        width = 800,
                        height = 600,
                        sizeBytes = bytes.size.toLong(),
                        sha256 = ChatRichContentCodec.sha256Hex(bytes),
                        albumId = albumId,
                        albumIndex = idx,
                        albumTotal = 3,
                    )
                chatRepoA.saveMessage(
                    ChatMessageEntity(
                        id = "alb_msg_$idx",
                        chatId = "phone b",
                        chatTitle = "Phone B",
                        sender = "You",
                        body = if (idx == 0) "Weekend photos" else "",
                        topic = P2pConstants.DIRECT_CHAT_TOPIC,
                        sourceType = "P2P",
                        direction = ChatDirection.OUTGOING,
                        deliveryStatus = ChatDeliveryStatus.QUEUED,
                        isRead = true,
                        timestamp = now + idx,
                        targetPeerId = bOnA.peerId,
                        messageType = ChatMessageType.PHOTO,
                        payloadJson = ChatRichContentCodec.encodePayload(payload),
                    ),
                )
            }

            val pdfBytes = "%PDF-1.4 test doc".toByteArray()
            assertTrue(ChatMediaStore.saveEncryptedMedia(application, "pdf_media_1", pdfBytes))
            chatRepoA.saveMessage(
                ChatMessageEntity(
                    id = "pdf_msg_1",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "You",
                    body = "Itinerary PDF",
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.QUEUED,
                    isRead = true,
                    timestamp = now + 50,
                    targetPeerId = bOnA.peerId,
                    messageType = ChatMessageType.FILE,
                    payloadJson =
                        ChatRichContentCodec.encodePayload(
                            ChatRichPayload(
                                mediaId = "pdf_media_1",
                                fileName = "itinerary.pdf",
                                mimeType = "application/pdf",
                                sizeBytes = pdfBytes.size.toLong(),
                                sha256 = ChatRichContentCodec.sha256Hex(pdfBytes),
                                pageCount = 6,
                            ),
                        ),
                ),
            )

            managerA.syncPendingChatMessages(targetPeerId = bOnA.peerId, ignoreBackoff = true)

            val receivedOnB = chatRepoB.getMessagesForChatFlow("p2p:${aOnB.peerId}").first()
            assertEquals(4, receivedOnB.size)
            val albumMsgs = receivedOnB.filter { it.messageType == ChatMessageType.PHOTO }
            assertEquals(3, albumMsgs.size)
            albumMsgs.forEachIndexed { idx, entity ->
                val p = ChatRichContentCodec.parsePayload(entity.payloadJson)!!
                assertEquals(albumId, p.albumId)
                assertEquals(idx, p.albumIndex)
                assertEquals(3, p.albumTotal)
            }
            val pdfOnB = receivedOnB.single { it.messageType == ChatMessageType.FILE }
            val pdfPayloadOnB = ChatRichContentCodec.parsePayload(pdfOnB.payloadJson)!!
            assertEquals("itinerary.pdf", pdfPayloadOnB.fileName)
            assertEquals(6, pdfPayloadOnB.pageCount)
            assertArrayEquals(pdfBytes, ChatMediaStore.readDecryptedMedia(application, "pdf_media_1"))
        }

    @Test
    fun deleteMessageForEveryone_syncsOverTls_wipesMediaAndReactions_andRejectsUnauthorizedDelete() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val chatRepoB = RoomChatRepository(dbB.chatDao())
            val (pairA, pairB) = setupPairedManagers(chatRepoA, chatRepoB)
            val (managerA, bOnA) = pairA
            val (managerB, aOnB) = pairB

            val photoBytes = ByteArray(1024) { 0x2A }
            assertTrue(ChatMediaStore.saveEncryptedMedia(application, "del_media_1", photoBytes))
            val msg =
                ChatMessageEntity(
                    id = "msg_del_1",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "You",
                    body = "Delete me soon",
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.QUEUED,
                    isRead = true,
                    timestamp = System.currentTimeMillis(),
                    targetPeerId = bOnA.peerId,
                    messageType = ChatMessageType.PHOTO,
                    payloadJson =
                        ChatRichContentCodec.encodePayload(
                            ChatRichPayload(
                                mediaId = "del_media_1",
                                fileName = "temp.jpg",
                                mimeType = "image/jpeg",
                                sizeBytes = photoBytes.size.toLong(),
                                sha256 = ChatRichContentCodec.sha256Hex(photoBytes),
                            ),
                        ),
                )
            chatRepoA.saveMessage(msg)
            managerA.syncPendingChatMessages(targetPeerId = bOnA.peerId, ignoreBackoff = true)

            val receivedOnB = chatRepoB.getMessageById("msg_del_1")!!
            assertFalse(receivedOnB.isDeleted)
            assertNotNull(ChatMediaStore.readDecryptedMedia(application, "del_media_1"))

            // Peer B adds a reaction to msg_del_1
            managerB.toggleMessageReaction(receivedOnB, "👍", aOnB.peerId)
            managerB.syncPendingChatMessages(targetPeerId = aOnB.peerId, ignoreBackoff = true)
            assertEquals(1, chatRepoA.getReactionsForChatFlow("phone b").first().size)

            // Peer B tries an unauthorized delete of Peer A's own outgoing message -> must be ignored by A
            managerA.handleInboundMessage(
                dev.zophop.plugin.p2p.P2pInboundMessage(
                    messageId = "forged_del_event",
                    peerId = bOnA.peerId,
                    peerName = "Phone B",
                    peerIp = "127.0.0.1",
                    vpnInterface = "",
                    topic = ChatRichLimits.DELETE_TOPIC,
                    body =
                        ChatRichContentCodec.encodeDeleteWireBody(
                            targetMessageId = "msg_del_1",
                            deletedAt = System.currentTimeMillis(),
                        ),
                    timestamp = System.currentTimeMillis(),
                    keyVersion = 1,
                    credentialId = bOnA.credentialId,
                ),
            )
            assertFalse(chatRepoA.getMessageById("msg_del_1")!!.isDeleted)

            // Now Peer A (sender) deletes for everyone -> syncs to B, clears body/media/reactions on both sides
            assertTrue(managerA.deleteMessageForEveryone("msg_del_1"))
            val deadline = System.currentTimeMillis() + 3_000L
            while (System.currentTimeMillis() < deadline) {
                val onB = chatRepoB.getMessageById("msg_del_1")
                val onA = chatRepoA.getMessageById("msg_del_1")
                if (onB?.isDeleted == true && onA?.pendingDeleteSync == false) break
                delay(50L)
            }

            val finalOnA = chatRepoA.getMessageById("msg_del_1")!!
            val finalOnB = chatRepoB.getMessageById("msg_del_1")!!
            assertTrue(finalOnA.isDeleted)
            assertFalse(finalOnA.pendingDeleteSync)
            assertEquals("", finalOnA.body)
            assertEquals("", finalOnA.payloadJson)
            assertTrue(chatRepoA.getReactionsForChatFlow("phone b").first().isEmpty())

            assertTrue(finalOnB.isDeleted)
            assertTrue(finalOnB.isRead)
            assertEquals("", finalOnB.body)
            assertEquals("", finalOnB.payloadJson)
            assertNull(ChatMediaStore.readDecryptedMedia(application, "del_media_1"))
            assertTrue(chatRepoB.getReactionsForChatFlow("phone a").first().isEmpty())
            assertTrue(chatRepoB.searchMessages("Delete me").first().isEmpty())

            // Also verify pull-mode sync when peer B pulls a queued delete from A
            val pullMsg =
                ChatMessageEntity(
                    id = "msg_pull_del_1",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "You",
                    body = "Will delete via pull",
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.DELIVERED,
                    isRead = true,
                    timestamp = System.currentTimeMillis(),
                    targetPeerId = bOnA.peerId,
                )
            chatRepoA.saveMessage(pullMsg)
            chatRepoB.saveMessage(
                pullMsg.copy(
                    chatId = "phone a",
                    chatTitle = "Phone A",
                    sender = "Phone A",
                    direction = ChatDirection.INCOMING,
                    targetPeerId = aOnB.peerId,
                ),
            )
            // Mark deleted on A directly with pendingDeleteSync = true (simulating offline queue)
            chatRepoA.markMessageDeleted(
                messageId = "msg_pull_del_1",
                deletedAt = System.currentTimeMillis(),
                deletedBy = ChatRichLimits.LOCAL_SELF_REACTOR_ID,
                pendingDeleteSync = true,
            )
            val pullPing = managerB.pingPeer(aOnB, pullPending = true)
            assertTrue("Pull ping failed: ${pullPing.exceptionOrNull()}", pullPing.isSuccess)
            assertTrue(chatRepoB.getMessageById("msg_pull_del_1")!!.isDeleted)
            assertFalse(chatRepoA.getMessageById("msg_pull_del_1")!!.pendingDeleteSync)
        }

    @Test
    fun chatMediaStore_deleteMediaAndCleanupStaleShareCache_purgePlaintextExports() {
        val mediaId = "share_leak_check_1"
        val staleId = "share_stale_check_1"
        val freshId = "share_fresh_check_1"
        val bytes = "sensitive-pdf-or-photo-bytes".toByteArray()

        assertTrue(ChatMediaStore.saveEncryptedMedia(application, mediaId, bytes))
        val exported = ChatMediaStore.exportDecryptedToShareCache(application, mediaId, "secret.pdf")
        assertNotNull(exported)
        assertTrue(exported!!.exists())

        ChatMediaStore.deleteMedia(application, mediaId)
        assertNull(ChatMediaStore.readDecryptedMedia(application, mediaId))
        assertFalse(exported.exists())
        assertFalse(exported.parentFile!!.exists())

        assertTrue(ChatMediaStore.saveEncryptedMedia(application, staleId, bytes))
        assertTrue(ChatMediaStore.saveEncryptedMedia(application, freshId, bytes))
        val staleFile = ChatMediaStore.exportDecryptedToShareCache(application, staleId, "old.pdf")!!
        val freshFile = ChatMediaStore.exportDecryptedToShareCache(application, freshId, "new.pdf")!!
        val now = System.currentTimeMillis()
        assertTrue(staleFile.setLastModified(now - 20L * 60L * 1000L))
        assertTrue(freshFile.setLastModified(now - 60L * 1000L))

        ChatMediaStore.cleanupStaleShareCache(application, maxAgeMs = 10L * 60L * 1000L, nowMs = now)
        assertFalse("Expired share file should be purged", staleFile.exists())
        assertTrue("Fresh share file should be preserved", freshFile.exists())

        ChatMediaStore.clearAllMedia(application)
    }

    @Test
    fun p2pCallSignal_routesEncryptedOverTopicWithoutStoringChatMessage() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val chatRepoB = RoomChatRepository(dbB.chatDao())
            val (pairA, pairB) = setupPairedManagers(chatRepoA, chatRepoB)
            val (managerA, bOnA) = pairA
            val (managerB, aOnB) = pairB

            val receivedSignal = CompletableDeferred<P2pInboundMessage>()
            managerB.setInboundCallSignalListener { inbound ->
                if (!receivedSignal.isCompleted) {
                    receivedSignal.complete(inbound)
                }
            }

            val signalPacket =
                P2pCallSignalPacket(
                    callId = "call-tls-test-1",
                    type = P2pCallSignalType.INVITE,
                    mediaType = P2pCallMediaType.AUDIO,
                    sdp = "v=0\r\no=- 12345 2 IN IP4 127.0.0.1\r\n",
                    sentAt = System.currentTimeMillis(),
                )
            val sendResult =
                managerA.sendCallSignalToPeer(
                    peerId = bOnA.peerId,
                    body = CallSignalCodec.encode(signalPacket),
                )
            assertTrue("Call signal send failed: ${sendResult.exceptionOrNull()}", sendResult.isSuccess)

            val inbound = withTimeout(5_000L) { receivedSignal.await() }
            assertEquals(P2pConstants.CALL_SIGNAL_TOPIC, inbound.topic)
            assertEquals(aOnB.peerId, inbound.peerId)
            val decoded = CallSignalCodec.decode(inbound.body)
            assertNotNull(decoded)
            assertEquals("call-tls-test-1", decoded?.callId)
            assertEquals(P2pCallSignalType.INVITE, decoded?.type)
            assertEquals(P2pCallMediaType.AUDIO, decoded?.mediaType)

            // Verify ephemeral signaling never pollutes either peer's chat history
            assertTrue(chatRepoA.getMessagesForChatFlow("phone b").first().isEmpty())
            assertTrue(chatRepoB.getMessagesForChatFlow("phone a").first().isEmpty())
        }

    @Test
    fun audioVoiceMessage_syncsOverTlsAndPersistsEncryptedMediaWithWaveformAndDuration() =
        runBlocking {
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val chatRepoB = RoomChatRepository(dbB.chatDao())
            val (pairA, _) = setupPairedManagers(chatRepoA, chatRepoB)
            val (managerA, bOnA) = pairA

            val audioBytes = ByteArray(24_576) { (it * 11 + 3).toByte() }
            val audioMediaId = "voice_tls_1"
            val waveform = listOf(14, 42, 78, 56, 31, 64, 89, 22)
            assertTrue(ChatMediaStore.saveEncryptedMedia(application, audioMediaId, audioBytes))

            val payload =
                ChatRichPayload(
                    mediaId = audioMediaId,
                    fileName = "voice_1.m4a",
                    mimeType = "audio/mp4",
                    sizeBytes = audioBytes.size.toLong(),
                    sha256 = ChatRichContentCodec.sha256Hex(audioBytes),
                    durationMs = 15_300L,
                    waveformSamples = waveform,
                )
            val audioMsg =
                ChatMessageEntity(
                    id = "msg_voice_1",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "You",
                    body = "",
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.QUEUED,
                    isRead = true,
                    timestamp = System.currentTimeMillis(),
                    targetPeerId = bOnA.peerId,
                    messageType = ChatMessageType.AUDIO,
                    payloadJson = ChatRichContentCodec.encodePayload(payload),
                )
            chatRepoA.saveMessage(audioMsg)
            managerA.syncPendingChatMessages(targetPeerId = bOnA.peerId, ignoreBackoff = true)

            val syncedOnA = chatRepoA.getMessageById("msg_voice_1")!!
            assertEquals(ChatDeliveryStatus.DELIVERED, syncedOnA.deliveryStatus)

            val receivedOnB = chatRepoB.getMessageById("msg_voice_1")!!
            assertEquals(ChatMessageType.AUDIO, receivedOnB.messageType)
            assertFalse(receivedOnB.payloadJson.contains("inlineDataBase64"))
            val parsedOnB = ChatRichContentCodec.parsePayload(receivedOnB.payloadJson)!!
            assertEquals(15_300L, parsedOnB.durationMs)
            assertEquals(waveform, parsedOnB.waveformSamples)
            assertEquals("audio/mp4", parsedOnB.mimeType)
            assertArrayEquals(audioBytes, ChatMediaStore.readDecryptedMedia(application, audioMediaId))
        }
}
