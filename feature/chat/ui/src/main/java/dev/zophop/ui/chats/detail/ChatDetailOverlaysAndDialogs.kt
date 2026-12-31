package dev.zophop.ui.chats.detail

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.ChatTransferState
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.feature.location.map.MapLibreStyleConfig
import dev.zophop.feature.location.map.MapLibreStyleResolver
import dev.zophop.plugin.immich.ImmichConnectionConfig
import dev.zophop.ui.chats.ChatAttachmentPickerSheet
import dev.zophop.ui.chats.ChatContactSendSheet
import dev.zophop.ui.chats.ChatDetectedEntity
import dev.zophop.ui.chats.ChatEntityActionDialog
import dev.zophop.ui.chats.ChatFullEmojiPickerSheet
import dev.zophop.ui.chats.ChatLocationSendSheet
import dev.zophop.ui.chats.ChatMediaPreviewSendSheet
import dev.zophop.ui.chats.ChatMessageInfoDialog
import dev.zophop.ui.chats.ChatMultiPhotoSendSheet
import dev.zophop.ui.chats.ChatPdfViewerDialog
import dev.zophop.ui.chats.ChatPhotoViewerDialog
import dev.zophop.ui.chats.ChatReactionDetailsSheet
import dev.zophop.ui.chats.ChatUnsupportedFileViewerDialog
import dev.zophop.ui.chats.PreparedMediaAttachment
import dev.zophop.ui.chats.shareChatText

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Suppress("LongParameterList", "CyclomaticComplexMethod")
@Composable
internal fun ChatDetailRichOverlays(
    messages: List<ChatMessageEntity>,
    showEmojiPickerForMessage: ChatMessageEntity?,
    reactionDetailsForMessage: ChatMessageEntity?,
    reactionsByMessageId: Map<String, List<ChatReactionEntity>>,
    viewerPhotoMessage: Pair<ChatMessageEntity, ChatRichPayload>?,
    viewerPdfMessage: Pair<ChatMessageEntity, ChatRichPayload>?,
    viewerUnsupportedMessage: Pair<ChatMessageEntity, ChatRichPayload>?,
    showAttachmentPicker: Boolean,
    pendingMediaPreview: Pair<String, PreparedMediaAttachment>?,
    pendingMultiPhotos: List<PreparedMediaAttachment>,
    preparingMultiPhotoCount: Int = 0,
    pendingMultiPhotoCaption: String = "",
    isMultiPhotoHd: Boolean = false,
    onMultiPhotoCaptionChange: (String) -> Unit = {},
    onToggleMultiPhotoHd: (() -> Unit)? = null,
    onMoveMultiPhoto: ((fromIndex: Int, toIndex: Int) -> Unit)? = null,
    pendingContactSheet: ChatRichPayload?,
    pendingLocationSheet: ChatRichPayload?,
    onToggleReaction: ((ChatMessageEntity, String) -> Unit)?,
    onClearSelection: () -> Unit,
    onDismissEmojiPicker: () -> Unit,
    onDismissReactionDetails: () -> Unit,
    onDismissPhotoViewer: () -> Unit,
    onDismissPdfViewer: () -> Unit,
    onDismissUnsupportedViewer: () -> Unit,
    onPickPhoto: (append: Boolean) -> Unit,
    onTakePhoto: () -> Unit,
    onRecordVideo: () -> Unit = {},
    onPickFile: () -> Unit,
    onPickContact: () -> Unit,
    onShareLocation: () -> Unit,
    onPickFromImmich: (() -> Unit)? = null,
    chatId: String = "",
    onSendMiniAppCard: ((appId: String, cardType: String, title: String, payloadJson: String) -> Unit)? = null,
    onDismissAttachmentPicker: () -> Unit,
    onSendMedia: (String, String, PreparedMediaAttachment) -> Unit,
    onDismissMediaPreview: () -> Unit,
    onRemoveMultiPhotoAt: (Int) -> Unit,
    onSendMultiPhotos: (String) -> Unit,
    onDismissMultiPhotos: () -> Unit,
    onSendContact: (ChatRichPayload) -> Unit,
    onDismissContactSheet: () -> Unit,
    onRefreshLocation: () -> Unit,
    onSendLocation: (ChatRichPayload, String) -> Unit,
    onStartLiveLocation: ((durationMs: Long, isAlways: Boolean, isApproximate: Boolean) -> Unit)? = null,
    mapLibreStyleConfig: MapLibreStyleConfig = MapLibreStyleConfig(MapLibreStyleResolver.DEFAULT_STYLE_URL),
    immichConfig: ImmichConnectionConfig? = null,
    onDismissLocationSheet: () -> Unit,
) {
    showEmojiPickerForMessage?.let { targetMsg ->
        ChatFullEmojiPickerSheet(
            onPickEmoji = { emoji ->
                onToggleReaction?.invoke(targetMsg, emoji)
                onClearSelection()
            },
            onDismiss = onDismissEmojiPicker,
        )
    }

    reactionDetailsForMessage?.let { targetMsg ->
        ChatReactionDetailsSheet(
            reactions = reactionsByMessageId[targetMsg.id].orEmpty(),
            onToggleSelfEmoji = { emoji -> onToggleReaction?.invoke(targetMsg, emoji) },
            onDismiss = onDismissReactionDetails,
        )
    }

    viewerPhotoMessage?.let { (msg, payload) ->
        if (ChatTransferState.isMediaTransferComplete(msg, payload)) {
            val galleryPhotos =
                remember(messages) {
                    messages.mapNotNull { candidate ->
                        if (!candidate.isDeleted &&
                            (candidate.messageType.equals(ChatMessageType.PHOTO, ignoreCase = true) ||
                                candidate.messageType.equals(ChatMessageType.VIDEO, ignoreCase = true))
                        ) {
                            parsePayloadCached(candidate.payloadJson)?.let { parsed ->
                                if (ChatTransferState.isMediaTransferComplete(candidate, parsed)) {
                                    candidate to parsed
                                } else {
                                    null
                                }
                            }
                        } else {
                            null
                        }
                    }
                }
            val matchedIdx = galleryPhotos.indexOfFirst { it.first.id == msg.id }
            val viewerList =
                if (matchedIdx >= 0) {
                    galleryPhotos.map { (m, p) -> p to m.body }
                } else {
                    listOf(payload to msg.body)
                }
            ChatPhotoViewerDialog(
                photos = viewerList,
                initialIndex = if (matchedIdx >= 0) matchedIdx else 0,
                immichConfig = immichConfig,
                onDismiss = onDismissPhotoViewer,
            )
        }
    }

    viewerPdfMessage?.let { (msg, payload) ->
        if (ChatTransferState.isMediaTransferComplete(msg, payload)) {
            ChatPdfViewerDialog(
                payload = payload,
                caption = msg.body,
                onDismiss = onDismissPdfViewer,
            )
        }
    }

    viewerUnsupportedMessage?.let { (msg, payload) ->
        if (ChatTransferState.isMediaTransferComplete(msg, payload)) {
            ChatUnsupportedFileViewerDialog(
                payload = payload,
                caption = msg.body,
                onDismiss = onDismissUnsupportedViewer,
            )
        }
    }

    var activeMiniAppAttachmentSource by
        androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf<dev.zophop.core.ui.miniapp.ChatAttachmentSourcePlugin?>(null)
        }
    val miniAppAttachmentSources =
        androidx.compose.runtime.remember(showAttachmentPicker, chatId) {
            if (showAttachmentPicker && onSendMiniAppCard != null) {
                dev.zophop.core.ui.miniapp.MiniAppUiRegistry.attachmentSourcesFor(chatId)
            } else {
                emptyList()
            }
        }

    if (showAttachmentPicker) {
        ChatAttachmentPickerSheet(
            onPickPhoto = { onPickPhoto(false) },
            onTakePhoto = onTakePhoto,
            onRecordVideo = onRecordVideo,
            onPickFile = onPickFile,
            onPickContact = onPickContact,
            onShareLocation = onShareLocation,
            onPickFromImmich = onPickFromImmich,
            miniAppSources = miniAppAttachmentSources,
            onSelectMiniAppSource = { source -> activeMiniAppAttachmentSource = source },
            onDismiss = onDismissAttachmentPicker,
        )
    }

    activeMiniAppAttachmentSource?.let { source ->
        val miniAppSheetState =
            androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { activeMiniAppAttachmentSource = null },
            sheetState = miniAppSheetState,
            sheetMaxWidth = androidx.compose.ui.unit.Dp.Unspecified,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            androidx.compose.foundation.layout.Box(
                modifier =
                    androidx.compose.ui.Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.95f)
                        .navigationBarsPadding()
                        .imePadding(),
            ) {
                source.PickerContent(
                    chatId = chatId,
                    onResult = { result ->
                        if (result is dev.zophop.core.ui.miniapp.ChatAttachmentPickResult.CustomCard) {
                            onSendMiniAppCard?.invoke(result.appId, result.cardType, result.title, result.payloadJson)
                        }
                        activeMiniAppAttachmentSource = null
                    },
                    onDismiss = { activeMiniAppAttachmentSource = null },
                )
            }
        }
    }

    pendingMediaPreview?.let { (msgType, attachment) ->
        ChatMediaPreviewSendSheet(
            messageType = msgType,
            attachment = attachment,
            onSend = { caption -> onSendMedia(msgType, caption, attachment) },
            onDismiss = onDismissMediaPreview,
        )
    }

    if (pendingMultiPhotos.isNotEmpty() || preparingMultiPhotoCount > 0) {
        ChatMultiPhotoSendSheet(
            attachments = pendingMultiPhotos,
            preparingCount = preparingMultiPhotoCount,
            caption = pendingMultiPhotoCaption,
            onCaptionChange = onMultiPhotoCaptionChange,
            isHdEnabled = isMultiPhotoHd,
            onToggleHd = onToggleMultiPhotoHd,
            onMoveItem = onMoveMultiPhoto,
            onAddMore = { onPickPhoto(true) },
            onRemoveAt = onRemoveMultiPhotoAt,
            onSend = onSendMultiPhotos,
            onDismiss = onDismissMultiPhotos,
        )
    }

    pendingContactSheet?.let { initialContact ->
        ChatContactSendSheet(
            initialPayload = initialContact,
            onPickFromPhone = onPickContact,
            onSend = onSendContact,
            onDismiss = onDismissContactSheet,
        )
    }

    pendingLocationSheet?.let { initialLocation ->
        ChatLocationSendSheet(
            initialPayload = initialLocation,
            styleConfig = mapLibreStyleConfig,
            onRefreshCurrentLocation = onRefreshLocation,
            onSend = onSendLocation,
            onStartLiveLocation = onStartLiveLocation,
            onDismiss = onDismissLocationSheet,
        )
    }
}

