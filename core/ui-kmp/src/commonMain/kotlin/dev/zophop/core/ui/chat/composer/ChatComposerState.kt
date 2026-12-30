package dev.zophop.core.ui.chat.composer

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.zophop.data.ChatMessageEntity

/**
 * Single source of truth for composer UI state across Android and Desktop.
 * Coordinates IME vs bottom panels, integrated banners (edit/reply/processing),
 * collapsible live preview strip, format trays, and atomic submission.
 */
@Stable
class ChatComposerState(
    val draft: ComposerDraftPort,
    val previewMode: ComposerPreviewMode = ComposerPreviewMode.LIVE_STRIP,
    private val onRequestFocus: () -> Unit = {},
    private val onRequestKeyboardShow: () -> Unit = {},
    private val onRequestKeyboardHide: () -> Unit = {},
    private val onPanelVisibilityChanged: (panelId: String?) -> Unit = {},
    private val onReplyDismissed: () -> Unit = {},
    private val onEditDismissed: () -> Unit = {},
) {
    var replyTarget: ChatMessageEntity? by mutableStateOf(null)
        private set

    var editingTarget: ChatMessageEntity? by mutableStateOf(null)
        private set

    var processingStatus: ComposerProcessingStatus? by mutableStateOf(null)
        private set

    var activePanelId: String? by mutableStateOf(null)
        private set

    var openTrayIds: Set<String> by mutableStateOf(emptySet())
        private set

    /** Controls whether the live markdown preview strip or inline preview is expanded. */
    var isPreviewOpen: Boolean by mutableStateOf(previewMode == ComposerPreviewMode.LIVE_STRIP)
        private set

    /** Cached soft-keyboard height in pixels so bottom panels match IME height with zero jump. */
    var lastImeHeightPx: Int by mutableIntStateOf(0)
        private set

    /** Current soft-keyboard bottom inset in pixels (updated from platform WindowInsets). */
    var currentImeBottomPx: Int by mutableIntStateOf(0)
        private set

    var isHoldRecording: Boolean by mutableStateOf(false)
    val holdCancelFraction = mutableFloatStateOf(0f)
    val holdLockFraction = mutableFloatStateOf(0f)

    private var savedDraftBeforeEdit: String? = null
    private var lastSyncedEditId: String? = null

    val isEditing: Boolean get() = editingTarget != null

    val isFormatTrayOpen: Boolean get() = TRAY_MARKDOWN in openTrayIds

    /** Synchronizes external reply target into composer state without restarting animations. */
    fun syncReplyTarget(target: ChatMessageEntity?) {
        replyTarget = target
    }

    /**
     * Synchronizes external edit target into composer state.
     * Preserves any pre-existing unsent draft so cancelling edit restores it seamlessly.
     */
    fun syncEditingTarget(
        target: ChatMessageEntity?,
        populateDraft: Boolean = true,
    ) {
        val prevId = lastSyncedEditId
        val nextId = target?.id
        editingTarget = target
        if (nextId != null && nextId != prevId) {
            if (prevId == null) {
                savedDraftBeforeEdit = draft.text.toString().takeIf { it.isNotEmpty() }
            }
            if (populateDraft) {
                draft.replaceAll(target.body, target.body.length, target.body.length)
            }
            onRequestFocus()
            onRequestKeyboardShow()
        } else if (nextId == null && prevId != null) {
            savedDraftBeforeEdit = null
        }
        lastSyncedEditId = nextId
    }

    fun syncProcessingStatus(status: ComposerProcessingStatus?) {
        processingStatus = status
    }

    fun updateImeBottomPx(
        imeBottomPx: Int,
        minCacheThresholdPx: Int,
    ) {
        currentImeBottomPx = imeBottomPx.coerceAtLeast(0)
        if (imeBottomPx >= minCacheThresholdPx) {
            lastImeHeightPx = imeBottomPx
        }
    }

    /** Opens a bottom panel while hiding the system keyboard cleanly. */
    fun openPanel(panelId: String) {
        if (activePanelId == panelId) return
        onRequestKeyboardHide()
        activePanelId = panelId
        onPanelVisibilityChanged(panelId)
    }

    fun togglePanel(panelId: String) {
        if (activePanelId == panelId) {
            switchToKeyboard()
        } else {
            openPanel(panelId)
        }
    }

    fun closePanel() {
        if (activePanelId == null) return
        activePanelId = null
        onPanelVisibilityChanged(null)
    }

    fun switchToKeyboard() {
        val hadPanel = activePanelId != null
        activePanelId = null
        if (hadPanel) {
            onPanelVisibilityChanged(null)
        }
        onRequestFocus()
        onRequestKeyboardShow()
    }

    fun onEditorTapped() {
        if (activePanelId != null) {
            activePanelId = null
            onPanelVisibilityChanged(null)
            onRequestKeyboardShow()
        }
    }

    fun toggleTray(
        trayId: String,
        requestFocus: Boolean = true,
    ) {
        openTrayIds =
            if (trayId in openTrayIds) {
                openTrayIds - trayId
            } else {
                openTrayIds + trayId
            }
        if (requestFocus) {
            onRequestFocus()
        }
    }

    fun closeTray(trayId: String) {
        if (trayId in openTrayIds) {
            openTrayIds = openTrayIds - trayId
        }
    }

    fun togglePreview() {
        isPreviewOpen = !isPreviewOpen
        if (!isPreviewOpen) {
            onRequestFocus()
        }
    }

    fun updatePreviewOpen(open: Boolean) {
        isPreviewOpen = open
    }

    fun requestFocus() {
        onRequestFocus()
    }

    fun resetHoldProgress() {
        holdCancelFraction.floatValue = 0f
        holdLockFraction.floatValue = 0f
    }

    fun dismissReply() {
        replyTarget = null
        onReplyDismissed()
    }

    fun cancelEdit() {
        val restore = savedDraftBeforeEdit
        savedDraftBeforeEdit = null
        lastSyncedEditId = null
        editingTarget = null
        if (restore != null) {
            draft.replaceAll(restore, restore.length, restore.length)
        } else {
            draft.clear()
        }
        onEditDismissed()
    }

    /**
     * Atomically clears draft, format tray, and context header and invokes [onSubmit].
     * Prevents simultaneous competing animations on the send frame.
     */
    fun submitText(onSubmit: (ComposerSubmission) -> Unit): Boolean {
        val textToSend = draft.text.toString().trim()
        if (textToSend.isBlank()) return false

        val currentEdit = editingTarget
        val currentReply = replyTarget

        draft.clear()
        openTrayIds = openTrayIds - TRAY_MARKDOWN
        if (previewMode == ComposerPreviewMode.INLINE_TOGGLE) {
            isPreviewOpen = false
        }
        savedDraftBeforeEdit = null
        lastSyncedEditId = null

        if (currentEdit != null) {
            editingTarget = null
            onEditDismissed()
            onSubmit(ComposerSubmission.Edit(target = currentEdit, newBody = textToSend))
        } else {
            replyTarget = null
            onReplyDismissed()
            onSubmit(ComposerSubmission.Text(body = textToSend, replyTo = currentReply))
        }
        return true
    }

    fun submitSticker(
        sticker: StickerItem,
        onSubmit: (ComposerSubmission) -> Unit,
    ) {
        val currentReply = replyTarget
        replyTarget = null
        onReplyDismissed()
        onSubmit(ComposerSubmission.Sticker(sticker = sticker, replyTo = currentReply))
    }

    /**
     * Layered back-button handling:
     * panel -> inline preview -> markdown tray -> edit -> reply.
     */
    fun onBackPress(): Boolean =
        when {
            activePanelId != null -> {
                closePanel()
                true
            }
            previewMode == ComposerPreviewMode.INLINE_TOGGLE && isPreviewOpen -> {
                isPreviewOpen = false
                true
            }
            TRAY_MARKDOWN in openTrayIds -> {
                closeTray(TRAY_MARKDOWN)
                true
            }
            editingTarget != null -> {
                cancelEdit()
                true
            }
            replyTarget != null -> {
                dismissReply()
                true
            }
            else -> false
        }

    /** Resolves locked height in pixels for the bottom panel container. */
    fun resolvePanelHeightPx(
        defaultPx: Int,
        minPx: Int,
        maxPx: Int,
    ): Int {
        val basis = if (lastImeHeightPx > 0) lastImeHeightPx else defaultPx
        return basis.coerceIn(minPx, maxPx)
    }

    companion object {
        const val TRAY_MARKDOWN = "markdown"
        const val PANEL_EMOJI = "emoji"
        const val PANEL_STICKERS = "stickers"
        const val TAB_GROUP_MEDIA_INPUT = "media_input"
    }
}
