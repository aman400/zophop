package dev.zophop.desktop

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.automirrored.outlined.StickyNote2
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.TextFormat
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.core.ui.chat.composer.ChatComposerCapabilities
import dev.zophop.core.ui.chat.composer.ChatComposerMarkdownBar
import dev.zophop.core.ui.chat.composer.ChatComposerMarkdownInlinePreview
import dev.zophop.core.ui.chat.composer.ChatComposerMarkdownPreviewStrip
import dev.zophop.core.ui.chat.composer.ChatComposerRegistry
import dev.zophop.core.ui.chat.composer.ChatComposerShell
import dev.zophop.core.ui.chat.composer.ChatComposerState
import dev.zophop.core.ui.chat.composer.ChatComposerStickerTray
import dev.zophop.core.ui.chat.composer.ChatComposerStyle
import dev.zophop.core.ui.chat.composer.ChatComposerSubmissionHost
import dev.zophop.core.ui.chat.composer.ComposerActionSlot
import dev.zophop.core.ui.chat.composer.ComposerCapability
import dev.zophop.core.ui.chat.composer.ComposerContextBanner
import dev.zophop.core.ui.chat.composer.ComposerContextBannerProvider
import dev.zophop.core.ui.chat.composer.ComposerDraftPort
import dev.zophop.core.ui.chat.composer.ComposerModePlugin
import dev.zophop.core.ui.chat.composer.ComposerPanelPlugin
import dev.zophop.core.ui.chat.composer.ComposerPreviewMode
import dev.zophop.core.ui.chat.composer.ComposerPreviewPlugin
import dev.zophop.core.ui.chat.composer.ComposerPrimaryAction
import dev.zophop.core.ui.chat.composer.ComposerProcessingStatus
import dev.zophop.core.ui.chat.composer.ComposerSubmission
import dev.zophop.core.ui.chat.composer.ComposerTextPlugin
import dev.zophop.core.ui.chat.composer.ComposerToolbarAction
import dev.zophop.core.ui.chat.composer.ComposerTrayPlugin
import dev.zophop.core.ui.chat.composer.InMemoryStickerPackProvider
import dev.zophop.core.ui.chat.composer.StickerItem
import dev.zophop.core.ui.chat.composer.StickerPackProvider
import dev.zophop.core.ui.chat.composer.resolveMarkdownShortcutFormat
import dev.zophop.data.ChatMarkdownEditorRole
import dev.zophop.data.ChatMarkdownFormat
import dev.zophop.data.ChatMarkdownFormatter
import dev.zophop.data.ChatMarkdownParser
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRichContentFormatter
import kotlinx.coroutines.CoroutineScope
import java.awt.FileDialog
import java.awt.Frame
import java.io.ByteArrayInputStream
import java.io.File
import java.text.BreakIterator
import java.util.Locale
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip

private data class EmojiCategoryGroup(
    val id: String,
    val label: String,
    val emojis: List<String>,
)

private val EMOJI_CATEGORIES =
    listOf(
        EmojiCategoryGroup(
            id = "smileys",
            label = "Smileys",
            emojis =
                listOf(
                    "😀", "😃", "😄", "😁", "😆", "😅", "😂", "🤣", "😊", "😇",
                    "🙂", "🙃", "😉", "😌", "😍", "🥰", "😘", "😗", "😙", "😚",
                    "😋", "😛", "😜", "🤪", "😝", "🤑", "🤗", "🤭", "🤫", "🤔",
                    "🤐", "🤨", "😐", "😑", "😶", "😏", "😒", "🙄", "😬", "😔",
                    "😪", "😴", "😷", "🤒", "🤕", "🤢", "🤮", "🤧", "🥵", "🥶",
                    "🥴", "😵", "🤯", "🤠", "🥳", "😎", "🤓", "🧐", "😕", "😟",
                    "🙁", "😮", "😯", "😲", "😳", "🥺", "😦", "😧", "😨", "😰",
                    "😥", "😢", "😭", "😱", "😖", "😣", "😞", "😓", "😩", "😫",
                ),
        ),
        EmojiCategoryGroup(
            id = "gestures",
            label = "Gestures",
            emojis =
                listOf(
                    "👍", "👎", "👌", "🤌", "🤏", "✌️", "🤞", "🤟", "🤘", "🤙",
                    "👈", "👉", "👆", "👇", "☝️", "✋", "🤚", "🖐️", "🖖", "👋",
                    "👏", "🙌", "👐", "🤲", "🤝", "🙏", "✍️", "💪", "🦾", "🫶",
                ),
        ),
        EmojiCategoryGroup(
            id = "hearts",
            label = "Hearts",
            emojis =
                listOf(
                    "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍", "🤎", "💔",
                    "❣️", "💕", "💞", "💓", "💗", "💖", "💘", "💝", "💟", "✨",
                    "🔥", "💥", "💫", "⭐", "🌟", "💯", "🎉", "🎊", "🎈", "🎁",
                ),
        ),
        EmojiCategoryGroup(
            id = "objects",
            label = "Objects",
            emojis =
                listOf(
                    "📱", "💻", "🖥️", "⌨️", "🖱️", "📷", "📸", "📹", "🎥", "📞",
                    "☎️", "📧", "📨", "📩", "📄", "📁", "📂", "📎", "📌", "📍",
                    "🔒", "🔓", "🔑", "🛡️", "🔔", "⏰", "📅", "🗓️", "🚀", "🚗",
                    "☕", "🍕", "🍔", "🍟", "🍩", "🎂", "🍎", "🍓", "🌮", "🍿",
                ),
        ),
        EmojiCategoryGroup(
            id = "symbols",
            label = "Symbols",
            emojis =
                listOf(
                    "✅", "❌", "⚠️", "ℹ️", "❓", "❗", "‼️", "⁉️", "➕", "➖",
                    "✖️", "➗", "➡️", "⬅️", "⬆️", "⬇️", "🔄", "🔁", "▶️", "⏸️",
                    "⏹️", "⏺️", "🔇", "🔊", "🎵", "🎶", "💬", "💭", "🟢", "🔴",
                ),
        ),
    )

