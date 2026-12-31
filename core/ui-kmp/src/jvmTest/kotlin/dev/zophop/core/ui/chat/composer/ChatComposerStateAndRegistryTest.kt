package dev.zophop.core.ui.chat.composer

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.zophop.data.ChatMessageEntity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChatComposerStateAndRegistryTest {
    private class FakeDraftPort(
        initial: String = "",
    ) : ComposerDraftPort {
        private var value: String = initial
        override val text: CharSequence get() = value
        override var selectionStart: Int = initial.length
            private set
        override var selectionEnd: Int = initial.length
            private set

        override fun replaceAll(
            newText: String,
            selectionStart: Int,
            selectionEnd: Int,
        ) {
            value = newText
            this.selectionStart = selectionStart
            this.selectionEnd = selectionEnd
        }

        override fun insertAtCursor(insertion: String) {
            val s = minOf(selectionStart, selectionEnd).coerceIn(0, value.length)
            val e = maxOf(selectionStart, selectionEnd).coerceIn(0, value.length)
            value = value.replaceRange(s, e, insertion)
            val cursor = s + insertion.length
            selectionStart = cursor
            selectionEnd = cursor
        }

        override fun deletePreviousGrapheme() {
            if (value.isNotEmpty()) {
                value = value.dropLast(1)
                selectionStart = value.length
                selectionEnd = value.length
            }
        }

        override fun clear() {
            value = ""
            selectionStart = 0
            selectionEnd = 0
        }
    }

    private fun testMessage(
        id: String,
        body: String,
    ) = ChatMessageEntity(
        id = id,
        chatId = "chat-1",
        chatTitle = "Peer",
        sender = "Peer",
        body = body,
    )

    @Test
    fun `panel and keyboard are mutually exclusive and cache IME height`() {
        var keyboardHidden = 0
        var keyboardShown = 0
        var focused = 0
        val state =
            ChatComposerState(
                draft = FakeDraftPort(),
                onRequestFocus = { focused++ },
                onRequestKeyboardShow = { keyboardShown++ },
                onRequestKeyboardHide = { keyboardHidden++ },
            )

        state.updateImeBottomPx(imeBottomPx = 780, minCacheThresholdPx = 200)
        assertEquals(780, state.lastImeHeightPx)
        assertEquals(780, state.resolvePanelHeightPx(defaultPx = 600, minPx = 500, maxPx = 900))

        // Transient small inset does not overwrite cached keyboard height
        state.updateImeBottomPx(imeBottomPx = 60, minCacheThresholdPx = 200)
        assertEquals(780, state.lastImeHeightPx)
        assertEquals(780, state.resolvePanelHeightPx(defaultPx = 600, minPx = 500, maxPx = 900))

        // Clamp upper bound
        state.updateImeBottomPx(imeBottomPx = 1400, minCacheThresholdPx = 200)
        assertEquals(900, state.resolvePanelHeightPx(defaultPx = 600, minPx = 500, maxPx = 900))

        state.openPanel(ChatComposerState.PANEL_EMOJI)
        assertEquals(ChatComposerState.PANEL_EMOJI, state.activePanelId)
        assertEquals(1, keyboardHidden)

        state.togglePanel(ChatComposerState.PANEL_STICKERS)
        assertEquals(ChatComposerState.PANEL_STICKERS, state.activePanelId)

        state.togglePanel(ChatComposerState.PANEL_STICKERS)
        assertNull(state.activePanelId)
        assertEquals(1, keyboardShown)
        assertEquals(1, focused)
    }

    @Test
    fun `edit mode preserves prior draft and restores on cancel`() {
        val draft = FakeDraftPort("unsent draft")
        var dismissed = false
        val state =
            ChatComposerState(
                draft = draft,
                onEditDismissed = { dismissed = true },
            )
        val original = testMessage(id = "m1", body = "original message")

        state.syncEditingTarget(original)
        assertTrue(state.isEditing)
        assertEquals("original message", draft.text.toString())

        state.cancelEdit()
        assertFalse(state.isEditing)
        assertTrue(dismissed)
        assertEquals("unsent draft", draft.text.toString())
    }

    @Test
    fun `submitText atomically clears draft tray and reply context`() {
        val draft = FakeDraftPort("**hello**")
        var replyDismissed = false
        val submitted = mutableListOf<ComposerSubmission>()
        val state =
            ChatComposerState(
                draft = draft,
                onReplyDismissed = { replyDismissed = true },
            )
        val reply = testMessage("r1", "hi")
        state.syncReplyTarget(reply)
        state.toggleTray(ChatComposerState.TRAY_MARKDOWN, requestFocus = false)
        assertTrue(state.isFormatTrayOpen)

        val ok = state.submitText { submitted += it }
        assertTrue(ok)
        assertEquals("", draft.text.toString())
        assertFalse(state.isFormatTrayOpen)
        assertNull(state.replyTarget)
        assertTrue(replyDismissed)

        val textSubmission = assertIs<ComposerSubmission.Text>(submitted.single())
        assertEquals("**hello**", textSubmission.body)
        assertEquals("r1", textSubmission.replyTo?.id)
    }

    @Test
    fun `onBackPress dismisses layers in order`() {
        val state = ChatComposerState(draft = FakeDraftPort("abc"), previewMode = ComposerPreviewMode.INLINE_TOGGLE)
        state.syncReplyTarget(testMessage("r1", "reply"))
        state.syncEditingTarget(testMessage("e1", "edit"))
        state.toggleTray(ChatComposerState.TRAY_MARKDOWN, requestFocus = false)
        state.updatePreviewOpen(true)
        state.openPanel(ChatComposerState.PANEL_EMOJI)

        assertTrue(state.onBackPress())
        assertNull(state.activePanelId)

        assertTrue(state.onBackPress())
        assertFalse(state.isPreviewOpen)

        assertTrue(state.onBackPress())
        assertFalse(state.isFormatTrayOpen)

        assertTrue(state.onBackPress())
        assertNull(state.editingTarget)

        assertTrue(state.onBackPress())
        assertNull(state.replyTarget)

        assertFalse(state.onBackPress())
    }

    @Test
    fun `registry orders banners by priority and enforces capabilities`() {
        val editBanner =
            object : ComposerContextBanner {
                override val id = "edit"
                override val slotKey = "edit:1"

                @Composable
                override fun Content(
                    style: ChatComposerStyle,
                    onDismiss: () -> Unit,
                    modifier: Modifier,
                ) = Unit
            }
        val replyBanner =
            object : ComposerContextBanner {
                override val id = "reply"
                override val slotKey = "reply:1"

                @Composable
                override fun Content(
                    style: ChatComposerStyle,
                    onDismiss: () -> Unit,
                    modifier: Modifier,
                ) = Unit
            }
        val registry =
            ChatComposerRegistry(
                bannerProviders =
                    listOf(
                        object : ComposerContextBannerProvider {
                            override val id = "reply_provider"
                            override val priority = 50
                            override val requiredCapability = ComposerCapability.REPLY_MESSAGE

                            override fun resolve(state: ChatComposerState) =
                                state.replyTarget?.let { replyBanner }
                        },
                        object : ComposerContextBannerProvider {
                            override val id = "edit_provider"
                            override val priority = 100
                            override val requiredCapability = ComposerCapability.EDIT_MESSAGE

                            override fun resolve(state: ChatComposerState) =
                                state.editingTarget?.let { editBanner }
                        },
                    ),
            )
        val state = ChatComposerState(draft = FakeDraftPort())
        state.syncReplyTarget(testMessage("r1", "reply"))
        state.syncEditingTarget(testMessage("e1", "edit"))

        val allCaps = ChatComposerCapabilities()
        assertEquals("edit", registry.activeBanner(state, allCaps)?.id)

        val noEditCaps = ChatComposerCapabilities(allowed = setOf(ComposerCapability.REPLY_MESSAGE))
        assertEquals("reply", registry.activeBanner(state, noEditCaps)?.id)
    }

    @Test
    fun `in memory sticker provider deduplicates and caps recents`() {
        val s1 = StickerItem("s1", "One", "image/webp", "uri://1", previewEmoji = "🔥")
        val s2 = StickerItem("s2", "Two", "image/webp", "uri://2", previewEmoji = "🎉")
        val s3 = StickerItem("s3", "Three", "image/webp", "uri://3", previewEmoji = "❤️")
        val provider = InMemoryStickerPackProvider(maxRecents = 2)

        provider.onStickerUsed(s1)
        provider.onStickerUsed(s2)
        provider.onStickerUsed(s1)
        assertEquals(listOf("s1", "s2"), provider.recentStickers.value.map { it.id })

        provider.onStickerUsed(s3)
        assertEquals(listOf("s3", "s1"), provider.recentStickers.value.map { it.id })
    }
}
