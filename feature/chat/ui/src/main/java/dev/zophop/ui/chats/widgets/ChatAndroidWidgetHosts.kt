package dev.zophop.ui.chats.widgets

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import dev.zophop.data.ChatRichPayload
import dev.zophop.domain.engine.executors.ChatContextualAction
import dev.zophop.feature.chat.domain.ChatLiveLocationSession
import dev.zophop.feature.location.map.MapLibreStyleConfig
import dev.zophop.feature.location.map.MapLibreStyleResolver
import dev.zophop.ui.chats.ChatDetectedEntity
import dev.zophop.ui.chats.ChatLinkPreview

/**
 * Android-specific entity, link-preview, and contextual-action host for text/markdown/workflow widgets.
 */
@Immutable
data class ChatEntityHost(
    val enableContextualActions: Boolean = true,
    val linkPreviewFetcher: (suspend (String) -> ChatLinkPreview?)? = null,
    val onEntityClick: (ChatDetectedEntity) -> Unit = {},
    val onContextualActionClick: (ChatContextualAction) -> Unit = {},
)

/**
 * Android-specific media playback & viewer host for photo/video/audio/file/album widgets.
 */
@Immutable
data class ChatMediaHost(
    val activeAudioMediaId: String? = null,
    val onOpenPhotoViewer: (ChatRichPayload) -> Unit = {},
    val onOpenPdfViewer: (ChatRichPayload) -> Unit = {},
    val onToggleAudioPlay: (ChatRichPayload) -> Unit = {},
    val onSeekAudio: (Float) -> Unit = {},
    val onCycleAudioSpeed: () -> Unit = {},
)

/**
 * Android-specific live-location and MapLibre host for [LocationBubbleWidget].
 */
@Immutable
data class ChatLocationHost(
    val liveLocationSessions: Map<String, ChatLiveLocationSession> = emptyMap(),
    val mapLibreStyleConfig: MapLibreStyleConfig = MapLibreStyleConfig(MapLibreStyleResolver.DEFAULT_STYLE_URL),
    val chatTitle: String = "",
    val peerAvatarUri: String = "",
    val peerId: String = "",
    val onOpenLiveMap: ((ChatRichPayload, ChatLiveLocationSession?) -> Unit)? = null,
    val onStopLiveSharing: (() -> Unit)? = null,
)

val LocalChatEntityHost = staticCompositionLocalOf { ChatEntityHost() }
val LocalChatMediaHost = compositionLocalOf { ChatMediaHost() }
val LocalChatLocationHost = compositionLocalOf { ChatLocationHost() }
