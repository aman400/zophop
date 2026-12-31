package dev.zophop.ui.chats.widgets

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.zophop.core.ui.chat.widgets.ChatBubbleStyle
import dev.zophop.core.ui.chat.widgets.ChatBubbleWidget
import dev.zophop.core.ui.chat.widgets.ChatWidgetCapability
import dev.zophop.core.ui.chat.widgets.LocalChatBubbleInteractions
import dev.zophop.core.ui.chat.widgets.LocalChatCallHost
import dev.zophop.core.ui.chat.widgets.LocalChatTransferHost
import dev.zophop.core.ui.chat.widgets.TransferableWidget
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import dev.zophop.ui.chats.ChatAttachmentHelper
import dev.zophop.ui.chats.ChatAudioBubbleContent
import dev.zophop.ui.chats.ChatCallBubbleContent
import dev.zophop.ui.chats.ChatContactBubbleContent
import dev.zophop.ui.chats.ChatFileBubbleContent
import dev.zophop.ui.chats.ChatLocationBubbleContent
import dev.zophop.ui.chats.ChatPhotoBubbleContent
import dev.zophop.ui.chats.ChatVideoBubbleContent
import dev.zophop.ui.chats.ChatVideoPlayerActivity
import dev.zophop.ui.chats.detail.describeBlockedMediaMessage
import dev.zophop.ui.chats.detail.rememberChatLinkPreview

@Composable
private fun rememberMediaGuard(
    message: ChatMessageEntity,
    payload: ChatRichPayload,
    style: ChatBubbleStyle,
): (() -> Unit) -> () -> Unit {
    val context = LocalContext.current
    val interactions = LocalChatBubbleInteractions.current
    val isMediaReady = ChatTransferState.isMediaTransferComplete(message, payload)
    val blockedReason =
        remember(message.id, payload, message.deliveryStatus) {
            describeBlockedMediaMessage(message, payload)
        }
    val intercept = style.hasActiveSelection || style.isTextSelectionActive
    return { onReady ->
        {
            if (intercept) {
                interactions.onBubbleClick()
            } else if (!isMediaReady) {
                Toast.makeText(context, blockedReason, Toast.LENGTH_SHORT).show()
            } else {
                onReady()
            }
        }
    }
}

@Composable
private fun RenderOptionalRichLinkPreview(
    message: ChatMessageEntity,
    style: ChatBubbleStyle,
) {
    if (message.body.isBlank()) return
    val entityHost = LocalChatEntityHost.current
    val context = LocalContext.current
    val detectedEntities = rememberWidgetDetectedEntities(message)
    val linkPreview =
        rememberChatLinkPreview(
            detectedEntities = detectedEntities,
            linkPreviewFetcher = entityHost.linkPreviewFetcher,
            context = context,
        )
    WidgetLinkPreviewCard(preview = linkPreview, style = style)
}

@Immutable
data class PhotoBubbleWidget(
    override val message: ChatMessageEntity,
    val payload: ChatRichPayload,
) : TransferableWidget {
    override val requiredCapability: ChatWidgetCapability get() = ChatWidgetCapability.MEDIA_SYNC
    override val supportsLinkPreview: Boolean get() = true

    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        val mediaHost = LocalChatMediaHost.current
        val transferHost = LocalChatTransferHost.current
        val interactions = LocalChatBubbleInteractions.current
        val guard = rememberMediaGuard(message, payload, style)

        ChatPhotoBubbleContent(
            payload = payload,
            caption = message.body,
            textColor = style.textColor,
            metaColor = style.metaColor,
            accentColor = style.accentColor,
            isOutgoing = style.isOutgoing,
            onPauseTransfer = transferHost.onPauseTransfer,
            onCancelTransfer = transferHost.onCancelTransfer,
            onResumeTransfer = transferHost.onRetryTransfer,
            onLongClick = if (style.isTextSelectionActive) null else interactions.onBubbleLongClick,
            onOpenViewer = guard { mediaHost.onOpenPhotoViewer(payload) },
        )
        RenderOptionalRichLinkPreview(message = message, style = style)
    }
}

