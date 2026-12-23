package dev.zophop.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material.icons.outlined.TextFormat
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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import dev.zophop.data.ChatMarkdownFormat
import dev.zophop.data.ChatMarkdownFormatter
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

private val PHOTO_VIDEO_EXTENSIONS =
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
    enterToSend: Boolean = true,
    isEditing: Boolean = false,
) {
    val recorder = remember(chatId) { DesktopVoiceNoteRecorder(scope) }
    val recordingState by recorder.state.collectAsState()
    var showEmojiPicker by remember(chatId) { mutableStateOf(false) }
    var showAttachMenu by remember(chatId) { mutableStateOf(false) }
    var showFormatBar by remember(chatId) { mutableStateOf(false) }
    var textFieldValue by remember(chatId) {
        mutableStateOf(TextFieldValue(text = draft, selection = TextRange(draft.length)))
    }
    if (textFieldValue.text != draft) {
        textFieldValue = TextFieldValue(text = draft, selection = TextRange(draft.length))
    }
    val hasSelection = !textFieldValue.selection.collapsed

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
                androidx.compose.animation.AnimatedVisibility(visible = hasSelection || showFormatBar) {
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(start = 60.dp, end = 16.dp, top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ChatMarkdownFormat.entries.forEach { format ->
                            Surface(
                                onClick = { applyFormat(format) },
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(0.5.dp, palette.incomingBorder.copy(alpha = 0.55f)),
                            ) {
                                Text(
                                    text = format.label,
                                    style =
                                        MaterialTheme.typography.labelSmall.copy(
                                            fontWeight = if (format == ChatMarkdownFormat.BOLD) FontWeight.ExtraBold else FontWeight.SemiBold,
                                            fontStyle = if (format == ChatMarkdownFormat.ITALIC) FontStyle.Italic else FontStyle.Normal,
                                            textDecoration =
                                                if (format == ChatMarkdownFormat.STRIKETHROUGH) TextDecoration.LineThrough else TextDecoration.None,
                                            fontFamily =
                                                if (format == ChatMarkdownFormat.INLINE_CODE || format == ChatMarkdownFormat.CODE_BLOCK) {
                                                    FontFamily.Monospace
                                                } else {
                                                    FontFamily.Default
                                                },
                                        ),
                                    color = palette.incomingText,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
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

                    // Multi-line WhatsApp pill text input with emoji picker inside
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(0.5.dp, palette.incomingBorder.copy(alpha = 0.45f)),
                        modifier = Modifier.weight(1f).heightIn(min = 44.dp, max = 120.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Box(
                                modifier = Modifier.weight(1f).padding(vertical = 11.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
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
                                    maxLines = 4,
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .onPreviewKeyEvent { event ->
                                                if (event.type == KeyEventType.KeyDown) {
                                                    val cmd = event.isCtrlPressed || event.isMetaPressed
                                                    when {
                                                        cmd && event.key == Key.B -> {
                                                            applyFormat(ChatMarkdownFormat.BOLD)
                                                            true
                                                        }
                                                        cmd && event.key == Key.I -> {
                                                            applyFormat(ChatMarkdownFormat.ITALIC)
                                                            true
                                                        }
                                                        cmd && event.key == Key.E -> {
                                                            applyFormat(ChatMarkdownFormat.INLINE_CODE)
                                                            true
                                                        }
                                                        cmd && event.isShiftPressed && event.key == Key.X -> {
                                                            applyFormat(ChatMarkdownFormat.STRIKETHROUGH)
                                                            true
                                                        }
                                                        event.key == Key.Enter -> {
                                                            when {
                                                                enterToSend && event.isShiftPressed -> {
                                                                    val pos = textFieldValue.selection.end
                                                                    val nextText =
                                                                        textFieldValue.text.replaceRange(
                                                                            textFieldValue.selection.min,
                                                                            textFieldValue.selection.max,
                                                                            "\n",
                                                                        )
                                                                    textFieldValue =
                                                                        TextFieldValue(
                                                                            nextText,
                                                                            TextRange((textFieldValue.selection.min + 1).coerceAtMost(nextText.length)),
                                                                        )
                                                                    onDraftChange(nextText)
                                                                    pos >= 0
                                                                }
                                                                enterToSend || cmd -> {
                                                                    onSendText()
                                                                    true
                                                                }
                                                                else -> false
                                                            }
                                                        }
                                                        else -> false
                                                    }
                                                } else {
                                                    false
                                                }
                                            },
                                )
                            }
                            if (draft.isNotBlank()) {
                                IconButton(
                                    onClick = { showFormatBar = !showFormatBar },
                                    modifier = Modifier.padding(bottom = 3.dp).size(34.dp),
                                ) {
                                    Icon(
                                        Icons.Outlined.TextFormat,
                                        contentDescription = "Formatting options",
                                        tint = if (showFormatBar || hasSelection) palette.accent else palette.incomingMeta,
                                        modifier = Modifier.size(19.dp),
                                    )
                                }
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

                    // Smart Send / Save Edit / Voice Note Mic morph button
                    val hasText = draft.isNotBlank()
                    Surface(
                        onClick = {
                            if (hasText || isEditing) {
                                if (hasText) onSendText()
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

private fun pickMultipleDesktopFiles(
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
