package dev.zophop.ui.chats.composer

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.TransferableContent
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.chat.composer.ChatComposerState
import dev.zophop.core.ui.chat.composer.ChatComposerStyle
import dev.zophop.core.ui.chat.composer.ComposerActionSlot
import dev.zophop.core.ui.chat.composer.ComposerCapability
import dev.zophop.core.ui.chat.composer.ComposerContentIntake
import dev.zophop.core.ui.chat.composer.ComposerPrimaryAction
import dev.zophop.core.ui.chat.composer.ComposerSuggestionPlugin
import dev.zophop.core.ui.chat.composer.ComposerToolbarAction
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.ui.chats.ChatMentionCandidate
import dev.zophop.ui.chats.applyMentionSelection
import dev.zophop.ui.chats.extractActiveMentionToken
import dev.zophop.ui.chats.filterMentionCandidates
import java.util.Locale

internal class AttachmentToolbarAction(
    private val onOpenAttachmentPicker: () -> Unit,
) : ComposerToolbarAction {
    override val id: String = "attach_media"
    override val slot: ComposerActionSlot = ComposerActionSlot.TRAILING
    override val requiredCapability: ComposerCapability = ComposerCapability.RICH_MEDIA
    override val priority: Int = 20

    override fun isVisible(state: ChatComposerState): Boolean = !state.isEditing

    @Composable
    override fun Content(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier,
    ) {
        IconButton(
            onClick = {
                state.closePanel()
                onOpenAttachmentPicker()
            },
            modifier = modifier.size(36.dp),
        ) {
            Icon(
                imageVector = Icons.Default.AttachFile,
                contentDescription = "Attach media or share",
                tint = style.metaColor,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

internal class CameraToolbarAction(
    private val onOpenQuickCamera: () -> Unit,
) : ComposerToolbarAction {
    override val id: String = "quick_camera"
    override val slot: ComposerActionSlot = ComposerActionSlot.TRAILING
    override val requiredCapability: ComposerCapability = ComposerCapability.RICH_MEDIA
    override val priority: Int = 10

    @Composable
    override fun Content(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier,
    ) {
        val visible by remember(state) {
            derivedStateOf { state.draft.isBlank && !state.isFormatTrayOpen && !state.isEditing }
        }
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(150)) + expandHorizontally(tween(150)) + scaleIn(initialScale = 0.85f),
            exit = fadeOut(tween(100)) + shrinkHorizontally(tween(120)) + scaleOut(targetScale = 0.85f),
        ) {
            IconButton(
                onClick = {
                    state.closePanel()
                    onOpenQuickCamera()
                },
                modifier = modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.CameraAlt,
                    contentDescription = "Quick camera",
                    tint = style.metaColor,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

internal class SendOrSavePrimaryAction(
    private val onSendClick: () -> Unit,
) : ComposerPrimaryAction {
    override val id: String = "send_or_save"
    override val transitionKey: String = "send"
    override val priority: Int = 50

    override fun isActive(state: ChatComposerState): Boolean = true

    @Composable
    override fun Content(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier,
    ) {
        val hasDraft by remember(state.draft) { derivedStateOf { !state.draft.isBlank } }
        val containerColor by animateColorAsState(
            targetValue = if (hasDraft) style.accentColor else style.accentColor.copy(alpha = 0.38f),
            animationSpec = tween(160),
            label = "SendButtonContainerColor",
        )
        FilledIconButton(
            onClick = onSendClick,
            enabled = hasDraft,
            colors =
                IconButtonDefaults.filledIconButtonColors(
                    containerColor = containerColor,
                    contentColor = style.onAccentColor,
                    disabledContainerColor = containerColor,
                    disabledContentColor = style.onAccentColor.copy(alpha = 0.78f),
                ),
            modifier =
                modifier
                    .size(48.dp)
                    .testTag("chat_send_button"),
        ) {
            Icon(
                imageVector = if (state.isEditing) Icons.Default.Check else Icons.AutoMirrored.Filled.Send,
                contentDescription = if (state.isEditing) "Save edit" else "Send message",
            )
        }
    }
}

internal class MentionSuggestionPlugin(
    private val draftTextState: TextFieldState,
    private val candidates: List<ChatMentionCandidate>,
) : ComposerSuggestionPlugin {
    override val id: String = "mentions"
    override val requiredCapability: ComposerCapability = ComposerCapability.MENTIONS
    override val priority: Int = 100

    @Composable
    override fun rememberVisible(state: ChatComposerState): Boolean {
        val visible by remember(draftTextState, candidates) {
            derivedStateOf {
                if (candidates.isEmpty()) {
                    false
                } else {
                    val token = extractActiveMentionToken(draftTextState.text, draftTextState.selection.start)
                    token != null && filterMentionCandidates(candidates, token.query).isNotEmpty()
                }
            }
        }
        return visible
    }

    @Composable
    override fun Content(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier,
    ) {
        val activeToken by remember(draftTextState, candidates) {
            derivedStateOf {
                extractActiveMentionToken(draftTextState.text, draftTextState.selection.start)
            }
        }
        val filtered by remember(activeToken, candidates) {
            derivedStateOf {
                val token = activeToken ?: return@derivedStateOf emptyList()
                filterMentionCandidates(candidates, token.query)
            }
        }
        if (filtered.isEmpty()) return
        MentionSuggestionBar(
            candidates = filtered,
            style = style,
            onSelect = { candidate ->
                val token = activeToken ?: return@MentionSuggestionBar
                applyMentionSelection(draftTextState, token, candidate.username)
            },
            modifier = modifier,
        )
    }
}

internal object KeyboardRichContentIntake : ComposerContentIntake {
    override val id: String = "keyboard_rich_content"
    override val requiredCapability: ComposerCapability = ComposerCapability.RICH_MEDIA
    override val priority: Int = 100

    override fun acceptsMimeType(mimeType: String): Boolean {
        val normalized = mimeType.lowercase(Locale.ROOT)
        return normalized.startsWith("image/") ||
            normalized.startsWith("video/") ||
            normalized.startsWith("audio/") ||
            normalized.startsWith("application/")
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun rememberRichContentReceiveListener(
    canSendRichMessage: Boolean,
    onReceiveRichUris: (uris: List<Uri>, fromKeyboard: Boolean, retainToken: Any?) -> Unit,
): ReceiveContentListener? =
    remember(canSendRichMessage) {
        if (!canSendRichMessage) {
            null
        } else {
            ReceiveContentListener { transferableContent ->
                val clipData = transferableContent.clipEntry.clipData
                val hasUriItem =
                    (0 until clipData.itemCount).any { idx ->
                        clipData.getItemAt(idx).uri != null
                    }
                if (!hasUriItem) {
                    return@ReceiveContentListener transferableContent
                }
                val receivedUris = mutableListOf<Uri>()
                val remaining =
                    transferableContent.consume { item ->
                        val uri = item.uri
                        if (uri != null) {
                            receivedUris.add(uri)
                            true
                        } else {
                            false
                        }
                    }
                if (receivedUris.isNotEmpty()) {
                    val fromKeyboard =
                        transferableContent.source == TransferableContent.Source.Keyboard
                    onReceiveRichUris(receivedUris, fromKeyboard, transferableContent)
                }
                remaining
            }
        }
    }

@Composable
private fun MentionSuggestionBar(
    candidates: List<ChatMentionCandidate>,
    style: ChatComposerStyle,
    onSelect: (ChatMentionCandidate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Surface(
        color = style.fieldBg,
        border = BorderStroke(0.5.dp, style.borderColor),
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 2.dp,
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .testTag("mention_suggestion_bar"),
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(
                items = candidates,
                key = { "${it.peerId}:${it.username}" },
                contentType = { "mention_candidate" },
            ) { candidate ->
                val avatarBitmap =
                    remember(candidate.avatarUri, candidate.peerId, candidate.displayName) {
                        val path =
                            PeerProfileImageStore.resolvePeerImagePath(
                                context = context,
                                pathOrUri = candidate.avatarUri,
                                peerId = candidate.peerId,
                                name = candidate.displayName,
                            )
                        if (path.isNotBlank()) {
                            PeerProfileImageStore.loadBitmap(context, path, maxDimPx = 96)?.asImageBitmap()
                        } else {
                            null
                        }
                    }
                Surface(
                    onClick = { onSelect(candidate) },
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(0.5.dp, style.accentColor.copy(alpha = 0.25f)),
                    modifier = Modifier.testTag("mention_chip_${candidate.username}"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(22.dp),
                        ) {
                            if (avatarBitmap != null) {
                                Image(
                                    bitmap = avatarBitmap,
                                    contentDescription = candidate.displayName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = candidate.displayName.take(1).uppercase(Locale.ROOT).ifBlank { "@" },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                        }
                        Text(
                            text = candidate.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = style.textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "@${candidate.username}",
                            style = MaterialTheme.typography.labelSmall,
                            color = style.accentColor,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
