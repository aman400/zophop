package dev.zophop.desktop.widgets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import dev.zophop.core.ui.chat.widgets.ChatBubbleStyle
import dev.zophop.core.ui.chat.widgets.ChatBubbleWidget
import dev.zophop.core.ui.chat.widgets.ChatWidgetCapability
import dev.zophop.core.ui.chat.widgets.LocalChatCallHost
import dev.zophop.core.ui.chat.widgets.TransferableWidget
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRichPayload
import dev.zophop.desktop.DesktopAudioBubbleContent
import dev.zophop.desktop.DesktopCallBubbleContent
import dev.zophop.desktop.DesktopContactBubbleContent
import dev.zophop.desktop.DesktopDeletedBubbleContent
import dev.zophop.desktop.DesktopFileBubbleContent
import dev.zophop.desktop.DesktopLinkifiedText
import dev.zophop.desktop.DesktopLocationBubbleContent
import dev.zophop.desktop.DesktopMediaHelper
import dev.zophop.desktop.DesktopPhotoBubbleContent
import dev.zophop.desktop.DesktopVideoBubbleContent
import dev.zophop.desktop.DesktopWorkflowInnerBubble

@Immutable
data class DesktopDeletedBubbleWidget(
    override val message: ChatMessageEntity,
) : ChatBubbleWidget {
    override val supportsContextualActions: Boolean get() = false

    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        DesktopDeletedBubbleContent(
            isOutgoing = style.isOutgoing,
            metaColor = style.metaColor,
        )
    }
}

@Immutable
data class DesktopWorkflowBubbleWidget(
    override val message: ChatMessageEntity,
) : ChatBubbleWidget {
    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        val mediaHost = LocalDesktopChatMediaHost.current

        @Suppress("DEPRECATION")
        val clipboard = LocalClipboardManager.current
        DesktopWorkflowInnerBubble(
            message = message,
            bubbleColor = style.bubbleColor,
            textColor = style.textColor,
            metaColor = style.metaColor,
            accentColor = style.accentColor,
            linkColor = style.linkColor,
            isOutgoing = style.isOutgoing,
            isDark = style.isDark,
            onCopyText = { text, notice ->
                clipboard.setText(AnnotatedString(text))
                mediaHost.onNotice(notice)
            },
        )
    }
}

@Immutable
data class DesktopTextBubbleWidget(
    override val message: ChatMessageEntity,
) : ChatBubbleWidget {
    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        val mediaHost = LocalDesktopChatMediaHost.current
        val textHost = LocalDesktopChatTextHost.current

        @Suppress("DEPRECATION")
        val clipboard = LocalClipboardManager.current
        DesktopLinkifiedText(
            text = message.body,
            textColor = style.textColor,
            linkColor = style.linkColor,
            highlightQuery = textHost.highlightQuery.ifBlank { style.highlightQuery },
            messageKey = message.id,
            onCopyText = { text, notice ->
                clipboard.setText(AnnotatedString(text))
                mediaHost.onNotice(notice)
            },
            onChecklistToggle =
                textHost.onToggleChecklistItem?.let { toggle ->
                    { lineIdx -> toggle(message, lineIdx) }
                },
        )
    }
}

@Immutable
data class DesktopPhotoBubbleWidget(
    override val message: ChatMessageEntity,
    val payload: ChatRichPayload,
) : TransferableWidget {
    override val requiredCapability: ChatWidgetCapability get() = ChatWidgetCapability.MEDIA_SYNC

    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        val mediaHost = LocalDesktopChatMediaHost.current
        val container = mediaHost.container ?: return
        DesktopPhotoBubbleContent(
            container = container,
            message = message,
            payload = payload,
            caption = message.body,
            textColor = style.textColor,
            metaColor = style.metaColor,
            linkColor = style.linkColor,
            onOpenViewer = mediaHost.onOpenPhotoViewer,
        )
    }
}

@Immutable
data class DesktopVideoBubbleWidget(
    override val message: ChatMessageEntity,
    val payload: ChatRichPayload,
) : TransferableWidget {
    override val requiredCapability: ChatWidgetCapability get() = ChatWidgetCapability.MEDIA_SYNC

    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        val mediaHost = LocalDesktopChatMediaHost.current
        val container = mediaHost.container ?: return
        DesktopVideoBubbleContent(
            container = container,
            message = message,
            payload = payload,
            caption = message.body,
            textColor = style.textColor,
            metaColor = style.metaColor,
            linkColor = style.linkColor,
            onOpenVideo = {
                if (mediaHost.onOpenVideoPlayer != null) {
                    mediaHost.onOpenVideoPlayer.invoke()
                } else if (!DesktopMediaHelper.openExternalFile(container, payload)) {
                    mediaHost.onNotice("Video file not available locally")
                }
            },
        )
    }
}