internal val PHOTO_VIDEO_EXTENSIONS =
    setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "mp4", "mov", "mkv", "avi", "webm")

/**
 * Adapts Desktop [TextFieldValue] to the shared KMP [ComposerDraftPort], preserving cursor
 * position on external text sync instead of snapping to the end of the line.
 */
@Stable
private class DesktopTextFieldValueDraftPort(
    initial: String,
    private val onDraftChange: (String) -> Unit,
) : ComposerDraftPort {
    var fieldValue by mutableStateOf(TextFieldValue(text = initial, selection = TextRange(initial.length)))
        private set

    override val text: CharSequence
        get() = fieldValue.text

    override val selectionStart: Int
        get() = fieldValue.selection.start

    override val selectionEnd: Int
        get() = fieldValue.selection.end

    fun onFieldValueChange(next: TextFieldValue) {
        val textChanged = next.text != fieldValue.text
        fieldValue = next
        if (textChanged) {
            onDraftChange(next.text)
        }
    }

    fun syncFromExternal(externalDraft: String) {
        if (externalDraft == fieldValue.text) return
        val clampedStart = fieldValue.selection.start.coerceIn(0, externalDraft.length)
        val clampedEnd = fieldValue.selection.end.coerceIn(0, externalDraft.length)
        fieldValue = TextFieldValue(text = externalDraft, selection = TextRange(clampedStart, clampedEnd))
    }

    override fun replaceAll(
        newText: String,
        selectionStart: Int,
        selectionEnd: Int,
    ) {
        val s = selectionStart.coerceIn(0, newText.length)
        val e = selectionEnd.coerceIn(0, newText.length)
        fieldValue = TextFieldValue(text = newText, selection = TextRange(s, e))
        onDraftChange(newText)
    }

    override fun insertAtCursor(insertion: String) {
        val raw = fieldValue.text
        val s = fieldValue.selection.min.coerceIn(0, raw.length)
        val e = fieldValue.selection.max.coerceIn(0, raw.length)
        val updated = raw.replaceRange(s, e, insertion)
        val cursor = s + insertion.length
        fieldValue = TextFieldValue(text = updated, selection = TextRange(cursor))
        onDraftChange(updated)
    }

    override fun deletePreviousGrapheme() {
        val raw = fieldValue.text
        if (raw.isEmpty()) return
        val s = fieldValue.selection.min.coerceIn(0, raw.length)
        val e = fieldValue.selection.max.coerceIn(0, raw.length)
        when {
            s != e -> {
                val updated = raw.removeRange(s, e)
                fieldValue = TextFieldValue(updated, TextRange(s))
                onDraftChange(updated)
            }
            s > 0 -> {
                val iterator = BreakIterator.getCharacterInstance().apply { setText(raw) }
                val deleteFrom = iterator.preceding(s).takeIf { it != BreakIterator.DONE } ?: (s - 1)
                val updated = raw.removeRange(deleteFrom, s)
                fieldValue = TextFieldValue(updated, TextRange(deleteFrom))
                onDraftChange(updated)
            }
        }
    }

    override fun clear() {
        fieldValue = TextFieldValue("", TextRange.Zero)
        onDraftChange("")
    }
}

private fun DesktopChatPalette.toComposerStyle(): ChatComposerStyle =
    ChatComposerStyle(
        fieldBg = composerFieldBg,
        headerBg = incomingText.copy(alpha = 0.04f),
        previewBg = incomingMeta.copy(alpha = 0.06f),
        borderColor = incomingBorder.copy(alpha = 0.50f),
        focusedBorderColor = accent.copy(alpha = 0.42f),
        dividerColor = incomingBorder.copy(alpha = 0.42f),
        textColor = incomingText,
        metaColor = incomingMeta,
        accentColor = accent,
        onAccentColor = onAccent,
        isDark = false,
        collapsedCornerRadius = 22.dp,
        expandedCornerRadius = 16.dp,
        minInputRowHeight = 44.dp,
        primaryActionSize = 44.dp,
        horizontalPadding = 12.dp,
        verticalPadding = 10.dp,
        defaultPanelHeight = 280.dp,
        minPanelHeight = 220.dp,
        maxPanelHeight = 320.dp,
    )

