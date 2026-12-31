package dev.zophop.ui.chats.composer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.chat.composer.ChatComposerState
import dev.zophop.core.ui.chat.composer.ChatComposerStyle
import dev.zophop.core.ui.chat.composer.ComposerCapability
import dev.zophop.core.ui.chat.composer.ComposerContextBanner
import dev.zophop.core.ui.chat.composer.ComposerContextBannerProvider
import dev.zophop.core.ui.chat.composer.ComposerProcessingStatus
import dev.zophop.data.ChatMarkdownParser
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRichContentFormatter

/**
 * Integrated edit header rendered flush inside the unified composer card.
 */
@Immutable
internal data class EditContextBanner(
    val editingMessage: ChatMessageEntity,
) : ComposerContextBanner {
    override val id: String = "edit"
    override val slotKey: String = "edit:${editingMessage.id}"
    override val hidesMicButton: Boolean = true
    override val hidesAttachAction: Boolean = true

    @Composable
    override fun Content(
        style: ChatComposerStyle,
        onDismiss: () -> Unit,
        modifier: Modifier,
    ) {
        val preview =
            remember(editingMessage.id, editingMessage.body) {
                ChatMarkdownParser.stripToPlainPreview(editingMessage.body)
            }
        Row(
            modifier =
                modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(end = 4.dp)
                    .testTag("chat_composer_edit_banner"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .width(3.5.dp)
                        .fillMaxHeight()
                        .background(style.accentColor),
            )
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = null,
                tint = style.accentColor,
                modifier = Modifier.padding(start = 10.dp).size(16.dp),
            )
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = "Editing message",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = style.accentColor,
                    maxLines = 1,
                )
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = style.metaColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Cancel edit",
                    tint = style.metaColor,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

/**
 * Integrated reply quote header rendered flush inside the unified composer card.
 */
@Immutable
internal data class ReplyContextBanner(
    val replyTo: ChatMessageEntity,
) : ComposerContextBanner {
    override val id: String = "reply"
    override val slotKey: String = "reply:${replyTo.id}"

    @Composable
    override fun Content(
        style: ChatComposerStyle,
        onDismiss: () -> Unit,
        modifier: Modifier,
    ) {
        val senderLabel = replyTo.sender.ifBlank { "Message" }
        val preview =
            remember(replyTo.id, replyTo.messageType, replyTo.body, replyTo.payloadJson) {
                ChatRichContentFormatter.formatReplyPreview(replyTo).ifBlank { "Message" }
            }
        Row(
            modifier =
                modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(end = 4.dp)
                    .testTag("chat_composer_reply_banner"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .width(3.5.dp)
                        .fillMaxHeight()
                        .background(style.accentColor),
            )
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = senderLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = style.accentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = style.metaColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Cancel reply",
                    tint = style.metaColor,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

/**
 * Integrated attachment processing banner rendered inside the unified composer header slot.
 */
@Immutable
internal data class ProcessingContextBanner(
    val status: ComposerProcessingStatus,
) : ComposerContextBanner {
    override val id: String = "processing"
    override val slotKey: String = "processing:${status.label}"

    @Composable
    override fun Content(
        style: ChatComposerStyle,
        onDismiss: () -> Unit,
        modifier: Modifier,
    ) {
        Column(modifier = modifier.fillMaxWidth()) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = status.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = style.textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    status.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = style.metaColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Cancel attachment",
                        tint = style.metaColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            val progress = status.progress
            if (progress != null && !status.isIndeterminate) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    color = style.accentColor,
                    trackColor = style.dividerColor,
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                )
            } else {
                LinearProgressIndicator(
                    color = style.accentColor,
                    trackColor = style.dividerColor,
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                )
            }
        }
    }
}

internal object EditBannerProvider : ComposerContextBannerProvider {
    override val id: String = "edit_banner_provider"
    override val requiredCapability: ComposerCapability = ComposerCapability.EDIT_MESSAGE
    override val priority: Int = 100

    override fun resolve(state: ChatComposerState): ComposerContextBanner? =
        state.editingTarget?.let { EditContextBanner(it) }
}

internal object ReplyBannerProvider : ComposerContextBannerProvider {
    override val id: String = "reply_banner_provider"
    override val requiredCapability: ComposerCapability = ComposerCapability.REPLY_MESSAGE
    override val priority: Int = 80

    override fun resolve(state: ChatComposerState): ComposerContextBanner? =
        if (state.isEditing) null else state.replyTarget?.let { ReplyContextBanner(it) }
}

internal object ProcessingBannerProvider : ComposerContextBannerProvider {
    override val id: String = "processing_banner_provider"
    override val priority: Int = 40

    override fun resolve(state: ChatComposerState): ComposerContextBanner? =
        state.processingStatus?.let { ProcessingContextBanner(it) }
}
