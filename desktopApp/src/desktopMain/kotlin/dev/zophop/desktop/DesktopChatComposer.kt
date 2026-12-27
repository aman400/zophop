package dev.zophop.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.Row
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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.FormatStrikethrough
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.TextFormat
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.zophop.data.ChatMarkdownEditorRole
import dev.zophop.data.ChatMarkdownFormat
import dev.zophop.data.ChatMarkdownFormatter
import dev.zophop.data.ChatMarkdownParser
import dev.zophop.data.ChatMarkdownStyle
import dev.zophop.data.ChatRichContentFormatter
import kotlinx.coroutines.CoroutineScope
import java.awt.FileDialog
import java.awt.Frame
import java.io.ByteArrayInputStream
import java.io.File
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
    enterToSend: Boolean = true,
    isEditing: Boolean = false,
) {
    val recorder = remember(chatId) { DesktopVoiceNoteRecorder(scope) }
    val recordingState by recorder.state.collectAsState()
    var showEmojiPicker by remember(chatId) { mutableStateOf(false) }
    var showAttachMenu by remember(chatId) { mutableStateOf(false) }
    var showFormatBar by remember(chatId) { mutableStateOf(false) }
    var showMarkdownPreview by remember(chatId) { mutableStateOf(false) }
    val composerFocusRequester = remember(chatId) { FocusRequester() }
    var textFieldValue by remember(chatId) {
        mutableStateOf(TextFieldValue(text = draft, selection = TextRange(draft.length)))
    }
    if (textFieldValue.text != draft) {
        textFieldValue = TextFieldValue(text = draft, selection = TextRange(draft.length))
    }
    val hasSelection = !textFieldValue.selection.collapsed
    val hasMarkdownSyntax =
        remember(textFieldValue.text, showFormatBar) {
            showFormatBar && ChatMarkdownParser.mightContainMarkdown(textFieldValue.text)
        }
    val showIntegratedPreview = showFormatBar && showMarkdownPreview && hasMarkdownSyntax
    val activeMarkdownFormats =
        remember(textFieldValue.text, textFieldValue.selection, showFormatBar) {
            if (!showFormatBar) {
                emptySet()
            } else {
                ChatMarkdownFormatter.activeFormats(
                    text = textFieldValue.text,
                    selectionStart = textFieldValue.selection.start,
                    selectionEnd = textFieldValue.selection.end,
                )
            }
        }
    val inputCornerRadius by animateDpAsState(targetValue = if (showFormatBar) 16.dp else 22.dp, animationSpec = tween(160))
    val markdownVisualTransformation =
        remember(palette.incomingMeta, palette.accent) {
            desktopMarkdownVisualTransformation(
                markerColor = palette.incomingMeta.copy(alpha = 0.5f),
                accentColor = palette.accent,
                codeBgColor = palette.accent.copy(alpha = 0.14f),
            )
        }

    fun applyFormat(format: ChatMarkdownFormat) {
        val edit =
            ChatMarkdownFormatter.applyFormat(
                text = textFieldValue.text,
                selectionStart = textFieldValue.selection.start,
                selectionEnd = textFieldValue.selection.end,
                format = format,
            )
        textFieldValue = TextFieldValue(edit.text, TextRange(edit.selectionStart, edit.selectionEnd))
        onDraftChange(edit.text)
        showMarkdownPreview = false
        composerFocusRequester.requestFocus()
    }

    DisposableEffect(chatId) {
        onDispose { recorder.cancel() }
    }

    Surface(
        color = palette.composerFieldBg.copy(alpha = 0.96f),
        border = BorderStroke(0.5.dp, palette.incomingBorder.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (recordingState.isRecording) {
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
        } else {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Attachment Menu Button
                    Box(modifier = Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                        IconButton(
                            onClick = { showAttachMenu = true },
                            enabled = !isEditing,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                Icons.Default.AttachFile,
                                contentDescription = "Attach",
                                tint = palette.incomingMeta,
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
                        }
                    }

                    // Unified multi-line pill input with integrated markdown toolbar & in-place preview
                    Surface(
                        shape = RoundedCornerShape(inputCornerRadius),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border =
                            BorderStroke(
                                width = 0.5.dp,
                                color =
                                    if (showFormatBar) {
                                        palette.accent.copy(alpha = 0.42f)
                                    } else {
                                        palette.incomingBorder.copy(alpha = 0.45f)
                                    },
                            ),
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp, max = if (showFormatBar) 168.dp else 120.dp),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            AnimatedVisibility(
                                visible = showFormatBar,
                                enter = fadeIn(tween(120)) + expandVertically(expandFrom = Alignment.Top, animationSpec = tween(150)),
                                exit = fadeOut(tween(90)) + shrinkVertically(shrinkTowards = Alignment.Top, animationSpec = tween(120)),
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    DesktopMarkdownFormatBar(
                                        palette = palette,
                                        activeFormats = activeMarkdownFormats,
                                        canPreview = hasMarkdownSyntax,
                                        isPreviewOpen = showIntegratedPreview,
                                        onTogglePreview = {
                                            showMarkdownPreview = !showMarkdownPreview
                                            composerFocusRequester.requestFocus()
                                        },
                                        onFormat = ::applyFormat,
                                    )
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = palette.incomingBorder.copy(alpha = 0.4f),
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                Box(
                                    modifier = Modifier.weight(1f).padding(vertical = 11.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    if (showIntegratedPreview) {
                                        DesktopMarkdownInlinePreviewContent(
                                            rawText = textFieldValue.text,
                                            palette = palette,
                                            onTapToEdit = {
                                                showMarkdownPreview = false
                                                composerFocusRequester.requestFocus()
                                            },
                                        )
                                    } else {
                                        if (draft.isEmpty()) {
                                            Text(
                                                text = "Type a message",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = palette.incomingMeta,
                                            )
                                        }
                                        BasicTextField(
                                            value = textFieldValue,
                                            onValueChange = { next ->
                                                textFieldValue = next
                                                if (next.text != draft) onDraftChange(next.text)
                                            },
                                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.incomingText),
                                            cursorBrush = SolidColor(palette.accent),
                                            visualTransformation = markdownVisualTransformation,
                                            maxLines = 4,
                                            modifier =
                                                Modifier
                                                    .fillMaxWidth()
                                                    .focusRequester(composerFocusRequester)
                                                    .onPreviewKeyEvent { event ->
                                                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                                        val cmd = event.isCtrlPressed || event.isMetaPressed
                                                        val shortcut = resolveDesktopMarkdownShortcut(event)
                                                        when {
                                                            cmd && event.key == Key.V -> {
                                                                val pasted = readClipboardMediaFiles()
                                                                if (pasted.isNotEmpty()) {
                                                                    onSendMediaFiles(pasted)
                                                                    true
                                                                } else {
                                                                    false
                                                                }
                                                            }
                                                            shortcut != null -> {
                                                                applyFormat(shortcut)
                                                                true
                                                            }
                                                            event.key == Key.Enter -> {
                                                                val insertNewline =
                                                                    (enterToSend && event.isShiftPressed) || (!enterToSend && !cmd)
                                                                when {
                                                                    insertNewline -> {
                                                                        val continued =
                                                                            ChatMarkdownFormatter.handleEnterKey(
                                                                                text = textFieldValue.text,
                                                                                selectionStart = textFieldValue.selection.start,
                                                                                selectionEnd = textFieldValue.selection.end,
                                                                            )
                                                                        if (continued != null) {
                                                                            textFieldValue =
                                                                                TextFieldValue(
                                                                                    continued.text,
                                                                                    TextRange(continued.selectionStart, continued.selectionEnd),
                                                                                )
                                                                            onDraftChange(continued.text)
                                                                            true
                                                                        } else if (enterToSend && event.isShiftPressed) {
                                                                            val nextText =
                                                                                textFieldValue.text.replaceRange(
                                                                                    textFieldValue.selection.min,
                                                                                    textFieldValue.selection.max,
                                                                                    "\n",
                                                                                )
                                                                            val cursor =
                                                                                (textFieldValue.selection.min + 1).coerceAtMost(
                                                                                    nextText.length,
                                                                                )
                                                                            textFieldValue = TextFieldValue(nextText, TextRange(cursor))
                                                                            onDraftChange(nextText)
                                                                            true
                                                                        } else {
                                                                            false
                                                                        }
                                                                    }
                                                                    else -> {
                                                                        showMarkdownPreview = false
                                                                        onSendText()
                                                                        true
                                                                    }
                                                                }
                                                            }
                                                            else -> false
                                                        }
                                                    },
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        val next = !showFormatBar
                                        showFormatBar = next
                                        if (!next) showMarkdownPreview = false
                                        composerFocusRequester.requestFocus()
                                    },
                                    modifier = Modifier.padding(bottom = 3.dp).size(34.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.TextFormat,
                                        contentDescription = if (showFormatBar) "Hide formatting" else "Formatting options",
                                        tint = if (showFormatBar || hasSelection) palette.accent else palette.incomingMeta,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
                                Box(
                                    modifier = Modifier.padding(bottom = 3.dp).size(38.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    IconButton(
                                        onClick = { showEmojiPicker = !showEmojiPicker },
                                        modifier = Modifier.size(36.dp),
                                    ) {
                                        Icon(
                                            Icons.Outlined.EmojiEmotions,
                                            contentDescription = "Emoji picker",
                                            tint = if (showEmojiPicker) palette.accent else palette.incomingMeta,
                                            modifier = Modifier.size(21.dp),
                                        )
                                    }
                                    if (showEmojiPicker) {
                                        DesktopEmojiPickerPopup(
                                            palette = palette,
                                            onDismiss = { showEmojiPicker = false },
                                            onPickEmoji = { emoji -> onDraftChange(draft + emoji) },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Smart Send / Save Edit / Voice Note Mic morph button
                    val hasText = draft.isNotBlank()
                    Surface(
                        onClick = {
                            if (hasText || isEditing) {
                                if (hasText) {
                                    showMarkdownPreview = false
                                    onSendText()
                                }
                            } else {
                                onError(null)
                                val ok = recorder.start()
                                if (!ok) {
                                    onError(recorder.state.value.errorMessage ?: "Microphone unavailable")
                                }
                            }
                        },
                        shape = CircleShape,
                        color = palette.accent,
                        modifier = Modifier.size(44.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            AnimatedContent(
                                targetState = Pair(isEditing, hasText),
                                transitionSpec = { (fadeIn(tween(120)) + scaleIn(initialScale = 0.7f)) togetherWith (fadeOut(tween(100)) + scaleOut(targetScale = 0.7f)) },
                                label = "ComposerActionMorph",
                            ) { (editMode, sendMode) ->
                                Icon(
                                    imageVector =
                                        when {
                                            editMode -> Icons.Default.Check
                                            sendMode -> Icons.AutoMirrored.Filled.Send
                                            else -> Icons.Default.Mic
                                        },
                                    contentDescription =
                                        when {
                                            editMode -> "Save edit"
                                            sendMode -> "Send"
                                            else -> "Record voice note"
                                        },
                                    tint = palette.onAccent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DesktopEmojiPickerPopup(
    palette: DesktopChatPalette,
    onDismiss: () -> Unit,
    onPickEmoji: (String) -> Unit,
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

    val density = LocalDensity.current
    val positionProvider =
        remember(density) {
            val gapPx = with(density) { 10.dp.roundToPx() }
            val edgeMarginPx = with(density) { 12.dp.roundToPx() }
            object : PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize,
                ): IntOffset {
                    val x =
                        (anchorBounds.right - popupContentSize.width)
                            .coerceIn(edgeMarginPx, (windowSize.width - popupContentSize.width - edgeMarginPx).coerceAtLeast(edgeMarginPx))
                    val y =
                        (anchorBounds.top - popupContentSize.height - gapPx)
                            .coerceAtLeast(edgeMarginPx)
                    return IntOffset(x, y)
                }
            }
        }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = palette.composerFieldBg,
            border = BorderStroke(0.6.dp, palette.incomingBorder),
            shadowElevation = 8.dp,
            modifier = Modifier.width(380.dp).height(340.dp),
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Filter by category...", style = MaterialTheme.typography.bodySmall) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                HorizontalDivider(color = palette.incomingBorder.copy(alpha = 0.5f))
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DesktopMarkdownFormatBar(
    palette: DesktopChatPalette,
    activeFormats: Set<ChatMarkdownFormat>,
    canPreview: Boolean,
    isPreviewOpen: Boolean,
    onTogglePreview: () -> Unit,
    onFormat: (ChatMarkdownFormat) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(34.dp)
                .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DesktopMarkdownIconButton(ChatMarkdownFormat.BOLD, ChatMarkdownFormat.BOLD in activeFormats, palette, onFormat)
            DesktopMarkdownIconButton(ChatMarkdownFormat.ITALIC, ChatMarkdownFormat.ITALIC in activeFormats, palette, onFormat)
            DesktopMarkdownIconButton(
                ChatMarkdownFormat.STRIKETHROUGH,
                ChatMarkdownFormat.STRIKETHROUGH in activeFormats,
                palette,
                onFormat,
            )
            DesktopToolbarDivider(palette.incomingBorder)
            DesktopMarkdownIconButton(ChatMarkdownFormat.INLINE_CODE, ChatMarkdownFormat.INLINE_CODE in activeFormats, palette, onFormat)
            DesktopMarkdownIconButton(ChatMarkdownFormat.CODE_BLOCK, ChatMarkdownFormat.CODE_BLOCK in activeFormats, palette, onFormat)
            DesktopToolbarDivider(palette.incomingBorder)
            DesktopMarkdownIconButton(ChatMarkdownFormat.QUOTE, ChatMarkdownFormat.QUOTE in activeFormats, palette, onFormat)
            DesktopMarkdownIconButton(ChatMarkdownFormat.BULLET_LIST, ChatMarkdownFormat.BULLET_LIST in activeFormats, palette, onFormat)
            DesktopMarkdownIconButton(
                ChatMarkdownFormat.NUMBERED_LIST,
                ChatMarkdownFormat.NUMBERED_LIST in activeFormats,
                palette,
                onFormat,
            )
            DesktopMarkdownIconButton(
                ChatMarkdownFormat.CHECKLIST,
                ChatMarkdownFormat.CHECKLIST in activeFormats,
                palette,
                onFormat,
            )
        }
        if (canPreview) {
            DesktopToolbarDivider(palette.incomingBorder)
            TooltipArea(
                tooltip = {
                    DesktopToolbarTooltip(if (isPreviewOpen) "Back to editor" else "Preview formatted message")
                },
            ) {
                Surface(
                    onClick = onTogglePreview,
                    shape = RoundedCornerShape(6.dp),
                    color = if (isPreviewOpen) palette.accent.copy(alpha = 0.16f) else Color.Transparent,
                    modifier = Modifier.size(26.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPreviewOpen) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = if (isPreviewOpen) "Back to editor" else "Preview formatted message",
                            tint = if (isPreviewOpen) palette.accent else palette.incomingMeta,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopToolbarDivider(color: Color) {
    Box(
        modifier =
            Modifier
                .padding(horizontal = 4.dp)
                .width(1.dp)
                .height(14.dp)
                .background(color.copy(alpha = 0.45f)),
    )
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DesktopMarkdownIconButton(
    format: ChatMarkdownFormat,
    isActive: Boolean,
    palette: DesktopChatPalette,
    onFormat: (ChatMarkdownFormat) -> Unit,
) {
    val icon =
        when (format) {
            ChatMarkdownFormat.BOLD -> Icons.Default.FormatBold
            ChatMarkdownFormat.ITALIC -> Icons.Default.FormatItalic
            ChatMarkdownFormat.STRIKETHROUGH -> Icons.Default.FormatStrikethrough
            ChatMarkdownFormat.INLINE_CODE -> Icons.Default.Code
            ChatMarkdownFormat.CODE_BLOCK -> Icons.Default.DataObject
            ChatMarkdownFormat.QUOTE -> Icons.Default.FormatQuote
            ChatMarkdownFormat.BULLET_LIST -> Icons.Default.FormatListBulleted
            ChatMarkdownFormat.NUMBERED_LIST -> Icons.Default.FormatListNumbered
            ChatMarkdownFormat.CHECKLIST -> Icons.Default.CheckBox
        }
    val tooltipText =
        if (format.shortcutHint.isNotBlank()) "${format.tooltip}  •  ${format.shortcutHint}" else format.tooltip
    TooltipArea(tooltip = { DesktopToolbarTooltip(tooltipText) }) {
        Surface(
            onClick = { onFormat(format) },
            shape = RoundedCornerShape(6.dp),
            color = if (isActive) palette.accent.copy(alpha = 0.16f) else Color.Transparent,
            modifier = Modifier.size(26.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = tooltipText,
                    tint = if (isActive) palette.accent else palette.incomingText.copy(alpha = 0.85f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun DesktopMarkdownInlinePreviewContent(
    rawText: String,
    palette: DesktopChatPalette,
    onTapToEdit: () -> Unit,
) {
    val previewAnnotated =
        remember(rawText, palette.accent) {
            val parsed = ChatMarkdownParser.parse(rawText)
            val mdText = parsed.displayText
            val codeBg = palette.accent.copy(alpha = 0.14f)
            buildAnnotatedString {
                append(mdText)
                for (span in parsed.spans) {
                    val s = span.start.coerceIn(0, mdText.length)
                    val e = span.end.coerceIn(s, mdText.length)
                    if (e <= s) continue
                    val style =
                        when (span.style) {
                            ChatMarkdownStyle.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
                            ChatMarkdownStyle.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
                            ChatMarkdownStyle.STRIKETHROUGH -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                            ChatMarkdownStyle.INLINE_CODE,
                            ChatMarkdownStyle.CODE_BLOCK,
                            -> SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)
                            ChatMarkdownStyle.QUOTE -> SpanStyle(fontStyle = FontStyle.Italic)
                            ChatMarkdownStyle.LIST_MARKER ->
                                SpanStyle(color = palette.accent, fontWeight = FontWeight.Bold)
                            ChatMarkdownStyle.CHECKLIST_UNCHECKED ->
                                SpanStyle(color = palette.accent, fontWeight = FontWeight.Bold)
                            ChatMarkdownStyle.CHECKLIST_CHECKED ->
                                SpanStyle(color = palette.accent.copy(alpha = 0.85f), fontWeight = FontWeight.Bold)
                            ChatMarkdownStyle.CHECKLIST_TEXT_CHECKED ->
                                SpanStyle(
                                    textDecoration = TextDecoration.LineThrough,
                                    color = palette.incomingText.copy(alpha = 0.56f),
                                )
                        }
                    addStyle(style, start = s, end = e)
                }
            }
        }
    Text(
        text = previewAnnotated,
        style = MaterialTheme.typography.bodyMedium,
        color = palette.incomingText,
        maxLines = 4,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onTapToEdit),
    )
}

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

private fun resolveDesktopMarkdownShortcut(event: androidx.compose.ui.input.key.KeyEvent): ChatMarkdownFormat? {
    val cmd = event.isCtrlPressed || event.isMetaPressed
    if (!cmd) return null
    return when {
        event.isShiftPressed && event.key == Key.X -> ChatMarkdownFormat.STRIKETHROUGH
        event.isShiftPressed && event.key == Key.C -> ChatMarkdownFormat.CODE_BLOCK
        event.isShiftPressed && event.key == Key.Period -> ChatMarkdownFormat.QUOTE
        event.isShiftPressed && event.key == Key.Eight -> ChatMarkdownFormat.BULLET_LIST
        event.isShiftPressed && event.key == Key.Seven -> ChatMarkdownFormat.NUMBERED_LIST
        event.isShiftPressed && event.key == Key.Nine -> ChatMarkdownFormat.CHECKLIST
        !event.isShiftPressed && event.key == Key.B -> ChatMarkdownFormat.BOLD
        !event.isShiftPressed && event.key == Key.I -> ChatMarkdownFormat.ITALIC
        !event.isShiftPressed && event.key == Key.E -> ChatMarkdownFormat.INLINE_CODE
        else -> null
    }
}
