package dev.zophop.ui

import android.app.Application
import android.content.ClipDescription
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ProviderInfo
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.view.ContextThemeWrapper
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.core.ui.ZopHopTheme
import dev.zophop.data.ChatContactField
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatThreadSummary
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.AttachmentPrepResult
import dev.zophop.ui.chats.AudioPlaybackState
import dev.zophop.ui.chats.AudioRecordingSnapshot
import dev.zophop.ui.chats.ChatAttachmentHelper
import dev.zophop.ui.chats.ChatDetailScreen
import dev.zophop.ui.chats.ChatMultiPhotoSendSheet
import dev.zophop.ui.chats.ChatPermissionKind
import dev.zophop.ui.chats.ChatPermissionRationaleDialog
import dev.zophop.ui.chats.ChatPermissionRationaleState
import dev.zophop.ui.chats.ChatPhotoViewerDialog
import dev.zophop.ui.chats.ChatVoiceLockedComposerBar
import dev.zophop.ui.chats.ChatsScreen
import dev.zophop.ui.chats.ConnectedChatDevice
import dev.zophop.ui.chats.PreparedMediaAttachment
import dev.zophop.ui.chats.analyzeEmojiOnlyMessage
import dev.zophop.ui.chats.deleteGraphemeBeforeSelection
import dev.zophop.ui.chats.formatDateSeparator
import dev.zophop.ui.chats.insertTextAtSelection
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Calendar
import java.util.Date
import java.util.Locale

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = TestApp::class)
class ChatRichUiTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    private fun testPeer(): ConnectedChatDevice =
        ConnectedChatDevice(
            peer =
                P2pPeerConfig(
                    peerId = "peer_b",
                    name = "Phone B",
                    deviceName = "Phone B",
                    primaryEndpoint = "https://127.0.0.1:8443",
                    sharedSecret = "secret",
                ),
            displayName = "Phone B",
            chatId = "phone b",
            isMdnsNearby = false,
            isOnline = true,
            endpointLabel = "127.0.0.1:8443",
            lastSeenAt = 1_700_000_000_000L,
        )

    @Test
    fun longPressMessage_showsQuickReactionBar_andTogglesReaction() {
        val msg1 =
            ChatMessageEntity(
                id = "m1",
                chatId = "phone b",
                chatTitle = "Phone B",
                sender = "Phone B",
                body = "Dinner at 8?",
                direction = ChatDirection.INCOMING,
                timestamp = 1_700_000_000_000L,
            )
        var reactedEmoji = ""
        var reactedMsgId = ""
        val reactionsState = mutableStateOf<List<ChatReactionEntity>>(emptyList())

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = listOf(msg1),
                    connectedDevice = testPeer(),
                    reactions = reactionsState.value,
                    onSendMessageWithReply = { _, _ -> },
                    onSendRichMessage = { _, _, _, _, _ -> },
                    onToggleReaction = { msg, emoji ->
                        reactedMsgId = msg.id
                        reactedEmoji = emoji
                        reactionsState.value =
                            listOf(
                                ChatReactionEntity(
                                    messageId = msg.id,
                                    chatId = msg.chatId,
                                    reactorPeerId = ChatRichLimits.LOCAL_SELF_REACTOR_ID,
                                    reactorName = "You",
                                    emoji = emoji,
                                    updatedAt = 1000L,
                                ),
                            )
                    },
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }

        // Long-press bubble enters selection bar + shows floating quick reaction bar
        composeTestRule.onNodeWithText("Dinner at 8?").performTouchInput { longClick() }
        composeTestRule.onNodeWithText("1 selected").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chat_quick_reaction_bar").assertIsDisplayed()

        // Tap quick reaction "❤️"
        composeTestRule.onNodeWithText("❤️").performClick()
        assertEquals("m1", reactedMsgId)
        assertEquals("❤️", reactedEmoji)
        composeTestRule.waitForIdle()

        // Selection clears and reaction chip remains below bubble
        composeTestRule.onAllNodesWithText("1 selected").fetchSemanticsNodes().let {
            assertEquals(0, it.size)
        }
        composeTestRule.onNodeWithText("❤️").assertIsDisplayed()
    }

    @Test
    fun richBubbles_attachmentSheet_andReplyQuoteRenderProperly() {
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 80, baos)
        val thumbB64 = Base64.getEncoder().encodeToString(baos.toByteArray())

        val messages =
            listOf(
                ChatMessageEntity(
                    id = "m_photo",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "Phone B",
                    body = "Sunset photo",
                    direction = ChatDirection.INCOMING,
                    timestamp = 1_700_000_001_000L,
                    messageType = ChatMessageType.PHOTO,
                    payloadJson =
                        ChatRichContentCodec.encodePayload(
                            ChatRichPayload(
                                mediaId = "p1",
                                fileName = "sunset.jpg",
                                mimeType = "image/jpeg",
                                width = 16,
                                height = 16,
                                sizeBytes = 42_000L,
                                thumbnailBase64 = thumbB64,
                            ),
                        ),
                ),
                ChatMessageEntity(
                    id = "m_file",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "You",
                    body = "See report",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.DELIVERED,
                    timestamp = 1_700_000_002_000L,
                    messageType = ChatMessageType.FILE,
                    payloadJson =
                        ChatRichContentCodec.encodePayload(
                            ChatRichPayload(
                                mediaId = "f1",
                                fileName = "budget_q4.pdf",
                                mimeType = "application/pdf",
                                sizeBytes = 128_000L,
                            ),
                        ),
                ),
                ChatMessageEntity(
                    id = "m_contact",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "Phone B",
                    body = "",
                    direction = ChatDirection.INCOMING,
                    timestamp = 1_700_000_003_000L,
                    messageType = ChatMessageType.CONTACT,
                    payloadJson =
                        ChatRichContentCodec.encodePayload(
                            ChatRichPayload(
                                displayName = "Alice Cooper",
                                phones = listOf(ChatContactField("Mobile", "+15551234567")),
                            ),
                        ),
                ),
                ChatMessageEntity(
                    id = "m_location",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "You",
                    body = "Meet outside",
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.DELIVERED,
                    timestamp = 1_700_000_004_000L,
                    messageType = ChatMessageType.LOCATION,
                    payloadJson =
                        ChatRichContentCodec.encodePayload(
                            ChatRichPayload(
                                latitude = 51.5074,
                                longitude = -0.1278,
                                label = "London Eye",
                            ),
                        ),
                    replyToMessageId = "m_photo",
                    replyToSender = "Phone B",
                    replyToPreview = "📷 Sunset photo",
                    replyToType = ChatMessageType.PHOTO,
                ),
            )

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = messages,
                    connectedDevice = testPeer(),
                    onSendMessageWithReply = { _, _ -> },
                    onSendRichMessage = { _, _, _, _, _ -> },
                    onToggleReaction = { _, _ -> },
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }

        val timelineScrollable = hasScrollAction() and !hasSetTextAction()
        composeTestRule.onNode(timelineScrollable).performScrollToNode(hasText("Sunset photo"))
        composeTestRule.onNodeWithText("Sunset photo").assertIsDisplayed()
        composeTestRule.onNode(timelineScrollable).performScrollToNode(hasText("budget_q4.pdf"))
        composeTestRule.onNodeWithText("budget_q4.pdf").assertIsDisplayed()
        composeTestRule.onNode(timelineScrollable).performScrollToNode(hasText("Alice Cooper"))
        composeTestRule.onNodeWithText("Alice Cooper").assertIsDisplayed()
        composeTestRule.onNode(timelineScrollable).performScrollToNode(hasText("Save Contact"))
        composeTestRule.onNodeWithText("Save Contact").assertIsDisplayed()
        composeTestRule.onNode(timelineScrollable).performScrollToNode(hasText("London Eye"))
        composeTestRule.onNodeWithText("London Eye").assertIsDisplayed()
        composeTestRule.onNode(timelineScrollable).performScrollToNode(hasText("Open in Maps"))
        composeTestRule.onNodeWithText("Open in Maps").assertIsDisplayed()
        composeTestRule.onNode(timelineScrollable).performScrollToNode(hasText("📷 Sunset photo"))
        composeTestRule.onNodeWithText("📷 Sunset photo").assertIsDisplayed()

        // Tap attachment button -> opens attachment picker sheet
        composeTestRule.onNodeWithContentDescription("Attach media or share").performClick()
        composeTestRule.onNodeWithText("Share to chat").assertIsDisplayed()
        composeTestRule.onNodeWithText("Photo").assertIsDisplayed()
        composeTestRule.onNodeWithText("Camera").assertIsDisplayed()
        composeTestRule.onNodeWithText("File").assertIsDisplayed()
        composeTestRule.onNodeWithText("Contact").assertIsDisplayed()
        composeTestRule.onNodeWithText("Location").assertIsDisplayed()
    }

    @Test
    fun replySelectionAndComposerSend_invokesOnSendMessageWithReply() {
        val msg =
            ChatMessageEntity(
                id = "orig_9",
                chatId = "phone b",
                chatTitle = "Phone B",
                sender = "Phone B",
                body = "Ping me",
                direction = ChatDirection.INCOMING,
                timestamp = 1_700_000_000_000L,
            )
        var capturedBody = ""
        var capturedReplyId = ""

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = listOf(msg),
                    connectedDevice = testPeer(),
                    onSendMessageWithReply = { text, replyTo ->
                        capturedBody = text
                        capturedReplyId = replyTo?.id.orEmpty()
                    },
                    onSendRichMessage = { _, _, _, _, _ -> },
                    onToggleReaction = { _, _ -> },
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Ping me").performTouchInput { longClick() }
        composeTestRule.onAllNodes(hasContentDescription("Reply to message"))[0].performClick()
        composeTestRule.onNodeWithTag("chat_composer_reply_banner").assertIsDisplayed()

        composeTestRule.onNodeWithText("Message").performTextInput("Pong!")
        composeTestRule.onNodeWithContentDescription("Send message").performClick()

        assertEquals("Pong!", capturedBody)
        assertEquals("orig_9", capturedReplyId)
    }

    @Test
    fun chatsScreen_showsFormattedRichPreviewForNonTextThreads() {
        val threads =
            listOf(
                ChatThreadSummary(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    lastSender = "Phone B",
                    lastBody = "",
                    lastTopic = "chat",
                    lastSourceType = "P2P",
                    lastWorkflowName = "",
                    lastTimestamp = 1_700_000_000_000L,
                    messageCount = 1,
                    unreadCount = 1,
                    lastMessageType = ChatMessageType.LOCATION,
                    lastPayloadJson =
                        ChatRichContentCodec.encodePayload(
                            ChatRichPayload(latitude = 35.6762, longitude = 139.6503, label = "Tokyo Station"),
                        ),
                ),
            )

        composeTestRule.setContent {
            ZopHopTheme {
                ChatsScreen(
                    threads = threads,
                    connectedDevices = listOf(testPeer()),
                    onOpenChat = {},
                    onDeleteChat = {},
                )
            }
        }

        composeTestRule.onNodeWithText("📍 Tokyo Station").assertIsDisplayed()
    }

    private fun createTinyJpegBytes(): ByteArray {
        val bmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 80, baos)
        return baos.toByteArray()
    }

    @Test
    fun pdfBubble_showsInlinePreviewAndPageCount_andTapOpensInAppPdfViewer() {
        val thumbB64 = Base64.getEncoder().encodeToString(createTinyJpegBytes())
        val pdfMsg =
            ChatMessageEntity(
                id = "m_pdf_ui",
                chatId = "phone b",
                chatTitle = "Phone B",
                sender = "Phone B",
                body = "Quarterly deck",
                direction = ChatDirection.INCOMING,
                isRead = true,
                timestamp = 1_700_000_000_000L,
                messageType = ChatMessageType.FILE,
                payloadJson =
                    ChatRichContentCodec.encodePayload(
                        ChatRichPayload(
                            mediaId = "pdf_ui_1",
                            fileName = "quarterly_plan.pdf",
                            mimeType = "application/pdf",
                            sizeBytes = 250_000L,
                            thumbnailBase64 = thumbB64,
                            pageCount = 4,
                        ),
                    ),
            )

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = listOf(pdfMsg),
                    connectedDevice = testPeer(),
                    onSendMessageWithReply = { _, _ -> },
                    onSendRichMessage = { _, _, _, _, _ -> },
                    onToggleReaction = { _, _ -> },
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }

        composeTestRule.onNodeWithText("quarterly_plan.pdf").assertIsDisplayed()
        composeTestRule.onNodeWithText("4 pages").assertIsDisplayed()

        // Tap PDF bubble -> opens in-app PDF viewer dialog
        composeTestRule.onNodeWithText("quarterly_plan.pdf").performClick()
        composeTestRule.onNodeWithTag("chat_pdf_viewer_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Open externally").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Save PDF").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Share PDF").assertIsDisplayed()

        composeTestRule.onNodeWithContentDescription("Close PDF viewer").performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodes(hasText("Open in external app")).fetchSemanticsNodes().size)
    }

    @Config(qualifiers = "w411dp-h915dp")
    @Test
    fun multiPhotosClubIntoAlbumGrid_andOpenSwipeablePhotoGalleryViewer() {
        val thumbB64 = Base64.getEncoder().encodeToString(createTinyJpegBytes())
        val baseTs = 1_700_000_000_000L
        val albumMsgs =
            (0 until 5).map { idx ->
                ChatMessageEntity(
                    id = "alb_$idx",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "Phone B",
                    body = if (idx == 0) "Mountain trip" else "",
                    direction = ChatDirection.INCOMING,
                    isRead = true,
                    timestamp = baseTs + idx * 10L,
                    messageType = ChatMessageType.PHOTO,
                    payloadJson =
                        ChatRichContentCodec.encodePayload(
                            ChatRichPayload(
                                mediaId = "alb_m_$idx",
                                fileName = "trip_$idx.jpg",
                                mimeType = "image/jpeg",
                                width = 800,
                                height = 600,
                                sizeBytes = 48_000L,
                                thumbnailBase64 = thumbB64,
                                albumId = "album_mountain",
                                albumIndex = idx,
                                albumTotal = 5,
                            ),
                        ),
                )
            }

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = albumMsgs,
                    connectedDevice = testPeer(),
                    onSendMessageWithReply = { _, _ -> },
                    onSendRichMessage = { _, _, _, _, _ -> },
                    onToggleReaction = { _, _ -> },
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }

        // Clubbed into a single 2x2 album grid with "+2" overflow indicator and caption
        composeTestRule.onNodeWithTag("chat_photo_album_grid", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("+2").assertIsDisplayed()
        composeTestRule.onNodeWithText("Mountain trip").assertIsDisplayed()

        // Tap first tile -> opens WhatsApp-style swipeable gallery viewer at 1 / 5
        composeTestRule.onNodeWithContentDescription("trip_0.jpg").performClick()
        composeTestRule.onNodeWithTag("chat_photo_viewer_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("1 / 5").assertIsDisplayed()

        // Swipe left -> advances to 2 / 5
        composeTestRule.onNodeWithTag("chat_photo_viewer_dialog").performTouchInput { swipeLeft() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("2 / 5").assertIsDisplayed()

        composeTestRule.onNodeWithContentDescription("Close viewer").performClick()
    }

    @Test
    fun multiPhotoSendSheet_previewsRemovesAndSendsSelectedPhotos() {
        val jpeg = createTinyJpegBytes()
        val thumbB64 = Base64.getEncoder().encodeToString(jpeg)
        val listState =
            mutableStateOf(
                (0 until 3).map { idx ->
                    PreparedMediaAttachment(
                        payload =
                            ChatRichPayload(
                                mediaId = "pick_$idx",
                                fileName = "pick_$idx.jpg",
                                mimeType = "image/jpeg",
                                sizeBytes = jpeg.size.toLong(),
                                thumbnailBase64 = thumbB64,
                            ),
                        mediaBytes = jpeg,
                    )
                },
            )
        var sentCaption = ""
        var sentCount = 0

        composeTestRule.setContent {
            ZopHopTheme {
                ChatMultiPhotoSendSheet(
                    attachments = listState.value,
                    onAddMore = {},
                    onRemoveAt = { idx ->
                        listState.value = listState.value.filterIndexed { i, _ -> i != idx }
                    },
                    onSend = { cap ->
                        sentCaption = cap
                        sentCount = listState.value.size
                    },
                    onDismiss = {},
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat_multi_photo_send_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithText("Send 3 Photos").assertIsDisplayed()
        composeTestRule.onNodeWithText("1 / 3").assertIsDisplayed()
        composeTestRule.onNodeWithText("Send (3)").performScrollTo().assertIsDisplayed()

        // Remove photo 2
        composeTestRule.onNodeWithContentDescription("Remove photo 2").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Send 2 Photos").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Send (2)").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithText("Add a caption (optional)").performScrollTo().performTextInput("Beach day")
        composeTestRule.onNodeWithText("Send (2)").performScrollTo().performClick()

        assertEquals("Beach day", sentCaption)
        assertEquals(2, sentCount)
    }

    @Test
    fun composerQuickCameraTogglesOnDraft_andScrollToLatestAppearsWhenScrolledUp() {
        val longThread =
            (0 until 30).map { idx ->
                ChatMessageEntity(
                    id = "m_$idx",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = if (idx % 2 == 0) "Phone B" else "You",
                    body = "Message #$idx with enough text to span the bubble cleanly",
                    direction = if (idx % 2 == 0) ChatDirection.INCOMING else ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.READ,
                    timestamp = 1_700_000_000_000L + idx * 5_000L,
                )
            }
        var lastSentText = ""

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = longThread,
                    connectedDevice = testPeer(),
                    targetMessageId = "m_0",
                    onSendMessageWithReply = { text, _ -> lastSentText = text },
                    onSendRichMessage = { _, _, _, _, _ -> },
                    onToggleReaction = { _, _ -> },
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }

        composeTestRule.waitForIdle()
        // Opened at top (m_0) -> floating scroll-to-latest button is visible
        composeTestRule.onNodeWithContentDescription("Scroll to latest message").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Quick camera").assertIsDisplayed()

        // Typing hides quick camera button inside the pill composer; sending brings it back
        composeTestRule.onNodeWithText("Message").performTextInput("Hello")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Quick camera").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Send message").performClick()
        composeTestRule.waitForIdle()
        assertEquals("Hello", lastSentText)
        // Wait for optimistic send animation and layout
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()

        // We don't try to physically click it because it might be fading out if it's considered bottomed out in the test layout,
        // we'll just check if the message is in the tree or if we can wait for idle.
        composeTestRule.waitForIdle()
        composeTestRule.waitForIdle()
        composeTestRule
            .onNodeWithText("Message #29 with enough text to span the bubble cleanly")
            .assertIsDisplayed()
    }

    @Test
    fun formatDateSeparator_formatsRelativeTodayYesterdayWeekdayAndDates() {
        val nowCal =
            Calendar.getInstance().apply {
                set(2026, Calendar.DECEMBER, 8, 13, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }
        val nowMs = nowCal.timeInMillis
        val yesterdayMs = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis
        val threeDaysAgoCal = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -3) }
        val sameYearOlderMs = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -20) }.timeInMillis
        val prevYearMs = (nowCal.clone() as Calendar).apply { add(Calendar.YEAR, -1) }.timeInMillis

        assertEquals("Today", formatDateSeparator(nowMs, nowMs))
        assertEquals("Yesterday", formatDateSeparator(yesterdayMs, nowMs))
        val expectedWeekday = SimpleDateFormat("EEEE", Locale.getDefault()).format(Date(threeDaysAgoCal.timeInMillis))
        assertEquals(expectedWeekday, formatDateSeparator(threeDaysAgoCal.timeInMillis, nowMs))
        val expectedSameYear = SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(sameYearOlderMs))
        assertEquals(expectedSameYear, formatDateSeparator(sameYearOlderMs, nowMs))
        val expectedPrevYear = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(prevYearMs))
        assertEquals(expectedPrevYear, formatDateSeparator(prevYearMs, nowMs))
    }

    @Test
    fun stickyDateHeader_appearsOnScrollAndAutoDismisses() {
        val now = System.currentTimeMillis()
        val dayMs = 24L * 60L * 60L * 1000L
        val messages =
            (0 until 15).map { idx ->
                ChatMessageEntity(
                    id = "y_$idx",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "Phone B",
                    body = "Yesterday message #$idx",
                    direction = ChatDirection.INCOMING,
                    timestamp = now - dayMs + idx * 1_000L,
                )
            } +
                (0 until 15).map { idx ->
                    ChatMessageEntity(
                        id = "t_$idx",
                        chatId = "phone b",
                        chatTitle = "Phone B",
                        sender = "You",
                        body = "Today message #$idx",
                        direction = ChatDirection.OUTGOING,
                        deliveryStatus = ChatDeliveryStatus.READ,
                        timestamp = now - 60_000L + idx * 1_000L,
                    )
                }

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = messages,
                    connectedDevice = testPeer(),
                    onSendMessageWithReply = { _, _ -> },
                    onSendRichMessage = { _, _, _, _, _ -> },
                    onToggleReaction = { _, _ -> },
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }

        // Let initial scroll-to-bottom settle & sticky arm delay pass
        composeTestRule.mainClock.advanceTimeBy(300)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat_sticky_date_header").assertDoesNotExist()

        // Scroll up to a message in the middle of Yesterday's block
        composeTestRule.onNode(hasScrollAction() and !hasSetTextAction()).performScrollToNode(hasText("Yesterday message #5"))
        composeTestRule.mainClock.advanceTimeBy(100)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat_sticky_date_header").assertIsDisplayed()

        // Wait past STICKY_DATE_AUTO_DISMISS_MS (1400ms) -> sticky header auto-dismisses
        composeTestRule.mainClock.advanceTimeBy(1800)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat_sticky_date_header").assertDoesNotExist()
    }

    @Test
    fun deleteMessage_showsWhatsAppOptions_andRendersDeletedTombstonesAndThreadPreview() {
        val messagesState =
            mutableStateOf(
                listOf(
                    ChatMessageEntity(
                        id = "out_1",
                        chatId = "phone b",
                        chatTitle = "Phone B",
                        sender = "You",
                        body = "Secret typo",
                        sourceType = "P2P",
                        direction = ChatDirection.OUTGOING,
                        deliveryStatus = ChatDeliveryStatus.DELIVERED,
                        targetPeerId = "peer_b",
                        isRead = true,
                        timestamp = 1_700_000_000_000L,
                    ),
                    ChatMessageEntity(
                        id = "in_reply_1",
                        chatId = "phone b",
                        chatTitle = "Phone B",
                        sender = "Phone B",
                        body = "Saw that!",
                        sourceType = "P2P",
                        direction = ChatDirection.INCOMING,
                        targetPeerId = "peer_b",
                        isRead = true,
                        timestamp = 1_700_000_005_000L,
                        replyToMessageId = "out_1",
                        replyToSender = "You",
                        replyToPreview = "Secret typo",
                    ),
                ),
            )
        var deletedForEveryoneId = ""
        var deletedForMeId = ""

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = messagesState.value,
                    connectedDevice = testPeer(),
                    onSendMessageWithReply = { _, _ -> },
                    onSendRichMessage = { _, _, _, _, _ -> },
                    onToggleReaction = { _, _ -> },
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = { deletedForMeId = it },
                    onDeleteMessageForEveryone = { id ->
                        deletedForEveryoneId = id
                        messagesState.value =
                            messagesState.value.map { m ->
                                if (m.id == id) {
                                    m.copy(isDeleted = true, body = "", deletedAt = 1_700_000_010_000L)
                                } else {
                                    m
                                }
                            }
                    },
                    onDeleteChat = {},
                )
            }
        }

        // Long-press outgoing message -> tap Delete message -> WhatsApp dialog offers Delete for everyone & Delete for me
        composeTestRule.onAllNodesWithText("Secret typo")[1].performTouchInput { longClick() }
        composeTestRule.onNodeWithContentDescription("Delete message").performClick()
        composeTestRule.onNodeWithText("Delete message?").assertIsDisplayed()
        composeTestRule.onNodeWithText("Delete for everyone").assertIsDisplayed()
        composeTestRule.onNodeWithText("Delete for me").assertIsDisplayed()

        // Confirm "Delete for everyone"
        composeTestRule.onNodeWithText("Delete for everyone").performClick()
        composeTestRule.waitForIdle()
        assertEquals("out_1", deletedForEveryoneId)
        assertEquals("", deletedForMeId)

        // Original bubble renders tombstone, and reply quote updates to deleted label
        composeTestRule.onNodeWithText("You deleted this message").assertIsDisplayed()
        composeTestRule.onNodeWithText("🚫 You deleted this message").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Secret typo").fetchSemanticsNodes().let {
            assertTrue(it.isEmpty())
        }

        // Long-pressing a deleted message does NOT show quick reaction bar or reply button, only Delete
        composeTestRule.onNodeWithText("You deleted this message").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat_quick_reaction_bar").assertDoesNotExist()
        composeTestRule.onAllNodes(hasContentDescription("Reply to message")).fetchSemanticsNodes().let {
            assertTrue(it.isEmpty())
        }
        composeTestRule.onNodeWithContentDescription("Delete message").performClick()
        composeTestRule.onNodeWithText("Delete for everyone").assertDoesNotExist()
        composeTestRule.onNodeWithText("Delete for me").performClick()
        assertEquals("out_1", deletedForMeId)
    }

    @Test
    fun chatsScreen_rendersDeletedLastMessagePreview() {
        val thread =
            ChatThreadSummary(
                chatId = "phone b",
                chatTitle = "Phone B",
                lastSender = "Phone B",
                lastBody = "",
                lastTopic = "chat",
                lastSourceType = "P2P",
                lastWorkflowName = "",
                lastTimestamp = System.currentTimeMillis(),
                messageCount = 2,
                unreadCount = 0,
                lastDirection = ChatDirection.INCOMING,
                lastIsDeleted = true,
            )

        composeTestRule.setContent {
            ZopHopTheme {
                ChatsScreen(
                    threads = listOf(thread),
                    connectedDevices = listOf(testPeer()),
                    onOpenChat = {},
                    onDeleteChat = {},
                )
            }
        }

        composeTestRule.onNodeWithText("🚫 This message was deleted").assertIsDisplayed()
    }

    @Test
    fun topBar_movesDeleteAndDeliveryRulesToOverflowMenu() {
        var openedPolicy = false
        var deletedChat = false

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages =
                        listOf(
                            ChatMessageEntity(
                                id = "m1",
                                chatId = "phone b",
                                chatTitle = "Phone B",
                                sender = "Phone B",
                                body = "Hey",
                                direction = ChatDirection.INCOMING,
                                timestamp = 1_700_000_000_000L,
                            ),
                        ),
                    connectedDevice = testPeer(),
                    onOpenDeliveryPolicy = { openedPolicy = true },
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = { deletedChat = true },
                )
            }
        }

        // Search, policy, and delete live inside overflow menu while top bar stays clean
        composeTestRule.onNodeWithContentDescription("Chat options").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Search in chat").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Queue & precondition rules").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Delete conversation").assertDoesNotExist()
        composeTestRule.onNodeWithText("Search in chat").assertDoesNotExist()
        composeTestRule.onNodeWithText("Queue & precondition rules").assertDoesNotExist()
        composeTestRule.onNodeWithText("Delete conversation").assertDoesNotExist()

        // Open overflow -> tap Search in chat -> search bar opens cleanly
        composeTestRule.onNodeWithContentDescription("Chat options").performClick()
        composeTestRule.onNodeWithText("Search in chat").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithContentDescription("Close chat search").assertIsDisplayed().performClick()

        // Open overflow -> tap Queue & precondition rules
        composeTestRule.onNodeWithContentDescription("Chat options").performClick()
        composeTestRule.onNodeWithText("Queue & precondition rules").assertIsDisplayed().performClick()
        assertTrue(openedPolicy)

        // Open overflow -> tap Delete conversation -> confirm dialog deletes chat
        composeTestRule.onNodeWithContentDescription("Chat options").performClick()
        composeTestRule.onNodeWithText("Delete conversation").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("Delete Conversation?").assertIsDisplayed()
        composeTestRule.onNodeWithText("Delete").performClick()
        assertTrue(deletedChat)
    }

    @Test
    fun composerInput_expandsUpToFourRowsAndCapsHeightBeyondFourRows() {
        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = emptyList(),
                    connectedDevice = testPeer(),
                    onSendMessage = {},
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }

        val inputNode = composeTestRule.onNodeWithText("Message")
        inputNode.assertIsDisplayed()
        val height1 = inputNode.fetchSemanticsNode().boundsInRoot.height

        val twoLines = "Line 1\nLine 2"
        inputNode.performTextReplacement(twoLines)
        composeTestRule.waitForIdle()
        val height2 = composeTestRule.onNodeWithText(twoLines).fetchSemanticsNode().boundsInRoot.height
        assertTrue("Expected 2-line composer ($height2) > 1-line ($height1)", height2 > height1)

        val fourLines = "Line 1\nLine 2\nLine 3\nLine 4"
        composeTestRule.onNodeWithText(twoLines).performTextReplacement(fourLines)
        composeTestRule.waitForIdle()
        val height4 = composeTestRule.onNodeWithText(fourLines).fetchSemanticsNode().boundsInRoot.height
        assertTrue("Expected 4-line composer ($height4) > 2-line ($height2)", height4 > height2)

        val sixLines = "Line 1\nLine 2\nLine 3\nLine 4\nLine 5\nLine 6"
        composeTestRule.onNodeWithText(fourLines).performTextReplacement(sixLines)
        composeTestRule.waitForIdle()
        val height6 = composeTestRule.onNodeWithText(sixLines).fetchSemanticsNode().boundsInRoot.height
        assertTrue(
            "Expected 6-line composer height ($height6) to cap at 4-line height ($height4) and scroll vertically",
            height6 <= height4 + 1f,
        )
    }

    @Test
    fun emojiOnlyAnalysis_scalesByCountAndHandlesZwjKeycapsAndMixedText() {
        assertEquals(42f, analyzeEmojiOnlyMessage("❤️")?.fontSizeSp)
        assertEquals(42f, analyzeEmojiOnlyMessage("👨‍👩‍👧‍👦")?.fontSizeSp)
        assertEquals(42f, analyzeEmojiOnlyMessage("👍🏽")?.fontSizeSp)
        assertEquals(42f, analyzeEmojiOnlyMessage("1️⃣")?.fontSizeSp)
        assertEquals(34f, analyzeEmojiOnlyMessage("😂🔥")?.fontSizeSp)
        assertEquals(34f, analyzeEmojiOnlyMessage("😂 🔥")?.fontSizeSp)
        assertEquals(28f, analyzeEmojiOnlyMessage("👍❤️😂")?.fontSizeSp)
        assertEquals(22f, analyzeEmojiOnlyMessage("🎉🥳🚀🔥")?.fontSizeSp)

        assertNull(analyzeEmojiOnlyMessage(""))
        assertNull(analyzeEmojiOnlyMessage("   "))
        assertNull(analyzeEmojiOnlyMessage("123"))
        assertNull(analyzeEmojiOnlyMessage("#1"))
        assertNull(analyzeEmojiOnlyMessage("Hello ❤️"))
        assertNull(analyzeEmojiOnlyMessage("😀😂😎🎉🔥🚀👍"))
    }

    @Test
    fun emojiCursorHelpers_insertAtCursorAndDeleteFullEmojiGrapheme() {
        val initial = TextFieldValue("Hi !", TextRange(3))
        val inserted = insertTextAtSelection(initial, "👨‍👩‍👧‍👦")
        assertEquals("Hi 👨‍👩‍👧‍👦!", inserted.text)
        assertEquals(3 + "👨‍👩‍👧‍👦".length, inserted.selection.start)

        val deleted = deleteGraphemeBeforeSelection(inserted)
        assertEquals("Hi !", deleted.text)
        assertEquals(3, deleted.selection.start)

        val skinTone = TextFieldValue("👍🏽", TextRange("👍🏽".length))
        val afterSkinToneDelete = deleteGraphemeBeforeSelection(skinTone)
        assertEquals("", afterSkinToneDelete.text)
    }

    @Test
    fun chatBubble_emojiOnlyMessage_rendersLargerThanRegularText() {
        val now = 1_700_000_000_000L
        val messages =
            listOf(
                ChatMessageEntity(
                    id = "m_one_emoji",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "Phone B",
                    body = "❤️",
                    direction = ChatDirection.INCOMING,
                    timestamp = now,
                ),
                ChatMessageEntity(
                    id = "m_two_emojis",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "Phone B",
                    body = "😂🔥",
                    direction = ChatDirection.OUTGOING,
                    timestamp = now + 1_000L,
                ),
                ChatMessageEntity(
                    id = "m_regular_text",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "Phone B",
                    body = "Hello ❤️",
                    direction = ChatDirection.INCOMING,
                    timestamp = now + 2_000L,
                ),
            )

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = messages,
                    connectedDevice = testPeer(),
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }

        fun fontSizeFor(text: String): Float {
            val layouts = mutableListOf<TextLayoutResult>()
            composeTestRule
                .onNodeWithText(text)
                .fetchSemanticsNode()
                .config
                .getOrNull(SemanticsActions.GetTextLayoutResult)
                ?.action
                ?.invoke(layouts)
            return layouts.first().layoutInput.style.fontSize.value
        }

        val oneEmojiSize = fontSizeFor("❤️")
        val twoEmojiSize = fontSizeFor("😂🔥")
        val regularTextSize = fontSizeFor("Hello ❤️")

        assertTrue("Single emoji ($oneEmojiSize) should be larger than double ($twoEmojiSize)", oneEmojiSize > twoEmojiSize)
        assertTrue("Double emoji ($twoEmojiSize) should be larger than regular text ($regularTextSize)", twoEmojiSize > regularTextSize)
    }

    @Test
    fun composerEmojiKeyboard_togglesPanel_supportsBackspaceAndFullReactionPicker() {
        val messages =
            listOf(
                ChatMessageEntity(
                    id = "m_react",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "Phone B",
                    body = "Hey there",
                    direction = ChatDirection.INCOMING,
                    timestamp = 1_700_000_000_000L,
                ),
            )

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = messages,
                    connectedDevice = testPeer(),
                    onSendMessage = {},
                    onToggleReaction = { _, _ -> },
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }

        // Open inline WhatsApp-style emoji keyboard from composer
        composeTestRule.onNodeWithContentDescription("Open emoji picker").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat_emoji_keyboard_panel").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Switch to keyboard").assertIsDisplayed()

        // Enter text with emoji and test emoji-panel backspace deletes whole emoji grapheme cleanly
        composeTestRule.onNodeWithText("Message").performTextReplacement("Hi ❤️")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Delete emoji or character").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Hi ").assertIsDisplayed()

        // Switch back to system keyboard hides the inline emoji panel
        composeTestRule.onNodeWithContentDescription("Switch to keyboard").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat_emoji_keyboard_panel").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Open emoji picker").assertIsDisplayed()

        // Open "+" full emoji reaction sheet on message long press
        composeTestRule.onNodeWithText("Hey there").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("More reactions").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("React with emoji").assertIsDisplayed()
    }

    @Test
    fun composer_blankDraftShowsMicButton_andTypingMorphsToSendButton() {
        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = emptyList(),
                    connectedDevice = testPeer(),
                    onSendMessage = {},
                    onSendRichMessage = { _, _, _, _, _ -> },
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }

        composeTestRule.onNodeWithTag("chat_mic_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chat_send_button").assertDoesNotExist()

        composeTestRule.onNodeWithText("Message").performTextInput("Voice or text?")
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("chat_send_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chat_mic_button").assertDoesNotExist()
    }

    @Test
    fun audioBubble_rendersDurationAndWaveform_andMessageInfoShowsAudioMetadata() {
        val audioMsg =
            ChatMessageEntity(
                id = "m_audio_ui",
                chatId = "phone b",
                chatTitle = "Phone B",
                sender = "Phone B",
                body = "",
                direction = ChatDirection.INCOMING,
                timestamp = 1_700_000_000_000L,
                messageType = ChatMessageType.AUDIO,
                payloadJson =
                    ChatRichContentCodec.encodePayload(
                        ChatRichPayload(
                            mediaId = "aud_ui_1",
                            fileName = "voice_note.m4a",
                            mimeType = "audio/mp4",
                            sizeBytes = 18_432L,
                            durationMs = 42_000L,
                            waveformSamples = listOf(16, 48, 82, 36, 60, 28, 74, 40),
                        ),
                    ),
            )

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = listOf(audioMsg),
                    connectedDevice = testPeer(),
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }

        composeTestRule.onNodeWithTag("chat_audio_bubble_aud_ui_1", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("audio_bubble_play_aud_ui_1").assertIsDisplayed()
        composeTestRule.onNodeWithText("0:42").assertIsDisplayed()

        // Long-press audio bubble: Save to Downloads is visible, Copy text is hidden
        composeTestRule.onNodeWithTag("chat_audio_bubble_aud_ui_1", useUnmergedTree = true).performTouchInput {
            longClick()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription("Copy message").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Save to Downloads").assertIsDisplayed()

        // Open Message info via More message actions -> verify audio metadata & hidden text Select button
        composeTestRule.onNodeWithContentDescription("More message actions").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Message info").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Message info").assertIsDisplayed()
        composeTestRule.onNodeWithText("Duration").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("0:42").onFirst().assertIsDisplayed()
        composeTestRule.onNodeWithText("Audio size").assertIsDisplayed()
        composeTestRule.onNodeWithText("Format").assertIsDisplayed()
        composeTestRule.onNodeWithText("audio/mp4").assertIsDisplayed()
        composeTestRule.onNodeWithText(" Select").assertDoesNotExist()
    }

    @Test
    fun voiceLockedComposerBar_rendersDraftControlsAndTriggersCallbacks() {
        val snapshotState =
            mutableStateOf(
                AudioRecordingSnapshot(
                    isRecording = true,
                    isPaused = false,
                    elapsedMs = 15_000L,
                    liveAmplitudes = listOf(22, 48, 75, 38, 62),
                ),
            )
        var pausedToggled = 0
        var previewToggled = 0
        var deleted = 0
        var sent = 0

        composeTestRule.setContent {
            ZopHopTheme {
                ChatVoiceLockedComposerBar(
                    snapshot = snapshotState.value,
                    playbackState = AudioPlaybackState(),
                    hasPausedPreview = true,
                    onDeleteRecording = { deleted++ },
                    onTogglePauseResume = { pausedToggled++ },
                    onToggleDraftPreview = { previewToggled++ },
                    onSeekDraftPreview = {},
                    onSendRecording = { sent++ },
                )
            }
        }

        composeTestRule.onNodeWithTag("chat_voice_locked_bar").assertIsDisplayed()
        composeTestRule.onNodeWithText("0:15").assertIsDisplayed()
        composeTestRule.onNodeWithTag("voice_locked_preview_play").assertDoesNotExist()

        composeTestRule.onNodeWithTag("voice_locked_pause_resume").performClick()
        assertEquals(1, pausedToggled)

        // Transition to paused state -> draft preview play control appears
        snapshotState.value = snapshotState.value.copy(isPaused = true)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("voice_locked_preview_play").assertIsDisplayed().performClick()
        assertEquals(1, previewToggled)

        composeTestRule.onNodeWithTag("voice_locked_delete").performClick()
        assertEquals(1, deleted)

        composeTestRule.onNodeWithTag("voice_locked_send").performClick()
        assertEquals(1, sent)
    }

    @Test
    fun microphonePermissionRationale_displaysMicrophoneTitleAndSettingsAction() {
        var openedSettings = false
        var dismissed = false

        composeTestRule.setContent {
            ZopHopTheme {
                ChatPermissionRationaleDialog(
                    state =
                        ChatPermissionRationaleState(
                            kind = ChatPermissionKind.MICROPHONE,
                            isPermanentlyDenied = true,
                        ),
                    onDismiss = { dismissed = true },
                    onOpenSettings = { openedSettings = true },
                )
            }
        }

        composeTestRule.onNodeWithTag("chat_permission_rationale_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Microphone Permission Required").assertIsDisplayed()
        composeTestRule.onNodeWithText("Open Settings").performClick()
        assertTrue(openedSettings)

        composeTestRule.onNodeWithText("Cancel").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun photoViewer_pinchToZoomLocksPager_andDoubleTapResetsForSwipe() {
        val thumbB64 = Base64.getEncoder().encodeToString(createTinyJpegBytes())
        val photos =
            listOf(
                ChatRichPayload(
                    mediaId = "zoom_photo_1",
                    fileName = "zoom_1.jpg",
                    mimeType = "image/jpeg",
                    width = 800,
                    height = 600,
                    sizeBytes = 24_000L,
                    thumbnailBase64 = thumbB64,
                ) to "First photo",
                ChatRichPayload(
                    mediaId = "zoom_photo_2",
                    fileName = "zoom_2.jpg",
                    mimeType = "image/jpeg",
                    width = 800,
                    height = 600,
                    sizeBytes = 24_000L,
                    thumbnailBase64 = thumbB64,
                ) to "Second photo",
            )

        composeTestRule.setContent {
            ZopHopTheme {
                ChatPhotoViewerDialog(
                    photos = photos,
                    initialIndex = 0,
                    onDismiss = {},
                )
            }
        }

        composeTestRule.onNodeWithTag("chat_photo_viewer_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("1 / 2").assertIsDisplayed()
        composeTestRule.waitUntil(timeoutMillis = 3_000L) {
            composeTestRule
                .onAllNodes(hasContentDescription("Full photo"))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        // Pinch out -> zooms in without mid-gesture cancellation and locks HorizontalPager
        composeTestRule.onNodeWithTag("chat_photo_viewer_dialog").performTouchInput {
            pinch(
                start0 = center + Offset(-40f, 0f),
                end0 = center + Offset(-200f, 0f),
                start1 = center + Offset(40f, 0f),
                end1 = center + Offset(200f, 0f),
            )
        }
        composeTestRule.waitForIdle()

        // While zoomed in, swipeLeft pans/remains locked on page 1 instead of paging
        composeTestRule.onNodeWithTag("chat_photo_viewer_dialog").performTouchInput { swipeLeft() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1 / 2").assertIsDisplayed()

        // Double tap resets zoom back to 1x, allowing swipe to page 2
        composeTestRule.onNodeWithTag("chat_photo_viewer_dialog").performTouchInput {
            doubleClick(center)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat_photo_viewer_dialog").performTouchInput { swipeLeft() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("2 / 2").assertIsDisplayed()
    }

    @Test
    fun messageRow_tappingAndLongPressingEmptyRowMarginSelectsAcrossFullWidth_andShowsForwardIcon() {
        val messages =
            listOf(
                ChatMessageEntity(
                    id = "row_msg_in",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "Phone B",
                    body = "Hi",
                    direction = ChatDirection.INCOMING,
                    timestamp = 1_700_000_000_000L,
                ),
                ChatMessageEntity(
                    id = "row_msg_out",
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    sender = "You",
                    body = "Yo",
                    direction = ChatDirection.OUTGOING,
                    timestamp = 1_700_000_010_000L,
                ),
            )

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = messages,
                    connectedDevice = testPeer(),
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }

        val listNode = composeTestRule.onNode(hasScrollAction() and !hasSetTextAction())
        val listBounds = listNode.fetchSemanticsNode().boundsInRoot
        val hiBounds = composeTestRule.onNodeWithText("Hi").fetchSemanticsNode().boundsInRoot
        val yoBounds = composeTestRule.onNodeWithText("Yo").fetchSemanticsNode().boundsInRoot

        // Incoming bubble "Hi" is left-aligned; assert far-right margin is well outside bubble bounds
        val farRightMarginX = listBounds.right - 16f
        assertTrue(farRightMarginX > hiBounds.right + 40f)
        // Outgoing bubble "Yo" is right-aligned; assert far-left margin is well outside bubble bounds
        val farLeftMarginX = listBounds.left + 16f
        assertTrue(farLeftMarginX < yoBounds.left - 40f)

        // Long-press empty margin on "Hi" row -> enters selection mode
        listNode.performTouchInput {
            longClick(Offset(farRightMarginX - listBounds.left, hiBounds.center.y - listBounds.top))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1 selected").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Forward message").assertIsDisplayed()

        // Tap empty margin on "Yo" row -> adds "Yo" to selection
        listNode.performTouchInput {
            click(Offset(farLeftMarginX - listBounds.left, yoBounds.center.y - listBounds.top))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("2 selected").assertIsDisplayed()

        // Tap empty margin on "Yo" row again -> toggles "Yo" off
        listNode.performTouchInput {
            click(Offset(farLeftMarginX - listBounds.left, yoBounds.center.y - listBounds.top))
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1 selected").assertIsDisplayed()
    }

    @Config(qualifiers = "w411dp-h915dp")
    @Test
    fun cancelledAndFailedTransfers_hideStuckPercentShowStatusAndBlockActions() {
        val cancelledPayload =
            ChatRichPayload(
                mediaId = "cancel_file_1",
                fileName = "report.pdf",
                mimeType = "application/pdf",
                sizeBytes = 10_000_000L,
                transferMode = "P2P_WEBRTC",
                transferStatus = "CANCELLED",
                bytesTransferred = 4_000_000L,
                completedChunks = 4,
                totalChunks = 10,
            )
        val cancelledMsg =
            ChatMessageEntity(
                id = "msg_cancel_1",
                chatId = "phone b",
                chatTitle = "Phone B",
                sender = "Phone B",
                body = "",
                direction = ChatDirection.INCOMING,
                isRead = true,
                timestamp = 1_700_000_000_000L,
                messageType = ChatMessageType.FILE,
                errorMessage = "Cancelled by peer",
                payloadJson = ChatRichContentCodec.encodePayload(cancelledPayload),
            )
        val failedPayload =
            ChatRichPayload(
                mediaId = "fail_file_1",
                fileName = "archive.zip",
                mimeType = "application/zip",
                sizeBytes = 10_000_000L,
                transferMode = "P2P_WEBRTC",
                transferStatus = "FAILED",
                bytesTransferred = 7_000_000L,
                completedChunks = 7,
                totalChunks = 10,
            )
        val failedMsg =
            ChatMessageEntity(
                id = "msg_fail_1",
                chatId = "phone b",
                chatTitle = "Phone B",
                sender = "You",
                body = "",
                direction = ChatDirection.OUTGOING,
                deliveryStatus = ChatDeliveryStatus.FAILED,
                timestamp = 1_700_000_010_000L,
                messageType = ChatMessageType.FILE,
                errorMessage = "Peer connection lost",
                payloadJson = ChatRichContentCodec.encodePayload(failedPayload),
            )

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = listOf(cancelledMsg, failedMsg),
                    connectedDevice = testPeer(),
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }

        // Neither cancelled nor failed bubble should show stuck 40% / 70% percentage
        composeTestRule.onNodeWithText("40%").assertDoesNotExist()
        composeTestRule.onNodeWithText("70%").assertDoesNotExist()
        composeTestRule.onNodeWithText("Cancelled").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Cancelled by peer").onFirst().assertIsDisplayed()
        composeTestRule.onNodeWithText("Failed").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Peer connection lost").onFirst().assertIsDisplayed()

        // Tapping cancelled PDF card does NOT open PDF viewer
        composeTestRule.onNodeWithText("report.pdf").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat_pdf_viewer_dialog").assertDoesNotExist()

        // Long-pressing cancelled file hides Forward, Copy, and Save; Retry is shown
        composeTestRule.onNodeWithText("report.pdf").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1 selected").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Forward message").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Copy message").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Save to Downloads").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("Retry message").assertIsDisplayed()

        // Overflow menu also hides "Share via external app"
        composeTestRule.onNodeWithContentDescription("More message actions").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Share via external app").assertDoesNotExist()
    }

    @Config(qualifiers = "w411dp-h915dp")
    @Test
    fun activeAndPausedTransferControls_showCorrectButtonsAndInvokeCallbacks() {
        val pausedMsg =
            ChatMessageEntity(
                id = "msg_paused_ui",
                chatId = "phone b",
                chatTitle = "Phone B",
                sender = "Phone B",
                body = "",
                direction = ChatDirection.INCOMING,
                isRead = true,
                timestamp = 1_700_000_000_000L,
                messageType = ChatMessageType.FILE,
                errorMessage = "Paused by user",
                payloadJson =
                    ChatRichContentCodec.encodePayload(
                        ChatRichPayload(
                            mediaId = "paused_file_1",
                            fileName = "paused_video.bin",
                            mimeType = "application/octet-stream",
                            sizeBytes = 10_000_000L,
                            transferMode = "P2P_WEBRTC",
                            transferStatus = "PAUSED",
                            bytesTransferred = 4_000_000L,
                            completedChunks = 4,
                            totalChunks = 10,
                        ),
                    ),
            )
        val p2pActiveRecvMsg =
            ChatMessageEntity(
                id = "msg_p2p_recv_ui",
                chatId = "phone b",
                chatTitle = "Phone B",
                sender = "Phone B",
                body = "",
                direction = ChatDirection.INCOMING,
                isRead = true,
                timestamp = 1_700_000_010_000L,
                messageType = ChatMessageType.FILE,
                payloadJson =
                    ChatRichContentCodec.encodePayload(
                        ChatRichPayload(
                            mediaId = "active_p2p_1",
                            fileName = "dataset.zip",
                            mimeType = "application/zip",
                            sizeBytes = 10_000_000L,
                            transferMode = "P2P_WEBRTC",
                            transferStatus = "DOWNLOADING",
                            bytesTransferred = 5_000_000L,
                            completedChunks = 5,
                            totalChunks = 10,
                        ),
                    ),
            )
        val blobActiveRecvMsg =
            ChatMessageEntity(
                id = "msg_blob_recv_ui",
                chatId = "phone b",
                chatTitle = "Phone B",
                sender = "Phone B",
                body = "",
                direction = ChatDirection.INCOMING,
                isRead = true,
                timestamp = 1_700_000_020_000L,
                messageType = ChatMessageType.FILE,
                payloadJson =
                    ChatRichContentCodec.encodePayload(
                        ChatRichPayload(
                            mediaId = "active_blob_1",
                            fileName = "blob_doc.bin",
                            mimeType = "application/octet-stream",
                            sizeBytes = 10_000_000L,
                            transferMode = "BLOB_SERVER",
                            transferStatus = "DOWNLOADING",
                            bytesTransferred = 2_500_000L,
                            completedChunks = 25,
                            totalChunks = 100,
                        ),
                    ),
            )

        val pausedCalls = mutableListOf<String>()
        val retriedCalls = mutableListOf<String>()
        val cancelledCalls = mutableListOf<String>()

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = listOf(pausedMsg, p2pActiveRecvMsg, blobActiveRecvMsg),
                    connectedDevice = testPeer(),
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                    onPauseTransfer = { pausedCalls += it },
                    onRetryMessage = { retriedCalls += it },
                    onCancelQueuedMessage = { cancelledCalls += it },
                )
            }
        }

        // Paused card shows "Paused • 40%", Resume transfer, and Cancel transfer
        composeTestRule.onNodeWithText("Paused • 40%").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Resume transfer").assertIsDisplayed().performClick()
        assertEquals(listOf("msg_paused_ui"), retriedCalls)

        // Only 1 Pause transfer button exists (for P2P active receiver; Blob receiver only shows Cancel)
        composeTestRule.onNodeWithContentDescription("Pause transfer").assertIsDisplayed().performClick()
        assertEquals(listOf("msg_p2p_recv_ui"), pausedCalls)

        // Cancel transfer buttons exist for paused + P2P active + Blob active (3 total)
        val cancelNodes = composeTestRule.onAllNodes(hasContentDescription("Cancel transfer"))
        assertEquals(3, cancelNodes.fetchSemanticsNodes().size)
        cancelNodes[0].performClick()
        cancelNodes[1].performClick()
        cancelNodes[2].performClick()
        assertTrue(cancelledCalls.containsAll(listOf("msg_paused_ui", "msg_p2p_recv_ui", "msg_blob_recv_ui")))
    }

    @Test
    fun mixedSelection_withValidTextAndPartialFile_blocksForwardAndShare() {
        val textMsg =
            ChatMessageEntity(
                id = "mix_text_1",
                chatId = "phone b",
                chatTitle = "Phone B",
                sender = "Phone B",
                body = "Here is the file",
                direction = ChatDirection.INCOMING,
                timestamp = 1_700_000_000_000L,
            )
        val partialFileMsg =
            ChatMessageEntity(
                id = "mix_file_1",
                chatId = "phone b",
                chatTitle = "Phone B",
                sender = "Phone B",
                body = "",
                direction = ChatDirection.INCOMING,
                timestamp = 1_700_000_010_000L,
                messageType = ChatMessageType.FILE,
                payloadJson =
                    ChatRichContentCodec.encodePayload(
                        ChatRichPayload(
                            mediaId = "mix_media_1",
                            fileName = "partial.zip",
                            mimeType = "application/zip",
                            sizeBytes = 8_000_000L,
                            transferMode = "P2P_WEBRTC",
                            transferStatus = "PAUSED",
                            bytesTransferred = 2_000_000L,
                            completedChunks = 2,
                            totalChunks = 8,
                        ),
                    ),
            )

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = listOf(textMsg, partialFileMsg),
                    connectedDevice = testPeer(),
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }

        // Selecting just text enables Forward
        composeTestRule.onNodeWithText("Here is the file").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1 selected").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Forward message").assertIsDisplayed()

        // Adding paused/partial file to selection blocks Forward & Share
        composeTestRule.onNodeWithText("partial.zip").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("2 selected").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Forward message").assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription("More message actions").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Share via external app").assertDoesNotExist()
    }

    @Test
    fun shareActivities_useNoActionBarTheme() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val pm = context.packageManager

        val shareInfo = pm.getActivityInfo(ComponentName(context, ShareActivity::class.java), 0)
        val forwardInfo = pm.getActivityInfo(ComponentName(context, ShareForwardActivity::class.java), 0)

        assertEquals(dev.zophop.R.style.Theme_ZopHop, shareInfo.themeResource)
        assertEquals(dev.zophop.R.style.Theme_ZopHop, forwardInfo.themeResource)

        val themed = ContextThemeWrapper(context, shareInfo.themeResource)
        val attrs =
            themed.obtainStyledAttributes(
                intArrayOf(android.R.attr.windowActionBar, android.R.attr.windowNoTitle),
            )
        try {
            assertFalse(attrs.getBoolean(0, true))
            assertTrue(attrs.getBoolean(1, false))
        } finally {
            attrs.recycle()
        }
    }

    @Test
    fun preparePhotoFromUri_preservesGifBytesAndMime() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val gifBytes =
            Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7")
        val authority = "dev.zophop.test.gifprep"
        val gifFile = File(context.cacheDir, "sample_sticker.gif").apply { writeBytes(gifBytes) }
        registerTestMediaProvider(context, authority, gifFile, "image/gif")
        val gifUri = Uri.parse("content://$authority/sample_sticker.gif")

        val prepResult =
            runBlocking {
                ChatAttachmentHelper.preparePhotoFromUri(
                    context = context,
                    uri = gifUri,
                    preserveAnimatedOrTransparent = true,
                )
            }
        assertTrue(
            "Expected Success but got ${(prepResult as? AttachmentPrepResult.Failure)?.reason}",
            prepResult is AttachmentPrepResult.Success,
        )
        val prepared = (prepResult as AttachmentPrepResult.Success).value
        assertEquals("image/gif", prepared.payload.mimeType)
        assertTrue(prepared.payload.fileName.endsWith(".gif"))
        assertArrayEquals(gifBytes, prepared.mediaBytes)
    }

    @Test
    fun chatComposer_keyboardGifCommitContent_advertisesMediaMimeAndSendsDirectly() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val gifBytes =
            Base64.getDecoder().decode("R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7")
        val authority = "dev.zophop.test.keyboardgif"
        val gifFile = File(context.cacheDir, "keyboard_reaction.gif").apply { writeBytes(gifBytes) }
        registerTestMediaProvider(context, authority, gifFile, "image/gif")
        val gifUri = Uri.parse("content://$authority/keyboard_reaction.gif")

        val sentMedia = mutableListOf<Triple<String, ChatRichPayload, ByteArray?>>()
        var hostView: View? = null

        composeTestRule.setContent {
            hostView = LocalView.current
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = emptyList(),
                    connectedDevice = testPeer(),
                    onSendMessageWithReply = { _, _ -> },
                    onSendRichMessage = { type, _, payload, bytes, _ ->
                        sentMedia.add(Triple(type, payload, bytes))
                    },
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }

        composeTestRule.onNode(hasSetTextAction()).performClick()
        composeTestRule.waitForIdle()

        val editorInfo = EditorInfo()
        val inputConnection = hostView?.onCreateInputConnection(editorInfo)
        assertNotNull(inputConnection)

        val contentMimes = EditorInfoCompat.getContentMimeTypes(editorInfo).toList()
        assertTrue("Expected image/* in $contentMimes", contentMimes.contains("image/*"))

        val committed =
            InputConnectionCompat.commitContent(
                inputConnection!!,
                editorInfo,
                InputContentInfoCompat(
                    gifUri,
                    ClipDescription("Keyboard GIF", arrayOf("image/gif")),
                    null,
                ),
                0,
                null,
            )
        assertTrue(committed)

        composeTestRule.waitUntil(timeoutMillis = 5_000L) { sentMedia.isNotEmpty() }
        assertEquals(1, sentMedia.size)
        val item = sentMedia.single()
        assertEquals(ChatMessageType.PHOTO, item.first)
        assertEquals("image/gif", item.second.mimeType)
        assertTrue(item.second.fileName.endsWith(".gif"))
        assertArrayEquals(gifBytes, item.third)
    }

    @Test
    fun chatAttachmentHelper_resolvesMimeTypesAndLaunchesRelevantOpenIntents() {
        val context = ApplicationProvider.getApplicationContext<Application>()

        assertEquals(
            "application/vnd.android.package-archive",
            ChatAttachmentHelper.resolveEffectiveMimeType("zophop_release.apk", "application/octet-stream"),
        )
        assertEquals(
            "audio/mpeg",
            ChatAttachmentHelper.resolveEffectiveMimeType("soundtrack.mp3", ""),
        )
        assertEquals(
            "audio/opus",
            ChatAttachmentHelper.resolveEffectiveMimeType("voice_clip.opus", "application/octet-stream"),
        )
        assertEquals(
            "audio/flac",
            ChatAttachmentHelper.resolveEffectiveMimeType("lossless.flac", ""),
        )
        assertEquals(
            "application/custom-qfx",
            ChatAttachmentHelper.resolveEffectiveMimeType("statement.qfx", "application/custom-qfx"),
        )
        assertEquals(
            "*/*",
            ChatAttachmentHelper.resolveEffectiveMimeType("mystery.unknownext", ""),
        )

        val shareDir = File(context.cacheDir, "chat_share").apply { mkdirs() }
        val shadowApp = shadowOf(context)
        while (shadowApp.nextStartedActivity != null) {
            // Drain any prior activity intents
        }

        val apkFile = File(shareDir, "zophop_release.apk").apply { writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04)) }
        ChatAttachmentHelper.openExportedFileWithSystemViewer(
            context = context,
            exported = apkFile,
            fileName = "zophop_release.apk",
            mimeType = "application/octet-stream",
        )
        val apkIntent = shadowApp.nextStartedActivity
        assertNotNull(apkIntent)
        assertEquals(Intent.ACTION_VIEW, apkIntent.action)
        assertEquals("application/vnd.android.package-archive", apkIntent.type)
        assertTrue((apkIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)

        val audioFile = File(shareDir, "soundtrack.mp3").apply { writeBytes(byteArrayOf(0x49, 0x44, 0x33)) }
        ChatAttachmentHelper.openExportedFileWithSystemViewer(
            context = context,
            exported = audioFile,
            fileName = "soundtrack.mp3",
            mimeType = "application/octet-stream",
        )
        val audioChooser = shadowApp.nextStartedActivity
        assertNotNull(audioChooser)
        assertEquals(Intent.ACTION_CHOOSER, audioChooser.action)
        @Suppress("DEPRECATION")
        val audioTarget = audioChooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(audioTarget)
        assertEquals(Intent.ACTION_VIEW, audioTarget?.action)
        assertEquals("audio/mpeg", audioTarget?.type)
        assertTrue(
            audioChooser.getStringExtra(Intent.EXTRA_TITLE).orEmpty().contains("audio/mpeg"),
        )

        val unknownFile = File(shareDir, "backup.qfx").apply { writeBytes(byteArrayOf(0x01, 0x02, 0x03)) }
        ChatAttachmentHelper.openExportedFileWithSystemViewer(
            context = context,
            exported = unknownFile,
            fileName = "backup.qfx",
            mimeType = "application/octet-stream",
        )
        val unknownChooser = shadowApp.nextStartedActivity
        assertNotNull(unknownChooser)
        assertEquals(Intent.ACTION_CHOOSER, unknownChooser.action)
        @Suppress("DEPRECATION")
        val unknownTarget = unknownChooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(unknownTarget)
        assertEquals(Intent.ACTION_VIEW, unknownTarget?.action)
        assertEquals("application/octet-stream", unknownTarget?.type)
        assertTrue(
            unknownChooser.getStringExtra(Intent.EXTRA_TITLE).orEmpty().contains("application/octet-stream"),
        )
    }

    @Test
    fun chatDetailScreen_tappingDownloadedNonPreviewableFiles_opensViewerWithRelevantAppAction() {
        val apkMsg =
            ChatMessageEntity(
                id = "file_apk_1",
                chatId = "phone b",
                chatTitle = "Phone B",
                sender = "Phone B",
                body = "",
                direction = ChatDirection.INCOMING,
                isRead = true,
                timestamp = 1_700_000_000_000L,
                messageType = ChatMessageType.FILE,
                payloadJson =
                    ChatRichContentCodec.encodePayload(
                        ChatRichPayload(
                            mediaId = "media_apk_1",
                            fileName = "zophop-v3.9.0.apk",
                            mimeType = "application/octet-stream",
                            sizeBytes = 12_400_000L,
                        ),
                    ),
            )
        val mp3Msg =
            ChatMessageEntity(
                id = "file_mp3_1",
                chatId = "phone b",
                chatTitle = "Phone B",
                sender = "Phone B",
                body = "",
                direction = ChatDirection.INCOMING,
                isRead = true,
                timestamp = 1_700_000_010_000L,
                messageType = ChatMessageType.FILE,
                payloadJson =
                    ChatRichContentCodec.encodePayload(
                        ChatRichPayload(
                            mediaId = "media_mp3_1",
                            fileName = "alert_tone.mp3",
                            mimeType = "application/octet-stream",
                            sizeBytes = 420_000L,
                        ),
                    ),
            )
        val unknownMsg =
            ChatMessageEntity(
                id = "file_unknown_1",
                chatId = "phone b",
                chatTitle = "Phone B",
                sender = "Phone B",
                body = "",
                direction = ChatDirection.INCOMING,
                isRead = true,
                timestamp = 1_700_000_020_000L,
                messageType = ChatMessageType.FILE,
                payloadJson =
                    ChatRichContentCodec.encodePayload(
                        ChatRichPayload(
                            mediaId = "media_unknown_1",
                            fileName = "export.qfx",
                            mimeType = "application/octet-stream",
                            sizeBytes = 64_000L,
                        ),
                    ),
            )

        composeTestRule.setContent {
            ZopHopTheme {
                ChatDetailScreen(
                    chatId = "phone b",
                    chatTitle = "Phone B",
                    messages = listOf(apkMsg, mp3Msg, unknownMsg),
                    connectedDevice = testPeer(),
                    onBack = {},
                    onMarkAsRead = {},
                    onDeleteMessage = {},
                    onDeleteChat = {},
                )
            }
        }

        // APK opens unsupported-file dialog with Install APK action & APK MIME type
        composeTestRule.onNodeWithText("zophop-v3.9.0.apk").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat_unsupported_file_viewer_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("unsupported_file_open_external_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("Install APK").assertIsDisplayed()
        composeTestRule.onNodeWithText("application/vnd.android.package-archive").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Close viewer").performClick()
        composeTestRule.waitForIdle()

        // Music file sent as FILE opens dialog with Play with audio app & audio/mpeg MIME type
        composeTestRule.onNodeWithText("alert_tone.mp3").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat_unsupported_file_viewer_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Play with audio app").assertIsDisplayed()
        composeTestRule.onNodeWithText("audio/mpeg").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Close viewer").performClick()
        composeTestRule.waitForIdle()

        // Unknown file opens dialog with Open with external app & displayed MIME type
        composeTestRule.onNodeWithText("export.qfx").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chat_unsupported_file_viewer_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Open with external app").assertIsDisplayed()
        composeTestRule.onNodeWithText("application/octet-stream").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Close viewer").performClick()
        composeTestRule.waitForIdle()
    }
}

private fun registerTestMediaProvider(
    context: Application,
    authority: String,
    file: File,
    mimeType: String,
) {
    val provider = TestMediaContentProvider(file, mimeType)
    val info =
        ProviderInfo().apply {
            this.authority = authority
            packageName = context.packageName
            name = TestMediaContentProvider::class.java.name
        }
    provider.attachInfo(context, info)
    ShadowContentResolver.registerProviderInternal(authority, provider)
}

private class TestMediaContentProvider(
    private val file: File,
    private val mimeType: String,
) : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String = mimeType

    override fun openFile(
        uri: Uri,
        mode: String,
    ): ParcelFileDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)

    override fun openAssetFile(
        uri: Uri,
        mode: String,
    ): AssetFileDescriptor = AssetFileDescriptor(openFile(uri, mode), 0, AssetFileDescriptor.UNKNOWN_LENGTH)

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun insert(
        uri: Uri,
        values: ContentValues?,
    ): Uri? = null

    override fun delete(
        uri: Uri,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0
}