@Suppress("LongParameterList", "CyclomaticComplexMethod")
@Composable
internal fun ChatDetailBackHandler(
    isBubbleMode: Boolean,
    hasActiveEntity: Boolean,
    hasInfoMessage: Boolean,
    hasTextSelection: Boolean,
    hasSelectedMessages: Boolean,
    isSearchActive: Boolean,
    isEmojiKeyboardOpen: Boolean,
    isVoiceRecording: Boolean,
    onClearActiveEntity: () -> Unit,
    onClearInfoMessage: () -> Unit,
    onClearTextSelection: () -> Unit,
    onClearSelectedMessages: () -> Unit,
    onCloseSearch: () -> Unit,
    onCloseEmojiKeyboard: () -> Unit,
    onCancelVoiceRecording: () -> Unit,
    onBack: () -> Unit,
) {
    val hasUiBackState =
        hasActiveEntity ||
            hasInfoMessage ||
            hasTextSelection ||
            hasSelectedMessages ||
            isSearchActive ||
            isEmojiKeyboardOpen ||
            isVoiceRecording
    BackHandler(enabled = !isBubbleMode || hasUiBackState) {
        when {
            isVoiceRecording -> onCancelVoiceRecording()
            hasActiveEntity -> onClearActiveEntity()
            hasInfoMessage -> onClearInfoMessage()
            hasTextSelection -> onClearTextSelection()
            hasSelectedMessages -> onClearSelectedMessages()
            isSearchActive -> onCloseSearch()
            isEmojiKeyboardOpen -> onCloseEmojiKeyboard()
            else -> onBack()
        }
    }
}