@Immutable
data class VideoBubbleWidget(
    override val message: ChatMessageEntity,
    val payload: ChatRichPayload,
) : TransferableWidget {
    override val requiredCapability: ChatWidgetCapability get() = ChatWidgetCapability.MEDIA_SYNC
    override val supportsLinkPreview: Boolean get() = true

    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        val context = LocalContext.current
        val transferHost = LocalChatTransferHost.current
        val interactions = LocalChatBubbleInteractions.current
        val guard = rememberMediaGuard(message, payload, style)
        val isMediaReady = ChatTransferState.isMediaTransferComplete(message, payload)

        ChatVideoBubbleContent(
            payload = payload,
            caption = message.body,
            textColor = style.textColor,
            accentColor = style.accentColor,
            isOutgoing = style.isOutgoing,
            isMediaReady = isMediaReady,
            onPauseTransfer = transferHost.onPauseTransfer,
            onCancelTransfer = transferHost.onCancelTransfer,
            onResumeTransfer = transferHost.onRetryTransfer,
            onLongClick = if (style.isTextSelectionActive) null else interactions.onBubbleLongClick,
            onOpenViewer =
                guard {
                    val intent =
                        ChatVideoPlayerActivity.createIntent(
                            context = context,
                            payload = payload,
                            caption = message.body,
                        )
                    if (context !is Activity) {
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                },
        )
        RenderOptionalRichLinkPreview(message = message, style = style)
    }
}

@Immutable
data class FileBubbleWidget(
    override val message: ChatMessageEntity,
    val payload: ChatRichPayload,
) : TransferableWidget {
    override val requiredCapability: ChatWidgetCapability get() = ChatWidgetCapability.MEDIA_SYNC
    override val supportsLinkPreview: Boolean get() = true

    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        val mediaHost = LocalChatMediaHost.current
        val transferHost = LocalChatTransferHost.current
        val interactions = LocalChatBubbleInteractions.current
        val guard = rememberMediaGuard(message, payload, style)

        ChatFileBubbleContent(
            payload = payload,
            caption = message.body,
            textColor = style.textColor,
            metaColor = style.metaColor,
            accentColor = style.accentColor,
            isOutgoing = style.isOutgoing,
            isDark = style.isDark,
            onPauseTransfer = transferHost.onPauseTransfer,
            onCancelTransfer = transferHost.onCancelTransfer,
            onResumeTransfer = transferHost.onRetryTransfer,
            onLongClick = if (style.isTextSelectionActive) null else interactions.onBubbleLongClick,
            onOpenFile =
                guard {
                    if (ChatAttachmentHelper.isImageAttachment(payload)) {
                        mediaHost.onOpenPhotoViewer(payload)
                    } else {
                        mediaHost.onOpenPdfViewer(payload)
                    }
                },
        )
        RenderOptionalRichLinkPreview(message = message, style = style)
    }
}

@Immutable
data class AudioBubbleWidget(
    override val message: ChatMessageEntity,
    val payload: ChatRichPayload,
) : TransferableWidget {
    override val requiredCapability: ChatWidgetCapability get() = ChatWidgetCapability.MEDIA_SYNC
    override val supportsContextualActions: Boolean get() = false

    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        val mediaHost = LocalChatMediaHost.current
        val transferHost = LocalChatTransferHost.current
        val guard = rememberMediaGuard(message, payload, style)
        val isMediaReady = ChatTransferState.isMediaTransferComplete(message, payload)
        val isActiveAudio = mediaHost.activeAudioMediaId != null && payload.mediaId == mediaHost.activeAudioMediaId

        ChatAudioBubbleContent(
            payload = payload,
            textColor = style.textColor,
            metaColor = style.metaColor,
            accentColor = style.accentColor,
            isOutgoing = style.isOutgoing,
            isDark = style.isDark,
            isMediaReady = isMediaReady,
            onTogglePlay = guard { mediaHost.onToggleAudioPlay(payload) },
            onSeekFraction = mediaHost.onSeekAudio,
            onCycleSpeed = mediaHost.onCycleAudioSpeed,
            onPauseTransfer = transferHost.onPauseTransfer,
            onCancelTransfer = transferHost.onCancelTransfer,
            onResumeTransfer = transferHost.onRetryTransfer,
            isActiveAudio = isActiveAudio,
        )
    }
}

