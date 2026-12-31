package dev.zophop.ui.chats

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.chat.widgets.parseChatPayloadCached
import dev.zophop.core.ui.formatFullDateTime
import dev.zophop.core.ui.formatShortDateTime
import dev.zophop.core.ui.rememberUse24HourTime
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.domain.engine.executors.ChatContextualAction
import dev.zophop.domain.engine.executors.ChatContextualActionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatDetailSearchTopBar(
    query: String,
    matchCount: Int,
    activeMatchIndex: Int,
    onQueryChange: (String) -> Unit,
    onPreviousMatch: () -> Unit,
    onNextMatch: () -> Unit,
    onClose: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val windowInfo = LocalWindowInfo.current

    LaunchedEffect(Unit) {
        withFrameNanos { }
        focusRequester.requestFocus()
        keyboardController?.show()
        if (!windowInfo.isWindowFocused) {
            withTimeoutOrNull(250.milliseconds) {
                snapshotFlow { windowInfo.isWindowFocused }.first { it }
            }
            withFrameNanos { }
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    TopAppBar(
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Close chat search",
                )
            }
        },
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                TextField(
                    value = query,
                    onValueChange = { updated ->
                        onQueryChange(updated.replace('\n', ' ').replace('\r', ' '))
                    },
                    placeholder = {
                        Text(
                            text = "Search in chat",
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyLarge,
                    singleLine = true,
                    maxLines = 1,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions =
                        KeyboardActions(
                            onSearch = {
                                if (matchCount > 0) {
                                    onNextMatch()
                                } else {
                                    keyboardController?.hide()
                                }
                            },
                        ),
                    colors =
                        TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                    modifier =
                        Modifier
                            .weight(1f)
                            .focusRequester(focusRequester),
                )
                if (query.isNotBlank()) {
                    val counterLabel =
                        if (matchCount == 0) {
                            "0/0"
                        } else {
                            "${activeMatchIndex + 1}/$matchCount"
                        }
                    Text(
                        text = counterLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        actions = {
            if (matchCount > 0) {
                IconButton(onClick = onPreviousMatch) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = "Previous match",
                    )
                }
                IconButton(onClick = onNextMatch) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "Next match",
                    )
                }
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Clear search text",
                    )
                }
            }
        },
        colors =
            TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
    )
}

