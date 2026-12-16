package dev.zophop.p2p

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.data.AppDatabase
import dev.zophop.data.AppSettings
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatThreadSummary
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.data.RoomChatRepository
import dev.zophop.data.RoomCredentialRepository
import dev.zophop.data.RoomWorkflowRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.domain.engine.PreconditionEvaluator
import dev.zophop.domain.engine.WorkflowEngine
import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.p2p.P2pClient
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pCrypto
import dev.zophop.plugin.p2p.P2pIdentity
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pInboundMessage
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pProfileSyncPayload
import dev.zophop.plugin.p2p.P2pTlsServer
import dev.zophop.ui.TestApp
import dev.zophop.ui.chats.ChatMentionCandidate
import dev.zophop.ui.chats.ChatSortOption
import dev.zophop.ui.chats.ChatThreadFilter
import dev.zophop.ui.chats.ChatsScreen
import dev.zophop.ui.chats.ConnectedChatDevice
import dev.zophop.ui.chats.MyProfileSettingsCard
import dev.zophop.ui.chats.applyMentionSelection
import dev.zophop.ui.chats.buildChatMessageAnnotatedText
import dev.zophop.ui.chats.extractActiveMentionToken
import dev.zophop.ui.chats.filterMentionCandidates
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

private class ProfileSyncTestSettingsRepository : SettingsRepository {
    private var current =
        AppSettings(
            globalWorkflowsEnabled = true,
            p2pServerEnabled = true,
            p2pChatRequireVpn = false,
            p2pChatRequireHealthCheck = false,
        )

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
class P2pProfileSyncTest {
    @get:Rule
    val composeRule = createComposeRule()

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
        File(application.filesDir, "peer_profiles").deleteRecursively()
    }

    @After
    fun tearDown() {
        activeServers.forEach { it.stop() }
        activeServers.clear()
        dbA.close()
        dbB.close()
        File(application.filesDir, "peer_profiles").deleteRecursively()
    }

    private fun createTestJpegBytes(color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        bmp.recycle()
        return out.toByteArray()
    }

