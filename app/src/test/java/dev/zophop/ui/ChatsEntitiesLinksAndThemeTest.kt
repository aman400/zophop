package dev.zophop.ui

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.provider.CalendarContract
import android.provider.ContactsContract
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.core.ui.AppThemeMode
import dev.zophop.core.ui.AppThemePalette
import dev.zophop.core.ui.LocalAppIsDark
import dev.zophop.core.ui.ZopHopTheme
import dev.zophop.data.AppDatabase
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatThreadSummary
import dev.zophop.data.getInstance
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.ChatDetailScreen
import dev.zophop.ui.chats.ChatEntityType
import dev.zophop.ui.chats.ChatLinkPreview
import dev.zophop.ui.chats.ChatsScreen
import dev.zophop.ui.chats.ConnectedChatDevice
import dev.zophop.ui.chats.chatDetailResolvedColorsForTest
import dev.zophop.ui.chats.detectChatEntities
import dev.zophop.ui.chats.getCachedChatEntities
import dev.zophop.ui.chats.isPublicPreviewableUrl
import dev.zophop.ui.chats.parseLinkPreviewHtml
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = TestApp::class)
class ChatsEntitiesLinksAndThemeTest : BaseChatsUiIntegrationTest() {
    @Test
    fun mainViewModel_reconcilePeerChatThreads_mergesSplitDirectAndWorkflowThreadsIntoSingleChat() =
        runBlocking {
            val db = AppDatabase.getInstance(application)
            db.chatDao().clearAllChats()
            val credId = "cred_p2p_merge_test"
            db.credentialDao().deleteCredentialById(credId)

            val viewModel = MainViewModel(application)
            viewModel.saveCredential(
                Credential(
                    id = credId,
                    name = "Work Phone",
                    type = CredentialType.P2P_PEER,
                    dataMap =
                        mapOf(
                            "peerId" to "peer-merge-1",
                            "deviceName" to "Pixel 9 Pro",
                            "primaryEndpoint" to "https://100.64.0.15:8443",
                        ),
                ),
            )
            MainViewModel.awaitPendingMutationsForTest()

            db.chatDao().insertMessage(
                ChatMessageEntity(
                    id = "merge_direct_1",
                    chatId = "work phone",
                    chatTitle = "Work Phone",
                    sender = "Work Phone",
                    body = "Direct ping",
                    topic = "chat",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 1000L,
                    targetPeerId = "peer-merge-1",
                ),
            )
            db.chatDao().insertMessage(
                ChatMessageEntity(
                    id = "merge_wf_1",
                    chatId = "pixel 9 pro",
                    chatTitle = "Pixel 9 Pro",
                    sender = "Pixel 9 Pro",
                    body = "Workflow alert",
                    topic = "alerts",
                    workflowId = "wf_p2p",
                    workflowName = "P2P Alert",
                    executionId = "exec_wf_1",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = false,
                    timestamp = 2000L,
                    targetPeerId = "peer-merge-1",
                ),
            )

            val threads =
                withTimeout(5.seconds) {
                    db.chatDao().getChatThreadsFlow().first { list ->
                        list.size == 1 && list.single().chatId == "p2p:peer-merge-1" && list.single().messageCount == 2
                    }
                }
            assertEquals("Pixel 9 Pro", threads.single().chatTitle)

            val mergedMessages = db.chatDao().getMessagesForChatFlow("p2p:peer-merge-1").first()
            assertEquals(listOf("merge_direct_1", "merge_wf_1"), mergedMessages.map { it.id })
            assertEquals("", mergedMessages[0].executionId)
            assertEquals("exec_wf_1", mergedMessages[1].executionId)

            viewModel.cancelViewModelScopeForTest()
            db.chatDao().clearAllChats()
            db.credentialDao().deleteCredentialById(credId)
        }