@Composable
internal fun DesktopChatComposer(
    chatId: String,
    draft: String,
    onDraftChange: (String) -> Unit,
    palette: DesktopChatPalette,
    scope: CoroutineScope,
    onSendText: () -> Unit,
    onSendMediaFiles: (List<File>) -> Unit,
    onSendDocumentFile: (File) -> Unit,
    onSendVoiceNote: (RecordedVoiceNote) -> Unit,
    onError: (String?) -> Unit,
    onPickFromImmich: (() -> Unit)? = null,
    onPickEvent: (() -> Unit)? = null,
    onPickCycle: (() -> Unit)? = null,
    onSendSticker: ((StickerItem, ChatMessageEntity?) -> Unit)? = null,
    stickerPackProvider: StickerPackProvider? = null,
    replyTarget: ChatMessageEntity? = null,
    editTarget: ChatMessageEntity? = null,
    processingStatus: ComposerProcessingStatus? = null,
    onDismissReply: () -> Unit = {},
    onDismissEdit: () -> Unit = {},
    enterToSend: Boolean = true,
    isEditing: Boolean = editTarget != null,
    previewMode: ComposerPreviewMode = ComposerPreviewMode.LIVE_STRIP,
) {
    val recorder = remember(chatId) { DesktopVoiceNoteRecorder(scope) }
    val recordingState by recorder.state.collectAsState()
    val composerFocusRequester = remember(chatId) { FocusRequester() }
    val latestOnDraftChange by rememberUpdatedState(onDraftChange)
    val latestOnSendText by rememberUpdatedState(onSendText)
    val latestOnDismissReply by rememberUpdatedState(onDismissReply)
    val latestOnDismissEdit by rememberUpdatedState(onDismissEdit)
    val latestOnSendSticker by rememberUpdatedState(onSendSticker)
    val resolvedStickerProvider = remember(stickerPackProvider) { stickerPackProvider ?: InMemoryStickerPackProvider() }

    val draftPort =
        remember(chatId) {
            DesktopTextFieldValueDraftPort(initial = draft, onDraftChange = { latestOnDraftChange(it) })
        }
    LaunchedEffect(draft) {
        draftPort.syncFromExternal(draft)
    }

    val composerState =
        remember(chatId, draftPort, previewMode) {
            ChatComposerState(
                draft = draftPort,
                previewMode = previewMode,
                onRequestFocus = { composerFocusRequester.requestFocus() },
                onReplyDismissed = { latestOnDismissReply() },
                onEditDismissed = { latestOnDismissEdit() },
            )
        }

    LaunchedEffect(replyTarget) {
        composerState.syncReplyTarget(replyTarget)
    }
    LaunchedEffect(editTarget?.id) {
        composerState.syncEditingTarget(editTarget, populateDraft = false)
    }
    LaunchedEffect(processingStatus) {
        composerState.syncProcessingStatus(processingStatus)
    }

    DisposableEffect(chatId) {
        onDispose { recorder.cancel() }
    }

    val applyFormat: (ChatMarkdownFormat) -> Unit =
        remember(draftPort, composerState) {
            { format ->
                val edit =
                    ChatMarkdownFormatter.applyFormat(
                        text = draftPort.fieldValue.text,
                        selectionStart = draftPort.fieldValue.selection.start,
                        selectionEnd = draftPort.fieldValue.selection.end,
                        format = format,
                    )
                draftPort.replaceAll(edit.text, edit.selectionStart, edit.selectionEnd)
                composerState.requestFocus()
            }
        }

    val handleSubmit: (ComposerSubmission) -> Unit =
        remember {
            { submission ->
                when (submission) {
                    is ComposerSubmission.Text,
                    is ComposerSubmission.Edit,
                    -> latestOnSendText()
                    is ComposerSubmission.Sticker ->
                        latestOnSendSticker?.invoke(submission.sticker, submission.replyTo)
                    is ComposerSubmission.RichContent -> Unit
                }
            }
        }

    val onSendClick: () -> Unit =
        remember(composerState) {
            {
                if (draftPort.text.isNotBlank()) {
                    composerState.closeTray(ChatComposerState.TRAY_MARKDOWN)
                    if (previewMode == ComposerPreviewMode.INLINE_TOGGLE) {
                        composerState.updatePreviewOpen(false)
                    }
                    latestOnSendText()
                }
            }
        }

    val markdownVisualTransformation =
        remember(palette.incomingMeta, palette.accent) {
            desktopMarkdownVisualTransformation(
                markerColor = palette.incomingMeta.copy(alpha = 0.5f),
                accentColor = palette.accent,
                codeBgColor = palette.accent.copy(alpha = 0.14f),
            )
        }

    val style = remember(palette) { palette.toComposerStyle() }
    val capabilities =
        remember(enterToSend) {
            ChatComposerCapabilities(enterToSend = enterToSend)
        }

    val registry =
        remember(
            recorder,
            recordingState,
            resolvedStickerProvider,
            onSendMediaFiles,
            onSendDocumentFile,
            onSendVoiceNote,
            onPickFromImmich,
            onError,
            isEditing,
        ) {
            ChatComposerRegistry(
                bannerProviders =
                    listOf(
                        DesktopEditBannerProvider,
                        DesktopReplyBannerProvider,
                        DesktopProcessingBannerProvider,
                    ),
                modePlugins =
                    listOf(
                        object : ComposerModePlugin {
                            override val id = "desktop_voice"
                            override val requiredCapability = ComposerCapability.VOICE_RECORDING
                            override val priority = 100

                            override fun isActive(state: ChatComposerState): Boolean = recordingState.isRecording

                            @Composable
                            override fun Content(
                                state: ChatComposerState,
                                style: ChatComposerStyle,
                                modifier: Modifier,
                            ) {
                                DesktopVoiceRecordingBar(
                                    state = recordingState,
                                    recorder = recorder,
                                    palette = palette,
                                    onDelete = {
                                        recorder.cancel()
                                        onError(null)
                                    },
                                    onTogglePause = { recorder.togglePause() },
                                    onSend = {
                                        val recorded = recorder.stopAndBuildWav()
                                        if (recorded != null) {
                                            onSendVoiceNote(recorded)
                                        } else {
                                            onError("Voice note was empty")
                                        }
                                    },
                                )
                            }
                        },
                    ),
                panelPlugins =
                    listOf(
                        object : ComposerPanelPlugin {
                            override val id = ChatComposerState.PANEL_EMOJI
                            override val tabGroup = ChatComposerState.TAB_GROUP_MEDIA_INPUT
                            override val tabLabel = "Emoji"
                            override val icon: ImageVector = Icons.Outlined.EmojiEmotions
                            override val activeIcon: ImageVector = Icons.Filled.EmojiEmotions
                            override val priority = 100

                            @Composable
                            override fun HeaderActions(
                                state: ChatComposerState,
                                style: ChatComposerStyle,
                            ) {
                                IconButton(
                                    onClick = { state.draft.deletePreviousGrapheme() },
                                    enabled = state.draft.isNotEmpty,
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Backspace,
                                        contentDescription = "Delete character",
                                        tint = if (state.draft.isNotEmpty) style.textColor else style.metaColor.copy(alpha = 0.4f),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { state.closePanel() },
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "Close panel",
                                        tint = style.metaColor,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }

                            @Composable
                            override fun Content(
                                state: ChatComposerState,
                                style: ChatComposerStyle,
                                modifier: Modifier,
                            ) {
                                DesktopEmojiPanelContent(
                                    style = style,
                                    onPickEmoji = { emoji -> state.draft.insertAtCursor(emoji) },
                                    modifier = modifier.fillMaxSize(),
                                )
                            }
                        },
                        object : ComposerPanelPlugin {
                            override val id = ChatComposerState.PANEL_STICKERS
                            override val requiredCapability = ComposerCapability.STICKERS
                            override val tabGroup = ChatComposerState.TAB_GROUP_MEDIA_INPUT
                            override val tabLabel = "Stickers"
                            override val icon: ImageVector = Icons.AutoMirrored.Outlined.StickyNote2
                            override val activeIcon: ImageVector = Icons.AutoMirrored.Filled.StickyNote2
                            override val priority = 90

                            @Composable
                            override fun HeaderActions(
                                state: ChatComposerState,
                                style: ChatComposerStyle,
                            ) {
                                IconButton(
                                    onClick = { state.closePanel() },
                                    modifier = Modifier.size(30.dp),
                                ) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "Close panel",
                                        tint = style.metaColor,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }

                            @Composable
                            override fun Content(
                                state: ChatComposerState,
                                style: ChatComposerStyle,
                                modifier: Modifier,
                            ) {
                                ChatComposerStickerTray(
                                    provider = resolvedStickerProvider,
                                    style = style,
                                    onStickerSelected = { sticker -> state.submitSticker(sticker, handleSubmit) },
                                    modifier = modifier.fillMaxSize(),
                                )
                            }
                        },
                    ),
                trayPlugins =
                    listOf(
                        object : ComposerTrayPlugin {
                            override val id = ChatComposerState.TRAY_MARKDOWN
                            override val requiredCapability = ComposerCapability.MARKDOWN_FORMATTING
                            override val priority = 100

                            override fun isVisible(state: ChatComposerState): Boolean = state.isFormatTrayOpen

                            @Composable
                            override fun Content(
                                state: ChatComposerState,
                                style: ChatComposerStyle,
                                modifier: Modifier,
                            ) {
                                val current = draftPort.fieldValue
                                val activeFormats =
                                    remember(current.text, current.selection) {
                                        ChatMarkdownFormatter.activeFormats(
                                            text = current.text,
                                            selectionStart = current.selection.start,
                                            selectionEnd = current.selection.end,
                                        )
                                    }
                                val canPreview =
                                    remember(current.text) {
                                        ChatMarkdownParser.mightContainMarkdown(current.text)
                                    }
                                @OptIn(ExperimentalFoundationApi::class)
                                ChatComposerMarkdownBar(
                                    activeFormats = activeFormats,
                                    style = style,
                                    onFormat = applyFormat,
                                    barHeight = 34.dp,
                                    buttonSize = 26.dp,
                                    iconSize = 16.dp,
                                    canPreview = canPreview,
                                    isPreviewOpen = state.isPreviewOpen,
                                    onTogglePreview = { state.togglePreview() },
                                    tooltipWrapper = { tip, content ->
                                        TooltipArea(tooltip = { DesktopToolbarTooltip(tip) }, content = content)
                                    },
                                    modifier = modifier,
                                )
                            }
                        },
                    ),
                previewPlugins =
                    listOf(
                        object : ComposerPreviewPlugin {
                            override val id = "desktop_markdown_preview"
                            override val requiredCapability = ComposerCapability.MARKDOWN_PREVIEW
                            override val mode = previewMode
                            override val priority = 100

                            override fun isVisible(state: ChatComposerState): Boolean {
                                val hasMd =
                                    draftPort.text.isNotBlank() &&
                                        ChatMarkdownParser.mightContainMarkdown(draftPort.text)
                                return when (mode) {
                                    ComposerPreviewMode.LIVE_STRIP -> hasMd && state.isFormatTrayOpen
                                    ComposerPreviewMode.INLINE_TOGGLE -> hasMd && state.isPreviewOpen
                                }
                            }

                            @Composable
                            override fun Content(
                                state: ChatComposerState,
                                style: ChatComposerStyle,
                                onToggleCollapse: () -> Unit,
                                modifier: Modifier,
                            ) {
                                when (mode) {
                                    ComposerPreviewMode.LIVE_STRIP ->
                                        ChatComposerMarkdownPreviewStrip(
                                            rawText = draftPort.fieldValue.text,
                                            style = style,
                                            isExpanded = state.isPreviewOpen,
                                            onToggleCollapse = onToggleCollapse,
                                            modifier = modifier,
                                        )
                                    ComposerPreviewMode.INLINE_TOGGLE ->
                                        ChatComposerMarkdownInlinePreview(
                                            rawText = draftPort.fieldValue.text,
                                            style = style,
                                            onTapToEdit = onToggleCollapse,
                                            modifier = modifier,
                                        )
                                }
                            }
                        },
                    ),
                toolbarActions =
                    listOf(
                        object : ComposerToolbarAction {
                            override val id = "desktop_attach"
                            override val slot = ComposerActionSlot.LEADING
                            override val requiredCapability = ComposerCapability.RICH_MEDIA
                            override val priority = 100

                            override fun isVisible(state: ChatComposerState): Boolean = !isEditing && !state.isEditing

                            @Composable
                            override fun Content(
                                state: ChatComposerState,
                                style: ChatComposerStyle,
                                modifier: Modifier,
                            ) {
                                var showAttachMenu by remember { mutableStateOf(false) }
                                Box(modifier = modifier.size(36.dp), contentAlignment = Alignment.Center) {
                                    IconButton(
                                        onClick = { showAttachMenu = true },
                                        modifier = Modifier.size(34.dp),
                                    ) {
                                        Icon(
                                            Icons.Default.AttachFile,
                                            contentDescription = "Attach",
                                            tint = style.metaColor,
                                            modifier = Modifier.size(19.dp),
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = showAttachMenu,
                                        onDismissRequest = { showAttachMenu = false },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text("Photos & videos") },
                                            leadingIcon = {
                                                Box(
                                                    modifier = Modifier.size(28.dp).clip(CircleShape).background(Color(0xFF9333EA).copy(alpha = 0.16f)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = Color(0xFF9333EA), modifier = Modifier.size(16.dp))
                                                }
                                            },
                                            onClick = {
                                                showAttachMenu = false
                                                val chosen = pickMultipleDesktopFiles("Select Photos or Videos", PHOTO_VIDEO_EXTENSIONS)
                                                if (chosen.isNotEmpty()) onSendMediaFiles(chosen)
                                            },
                                        )
                                        if (onPickFromImmich != null) {
                                            DropdownMenuItem(
                                                text = { Text("Immich") },
                                                leadingIcon = {
                                                    Box(
                                                        modifier = Modifier.size(28.dp).clip(CircleShape).background(Color(0xFFEA580C).copy(alpha = 0.16f)),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = Color(0xFFEA580C), modifier = Modifier.size(16.dp))
                                                    }
                                                },
                                                onClick = {
                                                    showAttachMenu = false
                                                    onPickFromImmich()
                                                },
                                            )
                                        }
                                        DropdownMenuItem(
                                            text = { Text("Document") },
                                            leadingIcon = {
                                                Box(
                                                    modifier = Modifier.size(28.dp).clip(CircleShape).background(Color(0xFF2563EB).copy(alpha = 0.16f)),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Icon(Icons.Default.Description, contentDescription = null, tint = Color(0xFF2563EB), modifier = Modifier.size(16.dp))
                                                }
                                            },
                                            onClick = {
                                                showAttachMenu = false
                                                pickSingleDesktopFile("Select Document", null)?.let(onSendDocumentFile)
                                            },
                                        )
                                        if (onPickEvent != null) {
                                            DropdownMenuItem(
                                                text = { Text("Event") },
                                                leadingIcon = {
                                                    Box(
                                                        modifier = Modifier.size(28.dp).clip(CircleShape).background(Color(0xFF4F46E5).copy(alpha = 0.16f)),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Icon(Icons.Default.Event, contentDescription = null, tint = Color(0xFF4F46E5), modifier = Modifier.size(16.dp))
                                                    }
                                                },
                                                onClick = {
                                                    showAttachMenu = false
                                                    onPickEvent()
                                                },
                                            )
                                        }
                                        if (onPickCycle != null) {
                                            DropdownMenuItem(
                                                text = { Text("Cycle") },
                                                leadingIcon = {
                                                    Box(
                                                        modifier = Modifier.size(28.dp).clip(CircleShape).background(Color(0xFFE11D48).copy(alpha = 0.16f)),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        Icon(Icons.Default.Spa, contentDescription = null, tint = Color(0xFFE11D48), modifier = Modifier.size(16.dp))
                                                    }
                                                },
                                                onClick = {
                                                    showAttachMenu = false
                                                    onPickCycle()
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        },
                        object : ComposerToolbarAction {
                            override val id = "desktop_format_toggle"
                            override val slot = ComposerActionSlot.TRAILING
                            override val requiredCapability = ComposerCapability.MARKDOWN_FORMATTING
                            override val priority = 50

                            @Composable
                            override fun Content(
                                state: ChatComposerState,
                                style: ChatComposerStyle,
                                modifier: Modifier,
                            ) {
                                val hasSel = draftPort.hasSelection
                                IconButton(
                                    onClick = { state.toggleTray(ChatComposerState.TRAY_MARKDOWN) },
                                    modifier = modifier.size(34.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.TextFormat,
                                        contentDescription = if (state.isFormatTrayOpen) "Hide formatting" else "Formatting options",
                                        tint = if (state.isFormatTrayOpen || hasSel) style.accentColor else style.metaColor,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                            }
                        },
                        object : ComposerToolbarAction {
                            override val id = "desktop_emoji_toggle"
                            override val slot = ComposerActionSlot.TRAILING
                            override val priority = 40

                            @Composable
                            override fun Content(
                                state: ChatComposerState,
                                style: ChatComposerStyle,
                                modifier: Modifier,
                            ) {
                                val isOpen =
                                    state.activePanelId == ChatComposerState.PANEL_EMOJI ||
                                        state.activePanelId == ChatComposerState.PANEL_STICKERS
                                IconButton(
                                    onClick = {
                                        if (isOpen) state.closePanel() else state.openPanel(ChatComposerState.PANEL_EMOJI)
                                    },
                                    modifier = modifier.size(34.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.EmojiEmotions,
                                        contentDescription = "Emoji & stickers",
                                        tint = if (isOpen) style.accentColor else style.metaColor,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        },
                    ),
                primaryActions =
                    listOf(
                        object : ComposerPrimaryAction {
                            override val id = "desktop_save_edit"
                            override val transitionKey = "save"
                            override val priority = 100

                            override fun isActive(state: ChatComposerState): Boolean = isEditing || state.isEditing

                            @Composable
                            override fun Content(
                                state: ChatComposerState,
                                style: ChatComposerStyle,
                                modifier: Modifier,
                            ) {
                                Surface(
                                    onClick = onSendClick,
                                    shape = CircleShape,
                                    color = style.accentColor,
                                    modifier = modifier.size(44.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.Check, contentDescription = "Save edit", tint = style.onAccentColor, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        },
                        object : ComposerPrimaryAction {
                            override val id = "desktop_send"
                            override val transitionKey = "send"
                            override val priority = 80

                            override fun isActive(state: ChatComposerState): Boolean = draftPort.text.isNotBlank()

                            @Composable
                            override fun Content(
                                state: ChatComposerState,
                                style: ChatComposerStyle,
                                modifier: Modifier,
                            ) {
                                Surface(
                                    onClick = onSendClick,
                                    shape = CircleShape,
                                    color = style.accentColor,
                                    modifier = modifier.size(44.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = style.onAccentColor, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        },
                        object : ComposerPrimaryAction {
                            override val id = "desktop_mic"
                            override val transitionKey = "mic"
                            override val requiredCapability = ComposerCapability.VOICE_RECORDING
                            override val priority = 50

                            override fun isActive(state: ChatComposerState): Boolean = true

                            @Composable
                            override fun Content(
                                state: ChatComposerState,
                                style: ChatComposerStyle,
                                modifier: Modifier,
                            ) {
                                Surface(
                                    onClick = {
                                        onError(null)
                                        val ok = recorder.start()
                                        if (!ok) {
                                            onError(recorder.state.value.errorMessage ?: "Microphone unavailable")
                                        }
                                    },
                                    shape = CircleShape,
                                    color = style.accentColor,
                                    modifier = modifier.size(44.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.Mic, contentDescription = "Record voice note", tint = style.onAccentColor, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        },
                    ),
                textPlugins =
                    listOf(
                        object : ComposerTextPlugin {
                            override val id = "desktop_markdown_shortcuts"
                            override val requiredCapability = ComposerCapability.MARKDOWN_FORMATTING
                            override val priority = 100

                            override fun onPreviewKeyEvent(
                                event: KeyEvent,
                                state: ChatComposerState,
                            ): Boolean {
                                val shortcut = resolveMarkdownShortcutFormat(event) ?: return false
                                applyFormat(shortcut)
                                return true
                            }
                        },
                    ),
            )
        }

    ChatComposerShell(
        state = composerState,
        registry = registry,
        style = style,
        capabilities = capabilities,
        submissionHost = ChatComposerSubmissionHost(onSubmit = handleSubmit),
        useImeMatchedPanelContainer = false,
        editorSlot = { editorModifier ->
            Box(
                modifier = editorModifier.padding(horizontal = 8.dp, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (draftPort.fieldValue.text.isEmpty()) {
                    Text(
                        text = "Type a message",
                        style = MaterialTheme.typography.bodyMedium,
                        color = style.metaColor,
                    )
                }
                BasicTextField(
                    value = draftPort.fieldValue,
                    onValueChange = { next -> draftPort.onFieldValueChange(next) },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = style.textColor),
                    cursorBrush = SolidColor(style.accentColor),
                    visualTransformation = markdownVisualTransformation,
                    maxLines = 4,
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .focusRequester(composerFocusRequester)
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                val cmd = event.isCtrlPressed || event.isMetaPressed
                                when {
                                    registry.allowedTextPlugins(capabilities).any { it.onPreviewKeyEvent(event, composerState) } -> true
                                    cmd && event.key == Key.V -> {
                                        val pasted = readClipboardMediaFiles()
                                        if (pasted.isNotEmpty()) {
                                            onSendMediaFiles(pasted)
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                    event.key == Key.Enter -> {
                                        val insertNewline = (enterToSend && event.isShiftPressed) || (!enterToSend && !cmd)
                                        if (insertNewline) {
                                            val current = draftPort.fieldValue
                                            val continued =
                                                ChatMarkdownFormatter.handleEnterKey(
                                                    text = current.text,
                                                    selectionStart = current.selection.start,
                                                    selectionEnd = current.selection.end,
                                                )
                                            if (continued != null) {
                                                draftPort.replaceAll(continued.text, continued.selectionStart, continued.selectionEnd)
                                                true
                                            } else {
                                                false
                                            }
                                        } else {
                                            onSendClick()
                                            true
                                        }
                                    }
                                    else -> false
                                }
                            },
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

private object DesktopEditBannerProvider : ComposerContextBannerProvider {
    override val id = "desktop_edit_banner"
    override val requiredCapability = ComposerCapability.EDIT_MESSAGE
    override val priority = 100

    override fun resolve(state: ChatComposerState): ComposerContextBanner? {
        val target = state.editingTarget ?: return null
        return object : ComposerContextBanner {
            override val id = "edit"
            override val slotKey = "edit:${target.id}"
            override val hidesMicButton = true
            override val hidesAttachAction = true

            @Composable
            override fun Content(
                style: ChatComposerStyle,
                onDismiss: () -> Unit,
                modifier: Modifier,
            ) {
                Row(
                    modifier = modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.width(3.5.dp).fillMaxHeight().background(style.accentColor))
                    Icon(
                        Icons.Default.Edit,
                        contentDescription = null,
                        tint = style.accentColor,
                        modifier = Modifier.padding(start = 10.dp).size(15.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Text(
                            "Editing message",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = style.accentColor,
                        )
                        Text(
                            ChatMarkdownParser.stripToPlainPreview(target.body),
                            style = MaterialTheme.typography.bodySmall,
                            color = style.metaColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Cancel Edit", tint = style.metaColor, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
    }
}

private object DesktopReplyBannerProvider : ComposerContextBannerProvider {
    override val id = "desktop_reply_banner"
    override val requiredCapability = ComposerCapability.REPLY_MESSAGE
    override val priority = 80

    override fun resolve(state: ChatComposerState): ComposerContextBanner? {
        if (state.isEditing) return null
        val target = state.replyTarget ?: return null
        return object : ComposerContextBanner {
            override val id = "reply"
            override val slotKey = "reply:${target.id}"

            @Composable
            override fun Content(
                style: ChatComposerStyle,
                onDismiss: () -> Unit,
                modifier: Modifier,
            ) {
                Row(
                    modifier = modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.width(3.5.dp).fillMaxHeight().background(style.accentColor))
                    Column(
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(1.dp),
                    ) {
                        Text(
                            target.sender.ifBlank { "Message" },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = style.accentColor,
                        )
                        Text(
                            ChatRichContentFormatter.formatReplyPreview(target),
                            style = MaterialTheme.typography.bodySmall,
                            color = style.metaColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Cancel Reply", tint = style.metaColor, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
    }
}

private object DesktopProcessingBannerProvider : ComposerContextBannerProvider {
    override val id = "desktop_processing_banner"
    override val priority = 40

    override fun resolve(state: ChatComposerState): ComposerContextBanner? {
        val status = state.processingStatus ?: return null
        return object : ComposerContextBanner {
            override val id = "processing"
            override val slotKey = "processing:${status.label}"

            @Composable
            override fun Content(
                style: ChatComposerStyle,
                onDismiss: () -> Unit,
                modifier: Modifier,
            ) {
                Column(modifier = modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                status.label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = style.textColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            status.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                                Text(
                                    detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = style.metaColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel", tint = style.metaColor, modifier = Modifier.size(15.dp))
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
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopEmojiPanelContent(
    style: ChatComposerStyle,
    onPickEmoji: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedCategoryId by remember { mutableStateOf(EMOJI_CATEGORIES.first().id) }
    var search by remember { mutableStateOf("") }
    val activeEmojis =
        remember(selectedCategoryId, search) {
            if (search.isNotBlank()) {
                val q = search.trim().lowercase(Locale.ROOT)
                EMOJI_CATEGORIES
                    .filter { it.label.lowercase(Locale.ROOT).contains(q) }
                    .flatMap { it.emojis }
                    .ifEmpty { EMOJI_CATEGORIES.flatMap { it.emojis } }
            } else {
                EMOJI_CATEGORIES.firstOrNull { it.id == selectedCategoryId }?.emojis.orEmpty()
            }
        }

    Column(
        modifier = modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("Filter by category...", style = MaterialTheme.typography.bodySmall) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(15.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.width(190.dp).heightIn(min = 38.dp),
            )
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                EMOJI_CATEGORIES.forEach { cat ->
                    FilterChip(
                        selected = selectedCategoryId == cat.id && search.isBlank(),
                        onClick = {
                            search = ""
                            selectedCategoryId = cat.id
                        },
                        label = { Text(cat.label, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = style.dividerColor)
        Column(modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                activeEmojis.forEach { emoji ->
                    Box(
                        modifier =
                            Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onPickEmoji(emoji) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(emoji, fontSize = 20.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopToolbarTooltip(text: String) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.inverseSurface,
        shadowElevation = 4.dp,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.inverseOnSurface,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun DesktopVoiceRecordingBar(
    state: DesktopVoiceRecordingState,
    recorder: DesktopVoiceNoteRecorder,
    palette: DesktopChatPalette,
    onDelete: () -> Unit,
    onTogglePause: () -> Unit,
    onSend: () -> Unit,
) {
    var isPreviewPlaying by remember { mutableStateOf(false) }
    var previewClip by remember { mutableStateOf<Clip?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                previewClip?.stop()
                previewClip?.close()
            }
        }
    }

    val pulse = rememberInfiniteTransition(label = "DesktopVoiceRecPulse")
    val dotAlphaState =
        pulse.animateFloat(
            initialValue = 1f,
            targetValue = 0.3f,
            animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
            label = "DesktopVoiceDotAlpha",
        )

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        IconButton(onClick = onDelete, modifier = Modifier.size(38.dp)) {
            Icon(Icons.Default.Delete, contentDescription = "Discard voice note", tint = MaterialTheme.colorScheme.error)
        }

        if (state.isPaused) {
            IconButton(
                onClick = {
                    if (isPreviewPlaying) {
                        runCatching { previewClip?.stop() }
                        isPreviewPlaying = false
                    } else {
                        val bytes = recorder.peekCurrentWavBytes()
                        if (bytes != null) {
                            runCatching {
                                val stream = AudioSystem.getAudioInputStream(ByteArrayInputStream(bytes))
                                val clip = AudioSystem.getClip()
                                clip.open(stream)
                                clip.start()
                                previewClip?.close()
                                previewClip = clip
                                isPreviewPlaying = true
                            }
                        }
                    }
                },
                modifier = Modifier.size(34.dp),
            ) {
                Icon(
                    if (isPreviewPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPreviewPlaying) "Pause preview" else "Play preview",
                    tint = palette.accent,
                )
            }
        } else {
            Box(
                modifier =
                    Modifier
                        .size(10.dp)
                        .graphicsLayer { alpha = dotAlphaState.value }
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error),
            )
        }

        Text(
            text = ChatRichContentFormatter.formatAudioDuration(state.elapsedMs),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = palette.incomingText,
        )

        val bars = if (state.waveformSamples.isNotEmpty()) state.waveformSamples.takeLast(40) else List(12) { 16 }
        Canvas(modifier = Modifier.weight(1f).height(26.dp)) {
            val barCount = bars.size.coerceAtLeast(1)
            val gap = 2.dp.toPx()
            val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceIn(2f, 5f)
            bars.forEachIndexed { idx, amp ->
                val frac = (amp.coerceIn(8, 100) / 100f)
                val barH = (size.height * frac).coerceAtLeast(4f)
                drawRoundRect(
                    color = if (state.isPaused) palette.incomingMeta.copy(alpha = 0.5f) else palette.accent,
                    topLeft = Offset(idx * (barWidth + gap), (size.height - barH) / 2f),
                    size = Size(barWidth, barH),
                    cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
                )
            }
        }

        IconButton(
            onClick = {
                if (!state.isPaused && isPreviewPlaying) {
                    runCatching { previewClip?.stop() }
                    isPreviewPlaying = false
                }
                onTogglePause()
            },
            modifier = Modifier.size(38.dp),
        ) {
            Icon(
                imageVector = if (state.isPaused) Icons.Default.Mic else Icons.Default.Pause,
                contentDescription = if (state.isPaused) "Resume recording" else "Pause recording",
                tint = if (state.isPaused) palette.accent else MaterialTheme.colorScheme.error,
            )
        }

        Surface(
            onClick = {
                runCatching {
                    previewClip?.stop()
                    previewClip?.close()
                }
                onSend()
            },
            shape = CircleShape,
            color = palette.accent,
            modifier = Modifier.size(42.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send voice note", tint = palette.onAccent, modifier = Modifier.size(20.dp))
            }
        }
    }
}

private fun pickSingleDesktopFile(
    title: String,
    allowedExtensions: Set<String>?,
): File? {
    val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
    if (allowedExtensions != null) {
        dialog.setFilenameFilter { _, name ->
            name.substringAfterLast('.', "").lowercase(Locale.ROOT) in allowedExtensions
        }
    }
    dialog.isVisible = true
    val file = dialog.file ?: return null
    val dir = dialog.directory ?: return null
    return File(dir, file).takeIf { it.exists() && it.isFile }
}

internal fun pickMultipleDesktopFiles(
    title: String,
    allowedExtensions: Set<String>?,
): List<File> {
    val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
    dialog.isMultipleMode = true
    if (allowedExtensions != null) {
        dialog.setFilenameFilter { _, name ->
            name.substringAfterLast('.', "").lowercase(Locale.ROOT) in allowedExtensions
        }
    }
    dialog.isVisible = true
    return dialog.files?.filter { it.exists() && it.isFile }.orEmpty()
}

private fun readClipboardMediaFiles(): List<File> =
    runCatching {
        val clipboard = java.awt.Toolkit.getDefaultToolkit().systemClipboard
        val transferable = clipboard.getContents(null) ?: return@runCatching emptyList()
        when {
            transferable.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor) -> {
                @Suppress("UNCHECKED_CAST")
                val files =
                    transferable.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as? List<File>
                files.orEmpty().filter {
                    it.exists() &&
                        it.isFile &&
                        it.extension.lowercase(Locale.ROOT) in PHOTO_VIDEO_EXTENSIONS
                }
            }
            transferable.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.imageFlavor) -> {
                val img =
                    transferable.getTransferData(java.awt.datatransfer.DataFlavor.imageFlavor) as? java.awt.Image
                        ?: return@runCatching emptyList()
                val w = img.getWidth(null)
                val h = img.getHeight(null)
                if (w <= 0 || h <= 0) return@runCatching emptyList()
                val buffered =
                    java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
                val g = buffered.createGraphics()
                try {
                    g.drawImage(img, 0, 0, null)
                } finally {
                    g.dispose()
                }
                val tempDir = File(System.getProperty("java.io.tmpdir"), "zophop_clipboard").apply { mkdirs() }
                val outFile = File(tempDir, "pasted_${System.currentTimeMillis()}.png")
                javax.imageio.ImageIO.write(buffered, "png", outFile)
                listOf(outFile)
            }
            else -> emptyList()
        }
    }.getOrDefault(emptyList())

private fun desktopMarkdownVisualTransformation(
    markerColor: Color,
    accentColor: Color,
    codeBgColor: Color,
): VisualTransformation {
    val markerStyle = SpanStyle(color = markerColor)
    val boldStyle = SpanStyle(fontWeight = FontWeight.Bold)
    val italicStyle = SpanStyle(fontStyle = FontStyle.Italic)
    val strikeStyle = SpanStyle(textDecoration = TextDecoration.LineThrough)
    val codeStyle = SpanStyle(fontFamily = FontFamily.Monospace, background = codeBgColor)
    val listMarkerStyle = SpanStyle(color = accentColor, fontWeight = FontWeight.Bold)
    var cachedRaw = ""
    var cachedResult: TransformedText? = null

    return VisualTransformation { text ->
        val raw = text.text
        if (raw.isEmpty() || !ChatMarkdownParser.mightContainMarkdown(raw)) {
            return@VisualTransformation TransformedText(text, OffsetMapping.Identity)
        }
        if (raw == cachedRaw) {
            cachedResult?.let { return@VisualTransformation it }
        }
        val spans = ChatMarkdownParser.parseForRawEditor(raw)
        val result =
            if (spans.isEmpty()) {
                TransformedText(text, OffsetMapping.Identity)
            } else {
                val transformed =
                    buildAnnotatedString {
                        append(raw)
                        for (i in spans.indices) {
                            val span = spans[i]
                            val start = span.start.coerceIn(0, raw.length)
                            val end = span.end.coerceIn(start, raw.length)
                            if (end <= start) continue
                            val style =
                                when (span.role) {
                                    ChatMarkdownEditorRole.MARKER -> markerStyle
                                    ChatMarkdownEditorRole.BOLD -> boldStyle
                                    ChatMarkdownEditorRole.ITALIC,
                                    ChatMarkdownEditorRole.QUOTE,
                                    -> italicStyle
                                    ChatMarkdownEditorRole.STRIKETHROUGH -> strikeStyle
                                    ChatMarkdownEditorRole.INLINE_CODE,
                                    ChatMarkdownEditorRole.CODE_BLOCK,
                                    -> codeStyle
                                    ChatMarkdownEditorRole.LIST_MARKER -> listMarkerStyle
                                }
                            addStyle(style, start, end)
                        }
                    }
                TransformedText(transformed, OffsetMapping.Identity)
            }
        cachedRaw = raw
        cachedResult = result
        result
    }
}