@Immutable
data class ContactBubbleWidget(
    override val message: ChatMessageEntity,
    val payload: ChatRichPayload,
) : ChatBubbleWidget {
    override val supportsContextualActions: Boolean get() = false

    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        val context = LocalContext.current
        ChatContactBubbleContent(
            payload = payload,
            textColor = style.textColor,
            metaColor = style.metaColor,
            accentColor = style.accentColor,
            isOutgoing = style.isOutgoing,
            isDark = style.isDark,
            onSaveContact = { ChatAttachmentHelper.saveContactToPhone(context, payload) },
        )
    }
}

@Immutable
data class LocationBubbleWidget(
    override val message: ChatMessageEntity,
    val payload: ChatRichPayload,
) : ChatBubbleWidget {
    override val requiredCapability: ChatWidgetCapability get() = ChatWidgetCapability.LOCATION_VIEW
    override val supportsContextualActions: Boolean get() = false

    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        val context = LocalContext.current
        val locationHost = LocalChatLocationHost.current
        val interactions = LocalChatBubbleInteractions.current
        val liveSession =
            payload.liveSessionId
                .takeIf { it.isNotBlank() }
                ?.let { locationHost.liveLocationSessions[it] }
        val markerTitle = if (style.isOutgoing) "You" else locationHost.chatTitle.ifBlank { message.sender }

        ChatLocationBubbleContent(
            payload = payload,
            caption = message.body,
            textColor = style.textColor,
            metaColor = style.metaColor,
            accentColor = style.accentColor,
            isOutgoing = style.isOutgoing,
            isDark = style.isDark,
            liveSession = liveSession,
            styleConfig = locationHost.mapLibreStyleConfig,
            markerTitle = markerTitle,
            markerAvatarUri = if (style.isOutgoing) "" else locationHost.peerAvatarUri,
            markerPeerId = if (style.isOutgoing) "" else locationHost.peerId,
            onLongClick = if (style.isTextSelectionActive) null else interactions.onBubbleLongClick,
            onStopLiveSharing = locationHost.onStopLiveSharing,
            onOpenMaps = {
                val isLive = payload.liveSessionId.isNotBlank() || liveSession != null
                if (isLive && locationHost.onOpenLiveMap != null) {
                    locationHost.onOpenLiveMap.invoke(payload, liveSession)
                } else {
                    ChatAttachmentHelper.openLocationInMaps(context, payload)
                }
            },
        )
    }
}

@Immutable
data class CallBubbleWidget(
    override val message: ChatMessageEntity,
    val payload: ChatRichPayload,
) : ChatBubbleWidget {
    override val supportsLinkPreview: Boolean get() = true

    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        val callHost = LocalChatCallHost.current
        val interactions = LocalChatBubbleInteractions.current
        val intercept = style.hasActiveSelection || style.isTextSelectionActive

        ChatCallBubbleContent(
            payload = payload,
            fallbackBody = message.body,
            textColor = style.textColor,
            metaColor = style.metaColor,
            accentColor = style.accentColor,
            isOutgoing = style.isOutgoing,
            isDark = style.isDark,
            onCallBack =
                if (intercept) {
                    { interactions.onBubbleClick() }
                } else {
                    callHost.onCallBack
                },
        )
        RenderOptionalRichLinkPreview(message = message, style = style)
    }
}

@Immutable
data class PhotoAlbumBubbleWidget(
    val items: List<Pair<ChatMessageEntity, ChatRichPayload>>,
    val onTileClick: (Int) -> Unit,
    val onTileLongClick: (Int) -> Unit,
) : TransferableWidget {
    override val message: ChatMessageEntity get() = items.first().first
    override val requiredCapability: ChatWidgetCapability get() = ChatWidgetCapability.MEDIA_SYNC
    override val supportsContextualActions: Boolean get() = false

    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        dev.zophop.ui.chats.ChatPhotoAlbumBubbleContent(
            items = items,
            textColor = style.textColor,
            metaColor = style.metaColor,
            onTileClick = onTileClick,
            onTileLongClick = onTileLongClick,
        )
    }
}