    @Test
    fun detectChatEntities_extractsUrlsPhonesAndEmailsWithoutFalsePositivesOnOtpsOrDates() {
        val text =
            "Check https://zophop.dev/docs?a=1 or call +1 555-234-5678, " +
                "email help@zophop.dev. OTP 482910 on 2026-12-06 at 14:30:00."
        val entities = detectChatEntities(text)

        assertTrue(entities.any { it.type == ChatEntityType.URL && it.uri == "https://zophop.dev/docs?a=1" })
        assertTrue(entities.any { it.type == ChatEntityType.PHONE && it.uri == "tel:+15552345678" })
        assertTrue(entities.any { it.type == ChatEntityType.EMAIL && it.uri == "mailto:help@zophop.dev" })
        assertTrue(entities.none { it.displayText.contains("482910") })
        assertTrue(entities.none { it.displayText.contains("2026-12-06") })
        assertTrue(entities.none { it.displayText.contains("14:30") })
    }

    @Test
    fun chatDetailScreen_clickingUrlPhoneAndEmailTriggersExpectedActions() {
        val messages =
            listOf(
                ChatMessageEntity(
                    id = "entity_url",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "Pixel 8",
                    body = "https://zophop.dev/status",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 1000L,
                ),
                ChatMessageEntity(
                    id = "entity_phone",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "Pixel 8",
                    body = "+1 555-234-5678",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 2000L,
                ),
                ChatMessageEntity(
                    id = "entity_email",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "Pixel 8",
                    body = "help@zophop.dev",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 3000L,
                ),
            )

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "pixel 8",
                chatTitle = "Pixel 8",
                messages = messages,
                onBack = {},
                onMarkAsRead = {},
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }

        val shadowApp = Shadows.shadowOf(application)
        val clipboard = application.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        composeTestRule.waitUntil(5_000L) {
            getCachedChatEntities("https://zophop.dev/status") != null &&
                getCachedChatEntities("+1 555-234-5678") != null &&
                getCachedChatEntities("help@zophop.dev") != null
        }
        composeTestRule.waitForIdle()

        // Clicking URL opens external browser/viewer
        composeTestRule.onNodeWithText("https://zophop.dev/status", useUnmergedTree = true).performTouchInput { click() }
        composeTestRule.waitForIdle()
        val urlIntent = shadowApp.nextStartedActivity
        assertNotNull(urlIntent)
        assertEquals(Intent.ACTION_VIEW, urlIntent.action)
        assertEquals("https://zophop.dev/status", urlIntent.dataString)