    @Test
    fun syncLocalProfileToAllPeers_pushesAvatarCoverAndClearsOnRemoval() =
        runBlocking {
            val credRepoA = RoomCredentialRepository(dbA.credentialDao())
            val wfRepoA = RoomWorkflowRepository(dbA.workflowDao(), dbA.preconditionDao())
            val chatRepoA = RoomChatRepository(dbA.chatDao())
            val credRepoB = RoomCredentialRepository(dbB.credentialDao())
            val wfRepoB = RoomWorkflowRepository(dbB.workflowDao(), dbB.preconditionDao())
            val chatRepoB = RoomChatRepository(dbB.chatDao())

            val idA = P2pIdentityStore.ensureLocalIdentity(credRepoA, defaultDeviceName = "Phone A")
            val idB = P2pIdentityStore.ensureLocalIdentity(credRepoB, defaultDeviceName = "Phone B")
            val sharedSecret = P2pCrypto.generateSharedSecret()

            val managerA =
                P2pServiceManager(
                    context = application,
                    settingsRepository = ProfileSyncTestSettingsRepository(),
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
                    settingsRepository = ProfileSyncTestSettingsRepository(),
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
                ).also { activeServers.add(it) }
            val portB = serverB.start(idB, requestedPort = 0)
            P2pIdentityStore.updateIdentitySettings(credRepoB, listenPort = portB)

            P2pIdentityStore.upsertPeer(
                credRepoA,
                P2pPeerConfig(
                    name = "Phone B",
                    peerId = idB.peerId,
                    deviceName = "Phone B",
                    primaryEndpoint = "https://127.0.0.1:$portB",
                    pinSha256 = idB.pinSha256,
                    sharedSecret = sharedSecret,
                ),
            )
            P2pIdentityStore.upsertPeer(
                credRepoB,
                P2pPeerConfig(
                    name = "Phone A",
                    peerId = idA.peerId,
                    deviceName = "Phone A",
                    primaryEndpoint = "https://127.0.0.1:19999",
                    pinSha256 = idA.pinSha256,
                    sharedSecret = sharedSecret,
                ),
            )

            val avatarPath =
                PeerProfileImageStore.savePeerImageBytes(
                    context = application,
                    peerId = PeerProfileImageStore.SELF_PROFILE_ID,
                    imageBytes = createTestJpegBytes(Color.BLUE),
                    isCover = false,
                )
            val coverPath =
                PeerProfileImageStore.savePeerImageBytes(
                    context = application,
                    peerId = PeerProfileImageStore.SELF_PROFILE_ID,
                    imageBytes = createTestJpegBytes(Color.GREEN),
                    isCover = true,
                )
            val updatedSelf =
                P2pIdentityStore.updateLocalProfile(
                    credentialRepository = credRepoA,
                    deviceName = "Alice Pixel",
                    username = "alice_pixel",
                    avatarUri = avatarPath,
                    coverUri = coverPath,
                    profileUpdatedAt = 5_000L,
                )

            managerA.syncLocalProfileToAllPeers()

            var peerAOnB: P2pPeerConfig? = null
            repeat(20) {
                peerAOnB = P2pIdentityStore.findPeerByPeerId(credRepoB, idA.peerId)
                if (peerAOnB?.avatarUri?.isNotBlank() == true && peerAOnB?.coverUri?.isNotBlank() == true) {
                    return@repeat
                }
                delay(50)
            }

            assertNotNull(peerAOnB)
            assertTrue(peerAOnB!!.avatarUri.isNotBlank())
            assertTrue(peerAOnB!!.coverUri.isNotBlank())
            assertTrue(File(peerAOnB!!.avatarUri).exists())
            assertTrue(File(peerAOnB!!.coverUri).exists())
            assertEquals("Alice Pixel", peerAOnB!!.deviceName)
            assertEquals("alice_pixel", peerAOnB!!.username)
            assertEquals(5_000L, peerAOnB!!.remoteProfileUpdatedAt)

            val peerBOnA = P2pIdentityStore.findPeerByPeerId(credRepoA, idB.peerId)
            assertEquals(updatedSelf.profileUpdatedAt, peerBOnA?.syncedLocalProfileUpdatedAt)

            // Reject stale inbound profile update
            managerB.handleInboundMessage(
                P2pInboundMessage(
                    messageId = "stale-profile",
                    peerId = idA.peerId,
                    peerName = "Old Name",
                    peerIp = "127.0.0.1",
                    vpnInterface = "",
                    topic = P2pConstants.PROFILE_SYNC_TOPIC,
                    body =
                        AppJson.encodeToString(
                            P2pProfileSyncPayload(
                                profileUpdatedAt = 1_000L,
                                deviceName = "Stale Name",
                                avatarBase64 = "",
                                coverBase64 = "",
                            ),
                        ),
                    timestamp = 1_000L,
                    keyVersion = 1,
                    credentialId = "cred-a",
                ),
            )
            val afterStale = P2pIdentityStore.findPeerByPeerId(credRepoB, idA.peerId)
            assertEquals("Alice Pixel", afterStale?.deviceName)
            assertTrue(afterStale?.avatarUri?.isNotBlank() == true)

            // Removal sync clears peer images on B
            P2pIdentityStore.updateLocalProfile(
                credentialRepository = credRepoA,
                avatarUri = "",
                coverUri = "",
                profileUpdatedAt = 9_000L,
            )
            managerA.syncLocalProfileToAllPeers()

            repeat(20) {
                val refreshed = P2pIdentityStore.findPeerByPeerId(credRepoB, idA.peerId)
                if (refreshed?.remoteProfileUpdatedAt == 9_000L) {
                    return@repeat
                }
                delay(50)
            }

            val afterRemoval = P2pIdentityStore.findPeerByPeerId(credRepoB, idA.peerId)
            assertEquals("", afterRemoval?.avatarUri)
            assertEquals("", afterRemoval?.coverUri)
            assertEquals(9_000L, afterRemoval?.remoteProfileUpdatedAt)
            assertFalse(File(peerAOnB!!.avatarUri).exists())
            assertFalse(File(peerAOnB!!.coverUri).exists())
        }

    @Test
    fun peerProfileSheet_doesNotShowPhotoEditControls() {
        val device =
            ConnectedChatDevice(
                peer =
                    P2pPeerConfig(
                        credentialId = "cred-1",
                        name = "Bob",
                        peerId = "peer-bob",
                        deviceName = "Bob Phone",
                    ),
                chatId = "p2p:peer-bob",
                displayName = "Bob",
                isMdnsNearby = true,
                isOnline = true,
                endpointLabel = "LAN",
                lastSeenAt = 1_000L,
            )
        val thread =
            ChatThreadSummary(
                chatId = "p2p:peer-bob",
                chatTitle = "Bob",
                lastSender = "Bob",
                lastBody = "Hey there",
                lastTopic = P2pConstants.DIRECT_CHAT_TOPIC,
                lastSourceType = "P2P",
                lastWorkflowName = "",
                lastTimestamp = 1_000L,
                messageCount = 1,
                unreadCount = 0,
                lastDirection = ChatDirection.INCOMING,
            )

        composeRule.setContent {
            ChatsScreen(
                threads = listOf(thread),
                isLoading = false,
                connectedDevices = listOf(device),
                searchQuery = "",
                matchingMessages = emptyList(),
                threadFilter = ChatThreadFilter.ALL,
                onThreadFilterChange = {},
                sortOption = ChatSortOption.RECENT_DESC,
                onSortOptionChange = {},
                onResetFilters = {},
                hasNotificationPermission = true,
                onRequestNotificationPermission = {},
                onOpenChat = {},
                onOpenSearchedMessage = {},
                onDeleteChat = {},
            )
        }

        // Open peer profile by tapping the avatar badge
        composeRule.onNodeWithText("BO").performClick()
        composeRule.onNodeWithTag("full_screen_peer_profile").assertIsDisplayed()
        composeRule.onAllNodesWithText("Profile Photo").assertCountEquals(0)
        composeRule.onAllNodesWithText("Cover Photo").assertCountEquals(0)
        composeRule.onAllNodesWithText("Remove Custom Photos").assertCountEquals(0)
        composeRule.onAllNodesWithContentDescription("Change Cover").assertCountEquals(0)
        composeRule.onAllNodesWithContentDescription("Edit Profile Picture").assertCountEquals(0)
    }