@Suppress("LongParameterList", "CyclomaticComplexMethod")
@Composable
internal fun ChatDetailDialogs(
    context: Context,
    chatTitle: String,
    activeEntityForAction: ChatDetectedEntity?,
    infoMessage: ChatMessageEntity?,
    showDeleteChatDialog: Boolean,
    pendingDeleteMessages: List<ChatMessageEntity> = emptyList(),
    canDeleteForEveryone: Boolean = false,
    onDismissEntityDialog: () -> Unit,
    onDismissInfoDialog: () -> Unit,
    onSelectTextFromInfo: (String) -> Unit,
    onDismissDeleteDialog: () -> Unit,
    onConfirmDeleteChat: () -> Unit,
    onDismissDeleteMessagesDialog: () -> Unit = {},
    onConfirmDeleteForMe: (deleteMedia: Boolean) -> Unit = {},
    onConfirmDeleteForEveryone: (deleteMedia: Boolean) -> Unit = {},
) {
    activeEntityForAction?.let { entity ->
        ChatEntityActionDialog(
            entity = entity,
            context = context,
            onDismiss = onDismissEntityDialog,
        )
    }

    infoMessage?.let { msg ->
        val fallbackBody = formatMessageCopyOrShareText(msg)
        val allowShareInfo = !msg.isDeleted && ChatTransferState.isMediaTransferComplete(msg)
        ChatMessageInfoDialog(
            message = msg,
            context = context,
            onSelectText = { onSelectTextFromInfo(msg.id) },
            onCopy = { copyMessagesToClipboard(context, listOf(fallbackBody)) },
            onShare = if (allowShareInfo) ({ shareChatText(context, fallbackBody) }) else null,
            onDismiss = onDismissInfoDialog,
        )
    }

    if (showDeleteChatDialog) {
        AlertDialog(
            onDismissRequest = onDismissDeleteDialog,
            title = { Text("Delete Conversation?") },
            text = { Text("Delete '$chatTitle' and all stored messages in this thread?") },
            confirmButton = {
                TextButton(
                    onClick = onConfirmDeleteChat,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDeleteDialog) {
                    Text("Cancel")
                }
            },
        )
    }

    if (pendingDeleteMessages.isNotEmpty()) {
        val context = androidx.compose.ui.platform.LocalContext.current
        val mediaCount = pendingDeleteMessages.count { hasAssociatedMediaFile(context, it) }
        ChatDeleteMessagesDialog(
            count = pendingDeleteMessages.size,
            mediaCount = mediaCount,
            canDeleteForEveryone = canDeleteForEveryone,
            onDeleteForEveryone = onConfirmDeleteForEveryone,
            onDeleteForMe = onConfirmDeleteForMe,
            onDismiss = onDismissDeleteMessagesDialog,
        )
    }
}