        // Clicking phone number opens Phone number actions dialog
        composeTestRule.onNodeWithText("+1 555-234-5678", useUnmergedTree = true).performTouchInput { click() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Phone number").assertIsDisplayed()
        composeTestRule.onNodeWithText("Call").assertIsDisplayed()
        composeTestRule.onNodeWithText("Send SMS").assertIsDisplayed()
        composeTestRule.onNodeWithText("Copy phone number").performClick()
        composeTestRule.waitForIdle()
        assertEquals("+1 555-234-5678", clipboard.primaryClip?.getItemAt(0)?.text?.toString())

        // Clicking Call on phone dialog launches ACTION_DIAL
        composeTestRule.onNodeWithText("+1 555-234-5678", useUnmergedTree = true).performTouchInput { click() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Call").performClick()
        composeTestRule.waitForIdle()
        val dialIntent = shadowApp.nextStartedActivity
        assertNotNull(dialIntent)
        assertEquals(Intent.ACTION_DIAL, dialIntent.action)
        assertEquals("tel:+15552345678", dialIntent.dataString)

        // Clicking email opens Email actions dialog
        composeTestRule.onNodeWithText("help@zophop.dev", useUnmergedTree = true).performTouchInput { click() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Email address").assertIsDisplayed()
        composeTestRule.onNodeWithText("Send email").assertIsDisplayed()
        composeTestRule.onNodeWithText("Copy email address").performClick()
        composeTestRule.waitForIdle()
        assertEquals("help@zophop.dev", clipboard.primaryClip?.getItemAt(0)?.text?.toString())
    }

    @Test
    fun chatDetailScreen_supportsShareMessageInfoAndInChatSearch() {
        val baseTime = 1_000_000L
        val messages =
            (0 until 15).map { idx ->
                ChatMessageEntity(
                    id = "msg_$idx",
                    chatId = "ops",
                    chatTitle = "Ops",
                    sender = "Ops",
                    body =
                        when (idx) {
                            2 -> "Canary deploy at https://status.zophop.dev call +1 555-010-9999"
                            13 -> "Canary rollback finished"
                            else -> "Heartbeat line #$idx"
                        },
                    sourceType = "WORKFLOW",
                    workflowName = "Deploy Bot",
                    executionId = "EX_$idx",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = baseTime + idx * 1000L,
                )
            }

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "ops",
                chatTitle = "Ops",
                messages = messages,
                onBack = {},
                onMarkAsRead = {},
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }

        val shadowApp = Shadows.shadowOf(application)

        // In-chat search finds both matches and jumps to earlier match
        composeTestRule.onNodeWithContentDescription("Chat options").performClick()
        composeTestRule.onNodeWithText("Search in chat").performClick()
        composeTestRule.onNodeWithText("Search in chat").performTextInput("Canary")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1/2").assertIsDisplayed()
        composeTestRule
            .onNode(hasScrollAction())
            .performScrollToNode(hasText("Canary deploy at https://status.zophop.dev call +1 555-010-9999"))
        composeTestRule
            .onNodeWithText("Canary deploy at https://status.zophop.dev call +1 555-010-9999")
            .assertIsDisplayed()

        // Navigate to next match
        composeTestRule.onNodeWithContentDescription("Next match").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("2/2").assertIsDisplayed()
        composeTestRule
            .onNode(hasScrollAction())
            .performScrollToNode(hasText("Canary rollback finished"))
        composeTestRule.onNodeWithText("Canary rollback finished").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Close chat search").performClick()
        composeTestRule.waitForIdle()

        // Long-press message -> Share action triggers chooser
        composeTestRule
            .onNode(hasScrollAction())
            .performScrollToNode(hasText("Canary rollback finished"))
        composeTestRule.onNodeWithText("Canary rollback finished").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("More message actions").performClick()
        composeTestRule.onNodeWithText("Share via external app").performClick()
        composeTestRule.waitForIdle()
        val shareChooser = shadowApp.nextStartedActivity
        assertNotNull(shareChooser)
        assertEquals(Intent.ACTION_CHOOSER, shareChooser.action)

        // Long-press message with URL + phone -> Message info shows detected links & numbers
        composeTestRule.onNodeWithContentDescription("Chat options").performClick()
        composeTestRule.onNodeWithText("Search in chat").performClick()
        composeTestRule.onNodeWithText("Search in chat").performTextInput("status.zophop.dev")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Close chat search").performClick()
        composeTestRule.waitForIdle()

        composeTestRule
            .onNode(hasScrollAction())
            .performScrollToNode(hasText("Canary deploy at https://status.zophop.dev call +1 555-010-9999"))
        composeTestRule
            .onNodeWithText("Canary deploy at https://status.zophop.dev call +1 555-010-9999")
            .performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("More message actions").performClick()
        composeTestRule.onNodeWithText("Message info").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Message info").assertIsDisplayed()
        composeTestRule.onNodeWithText("Detected Links & Numbers").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("https://status.zophop.dev").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("+1 555-010-9999").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Close").performClick()
    }

    @Test
    fun parseLinkPreviewHtml_extractsOpenGraphFallbacksRelativeImageAndHtmlEntities() {
        val ogHtml =
            """
            <html>
              <head>
                <meta property="og:title" content="ZopHop &amp; Co&#39;s &quot;Docs&quot;" />
                <meta property="og:description" content="Encrypted P2P &amp; automation" />
                <meta property="og:site_name" content="ZopHop" />
                <meta property="og:image:secure_url" content="/assets/preview.png" />
              </head>
            </html>
            """.trimIndent()
        val ogPreview = parseLinkPreviewHtml("https://www.zophop.dev/docs", ogHtml)
        assertNotNull(ogPreview)
        assertEquals("ZopHop & Co's \"Docs\"", ogPreview?.title)
        assertEquals("Encrypted P2P & automation", ogPreview?.description)
        assertEquals("ZopHop", ogPreview?.siteName)
        assertEquals("zophop.dev", ogPreview?.host)
        assertEquals("https://www.zophop.dev/assets/preview.png", ogPreview?.imageUrl)

        val fallbackHtml =
            """
            <html>
              <head>
                <title>Fallback Page Title</title>
                <meta name="description" content="Plain meta description" />
                <link rel="icon" href="/favicon.ico" />
              </head>
            </html>
            """.trimIndent()
        val fallbackPreview = parseLinkPreviewHtml("https://example.org/guide", fallbackHtml)
        assertNotNull(fallbackPreview)
        assertEquals("Fallback Page Title", fallbackPreview?.title)
        assertEquals("Plain meta description", fallbackPreview?.description)
        assertEquals("https://example.org/favicon.ico", fallbackPreview?.imageUrl)

        assertNull(parseLinkPreviewHtml("https://example.org/empty", "<html><body>Hello</body></html>"))
    }

    @Test
    fun isPublicPreviewableUrl_allowsPublicWebUrlsAndRejectsPrivateAndLocalTargets() {
        assertTrue(isPublicPreviewableUrl("https://zophop.dev/docs?a=1"))
        assertTrue(isPublicPreviewableUrl("http://example.com"))

        assertFalse(isPublicPreviewableUrl("http://localhost:8080"))
        assertFalse(isPublicPreviewableUrl("https://printer.local"))
        assertFalse(isPublicPreviewableUrl("https://router.lan"))
        assertFalse(isPublicPreviewableUrl("https://service.home.arpa"))
        assertFalse(isPublicPreviewableUrl("http://127.0.0.1:8080"))
        assertFalse(isPublicPreviewableUrl("http://[::ffff:127.0.0.1]:8080"))
        assertFalse(isPublicPreviewableUrl("http://2130706433"))
        assertFalse(isPublicPreviewableUrl("http://0x7f000001"))
        assertFalse(isPublicPreviewableUrl("http://0177.0.0.1"))
        assertFalse(isPublicPreviewableUrl("https://user:pass@example.com/secret"))
        assertFalse(isPublicPreviewableUrl("http://192.168.1.10"))
        assertFalse(isPublicPreviewableUrl("http://10.0.0.5"))
        assertFalse(isPublicPreviewableUrl("http://172.16.0.1"))
        assertFalse(isPublicPreviewableUrl("https://100.64.0.2:8443/p2p"))
        assertFalse(isPublicPreviewableUrl("ftp://example.com/file"))
    }

    @Test
    fun chatDetailScreen_rendersWhatsAppLinkPreviewCardAndSkipsPrivateUrls() {
        val requestedUrls = mutableListOf<String>()
        val messages =
            listOf(
                ChatMessageEntity(
                    id = "preview_public",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "Pixel 8",
                    body = "Check release notes https://zophop.dev/release",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 1000L,
                ),
                ChatMessageEntity(
                    id = "preview_private",
                    chatId = "pixel 8",
                    chatTitle = "Pixel 8",
                    sender = "Pixel 8",
                    body = "Peer endpoint https://100.64.0.2:8443/status",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 2000L,
                ),
            )

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "pixel 8",
                chatTitle = "Pixel 8",
                messages = messages,
                linkPreviewFetcher = { url ->
                    requestedUrls += url
                    ChatLinkPreview(
                        url = url,
                        host = "zophop.dev",
                        title = "ZopHop Release 3.3",
                        description = "Peer-to-peer workflow engine & encrypted chat",
                        siteName = "ZopHop",
                        thumbnail = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).asImageBitmap(),
                    )
                },
                onBack = {},
                onMarkAsRead = {},
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithText("ZopHop Release 3.3").fetchSemanticsNodes().isNotEmpty()
        }

