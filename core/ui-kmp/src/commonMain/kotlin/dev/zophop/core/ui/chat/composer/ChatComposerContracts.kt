package dev.zophop.core.ui.chat.composer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEvent
import dev.zophop.data.ChatMessageEntity

/**
 * Base contract for every modular composer plugin.
 */
@Stable
interface ComposerPlugin {
    val id: String
    val requiredCapability: ComposerCapability? get() = null
    val priority: Int get() = 0
}

/**
 * Platform-agnostic draft editing port.
 * Adapts Compose Foundation `TextFieldState` on Android and `TextFieldValue` on Desktop.
 */
@Stable
interface ComposerDraftPort {
    val text: CharSequence
    val selectionStart: Int
    val selectionEnd: Int
    val isBlank: Boolean get() = text.isBlank()
    val isNotEmpty: Boolean get() = text.isNotEmpty()
    val hasSelection: Boolean get() = selectionStart != selectionEnd

    fun replaceAll(
        newText: String,
        selectionStart: Int = newText.length,
        selectionEnd: Int = newText.length,
    )

    fun insertAtCursor(insertion: String)

    fun deletePreviousGrapheme()

    fun clear()
}

/**
 * Sealed output emitted by the composer on send, save-edit, sticker pick, or rich intake.
 */
@Immutable
sealed interface ComposerSubmission {
    data class Text(
        val body: String,
        val replyTo: ChatMessageEntity? = null,
    ) : ComposerSubmission

    data class Edit(
        val target: ChatMessageEntity,
        val newBody: String,
    ) : ComposerSubmission

    data class Sticker(
        val sticker: StickerItem,
        val replyTo: ChatMessageEntity? = null,
    ) : ComposerSubmission

    data class RichContent(
        val contentType: String,
        val payload: Any,
        val replyTo: ChatMessageEntity? = null,
    ) : ComposerSubmission
}

/**
 * Processing progress status displayed inside the unified composer header slot.
 */
@Immutable
data class ComposerProcessingStatus(
    val label: String,
    val detail: String? = null,
    val progress: Float? = null,
    val isIndeterminate: Boolean = progress == null,
    val onCancel: () -> Unit = {},
)

/**
 * Context header rendered INSIDE the unified composer card above the input row.
 * Examples: Edit message, Reply quote, Attachment processing status.
 */
@Immutable
interface ComposerContextBanner {
    val id: String

    /** Stable transition key so Reply <-> Edit crossfade smoothly inside one slot. */
    val slotKey: String
    val hidesMicButton: Boolean get() = false
    val hidesAttachAction: Boolean get() = false

    @Composable
    fun Content(
        style: ChatComposerStyle,
        onDismiss: () -> Unit,
        modifier: Modifier = Modifier,
    )
}

/** Resolves the highest-priority active banner from current [ChatComposerState]. */
@Stable
interface ComposerContextBannerProvider : ComposerPlugin {
    fun resolve(state: ChatComposerState): ComposerContextBanner?
}

/**
 * Full-width composer mode replacing the default input card (e.g., locked voice recording).
 */
@Stable
interface ComposerModePlugin : ComposerPlugin {
    fun isActive(state: ChatComposerState): Boolean

    @Composable
    fun Content(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier = Modifier,
    )

    /** Optional overlay rendered atop the default bar (e.g., hold-to-record slide-to-cancel). */
    @Composable
    fun Overlay(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier = Modifier,
    ) = Unit
}

/**
 * Bottom panel sharing the IME-matched height container (Emoji, Stickers, GIFs, etc.).
 * Panels sharing [tabGroup] appear as tabs inside one fixed-height container so switching
 * never resizes the composer or jumps the message timeline.
 */
@Stable
interface ComposerPanelPlugin : ComposerPlugin {
    val tabGroup: String? get() = null
    val tabLabel: String
    val icon: ImageVector
    val activeIcon: ImageVector get() = icon
    val testTag: String? get() = null

    @Composable
    fun HeaderActions(
        state: ChatComposerState,
        style: ChatComposerStyle,
    ) = Unit

    @Composable
    fun Content(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier = Modifier,
    )
}

/** Expandable tray rendered inside the unified card above the input row (e.g., Markdown bar). */
@Stable
interface ComposerTrayPlugin : ComposerPlugin {
    fun isVisible(state: ChatComposerState): Boolean

    @Composable
    fun Content(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier = Modifier,
    )
}

/** Controls how [ComposerPreviewPlugin] displays formatted previews. */
enum class ComposerPreviewMode {
    /** Collapsible live preview strip docked above the editor inside the unified card. */
    LIVE_STRIP,

    /** Replaces the raw editor temporarily while previewing. */
    INLINE_TOGGLE,
}

/** Live or toggled message preview plugin (e.g., rendered Markdown preview). */
@Stable
interface ComposerPreviewPlugin : ComposerPlugin {
    val mode: ComposerPreviewMode get() = ComposerPreviewMode.LIVE_STRIP

    fun isVisible(state: ChatComposerState): Boolean

    @Composable
    fun Content(
        state: ChatComposerState,
        style: ChatComposerStyle,
        onToggleCollapse: () -> Unit,
        modifier: Modifier = Modifier,
    )
}

/** Suggestion bar docked directly above the unified card (e.g., @mentions, future /commands). */
@Stable
interface ComposerSuggestionPlugin : ComposerPlugin {
    @Composable
    fun rememberVisible(state: ChatComposerState): Boolean

    @Composable
    fun Content(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier = Modifier,
    )
}

enum class ComposerActionSlot {
    LEADING,
    TRAILING,
}

/** Icon button placed in the leading or trailing slot of the input row. */
@Stable
interface ComposerToolbarAction : ComposerPlugin {
    val slot: ComposerActionSlot

    fun isVisible(state: ChatComposerState): Boolean = true

    @Composable
    fun Content(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier = Modifier,
    )
}

/**
 * Primary circular action button beside the unified card (Mic, Send, Save Edit).
 */
@Stable
interface ComposerPrimaryAction : ComposerPlugin {
    val transitionKey: String

    fun isActive(state: ChatComposerState): Boolean

    @Composable
    fun Content(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier = Modifier,
    )
}

/** Text editor enhancement plugin (e.g., keyboard shortcuts, transforms, context menu). */
@Stable
interface ComposerTextPlugin : ComposerPlugin {
    fun onPreviewKeyEvent(
        event: KeyEvent,
        state: ChatComposerState,
    ): Boolean = false
}

/** Pluggable rich content intake (keyboard GIFs/stickers, drag-and-drop, clipboard paste). */
@Stable
interface ComposerContentIntake : ComposerPlugin {
    fun acceptsMimeType(mimeType: String): Boolean
}
