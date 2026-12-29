package dev.zophop.desktop

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichPayload
import java.util.Locale

@Suppress("LongParameterList")
@Composable
internal fun DesktopRichBubbleContent(
    container: DesktopAppContainer,
    message: ChatMessageEntity,
    payload: ChatRichPayload,
    palette: DesktopChatPalette,
    isOutgoing: Boolean,
    isDark: Boolean,
    onOpenPhotoViewer: () -> Unit,
    onOpenVideoPlayer: (() -> Unit)? = null,
    onCallBack: (isVideo: Boolean) -> Unit,
    onNotice: (String) -> Unit,
    liveSession: DesktopLiveLocationSession? = null,
    markerTitle: String = if (isOutgoing) "You" else "",
    markerAvatarUri: String = "",
    onOpenLocationMap: (() -> Unit)? = null,
    onStopLiveSharing: (() -> Unit)? = null,
    canSyncMedia: Boolean = true,
    canViewLocation: Boolean = true,
) {
    val textColor = if (isOutgoing) palette.outgoingText else palette.incomingText
    val metaColor = if (isOutgoing) palette.outgoingMeta else palette.incomingMeta
    val linkColor = if (isOutgoing) palette.outgoingLink else palette.incomingLink
    val accentColor = palette.accent
    val upperType = message.messageType.uppercase(Locale.ROOT)
    val isMediaType =
        upperType == ChatMessageType.PHOTO ||
            upperType == ChatMessageType.VIDEO ||
            upperType == ChatMessageType.FILE ||
            upperType == ChatMessageType.AUDIO

    if (!canSyncMedia && isMediaType) {
        DesktopRestrictedBubblePlaceholder(
            icon =
                when (upperType) {
                    ChatMessageType.PHOTO -> Icons.Default.PhotoLibrary
                    ChatMessageType.VIDEO -> Icons.Default.Videocam
                    else -> Icons.AutoMirrored.Filled.InsertDriveFile
                },
            label = "Media sync disabled on linked phone",
            textColor = textColor,
            metaColor = metaColor,
        )
        return
    }
    if (!canViewLocation && upperType == ChatMessageType.LOCATION) {
        DesktopRestrictedBubblePlaceholder(
            icon = Icons.Default.LocationOn,
            label = "Location viewing disabled on linked phone",
            textColor = textColor,
            metaColor = metaColor,
        )
        return
    }

    when (upperType) {
        ChatMessageType.PHOTO ->
            DesktopPhotoBubbleContent(
                container = container,
                message = message,
                payload = payload,
                caption = message.body,
                textColor = textColor,
                metaColor = metaColor,
                linkColor = linkColor,
                onOpenViewer = onOpenPhotoViewer,
            )
        ChatMessageType.VIDEO ->
            DesktopVideoBubbleContent(
                container = container,
                message = message,
                payload = payload,
                caption = message.body,
                textColor = textColor,
                metaColor = metaColor,
                linkColor = linkColor,
                onOpenVideo = {
                    if (onOpenVideoPlayer != null) {
                        onOpenVideoPlayer()
                    } else if (!DesktopMediaHelper.openExternalFile(container, payload)) {
                        onNotice("Video file not available locally")
                    }
                },
            )
        ChatMessageType.FILE ->
            DesktopFileBubbleContent(
                container = container,
                message = message,
                payload = payload,
                caption = message.body,
                textColor = textColor,
                metaColor = metaColor,
                accentColor = accentColor,
                linkColor = linkColor,
                isOutgoing = isOutgoing,
                isDark = isDark,
                onOpenFile = {
                    if (!DesktopMediaHelper.openExternalFile(container, payload)) {
                        onNotice("File not available locally")
                    }
                },
            )
        ChatMessageType.AUDIO ->
            DesktopAudioBubbleContent(
                container = container,
                message = message,
                payload = payload,
                textColor = textColor,
                metaColor = metaColor,
                accentColor = accentColor,
                isOutgoing = isOutgoing,
                isDark = isDark,
                onNotice = onNotice,
            )
        ChatMessageType.CONTACT ->
            DesktopContactBubbleContent(
                payload = payload,
                textColor = textColor,
                metaColor = metaColor,
                accentColor = accentColor,
                isOutgoing = isOutgoing,
                isDark = isDark,
                onSaveContact = {
                    if (DesktopMediaHelper.saveContactVcf(payload)) {
                        onNotice("Contact saved")
                    }
                },
            )
        ChatMessageType.LOCATION ->
            DesktopLocationBubbleContent(
                payload = payload,
                caption = message.body,
                textColor = textColor,
                metaColor = metaColor,
                accentColor = accentColor,
                linkColor = linkColor,
                isOutgoing = isOutgoing,
                isDark = isDark,
                liveSession = liveSession,
                markerTitle = markerTitle,
                markerAvatarUri = markerAvatarUri,
                onStopLiveSharing = onStopLiveSharing,
                onOpenMaps = {
                    if (onOpenLocationMap != null) {
                        onOpenLocationMap()
                    } else {
                        DesktopMediaHelper.openLocationInMaps(payload)
                    }
                },
            )
        ChatMessageType.CALL ->
            DesktopCallBubbleContent(
                payload = payload,
                fallbackBody = message.body,
                textColor = textColor,
                metaColor = metaColor,
                accentColor = accentColor,
                isOutgoing = isOutgoing,
                isDark = isDark,
                onCallBack = onCallBack,
            )
        else -> DesktopLinkifiedText(text = message.body, textColor = textColor, linkColor = linkColor)
    }
}
