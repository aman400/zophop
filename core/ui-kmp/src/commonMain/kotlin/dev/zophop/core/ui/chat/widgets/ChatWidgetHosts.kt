package dev.zophop.core.ui.chat.widgets

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Capability flags enforced by the bubble shell (e.g. linked-device sync restrictions).
 */
@Immutable
data class ChatCapabilities(
    val canSyncMedia: Boolean = true,
    val canViewLocation: Boolean = true,
) {
    fun isAllowed(capability: ChatWidgetCapability?): Boolean =
        when (capability) {
            null -> true
            ChatWidgetCapability.MEDIA_SYNC -> canSyncMedia
            ChatWidgetCapability.LOCATION_VIEW -> canViewLocation
        }
}

/**
 * Common bubble-level interaction callbacks.
 */
@Immutable
data class ChatBubbleInteractions(
    val onBubbleClick: () -> Unit = {},
    val onBubbleLongClick: () -> Unit = {},
    val onOpenPreviewUrl: (String) -> Unit = {},
)

/**
 * Transfer lifecycle callbacks for media/file widgets.
 */
@Immutable
data class ChatTransferHost(
    val onPauseTransfer: (() -> Unit)? = null,
    val onCancelTransfer: (() -> Unit)? = null,
    val onRetryTransfer: (() -> Unit)? = null,
)

/**
 * Callback for call-history bubbles.
 */
@Immutable
data class ChatCallHost(
    val onCallBack: ((isVideo: Boolean) -> Unit)? = null,
)

val LocalChatCapabilities = staticCompositionLocalOf { ChatCapabilities() }
val LocalChatBubbleInteractions = compositionLocalOf { ChatBubbleInteractions() }
val LocalChatTransferHost = compositionLocalOf { ChatTransferHost() }
val LocalChatCallHost = staticCompositionLocalOf { ChatCallHost() }