@Immutable
data class DesktopFileBubbleWidget(
    override val message: ChatMessageEntity,
    val payload: ChatRichPayload,
) : TransferableWidget {
    override val requiredCapability: ChatWidgetCapability get() = ChatWidgetCapability.MEDIA_SYNC

    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        val mediaHost = LocalDesktopChatMediaHost.current
        val container = mediaHost.container ?: return
        DesktopFileBubbleContent(
            container = container,
            message = message,
            payload = payload,
            caption = message.body,
            textColor = style.textColor,
            metaColor = style.metaColor,
            accentColor = style.accentColor,
            linkColor = style.linkColor,
            isOutgoing = style.isOutgoing,
            isDark = style.isDark,
            onOpenFile = {
                if (!DesktopMediaHelper.openExternalFile(container, payload)) {
                    mediaHost.onNotice("File not available locally")
                }
            },
        )
    }
}

@Immutable
data class DesktopAudioBubbleWidget(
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
        val mediaHost = LocalDesktopChatMediaHost.current
        val container = mediaHost.container ?: return
        DesktopAudioBubbleContent(
            container = container,
            message = message,
            payload = payload,
            textColor = style.textColor,
            metaColor = style.metaColor,
            accentColor = style.accentColor,
            isOutgoing = style.isOutgoing,
            isDark = style.isDark,
            onNotice = mediaHost.onNotice,
        )
    }
}

@Immutable
data class DesktopContactBubbleWidget(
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
        val mediaHost = LocalDesktopChatMediaHost.current
        DesktopContactBubbleContent(
            payload = payload,
            textColor = style.textColor,
            metaColor = style.metaColor,
            accentColor = style.accentColor,
            isOutgoing = style.isOutgoing,
            isDark = style.isDark,
            onSaveContact = {
                if (DesktopMediaHelper.saveContactVcf(payload)) {
                    mediaHost.onNotice("Contact saved")
                }
            },
        )
    }
}

@Immutable
data class DesktopLocationBubbleWidget(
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
        val locationHost = LocalDesktopChatLocationHost.current
        DesktopLocationBubbleContent(
            payload = payload,
            caption = message.body,
            textColor = style.textColor,
            metaColor = style.metaColor,
            accentColor = style.accentColor,
            linkColor = style.linkColor,
            isOutgoing = style.isOutgoing,
            isDark = style.isDark,
            liveSession = locationHost.liveSession,
            markerTitle = locationHost.markerTitle,
            markerAvatarUri = locationHost.markerAvatarUri,
            onStopLiveSharing = locationHost.onStopLiveSharing,
            onOpenMaps = {
                if (locationHost.onOpenLocationMap != null) {
                    locationHost.onOpenLocationMap.invoke()
                } else {
                    DesktopMediaHelper.openLocationInMaps(payload)
                }
            },
        )
    }
}

@Immutable
data class DesktopCallBubbleWidget(
    override val message: ChatMessageEntity,
    val payload: ChatRichPayload,
) : ChatBubbleWidget {
    @Composable
    override fun Content(
        style: ChatBubbleStyle,
        inlineFooter: (@Composable () -> Unit)?,
        modifier: Modifier,
    ) {
        val callHost = LocalChatCallHost.current
        DesktopCallBubbleContent(
            payload = payload,
            fallbackBody = message.body,
            textColor = style.textColor,
            metaColor = style.metaColor,
            accentColor = style.accentColor,
            isOutgoing = style.isOutgoing,
            isDark = style.isDark,
            onCallBack = callHost.onCallBack ?: {},
        )
    }
}

@Immutable
data class DesktopPhotoAlbumBubbleWidget(
    val items: List<Pair<ChatMessageEntity, ChatRichPayload>>,
    val onTileClick: (Int) -> Unit,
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
        val mediaHost = LocalDesktopChatMediaHost.current
        val container = mediaHost.container ?: return
        dev.zophop.desktop.DesktopPhotoAlbumBubbleContent(
            container = container,
            items = items,
            textColor = style.textColor,
            metaColor = style.metaColor,
            linkColor = style.linkColor,
            onTileClick = onTileClick,
        )
    }
}
