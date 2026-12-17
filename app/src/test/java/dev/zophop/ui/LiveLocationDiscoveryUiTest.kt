package dev.zophop.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.core.ui.ZopHopTheme
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatThreadSummary
import dev.zophop.data.LiveLocationMode
import dev.zophop.feature.chat.domain.ChatLiveLocationSession
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.ChatDetailScreen
import dev.zophop.ui.chats.ChatsScreen
import dev.zophop.ui.chats.ConnectedChatDevice
import dev.zophop.ui.chats.NewChatDevicesScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = TestApp::class)
class LiveLocationDiscoveryUiTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private fun sampleDevice(
        peerId: String = "peer-alice",
        name: String = "Alice",
    ): ConnectedChatDevice =
        ConnectedChatDevice(
            peer =
                P2pPeerConfig(
                    peerId = peerId,
                    deviceName = name,
                    username = "alice",
                ),
            chatId = "p2p:$peerId",
            displayName = name,
            isOnline = true,
            isMdnsNearby = false,
            lastSeenAt = 0L,
            endpointLabel = "LAN",
        )

    private fun sampleIncomingSession(
        peerId: String = "peer-alice",
        isOutgoing: Boolean = false,
    ): ChatLiveLocationSession =
        ChatLiveLocationSession(
            sessionId = "sess-1",
            chatId = "p2p:$peerId",
            peerId = peerId,
            isOutgoing = isOutgoing,
            mode = LiveLocationMode.TIMED,
            isActive = true,
            latitude = 37.7749,
            longitude = -122.4194,
            accuracyMeters = 12f,
            updatedAtMs = System.currentTimeMillis(),
            expiresAtMs = System.currentTimeMillis() + 30 * 60_000L,
        )

    @Test
    fun chatDetailScreen_showsIncomingLiveLocationBanner_andOpensMapViewer() {
        val device = sampleDevice()
        val session = sampleIncomingSession(isOutgoing = false)

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = device.chatId,
                    chatTitle = device.displayName,
                    messages =
                        listOf(
                            ChatMessageEntity(
                                id = "m1",
                                chatId = device.chatId,
                                chatTitle = device.displayName,
                                sender = device.displayName,
                                body = "Hey!",
                                direction = ChatDirection.INCOMING,
                                timestamp = System.currentTimeMillis(),
                                isRead = true,
                            ),
                        ),
                    connectedDevice = device,
                    liveLocationSessions = mapOf(session.sessionId to session),
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                    onBack = {},
                )
            }
        }

        composeTestRule.onNodeWithTag("chat_detail_live_location_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("incoming_live_location_banner").assertDoesNotExist()

        composeTestRule.onNodeWithTag("chat_detail_live_location_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("full_screen_live_map_viewer").assertIsDisplayed()
    }

    @Test
    fun chatDetailScreen_doesNotShowIncomingBanner_forOutgoingSession() {
        val device = sampleDevice()
        val session = sampleIncomingSession(isOutgoing = true)

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = device.chatId,
                    chatTitle = device.displayName,
                    messages = emptyList(),
                    connectedDevice = device,
                    liveLocationSessions = mapOf(session.sessionId to session),
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                    onBack = {},
                )
            }
        }

        composeTestRule.onNodeWithTag("chat_detail_live_location_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("incoming_live_location_banner").assertDoesNotExist()
    }

    @Test
    fun chatsScreen_showsViewMapChipForIncomingLiveLocation_andOpensMapViewer() {
        val device = sampleDevice()
        val session = sampleIncomingSession(isOutgoing = false)
        val thread =
            ChatThreadSummary(
                chatId = device.chatId,
                chatTitle = device.displayName,
                lastSender = device.displayName,
                lastBody = "On my way",
                lastTopic = "chat",
                lastSourceType = "p2p",
                lastWorkflowName = "",
                lastTimestamp = System.currentTimeMillis(),
                messageCount = 1,
                unreadCount = 0,
                lastDirection = ChatDirection.INCOMING,
            )

        composeTestRule.setContent {
            ZopHopTheme {
                ChatsScreen(
                    threads = listOf(thread),
                    connectedDevices = listOf(device),
                    liveLocationSessions = mapOf(session.sessionId to session),
                    onOpenChat = {},
                    onDeleteChat = {},
                )
            }
        }

        composeTestRule.onNodeWithTag("thread_live_location_chip").assertIsDisplayed()

        composeTestRule.onNodeWithTag("thread_live_location_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("full_screen_live_map_viewer").assertIsDisplayed()
    }

    @Test
    fun chatsScreen_doesNotShowViewMapChip_forOutgoingSession() {
        val device = sampleDevice()
        val session = sampleIncomingSession(isOutgoing = true)
        val thread =
            ChatThreadSummary(
                chatId = device.chatId,
                chatTitle = device.displayName,
                lastSender = "You",
                lastBody = "Sharing my location",
                lastTopic = "chat",
                lastSourceType = "p2p",
                lastWorkflowName = "",
                lastTimestamp = System.currentTimeMillis(),
                messageCount = 1,
                unreadCount = 0,
                lastDirection = ChatDirection.OUTGOING,
            )

        composeTestRule.setContent {
            ZopHopTheme {
                ChatsScreen(
                    threads = listOf(thread),
                    connectedDevices = listOf(device),
                    liveLocationSessions = mapOf(session.sessionId to session),
                    onOpenChat = {},
                    onDeleteChat = {},
                )
            }
        }

        composeTestRule.onNodeWithTag("thread_live_location_chip").assertDoesNotExist()
    }

    @Test
    fun newChatDevicesScreen_showsViewMapChipForIncomingLiveLocation_andOpensMapViewer() {
        val device = sampleDevice()
        val session = sampleIncomingSession(isOutgoing = false)

        composeTestRule.setContent {
            ZopHopTheme {
                NewChatDevicesScreen(
                    devices = listOf(device),
                    isRefreshing = false,
                    onRefresh = {},
                    onSelectDevice = {},
                    liveLocationSessions = mapOf(session.sessionId to session),
                    onBack = {},
                )
            }
        }

        composeTestRule.onNodeWithTag("device_live_location_chip").assertIsDisplayed()
        composeTestRule.onNodeWithText("View map").assertIsDisplayed()

        composeTestRule.onNodeWithTag("device_live_location_chip").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("full_screen_live_map_viewer").assertIsDisplayed()
    }

    @Test
    fun myProfileSettingsCard_showsLocationBadge_whenSharingLiveLocation() {
        composeTestRule.setContent {
            ZopHopTheme {
                dev.zophop.ui.chats.MyProfileSettingsCard(
                    localIdentity = null,
                    isSharingLiveLocation = true,
                    onClick = {},
                )
            }
        }

        composeTestRule.onNodeWithTag("my_profile_card_location_badge", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun formatCompactLocationAge_andFreshnessTier_coverAllRanges() {
        val now = 1_000_000_000L
        assertEquals("5s", dev.zophop.feature.location.ui.formatCompactLocationAge(now - 5_000L, now))
        assertEquals(
            dev.zophop.feature.location.ui.LocationFreshnessTier.FRESH,
            dev.zophop.feature.location.ui.resolveLocationFreshnessTier(now - 5_000L, now),
        )

        assertEquals("6m", dev.zophop.feature.location.ui.formatCompactLocationAge(now - 6 * 60_000L, now))
        assertEquals(
            dev.zophop.feature.location.ui.LocationFreshnessTier.RECENT,
            dev.zophop.feature.location.ui.resolveLocationFreshnessTier(now - 6 * 60_000L, now),
        )

        assertEquals("2h", dev.zophop.feature.location.ui.formatCompactLocationAge(now - 2 * 3_600_000L, now))
        assertEquals(
            dev.zophop.feature.location.ui.LocationFreshnessTier.AGING,
            dev.zophop.feature.location.ui.resolveLocationFreshnessTier(now - 2 * 3_600_000L, now),
        )

        assertEquals("1d", dev.zophop.feature.location.ui.formatCompactLocationAge(now - 86_400_000L, now))
        assertEquals(
            dev.zophop.feature.location.ui.LocationFreshnessTier.STALE,
            dev.zophop.feature.location.ui.resolveLocationFreshnessTier(now - 86_400_000L, now),
        )

        assertEquals("∞", dev.zophop.feature.location.ui.formatCompactLocationAge(now - 10L * 86_400_000L, now))
        assertEquals("∞", dev.zophop.feature.location.ui.formatCompactLocationAge(0L, now))
    }
}