@Composable
internal fun ChatEntityActionDialog(
    entity: ChatDetectedEntity,
    context: Context,
    onDismiss: () -> Unit,
) {
    val dialogTitle =
        when (entity.type) {
            ChatEntityType.PHONE -> "Phone number"
            ChatEntityType.EMAIL -> "Email address"
            ChatEntityType.URL -> "Web link"
        }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(dialogTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = entity.displayText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
                when (entity.type) {
                    ChatEntityType.PHONE -> {
                        EntityActionRow(
                            icon = Icons.Default.Call,
                            label = "Call",
                            onClick = {
                                dialPhoneNumber(context, entity.uri)
                                onDismiss()
                            },
                        )
                        EntityActionRow(
                            icon = Icons.Default.Sms,
                            label = "Send SMS",
                            onClick = {
                                composeSmsToNumber(context, entity.displayText)
                                onDismiss()
                            },
                        )
                        EntityActionRow(
                            icon = Icons.Default.ContentCopy,
                            label = "Copy phone number",
                            onClick = {
                                copyTextToClipboard(context, entity.displayText, "Phone number copied")
                                onDismiss()
                            },
                        )
                    }
                    ChatEntityType.EMAIL -> {
                        EntityActionRow(
                            icon = Icons.Default.Email,
                            label = "Send email",
                            onClick = {
                                composeEmailToAddress(context, entity.uri)
                                onDismiss()
                            },
                        )
                        EntityActionRow(
                            icon = Icons.Default.ContentCopy,
                            label = "Copy email address",
                            onClick = {
                                copyTextToClipboard(context, entity.displayText, "Email address copied")
                                onDismiss()
                            },
                        )
                    }
                    ChatEntityType.URL -> {
                        EntityActionRow(
                            icon = Icons.AutoMirrored.Filled.OpenInNew,
                            label = "Open link",
                            onClick = {
                                openExternalUrl(context, entity.uri)
                                onDismiss()
                            },
                        )
                        EntityActionRow(
                            icon = Icons.Default.ContentCopy,
                            label = "Copy link",
                            onClick = {
                                copyTextToClipboard(context, entity.displayText, "Link copied")
                                onDismiss()
                            },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}

@Composable
private fun EntityActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
internal fun ChatMessageInfoDialog(
    message: ChatMessageEntity,
    context: Context,
    onSelectText: () -> Unit,
    onCopy: () -> Unit,
    onShare: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val use24Hour = rememberUse24HourTime()
    val entities =
        remember(message.id, message.body) {
            detectChatEntities(message.body)
        }
    val formattedTimestamp =
        remember(message.timestamp, use24Hour) {
            if (message.timestamp <= 0L) {
                "Unknown"
            } else {
                formatFullDateTime(message.timestamp, use24Hour = use24Hour)
            }
        }
    val directionLabel =
        when {
            message.isDeleted -> "Deleted"
            message.direction == ChatDirection.OUTGOING -> "Outgoing (${message.deliveryStatus})"
            else -> "Incoming"
        }
    val deletedAtFormatted =
        remember(message.isDeleted, message.deletedAt, use24Hour) {
            if (message.isDeleted && message.deletedAt > 0L) {
                formatFullDateTime(message.deletedAt, use24Hour = use24Hour)
            } else {
                ""
            }
        }
    val editedAtFormatted =
        remember(message.isEdited, message.editedAt, use24Hour) {
            if (message.isEdited && message.editedAt > 0L) {
                formatFullDateTime(message.editedAt, use24Hour = use24Hour)
            } else {
                ""
            }
        }
    val nextRetryFormatted =
        remember(message.nextRetryAtMs, use24Hour) {
            if (message.nextRetryAtMs > 0L) {
                formatShortDateTime(message.nextRetryAtMs, use24Hour = use24Hour)
            } else {
                ""
            }
        }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Message info") },
        text = {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MessageInfoMetadataRows(
                    message = message,
                    formattedTimestamp = formattedTimestamp,
                    directionLabel = directionLabel,
                    deletedAtFormatted = deletedAtFormatted,
                    editedAtFormatted = editedAtFormatted,
                    nextRetryFormatted = nextRetryFormatted,
                )

                if (!message.isDeleted && entities.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                    Text(
                        text = "Detected Links & Numbers",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    entities.forEach { entity ->
                        DetectedEntityInfoRow(
                            entity = entity,
                            context = context,
                            onActionDone = onDismiss,
                        )
                    }
                }

                if (!message.isDeleted) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (message.body.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    onDismiss()
                                    onSelectText()
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SelectAll,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(" Select", maxLines = 1)
                            }
                        }
                        TextButton(
                            onClick = {
                                onCopy()
                                onDismiss()
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(" Copy", maxLines = 1)
                        }
                        if (onShare != null) {
                            TextButton(
                                onClick = {
                                    onShare()
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(" Share", maxLines = 1)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}

@Composable
private fun MessageInfoMetadataRows(
    message: ChatMessageEntity,
    formattedTimestamp: String,
    directionLabel: String,
    deletedAtFormatted: String,
    editedAtFormatted: String,
    nextRetryFormatted: String,
) {
    MessageInfoDetailRow(label = "Sender", value = message.sender.ifBlank { message.chatTitle })
    MessageInfoDetailRow(label = "Time", value = formattedTimestamp)
    MessageInfoDetailRow(label = "Status", value = directionLabel)
    MessageInfoDetailRow(label = "Source", value = message.sourceType)
    if (deletedAtFormatted.isNotBlank()) {
        MessageInfoDetailRow(label = "Deleted at", value = deletedAtFormatted)
    }
    if (editedAtFormatted.isNotBlank()) {
        MessageInfoDetailRow(label = "Edited at", value = editedAtFormatted)
    }
    if (message.retryAttemptCount > 0) {
        MessageInfoDetailRow(label = "Auto retries", value = message.retryAttemptCount.toString())
    }
    if (nextRetryFormatted.isNotBlank()) {
        MessageInfoDetailRow(label = "Next retry", value = nextRetryFormatted)
    }
    if (message.workflowName.isNotBlank()) {
        MessageInfoDetailRow(label = "Workflow", value = message.workflowName)
    }
    val wfTag = message.executionId.ifBlank { message.workflowId }.trim().removePrefix("#")
    if (wfTag.isNotBlank()) {
        MessageInfoDetailRow(label = "Workflow ID", value = "#$wfTag")
    }
    if (message.errorMessage.isNotBlank()) {
        MessageInfoDetailRow(
            label = if (message.deliveryStatus == "QUEUED") "Queue status" else "Error",
            value = message.errorMessage,
        )
    }
    if (message.messageType.equals(ChatMessageType.AUDIO, ignoreCase = true)) {
        parseChatPayloadCached(message.payloadJson)?.let { audioPayload ->
            MessageInfoDetailRow(
                label = "Duration",
                value = ChatRichContentFormatter.formatAudioDuration(audioPayload.durationMs),
            )
            if (audioPayload.sizeBytes > 0L) {
                MessageInfoDetailRow(
                    label = "Audio size",
                    value = ChatRichContentFormatter.formatByteSize(audioPayload.sizeBytes),
                )
            }
            if (audioPayload.mimeType.isNotBlank()) {
                MessageInfoDetailRow(
                    label = "Format",
                    value = audioPayload.mimeType,
                )
            }
        }
    }
}

@Composable
private fun MessageInfoDetailRow(
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DetectedEntityInfoRow(
    entity: ChatDetectedEntity,
    context: Context,
    onActionDone: () -> Unit,
) {
    val (icon, actionDesc) =
        when (entity.type) {
            ChatEntityType.URL -> Icons.Default.Language to "Open link"
            ChatEntityType.PHONE -> Icons.Default.Call to "Call number"
            ChatEntityType.EMAIL -> Icons.Default.Email to "Send email"
        }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = entity.displayText,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = {
                    when (entity.type) {
                        ChatEntityType.URL -> openExternalUrl(context, entity.uri)
                        ChatEntityType.PHONE -> dialPhoneNumber(context, entity.uri)
                        ChatEntityType.EMAIL -> composeEmailToAddress(context, entity.uri)
                    }
                    onActionDone()
                },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = actionDesc,
                    modifier = Modifier.size(16.dp),
                )
            }
            IconButton(
                onClick = {
                    copyTextToClipboard(context, entity.displayText, "Copied to clipboard")
                },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "Copy detected item",
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChatLinkPreviewCard(
    preview: ChatLinkPreview,
    isOutgoing: Boolean,
    isDark: Boolean,
    textColor: Color,
    metaColor: Color,
    isInteractionEnabled: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val cardBackground =
        if (isOutgoing) {
            lerp(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.surface,
                if (isDark) 0.26f else 0.58f,
            )
        } else if (isDark) {
            lerp(
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.surface,
                0.36f,
            )
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }
    val borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.45f else 0.65f)
    val shape = RoundedCornerShape(8.dp)
    val baseModifier =
        Modifier
            .fillMaxWidth()
            .padding(top = 1.dp, bottom = 3.dp)
            .clip(shape)
    val cardModifier =
        if (isInteractionEnabled) {
            baseModifier.combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            )
        } else {
            baseModifier
        }

    Surface(
        shape = shape,
        color = cardBackground,
        border = BorderStroke(0.5.dp, borderColor),
        modifier = cardModifier,
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary),
            )
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 9.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = preview.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (preview.description.isNotBlank()) {
                    Text(
                        text = preview.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = metaColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 1.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Language,
                        contentDescription = null,
                        tint = metaColor,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = preview.siteName.ifBlank { preview.host },
                        style = MaterialTheme.typography.labelSmall,
                        color = metaColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            preview.thumbnail?.let { thumb ->
                Image(
                    bitmap = thumb,
                    contentDescription = "Link preview image",
                    contentScale = ContentScale.Crop,
                    modifier =
                        Modifier
                            .padding(end = 7.dp, top = 7.dp, bottom = 7.dp)
                            .size(62.dp)
                            .clip(RoundedCornerShape(6.dp)),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun ChatContextualActionsRow(
    actions: List<ChatContextualAction>,
    isOutgoing: Boolean,
    isDark: Boolean,
    hasActiveSelection: Boolean,
    isTextSelectionActive: Boolean,
    onActionClick: (ChatContextualAction) -> Unit,
    onBubbleClick: () -> Unit,
    onBubbleLongClick: () -> Unit,
) {
    if (actions.isEmpty()) return

    val chipBackground =
        if (isOutgoing) {
            lerp(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.surface,
                if (isDark) 0.22f else 0.62f,
            )
        } else if (isDark) {
            lerp(
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.surface,
                0.30f,
            )
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }
    val borderColor = MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.38f else 0.28f)

    FlowRow(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 1.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        actions.forEach { action ->
            val icon =
                when (action.type) {
                    ChatContextualActionType.COPY_OTP -> Icons.Default.ContentCopy
                    ChatContextualActionType.OPEN_MAPS -> Icons.Default.Place
                    ChatContextualActionType.SAVE_CONTACT -> Icons.Default.PersonAdd
                    ChatContextualActionType.ADD_CALENDAR_EVENT -> Icons.Default.Event
                    ChatContextualActionType.OPEN_LINK -> Icons.AutoMirrored.Filled.OpenInNew
                }
            val shape = RoundedCornerShape(999.dp)
            val baseModifier =
                Modifier
                    .testTag("contextual_action_${action.type.name}")
                    .clip(shape)
            val chipModifier =
                if (isTextSelectionActive) {
                    baseModifier
                } else {
                    baseModifier.combinedClickable(
                        onClick = {
                            if (hasActiveSelection) {
                                onBubbleClick()
                            } else {
                                onActionClick(action)
                            }
                        },
                        onLongClick = onBubbleLongClick,
                    )
                }

            Surface(
                shape = shape,
                color = chipBackground,
                border = BorderStroke(0.75.dp, borderColor),
                modifier = chipModifier,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = action.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
