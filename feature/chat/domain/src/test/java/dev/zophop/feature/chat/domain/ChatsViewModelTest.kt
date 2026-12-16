package dev.zophop.feature.chat.domain

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.data.AppSettings
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatThreadSummary
import dev.zophop.data.CredentialRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.PreparedMediaAttachment
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33])
class ChatsViewModelTest {
    private lateinit var application: Application
    private lateinit var chatRepo: FakeChatRepository
    private lateinit var credRepo: FakeCredentialRepository
    private lateinit var settingsRepo: FakeSettingsRepository
    private lateinit var bridge: FakeChatTransportBridge
    private lateinit var viewModel: ChatsViewModel

    @Before
    fun setUp() {
        application = ApplicationProvider.getApplicationContext()
        chatRepo = FakeChatRepository()
        credRepo = FakeCredentialRepository()
        settingsRepo = FakeSettingsRepository()
        bridge = FakeChatTransportBridge()
        viewModel = ChatsViewModel(application, chatRepo, credRepo, settingsRepo, bridge)
    }

    @After
    fun tearDown() =
        runBlocking {
            viewModel.cancelViewModelScopeForTest()
            ChatsViewModel.cancelPendingMutationsForTest()
        }

    @Test
    fun connectedChatDevices_combinesCredentialsMdnsAndUnreadThreads() =
        runBlocking {
            credRepo.credentialsFlow.value =
                listOf(
                    Credential(
                        id = "c1",
                        name = "Work Phone",
                        type = CredentialType.P2P_PEER,
                        dataMap =
                            mapOf(
                                "peerId" to "peer-1",
                                "deviceName" to "Pixel 9",
                                "primaryEndpoint" to "https://100.64.0.10:8443",
                            ),
                    ),
                )
            chatRepo.threadsFlow.value =
                listOf(
                    ChatThreadSummary(
                        chatId = "work phone",
                        chatTitle = "Work Phone",
                        lastSender = "Work Phone",
                        lastBody = "Hey",
                        lastTopic = "chat",
                        lastSourceType = "P2P",
                        lastWorkflowName = "",
                        lastTimestamp = 1000L,
                        messageCount = 3,
                        unreadCount = 3,
                    ),
                )
            bridge.discoveredMdnsPeersFlow.value =
                listOf(
                    DiscoveredMdnsPeer(
                        serviceName = "zophop-peer-1",
                        peerId = "peer-1",
                        deviceName = "Pixel 9",
                        host = "192.168.1.50",
                        port = 8443,
                        pinSha256 = "abc123",
                        vpnEndpoint = "https://100.64.0.10:8443",
                        lanEndpoint = "https://192.168.1.50:8443",
                    ),
                )

            val deferred =
                async {
                    withTimeout(5.seconds) {
                        viewModel.connectedChatDevices.first { list ->
                            list.isNotEmpty() && list.first().unreadCount == 3 && list.first().isOnline
                        }
                    }
                }
            while (!deferred.isCompleted) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                delay(10)
            }
            val devices = deferred.await()
            assertEquals(1, devices.size)
            assertEquals("Work Phone", devices.single().displayName)
            assertEquals(3, devices.single().unreadCount)
            assertTrue(devices.single().isOnline)
            assertEquals("Nearby", devices.single().endpointLabel)
        }

    @Test
    fun actionsDelegateToChatTransportBridge() =
        runBlocking {
            val peer = P2pPeerConfig(peerId = "peer-42", name = "Pixel 8")
            viewModel.sendDirectChatMessageToPeer(peer, "pixel 8", "Pixel 8", "Hello modular chat")
            viewModel.markChatAsRead("pixel 8")
            viewModel.deleteChatMessageForEveryone("msg_1")
            viewModel.retryChatMessage("msg_2")
            viewModel.retryQueuedChatMessages("pixel 8")
            viewModel.cancelQueuedChatMessage("msg_3")
            viewModel.pauseChatTransfer("msg_4")
            viewModel.updatePeerDeliveryPolicy("peer-42", true, false, listOf("prec_1"), 7)
            ChatsViewModel.awaitPendingMutationsForTest()

            assertEquals(listOf("Hello modular chat"), bridge.sentBodies)
            assertEquals(listOf("pixel 8"), bridge.readReceiptChats)
            assertEquals(listOf("msg_1"), bridge.deletedForEveryoneIds)
            assertEquals(listOf("msg_2"), bridge.retriedMessageIds)
            assertEquals(listOf<String?>("pixel 8"), bridge.retriedQueueChats)
            assertEquals(listOf("msg_3"), bridge.cancelledMessageIds)
            assertEquals(listOf("msg_4"), bridge.pausedMessageIds)
            assertEquals("peer-42", bridge.lastPolicyPeerId)
        }

    @Test
    fun reconcilePeerChatThreads_renamesStalePeerChatThread() =
        runBlocking {
            chatRepo.distinctPeerChatIds["peer-1"] = listOf("pixel 9")
            val peer = P2pPeerConfig(peerId = "peer-1", name = "Work Phone", deviceName = "Pixel 9")

            reconcilePeerChatThreads(chatRepo, listOf(peer))

            assertEquals(1, chatRepo.renameCalls.size)
            assertEquals("work phone", chatRepo.renameCalls.single().first)
            assertEquals("Work Phone", chatRepo.renameCalls.single().second)
        }

    @Test
    fun forwardMessages_generatesUniqueTransferIdsAndResetsProgressPerPeer() =
        runBlocking {
            credRepo.credentialsFlow.value =
                listOf(
                    Credential(
                        id = "c1",
                        name = "Alice",
                        type = CredentialType.P2P_PEER,
                        dataMap = mapOf("peerId" to "peer-alice"),
                    ),
                    Credential(
                        id = "c2",
                        name = "Bob",
                        type = CredentialType.P2P_PEER,
                        dataMap = mapOf("peerId" to "peer-bob"),
                    ),
                )
            val originalPayload =
                ChatRichPayload(
                    mediaId = "media-1",
                    fileName = "big.zip",
                    sizeBytes = 10_000_000L,
                    transferId = "old-transfer-id",
                    transferMode = "P2P_WEBRTC",
                    transferStatus = "COMPLETED",
                    bytesTransferred = 10_000_000L,
                    completedChunks = 40,
                    totalChunks = 40,
                )
            chatRepo.storedMessages["src_1"] =
                ChatMessageEntity(
                    id = "src_1",
                    chatId = "alice",
                    chatTitle = "Alice",
                    sender = "Alice",
                    body = "",
                    timestamp = 1_000L,
                    messageType = dev.zophop.data.ChatMessageType.FILE,
                    payloadJson = dev.zophop.data.ChatRichContentCodec.encodePayload(originalPayload),
                )

            viewModel.forwardMessages(listOf("src_1"), listOf("alice", "bob"))
            ChatsViewModel.awaitPendingMutationsForTest()

            assertEquals(2, bridge.sentRichPayloads.size)
            val alicePayload = bridge.sentRichPayloads[0]
            val bobPayload = bridge.sentRichPayloads[1]
            assertTrue(alicePayload.transferId.isNotBlank())
            assertTrue(bobPayload.transferId.isNotBlank())
            assertTrue(alicePayload.transferId != "old-transfer-id")
            assertTrue(alicePayload.transferId != bobPayload.transferId)
            assertEquals(0L, alicePayload.bytesTransferred)
            assertEquals(0, alicePayload.completedChunks)
            assertEquals(0, alicePayload.totalChunks)
        }

    @Test
    fun forwardEligibleMessages_filtersOutIncompletePausedCancelledAndFailedFiles() =
        runBlocking {
            credRepo.credentialsFlow.value =
                listOf(
                    Credential(
                        id = "c1",
                        name = "Alice",
                        type = CredentialType.P2P_PEER,
                        dataMap = mapOf("peerId" to "peer-alice"),
                    ),
                )

            fun mediaMsg(
                id: String,
                status: String,
                deliveryStatus: String = dev.zophop.data.ChatDeliveryStatus.DELIVERED,
            ): ChatMessageEntity =
                ChatMessageEntity(
                    id = id,
                    chatId = "alice",
                    chatTitle = "Alice",
                    sender = "Alice",
                    body = "",
                    timestamp = 1_000L,
                    deliveryStatus = deliveryStatus,
                    messageType = dev.zophop.data.ChatMessageType.FILE,
                    payloadJson =
                        dev.zophop.data.ChatRichContentCodec.encodePayload(
                            ChatRichPayload(
                                mediaId = "media-$id",
                                fileName = "$id.zip",
                                sizeBytes = 5_000_000L,
                                transferStatus = status,
                                completedChunks = if (status == "COMPLETED") 5 else 2,
                                totalChunks = 5,
                            ),
                        ),
                )

            chatRepo.storedMessages["m_downloading"] = mediaMsg("m_downloading", "DOWNLOADING")
            chatRepo.storedMessages["m_paused"] = mediaMsg("m_paused", "PAUSED")
            chatRepo.storedMessages["m_cancelled"] = mediaMsg("m_cancelled", "CANCELLED")
            chatRepo.storedMessages["m_failed"] =
                mediaMsg("m_failed", "FAILED", dev.zophop.data.ChatDeliveryStatus.FAILED)
            chatRepo.storedMessages["m_text"] =
                ChatMessageEntity(
                    id = "m_text",
                    chatId = "alice",
                    chatTitle = "Alice",
                    sender = "Alice",
                    body = "Valid text",
                    timestamp = 2_000L,
                )

            // Only blocked files -> 0 forwarded
            val blockedOnlyCount =
                viewModel.forwardEligibleMessages(
                    messageIds = listOf("m_downloading", "m_paused", "m_cancelled", "m_failed"),
                    targetChatIds = listOf("alice"),
                )
            assertEquals(0, blockedOnlyCount)
            assertTrue(bridge.sentRichPayloads.isEmpty())

            // Mixed selection -> only valid text forwards
            val mixedCount =
                viewModel.forwardEligibleMessages(
                    messageIds = listOf("m_cancelled", "m_paused", "m_text"),
                    targetChatIds = listOf("alice"),
                )
            assertEquals(1, mixedCount)
            assertEquals(listOf("Valid text"), bridge.sentBodies)
            assertTrue(bridge.sentRichPayloads.isEmpty())
        }

    private class FakeChatTransportBridge : ChatTransportBridge {
        val discoveredMdnsPeersFlow = MutableStateFlow<List<DiscoveredMdnsPeer>>(emptyList())
        val peerReachabilityFlow = MutableStateFlow<Map<String, Boolean>>(emptyMap())
        val refreshingFlow = MutableStateFlow(false)
        val externalVersionFlow = MutableStateFlow(0L)
        val remoteTypingStateFlow = MutableStateFlow<Map<String, Boolean>>(emptyMap())

        override val discoveredMdnsPeers: StateFlow<List<DiscoveredMdnsPeer>> = discoveredMdnsPeersFlow
        override val peerReachability: StateFlow<Map<String, Boolean>> = peerReachabilityFlow
        override val isRefreshingConnectedDevices: StateFlow<Boolean> = refreshingFlow
        override val externalReplyTargetsVersion: StateFlow<Long> = externalVersionFlow
        override val remoteTypingState: StateFlow<Map<String, Boolean>> = remoteTypingStateFlow

        val sentBodies = mutableListOf<String>()
        val readReceiptChats = mutableListOf<String>()
        val deletedForEveryoneIds = mutableListOf<String>()
        val retriedMessageIds = mutableListOf<String>()
        val retriedQueueChats = mutableListOf<String?>()
        val cancelledMessageIds = mutableListOf<String>()
        val pausedMessageIds = mutableListOf<String>()
        val sentRichPayloads = mutableListOf<ChatRichPayload>()
        var lastPolicyPeerId: String? = null

        override suspend fun syncListenerState(forceRestart: Boolean) = Unit

        override suspend fun refreshConnectedDevicesStatus() = Unit

        override suspend fun sendReadReceiptsForChat(chatId: String) {
            readReceiptChats += chatId
        }

        override suspend fun deleteMessageForEveryone(messageId: String) {
            deletedForEveryoneIds += messageId
        }

        override suspend fun sendDirectChatMessageToPeer(
            peer: P2pPeerConfig,
            chatId: String,
            chatTitle: String,
            body: String,
            replyTo: ChatMessageEntity?,
        ) {
            sentBodies += body
        }

        override suspend fun sendRichChatMessageToPeer(
            peer: P2pPeerConfig,
            chatId: String,
            chatTitle: String,
            messageType: String,
            body: String,
            payload: ChatRichPayload,
            mediaBytes: ByteArray?,
            replyTo: ChatMessageEntity?,
        ) {
            sentRichPayloads += payload
        }

        override suspend fun sendPhotoAlbumToPeer(
            peer: P2pPeerConfig,
            chatId: String,
            chatTitle: String,
            attachments: List<PreparedMediaAttachment>,
            caption: String,
            replyTo: ChatMessageEntity?,
        ) = Unit

        override suspend fun toggleChatMessageReaction(
            message: ChatMessageEntity,
            emoji: String,
            targetPeerId: String,
        ) = Unit

        override suspend fun sendTypingSignal(
            peer: P2pPeerConfig,
            chatId: String,
            isTyping: Boolean,
        ) = Unit

        override suspend fun retryChatMessage(messageId: String) {
            retriedMessageIds += messageId
        }

        override suspend fun retryQueuedChatMessages(chatId: String?) {
            retriedQueueChats += chatId
        }

        override suspend fun cancelQueuedChatMessage(messageId: String) {
            cancelledMessageIds += messageId
        }

        override suspend fun pauseChatTransfer(messageId: String) {
            pausedMessageIds += messageId
        }

        override suspend fun updatePeerDeliveryPolicy(
            peerId: String,
            requireVpnOverride: Boolean?,
            requireHealthCheckOverride: Boolean?,
            preconditionIds: List<String>,
            maxAutoRetriesOverride: Int?,
        ) {
            lastPolicyPeerId = peerId
        }

        override fun hasExternalReplyTarget(
            chatId: String,
            chatTitle: String,
            messages: List<ChatMessageEntity>,
            explicitKey: String,
        ): Boolean = false

        override fun sendExternalNotificationReply(
            chatId: String,
            chatTitle: String,
            messages: List<ChatMessageEntity>,
            body: String,
            explicitKey: String,
        ): ChatMessageEntity? = null
    }

    private class FakeChatRepository : ChatRepository {
        val threadsFlow = MutableStateFlow<List<ChatThreadSummary>>(emptyList())
        val distinctPeerChatIds = mutableMapOf<String, List<String>>()
        val renameCalls = mutableListOf<Pair<String, String>>()
        val storedMessages = mutableMapOf<String, ChatMessageEntity>()

        override suspend fun saveMessage(message: ChatMessageEntity) = Unit

        override suspend fun getMessagesByIds(messageIds: List<String>): List<ChatMessageEntity> =
            messageIds.mapNotNull { storedMessages[it] }

        override fun getChatThreadsFlow(): Flow<List<ChatThreadSummary>> = threadsFlow

        override fun getMessagesForChatFlow(chatId: String): Flow<List<ChatMessageEntity>> =
            kotlinx.coroutines.flow.flowOf(emptyList())

        override suspend fun getUnreadMessagesForChat(
            chatId: String,
            limit: Int,
        ): List<ChatMessageEntity> = emptyList()

        override fun getUnreadCountFlow(): Flow<Int> = kotlinx.coroutines.flow.flowOf(0)

        override suspend fun markChatAsRead(chatId: String) = Unit

        override suspend fun markAllChatsAsRead() = Unit

        override suspend fun deleteMessage(messageId: String) = Unit

        override suspend fun deleteChatThread(chatId: String) = Unit

        override suspend fun clearAllChats() = Unit

        override suspend fun getDistinctChatIdsForPeer(peerId: String): List<String> =
            distinctPeerChatIds[peerId].orEmpty()

        override suspend fun renamePeerChatThread(
            peerId: String,
            oldChatIds: List<String>,
            newChatId: String,
            newChatTitle: String,
            activePeerIds: Collection<String>,
        ) {
            renameCalls += newChatId to newChatTitle
        }
    }

    private class FakeCredentialRepository : CredentialRepository {
        val credentialsFlow = MutableStateFlow<List<Credential>>(emptyList())

        override fun getAllCredentialsFlow(): Flow<List<Credential>> = credentialsFlow

        override suspend fun getCredentialById(id: String): Credential? =
            credentialsFlow.value.firstOrNull { it.id == id }

        override suspend fun saveCredential(credential: Credential) = Unit

        override suspend fun deleteCredential(id: String) = Unit
    }

    private class FakeSettingsRepository : SettingsRepository {
        private var current = AppSettings()

        override fun getSettings(): AppSettings = current

        override fun saveSettings(settings: AppSettings) {
            current = settings
        }

        override fun setEnabled(enabled: Boolean) {
            current = current.copy(isEnabled = enabled)
        }
    }
}