        assertEquals(listOf("https://zophop.dev/release"), requestedUrls)
        composeTestRule.onNodeWithText("ZopHop Release 3.3").assertIsDisplayed()
        composeTestRule.onNodeWithText("Peer-to-peer workflow engine & encrypted chat").assertIsDisplayed()
        composeTestRule.onNodeWithText("ZopHop").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Link preview image").assertIsDisplayed()

        val shadowApp = Shadows.shadowOf(application)
        composeTestRule.onNodeWithText("ZopHop Release 3.3").performClick()
        composeTestRule.waitForIdle()
        val viewIntent = shadowApp.nextStartedActivity
        assertNotNull(viewIntent)
        assertEquals(Intent.ACTION_VIEW, viewIntent.action)
        assertEquals("https://zophop.dev/release", viewIntent.dataString)
    }

    @Test
    fun chatWindow_respectsSelectedAppThemeModeAndPalette() {
        var crimsonDarkIsDark: Boolean? = null
        var crimsonDarkColors: Map<String, Color>? = null
        var oceanLightIsDark: Boolean? = null
        var oceanLightColors: Map<String, Color>? = null
        var slateDarkColors: Map<String, Color>? = null

        val themeModeState = mutableStateOf(AppThemeMode.DARK)
        val themePaletteState = mutableStateOf(AppThemePalette.CRIMSON_CORAL)

        val device =
            ConnectedChatDevice(
                peer = P2pPeerConfig(peerId = "peer-theme", name = "Pixel 9", deviceName = "Pixel 9"),
                displayName = "Pixel 9",
                chatId = "pixel 9",
                isMdnsNearby = false,
                isOnline = true,
                endpointLabel = "LAN",
                lastSeenAt = 1000L,
            )
        val messages =
            listOf(
                ChatMessageEntity(
                    id = "theme_in",
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    sender = "Pixel 9",
                    body = "Incoming themed message",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 1000L,
                ),
                ChatMessageEntity(
                    id = "theme_out",
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    sender = "You",
                    body = "Outgoing themed message",
                    sourceType = "P2P",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.READ,
                    isRead = true,
                    timestamp = 2000L,
                ),
                ChatMessageEntity(
                    id = "theme_wf",
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    sender = "You",
                    body = "Workflow themed body",
                    sourceType = "WORKFLOW",
                    workflowName = "Sync Flow",
                    executionId = "EX12",
                    direction = ChatDirection.OUTGOING,
                    isRead = true,
                    timestamp = 3000L,
                ),
            )

        composeTestRule.setContent {
            ZopHopTheme(
                themeMode = themeModeState.value,
                themePalette = themePaletteState.value,
            ) {
                val appDark = LocalAppIsDark.current ?: false
                val chatColors = chatDetailResolvedColorsForTest()
                when {
                    themeModeState.value == AppThemeMode.DARK &&
                        themePaletteState.value == AppThemePalette.CRIMSON_CORAL -> {
                        crimsonDarkIsDark = appDark
                        crimsonDarkColors = chatColors
                    }
                    themeModeState.value == AppThemeMode.LIGHT &&
                        themePaletteState.value == AppThemePalette.OCEAN_CYAN -> {
                        oceanLightIsDark = appDark
                        oceanLightColors = chatColors
                    }
                    themeModeState.value == AppThemeMode.DARK &&
                        themePaletteState.value == AppThemePalette.SLATE_GRAPHITE -> {
                        slateDarkColors = chatColors
                    }
                }
                ChatDetailScreen(
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    messages = messages,
                    connectedDevice = device,
                    onSendMessage = {},
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        assertEquals(true, crimsonDarkIsDark)
        assertTrue(
            crimsonDarkColors?.get("accent") == AppThemePalette.CRIMSON_CORAL.darkColorScheme.primary,
        )
        assertTrue(
            crimsonDarkColors?.get("onAccent") == AppThemePalette.CRIMSON_CORAL.darkColorScheme.onPrimary,
        )
        composeTestRule.onNodeWithText("Incoming themed message").assertIsDisplayed()
        composeTestRule.onNodeWithText("Outgoing themed message").assertIsDisplayed()
        composeTestRule.onNodeWithText("Workflow themed body").assertIsDisplayed()

        composeTestRule.runOnUiThread {
            themeModeState.value = AppThemeMode.LIGHT
            themePaletteState.value = AppThemePalette.OCEAN_CYAN
        }
        composeTestRule.waitForIdle()

        assertEquals(false, oceanLightIsDark)
        assertTrue(
            oceanLightColors?.get("accent") == AppThemePalette.OCEAN_CYAN.lightColorScheme.primary,
        )
        assertTrue(crimsonDarkColors?.get("wallpaperBg") != oceanLightColors?.get("wallpaperBg"))
        assertTrue(crimsonDarkColors?.get("outgoingBubbleBg") != oceanLightColors?.get("outgoingBubbleBg"))

        composeTestRule.runOnUiThread {
            themeModeState.value = AppThemeMode.DARK
            themePaletteState.value = AppThemePalette.SLATE_GRAPHITE
        }
        composeTestRule.waitForIdle()

        assertTrue(
            slateDarkColors?.get("accent") == AppThemePalette.SLATE_GRAPHITE.darkColorScheme.primary,
        )
        assertTrue(
            slateDarkColors?.get("onAccent") == AppThemePalette.SLATE_GRAPHITE.darkColorScheme.onPrimary,
        )
    }

    @Test
    fun chatsScreen_respectsSelectedAppThemeModeAndPalette() {
        val threads =
            listOf(
                ChatThreadSummary(
                    chatId = "pixel 9",
                    chatTitle = "Pixel 9",
                    lastSender = "Pixel 9",
                    lastBody = "Themed unread direct message",
                    lastTopic = "chat",
                    lastSourceType = "P2P",
                    lastWorkflowName = "",
                    lastTimestamp = 2000L,
                    messageCount = 2,
                    unreadCount = 3,
                ),
                ChatThreadSummary(
                    chatId = "alerts",
                    chatTitle = "Server Alerts",
                    lastSender = "Monitor",
                    lastBody = "CPU normal",
                    lastTopic = "ops",
                    lastSourceType = "HTTP",
                    lastWorkflowName = "Health Check",
                    lastTimestamp = 1000L,
                    messageCount = 1,
                    unreadCount = 0,
                ),
            )
        val connectedDevice =
            ConnectedChatDevice(
                peer = P2pPeerConfig(peerId = "peer-list-theme", name = "Pixel 9", deviceName = "Pixel 9"),
                displayName = "Pixel 9",
                chatId = "pixel 9",
                isMdnsNearby = false,
                isOnline = true,
                endpointLabel = "LAN",
                lastSeenAt = 2000L,
            )

        composeTestRule.setContent {
            ZopHopTheme(
                themeMode = AppThemeMode.DARK,
                themePalette = AppThemePalette.OCEAN_CYAN,
            ) {
                ChatsScreen(
                    threads = threads,
                    connectedDevices = listOf(connectedDevice),
                    onOpenChat = {},
                    onDeleteChat = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Pixel 9").assertIsDisplayed()
        composeTestRule.onNodeWithText("3").assertIsDisplayed()
        composeTestRule.onNodeWithText("Server Alerts").assertIsDisplayed()
        composeTestRule.onNodeWithText("#ops").assertIsDisplayed()
    }

    @Test
    fun chatDetailScreen_otpMessage_showsCopyOtpChipAndCopiesSensitively() {
        val otpMessage =
            ChatMessageEntity(
                id = "ctx_otp_1",
                chatId = "hdfc",
                chatTitle = "HDFC Bank",
                sender = "HDFCBK",
                body = "Your OTP is 482910. Valid for 10 mins. Do not share with anyone.",
                sourceType = "SMS",
                direction = ChatDirection.INCOMING,
                isRead = true,
                timestamp = 1000L,
            )

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "hdfc",
                chatTitle = "HDFC Bank",
                messages = listOf(otpMessage),
                onBack = {},
                onMarkAsRead = {},
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.waitUntil(3_000L) {
            composeTestRule.onAllNodesWithText("Copy OTP 482910").fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithText("Copy OTP 482910").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        val cm = application.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip
        assertNotNull(clip)
        assertEquals("482910", clip!!.getItemAt(0).text.toString())
        assertTrue(clip.description.extras?.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE) == true)
    }

    @Test
    fun chatDetailScreen_mapsContactCalendarAndLinkChips_launchExpectedIntents() {
        val messages =
            listOf(
                ChatMessageEntity(
                    id = "ctx_maps_1",
                    chatId = "team",
                    chatTitle = "Team",
                    sender = "Alice",
                    body = "Drop pin: 12.971599, 77.594566",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 1000L,
                ),
                ChatMessageEntity(
                    id = "ctx_contact_1",
                    chatId = "team",
                    chatTitle = "Team",
                    sender = "Alice",
                    body = "Name: Anita Sharma\nPhone: +91 98765 43210",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 2000L,
                ),
                ChatMessageEntity(
                    id = "ctx_event_1",
                    chatId = "team",
                    chatTitle = "Team",
                    sender = "Alice",
                    body = "Project meeting scheduled on 2026-12-20 at 14:30",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 3000L,
                ),
                ChatMessageEntity(
                    id = "ctx_link_1",
                    chatId = "team",
                    chatTitle = "Team",
                    sender = "Alice",
                    body = "Docs: https://zophop.dev/guide",
                    sourceType = "P2P",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = 4000L,
                ),
            )

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "team",
                chatTitle = "Team",
                messages = messages,
                onBack = {},
                onMarkAsRead = {},
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }
        composeTestRule.waitForIdle()

        val shadowApp = Shadows.shadowOf(application)

        fun awaitAndClickContextualAction(
            messageText: String,
            actionType: String,
        ) {
            val tag = "contextual_action_$actionType"
            composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText(messageText))
            composeTestRule.waitForIdle()
            composeTestRule.waitUntil(10_000L) {
                composeTestRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            composeTestRule.onNode(hasScrollAction()).performScrollToNode(
                androidx.compose.ui.test.hasTestTag(tag),
            )
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag(tag).performClick()
        }

        awaitAndClickContextualAction("Drop pin: 12.971599, 77.594566", "OPEN_MAPS")
        val mapsIntent = shadowApp.nextStartedActivity
        assertNotNull(mapsIntent)
        assertEquals(Intent.ACTION_VIEW, mapsIntent.action)
        assertTrue(mapsIntent.dataString.orEmpty().startsWith("geo:12.971599,77.594566"))

        awaitAndClickContextualAction("Name: Anita Sharma\nPhone: +91 98765 43210", "SAVE_CONTACT")
        val contactIntent = shadowApp.nextStartedActivity
        assertNotNull(contactIntent)
        assertEquals(ContactsContract.Intents.Insert.ACTION, contactIntent.action)
        assertEquals("Anita Sharma", contactIntent.getStringExtra(ContactsContract.Intents.Insert.NAME))
        assertEquals("+91 98765 43210", contactIntent.getStringExtra(ContactsContract.Intents.Insert.PHONE))

        awaitAndClickContextualAction("Project meeting scheduled on 2026-12-20 at 14:30", "ADD_CALENDAR_EVENT")
        val calendarIntent = shadowApp.nextStartedActivity
        assertNotNull(calendarIntent)
        assertEquals(Intent.ACTION_INSERT, calendarIntent.action)
        assertEquals(CalendarContract.Events.CONTENT_URI, calendarIntent.data)

        composeTestRule.onNode(hasScrollAction()).performScrollToNode(hasText("Docs: https://zophop.dev/guide"))
        composeTestRule.waitForIdle()
        composeTestRule.waitUntil(10_000L) {
            composeTestRule.onAllNodesWithTag("contextual_action_OPEN_LINK", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("contextual_action_OPEN_LINK").performClick()
        val linkIntent = shadowApp.nextStartedActivity
        assertNotNull(linkIntent)
        assertEquals(Intent.ACTION_VIEW, linkIntent.action)
        assertEquals("https://zophop.dev/guide", linkIntent.dataString)
    }

    @Test
    fun chatDetailScreen_whenContextualActionsDisabled_hidesActionChips() {
        val otpMessage =
            ChatMessageEntity(
                id = "ctx_disabled_1",
                chatId = "hdfc",
                chatTitle = "HDFC Bank",
                sender = "HDFCBK",
                body = "Your OTP is 482910.",
                sourceType = "SMS",
                direction = ChatDirection.INCOMING,
                isRead = true,
                timestamp = 1000L,
            )

        composeTestRule.setContent {
            ChatDetailScreen(
                chatId = "hdfc",
                chatTitle = "HDFC Bank",
                messages = listOf(otpMessage),
                enableContextualActions = false,
                onBack = {},
                onMarkAsRead = {},
                onDeleteMessage = {},
                onDeleteChat = {},
            )
        }
        composeTestRule.waitForIdle()

        composeTestRule.onAllNodesWithTag("contextual_action_COPY_OTP").assertCountEquals(0)
        composeTestRule.onAllNodesWithText("Copy OTP 482910").assertCountEquals(0)
    }
}