    @Test
    fun myProfileSettingsCard_displaysLocalIdentityName() {
        val identity =
            P2pIdentity(
                peerId = "local-peer-1",
                deviceName = "My Pixel",
                listenPort = 8443,
                networkMode = P2pConstants.MODE_VPN_AND_LAN,
                certPem = "",
                privateKey = "",
                pinSha256 = "abc",
            )
        var clicked = false
        composeRule.setContent {
            MyProfileSettingsCard(
                localIdentity = identity,
                onClick = { clicked = true },
            )
        }

        composeRule.onNodeWithTag("chat_settings_my_profile_card").assertIsDisplayed()
        composeRule.onNodeWithText("My Profile (My Pixel)").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_settings_my_profile_card").performClick()
        assertTrue(clicked)
    }

    @Test
    fun usernameMigration_generatesUniqueUsernamesForLegacyIdentityAndPeers() =
        runBlocking {
            assertTrue(P2pIdentityStore.isValidUsername("@Alice_9a3f"))
            assertEquals("alice_9a3f", P2pIdentityStore.normalizeUsername("  @Alice_9a3f "))
            assertFalse(P2pIdentityStore.isValidUsername("123bad"))
            assertFalse(P2pIdentityStore.isValidUsername("ab"))

            val application = ApplicationProvider.getApplicationContext<Application>()
            val db =
                Room
                    .inMemoryDatabaseBuilder(application, AppDatabase::class.java)
                    .allowMainThreadQueries()
                    .build()
            try {
                val credRepo = RoomCredentialRepository(db.credentialDao())
                val legacyIdentity = P2pIdentityStore.ensureLocalIdentity(credRepo, defaultDeviceName = "My Pixel")
                assertTrue(P2pIdentityStore.isValidUsername(legacyIdentity.username))

                P2pIdentityStore.upsertPeer(
                    credRepo,
                    P2pPeerConfig(
                        peerId = "peer-alice-1",
                        deviceName = "Alice",
                        pinSha256 = "pin-1",
                        sharedSecret = "sec-1",
                    ),
                )
                P2pIdentityStore.upsertPeer(
                    credRepo,
                    P2pPeerConfig(
                        peerId = "peer-alice-2",
                        deviceName = "Alice",
                        pinSha256 = "pin-2",
                        sharedSecret = "sec-2",
                    ),
                )

                P2pIdentityStore.migrateExistingUsernames(credRepo)

                val peers = P2pIdentityStore.getAllPeers(credRepo)
                assertEquals(2, peers.size)
                assertTrue(peers.all { P2pIdentityStore.isValidUsername(it.username) })
                assertEquals(2, peers.map { it.username }.toSet().size)
            } finally {
                db.close()
            }
        }

    @Test
    fun mentions_extractFilterApplyAndHighlight() {
        val alice =
            ChatMentionCandidate(
                peerId = "peer-alice",
                displayName = "Alice",
                username = "alice_9a3f",
                isSelf = false,
            )
        val self =
            ChatMentionCandidate(
                peerId = PeerProfileImageStore.SELF_PROFILE_ID,
                displayName = "My Pixel",
                username = "my_pixel_1234",
                isSelf = true,
            )

        val token = extractActiveMentionToken("Hey @Ali", cursorIndex = 8)
        assertNotNull(token)
        assertEquals("Ali", token!!.query)
        assertEquals(4, token.start)
        assertEquals(8, token.end)

        val matches = filterMentionCandidates(listOf(self, alice), token.query)
        assertEquals(listOf(alice), matches)

        val draft = TextFieldState("Hey @Ali")
        applyMentionSelection(draft, token, matches.first().username)
        assertEquals("Hey @alice_9a3f ", draft.text.toString())

        val clicked = mutableListOf<String>()
        val annotated =
            buildChatMessageAnnotatedText(
                body = "Hi @alice_9a3f and @unknown_user!",
                entities = emptyList(),
                highlightQuery = "",
                linkColor = androidx.compose.ui.graphics.Color.Blue,
                knownUsernames = setOf("alice_9a3f", "my_pixel_1234"),
                mentionDisplayNames = mapOf("alice_9a3f" to "Alice", "my_pixel_1234" to "My Pixel"),
                selfUsername = "my_pixel_1234",
                onMentionClick = { clicked += it },
                onEntityClick = {},
            )
        assertEquals("Hi @Alice and @unknown_user!", annotated.text)
        val linkAnnotations = annotated.getLinkAnnotations(0, annotated.length)
        assertEquals(1, linkAnnotations.size)
        val link = linkAnnotations.first().item as androidx.compose.ui.text.LinkAnnotation.Clickable
        assertEquals("mention:alice_9a3f", link.tag)
    }
}
