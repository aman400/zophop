package dev.zophop.core.ui.chat.composer

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Capability flags enforced by [ChatComposerRegistry] and [ChatComposerShell].
 */
enum class ComposerCapability {
    RICH_MEDIA,
    VOICE_RECORDING,
    EDIT_MESSAGE,
    REPLY_MESSAGE,
    MARKDOWN_FORMATTING,
    MARKDOWN_PREVIEW,
    STICKERS,
    MENTIONS,
}

@Immutable
data class ChatComposerCapabilities(
    val allowed: Set<ComposerCapability> = ComposerCapability.entries.toSet(),
    val enterToSend: Boolean = false,
) {
    fun isAllowed(capability: ComposerCapability?): Boolean =
        capability == null || capability in allowed
}

/**
 * Immutable visual tokens shared by [ChatComposerShell] and all composer plugins.
 */
@Immutable
data class ChatComposerStyle(
    val fieldBg: Color,
    val headerBg: Color = fieldBg,
    val previewBg: Color = fieldBg,
    val borderColor: Color,
    val focusedBorderColor: Color,
    val dividerColor: Color,
    val textColor: Color,
    val metaColor: Color,
    val accentColor: Color,
    val onAccentColor: Color,
    val isDark: Boolean,
    val collapsedCornerRadius: Dp = 28.dp,
    val expandedCornerRadius: Dp = 20.dp,
    val minInputRowHeight: Dp = 56.dp,
    val primaryActionSize: Dp = 48.dp,
    val horizontalPadding: Dp = 8.dp,
    val verticalPadding: Dp = 6.dp,
    val defaultPanelHeight: Dp = 280.dp,
    val minPanelHeight: Dp = 240.dp,
    val maxPanelHeight: Dp = 360.dp,
)

/**
 * Platform-agnostic host callbacks invoked when the composer emits a submission or typing signal.
 */
@Immutable
data class ChatComposerSubmissionHost(
    val onSubmit: (ComposerSubmission) -> Unit = {},
    val onTypingChanged: ((Boolean) -> Unit)? = null,
)

val LocalChatComposerCapabilities = staticCompositionLocalOf { ChatComposerCapabilities() }

val LocalChatComposerStyle =
    compositionLocalOf<ChatComposerStyle> {
        error("LocalChatComposerStyle must be provided by ChatComposerShell")
    }

val LocalChatComposerSubmissionHost = compositionLocalOf { ChatComposerSubmissionHost() }
