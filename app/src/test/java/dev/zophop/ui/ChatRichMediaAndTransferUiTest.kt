package dev.zophop.ui

import android.app.Application
import android.content.ClipDescription
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichPayload
import dev.zophop.ui.chats.AttachmentPrepResult
import dev.zophop.ui.chats.AudioPlaybackState
import dev.zophop.ui.chats.AudioRecordingSnapshot
import dev.zophop.ui.chats.ChatAttachmentHelper
import dev.zophop.ui.chats.ChatDetailScreen
import dev.zophop.ui.chats.ChatPermissionKind
import dev.zophop.ui.chats.ChatPermissionRationaleDialog
import dev.zophop.ui.chats.ChatPermissionRationaleState
import dev.zophop.ui.chats.ChatPhotoViewerDialog
import dev.zophop.ui.chats.ChatVoiceLockedComposerBar
import dev.zophop.ui.chats.analyzeEmojiOnlyMessage
import dev.zophop.ui.chats.deleteGraphemeBeforeSelection
import dev.zophop.ui.chats.insertTextAtSelection
import dev.zophop.ui.chats.resetChatComposerSessionsForTesting
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.Base64

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = TestApp::class)
class ChatRichMediaAndTransferUiTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun resetComposerSessions() {
        resetChatComposerSessionsForTesting()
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
                    connectedDevice = testRichChatPeer(),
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
                    connectedDevice = testRichChatPeer(),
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
                    connectedDevice = testRichChatPeer(),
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
                    connectedDevice = testRichChatPeer(),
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
                    connectedDevice = testRichChatPeer(),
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
                    connectedDevice = testRichChatPeer(),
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
        composeTestRule.onNodeWithText("Failed").assertIsDisplayed()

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
                    connectedDevice = testRichChatPeer(),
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
                    connectedDevice = testRichChatPeer(),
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
                    connectedDevice = testRichChatPeer(),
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
                    connectedDevice = testRichChatPeer(),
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