private fun hasAssociatedMediaFile(
    context: Context,
    msg: ChatMessageEntity,
): Boolean {
    val payload = parsePayloadCached(msg.payloadJson) ?: return false
    val mediaId = payload.mediaId.trim()
    return mediaId.isNotEmpty() && ChatMediaStore.hasMedia(context, mediaId)
}

@Composable
internal fun ChatDeleteMessagesDialog(
    count: Int,
    mediaCount: Int = 0,
    canDeleteForEveryone: Boolean,
    onDeleteForEveryone: (deleteMedia: Boolean) -> Unit,
    onDeleteForMe: (deleteMedia: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val titleText = if (count == 1) "Delete message?" else "Delete $count messages?"
    var deleteMedia by remember(count, mediaCount) { mutableStateOf(mediaCount > 0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(titleText) },
        text = {
            Column {
                Text(
                    text =
                        if (canDeleteForEveryone) {
                            "Delete for everyone removes the message for both devices, or delete only from this device."
                        } else {
                            "Remove the selected message${if (count == 1) "" else "s"} from this device?"
                        },
                )
                if (mediaCount > 0) {
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { deleteMedia = !deleteMedia }
                                .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Checkbox(
                            checked = deleteMedia,
                            onCheckedChange = { deleteMedia = it },
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text =
                                    if (mediaCount == 1) {
                                        "Also delete media file from device"
                                    } else {
                                        "Also delete $mediaCount media files from device"
                                    },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = "Uncheck to keep the file in storage.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.End,
            ) {
                if (canDeleteForEveryone) {
                    TextButton(
                        onClick = { onDeleteForEveryone(deleteMedia) },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text("Delete for everyone")
                    }
                }
                TextButton(
                    onClick = { onDeleteForMe(deleteMedia) },
                    colors =
                        if (canDeleteForEveryone) {
                            ButtonDefaults.textButtonColors()
                        } else {
                            ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        },
                ) {
                    Text("Delete for me")
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        },
    )
}

@Composable
internal fun ChatNotificationSuppressorEffect(
    context: Context,
    chatAliases: Set<String>,
    peerId: String,
    onMarkAsRead: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentAliases by rememberUpdatedState(chatAliases)
    val currentPeerId by rememberUpdatedState(peerId)
    val currentOnMarkAsRead by rememberUpdatedState(onMarkAsRead)

    LaunchedEffect(lifecycleOwner, chatAliases, peerId) {
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            ChatNotificationHelper.setActiveOpenChat(chatAliases, peerId)
            ChatNotificationHelper.cancelChatNotificationsAsync(
                context = context,
                identifiers = chatAliases,
                preserveActiveBubbles = true,
            )
        }
    }

    DisposableEffect(lifecycleOwner, context) {
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    ctx: Context?,
                    intent: Intent?,
                ) {
                    if (intent?.action != ChatNotificationHelper.ACTION_SHOW_CHAT_NOTIFICATION) return
                    val incomingChatId = intent.getStringExtra(ChatNotificationHelper.EXTRA_CHAT_ID).orEmpty()
                    val incomingPeerId = intent.getStringExtra(ChatNotificationHelper.EXTRA_PEER_ID).orEmpty()
                    val normalizedAliases =
                        currentAliases.map(ChatNotificationHelper::normalizeChatKey).toSet()
                    val matchesChat =
                        incomingChatId.isNotBlank() &&
                            normalizedAliases.contains(ChatNotificationHelper.normalizeChatKey(incomingChatId))
                    val matchesPeer =
                        incomingPeerId.isNotBlank() &&
                            currentPeerId.isNotBlank() &&
                            incomingPeerId.equals(currentPeerId, ignoreCase = true)
                    if (matchesChat || matchesPeer) {
                        resultCode = Activity.RESULT_CANCELED
                        abortBroadcast()
                        ChatNotificationHelper.cancelChatNotificationsAsync(
                            context = ctx ?: context,
                            identifiers = currentAliases + incomingChatId,
                            preserveActiveBubbles = true,
                        )
                        currentOnMarkAsRead()
                    }
                }
            }

        var isRegistered = false
        val registerSuppressor = {
            if (!isRegistered) {
                val filter =
                    IntentFilter(ChatNotificationHelper.ACTION_SHOW_CHAT_NOTIFICATION).apply {
                        priority = ChatNotificationHelper.FOREGROUND_RECEIVER_PRIORITY
                    }
                ContextCompat.registerReceiver(
                    context,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                isRegistered = true
            }
            ChatNotificationHelper.setActiveOpenChat(currentAliases, currentPeerId)
            ChatNotificationHelper.cancelChatNotificationsAsync(
                context = context,
                identifiers = currentAliases,
                preserveActiveBubbles = true,
            )
        }
        val unregisterSuppressor = {
            ChatNotificationHelper.clearActiveOpenChat()
            if (isRegistered) {
                runCatching { context.unregisterReceiver(receiver) }
                isRegistered = false
            }
        }

        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            registerSuppressor()
        } else if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            ChatNotificationHelper.setActiveOpenChat(currentAliases, currentPeerId)
            ChatNotificationHelper.cancelChatNotificationsAsync(
                context = context,
                identifiers = currentAliases,
                preserveActiveBubbles = true,
            )
        }

        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> {
                        ChatNotificationHelper.setActiveOpenChat(currentAliases, currentPeerId)
                        ChatNotificationHelper.cancelChatNotificationsAsync(
                            context = context,
                            identifiers = currentAliases,
                            preserveActiveBubbles = true,
                        )
                    }
                    Lifecycle.Event.ON_RESUME -> registerSuppressor()
                    Lifecycle.Event.ON_PAUSE -> unregisterSuppressor()
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            unregisterSuppressor()
        }
    }
}
