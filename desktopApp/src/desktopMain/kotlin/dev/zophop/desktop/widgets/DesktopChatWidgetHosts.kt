package dev.zophop.desktop.widgets

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import dev.zophop.data.ChatMessageEntity
import dev.zophop.desktop.DesktopAppContainer
import dev.zophop.desktop.DesktopLiveLocationSession

@Immutable
data class DesktopChatMediaHost(
    val container: DesktopAppContainer? = null,
    val onOpenPhotoViewer: () -> Unit = {},
    val onOpenVideoPlayer: (() -> Unit)? = null,
    val onNotice: (String) -> Unit = {},
)

@Immutable
data class DesktopChatLocationHost(
    val liveSession: DesktopLiveLocationSession? = null,
    val markerTitle: String = "",
    val markerAvatarUri: String = "",
    val onOpenLocationMap: (() -> Unit)? = null,
    val onStopLiveSharing: (() -> Unit)? = null,
)

@Immutable
data class DesktopChatTextHost(
    val highlightQuery: String = "",
    val onToggleChecklistItem: ((ChatMessageEntity, Int) -> Unit)? = null,
)

val LocalDesktopChatMediaHost = staticCompositionLocalOf { DesktopChatMediaHost() }
val LocalDesktopChatLocationHost = compositionLocalOf { DesktopChatLocationHost() }
val LocalDesktopChatTextHost = compositionLocalOf { DesktopChatTextHost() }
