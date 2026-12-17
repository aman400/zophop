package dev.zophop.ui.chats

import android.view.ContextThemeWrapper
import android.view.ViewGroup
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.emoji2.emojipicker.EmojiPickerView
import dev.zophop.core.ui.LocalAppIsDark
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichLimits

internal val QUICK_REACTION_EMOJIS = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")
internal val EXTENDED_REACTION_EMOJIS =
    listOf(
        "👍", "❤️", "😂", "😮", "😢", "🙏",
        "🔥", "👏", "🎉", "💯", "🤔", "👀",
        "✅", "❌", "🚀", "⚡", "🥳", "😎",
    )

@Composable
internal fun ChatComposerReplyBanner(
    replyTo: ChatMessageEntity,
    palette: ChatWindowPalette,
    onDismiss: () -> Unit,
) {
    val senderLabel = replyTo.sender.ifBlank { "Message" }
    val preview =
        remember(replyTo.id, replyTo.messageType, replyTo.body, replyTo.payloadJson) {
            ChatRichContentFormatter.formatReplyPreview(replyTo).ifBlank { "Message" }
        }
    Surface(
        color = palette.composerFieldBg,
        border = BorderStroke(0.5.dp, palette.incomingBorder),
        shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .testTag("chat_composer_reply_banner"),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier =
                    Modifier
                        .width(4.dp)
                        .fillMaxHeight()
                        .background(palette.accent),
            )
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = senderLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.incomingMeta,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Cancel reply",
                    tint = palette.incomingMeta,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
internal fun ChatBubbleReplyQuote(
    sender: String,
    preview: String,
    accentColor: Color,
    bubbleColor: Color,
    textColor: Color,
    metaColor: Color,
    isDark: Boolean,
    isDeletedQuote: Boolean = false,
    onClick: () -> Unit,
) {
    val quoteBg = lerp(bubbleColor, MaterialTheme.colorScheme.surface, if (isDark) 0.25f else 0.55f)
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = quoteBg,
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onClick),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
        ) {
            Box(
                modifier =
                    Modifier
                        .width(3.5.dp)
                        .fillMaxHeight()
                        .background(accentColor),
            )
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = sender.ifBlank { "Message" },
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = accentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = preview.ifBlank { "Original message" },
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 12.sp,
                    fontStyle = if (isDeletedQuote) FontStyle.Italic else FontStyle.Normal,
                    color = metaColor.takeIf { it != Color.Unspecified } ?: textColor.copy(alpha = 0.78f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
internal fun ChatQuickReactionBar(
    selectedMessage: ChatMessageEntity,
    reactionsForMessage: List<ChatReactionEntity>,
    onToggleEmoji: (String) -> Unit,
    onOpenMoreEmojis: () -> Unit,
    onReply: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val myActiveEmoji =
        remember(reactionsForMessage) {
            reactionsForMessage
                .firstOrNull { it.reactorPeerId == ChatRichLimits.LOCAL_SELF_REACTOR_ID && !it.isRemoved }
                ?.emoji
        }
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        tonalElevation = 4.dp,
        shadowElevation = 4.dp,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.testTag("chat_quick_reaction_bar"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            QUICK_REACTION_EMOJIS.forEach { emoji ->
                val isSelected = emoji == myActiveEmoji
                val pillColor by
                    animateColorAsState(
                        targetValue =
                            if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                Color.Transparent
                            },
                        animationSpec = tween(180),
                        label = "QuickReactionPillColor",
                    )
                val emojiScale by
                    animateFloatAsState(
                        targetValue = if (isSelected) 1.15f else 1f,
                        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium),
                        label = "QuickReactionEmojiScale",
                    )
                Surface(
                    shape = CircleShape,
                    color = pillColor,
                    modifier =
                        Modifier
                            .graphicsLayer {
                                scaleX = emojiScale
                                scaleY = emojiScale
                            }
                            .clip(CircleShape)
                            .clickable { onToggleEmoji(emoji) },
                ) {
                    Text(
                        text = emoji,
                        fontSize = 20.sp,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                    )
                }
            }
            IconButton(
                onClick = onOpenMoreEmojis,
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "More reactions",
                    modifier = Modifier.size(18.dp),
                )
            }
            if (onReply != null && selectedMessage.id.isNotBlank()) {
                IconButton(
                    onClick = onReply,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Reply,
                        contentDescription = "Reply to message",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

internal class ChatEmojiPickerReuseHolder {
    var picker: EmojiPickerView? = null
    var isDark: Boolean = false
    var onEmojiPicked: (String) -> Unit = {}

    fun clear() {
        (picker?.parent as? ViewGroup)?.removeView(picker)
        picker = null
        onEmojiPicked = {}
    }
}

@Composable
internal fun ChatEmojiPickerView(
    isDark: Boolean,
    onEmojiPicked: (String) -> Unit,
    modifier: Modifier = Modifier,
    gridColumns: Int = 9,
    reuseHolder: ChatEmojiPickerReuseHolder? = null,
) {
    val latestOnPicked by rememberUpdatedState(onEmojiPicked)
    val themeRes =
        if (isDark) {
            android.R.style.Theme_Material_NoActionBar
        } else {
            android.R.style.Theme_Material_Light_NoActionBar
        }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val reusable = reuseHolder?.picker?.takeIf { reuseHolder.isDark == isDark }
            if (reusable != null) {
                (reusable.parent as? ViewGroup)?.removeView(reusable)
                reusable.emojiGridColumns = gridColumns
                reuseHolder.onEmojiPicked = latestOnPicked
                reusable
            } else {
                val themedContext = ContextThemeWrapper(ctx, themeRes)
                EmojiPickerView(themedContext).apply {
                    emojiGridColumns = gridColumns
                    setOnEmojiPickedListener { item ->
                        if (reuseHolder != null) {
                            reuseHolder.onEmojiPicked(item.emoji)
                        } else {
                            latestOnPicked(item.emoji)
                        }
                    }
                    if (reuseHolder != null) {
                        (reuseHolder.picker?.parent as? ViewGroup)?.removeView(reuseHolder.picker)
                        reuseHolder.picker = this
                        reuseHolder.isDark = isDark
                        reuseHolder.onEmojiPicked = latestOnPicked
                    }
                }
            }
        },
        update = { picker ->
            if (picker.emojiGridColumns != gridColumns) {
                picker.emojiGridColumns = gridColumns
            }
            if (reuseHolder != null) {
                reuseHolder.onEmojiPicked = onEmojiPicked
            }
        },
        onRelease = { view ->
            if (reuseHolder != null) {
                (view.parent as? ViewGroup)?.removeView(view)
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun ChatFullEmojiPickerSheet(
    onPickEmoji: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val isDark = LocalAppIsDark.current ?: isSystemInDarkTheme()
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "React with emoji",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EXTENDED_REACTION_EMOJIS.take(6).forEach { emoji ->
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier =
                            Modifier
                                .clip(CircleShape)
                                .clickable {
                                    onPickEmoji(emoji)
                                    onDismiss()
                                },
                    ) {
                        Text(
                            text = emoji,
                            fontSize = 22.sp,
                            modifier = Modifier.padding(8.dp),
                        )
                    }
                }
            }
            ChatEmojiPickerView(
                isDark = isDark,
                onEmojiPicked = { emoji ->
                    onPickEmoji(emoji)
                    onDismiss()
                },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(320.dp),
            )
            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatReactionChipsRow(
    reactions: List<ChatReactionEntity>,
    isOutgoing: Boolean,
    onToggleReaction: (String) -> Unit,
    onShowDetails: () -> Unit,
) {
    val active = reactions.filter { !it.isRemoved && it.emoji.isNotBlank() }
    if (active.isEmpty()) return
    val grouped =
        remember(active) {
            active.groupBy { it.emoji }.entries.toList()
        }
    FlowRow(
        modifier =
            Modifier
                .padding(start = 6.dp, end = 6.dp)
                .animateContentSize(
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.8f),
                ),
        horizontalArrangement = if (isOutgoing) Arrangement.End else Arrangement.Start,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        grouped.forEach { (emoji, list) ->
            val scaleAnim = remember(emoji) { Animatable(0.4f) }
            LaunchedEffect(emoji) {
                scaleAnim.animateTo(
                    targetValue = 1f,
                    animationSpec =
                        spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                )
            }
            val hasSelf = list.any { it.reactorPeerId == ChatRichLimits.LOCAL_SELF_REACTOR_ID }
            val chipBg by
                animateColorAsState(
                    targetValue =
                        if (hasSelf) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                    animationSpec = tween(180),
                    label = "ReactionChipBg",
                )
            val chipBorder by
                animateColorAsState(
                    targetValue =
                        if (hasSelf) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                    animationSpec = tween(180),
                    label = "ReactionChipBorder",
                )
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = chipBg,
                border = BorderStroke(width = 0.8.dp, color = chipBorder),
                shadowElevation = 2.dp,
                tonalElevation = 2.dp,
                modifier =
                    Modifier
                        .padding(end = 4.dp)
                        .graphicsLayer {
                            scaleX = scaleAnim.value
                            scaleY = scaleAnim.value
                        }
                        .clip(RoundedCornerShape(14.dp))
                        .combinedClickable(
                            onClick = { onToggleReaction(emoji) },
                            onLongClick = onShowDetails,
                        ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(text = emoji, fontSize = 13.sp)
                    if (list.size > 1) {
                        Text(
                            text = list.size.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color =
                                if (hasSelf) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatReactionDetailsSheet(
    reactions: List<ChatReactionEntity>,
    onToggleSelfEmoji: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val active = reactions.filter { !it.isRemoved && it.emoji.isNotBlank() }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "Reactions (${active.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            active.forEach { reaction ->
                val isSelf = reaction.reactorPeerId == ChatRichLimits.LOCAL_SELF_REACTOR_ID
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = isSelf) {
                                onToggleSelfEmoji(reaction.emoji)
                                onDismiss()
                            },
                ) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = if (isSelf) "You" else reaction.reactorName.ifBlank { "Peer" },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (isSelf) {
                                Text(
                                    text = "Tap to remove",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Text(text = reaction.emoji, fontSize = 22.sp)
                    }
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}
