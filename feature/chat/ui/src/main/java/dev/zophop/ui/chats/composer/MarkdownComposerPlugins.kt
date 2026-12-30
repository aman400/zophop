package dev.zophop.ui.chats.composer

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TextFormat
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.chat.composer.ChatComposerMarkdownBar
import dev.zophop.core.ui.chat.composer.ChatComposerMarkdownInlinePreview
import dev.zophop.core.ui.chat.composer.ChatComposerMarkdownPreviewStrip
import dev.zophop.core.ui.chat.composer.ChatComposerState
import dev.zophop.core.ui.chat.composer.ChatComposerStyle
import dev.zophop.core.ui.chat.composer.ComposerActionSlot
import dev.zophop.core.ui.chat.composer.ComposerCapability
import dev.zophop.core.ui.chat.composer.ComposerPreviewMode
import dev.zophop.core.ui.chat.composer.ComposerPreviewPlugin
import dev.zophop.core.ui.chat.composer.ComposerTextPlugin
import dev.zophop.core.ui.chat.composer.ComposerToolbarAction
import dev.zophop.core.ui.chat.composer.ComposerTrayPlugin
import dev.zophop.core.ui.chat.composer.resolveMarkdownShortcutFormat
import dev.zophop.data.ChatMarkdownEditorRole
import dev.zophop.data.ChatMarkdownEditorSpan
import dev.zophop.data.ChatMarkdownFormat
import dev.zophop.data.ChatMarkdownFormatter
import dev.zophop.data.ChatMarkdownParser

internal class MarkdownTextPlugin(
    private val onApplyFormat: (ChatMarkdownFormat) -> Unit,
) : ComposerTextPlugin {
    override val id: String = "markdown_text"
    override val requiredCapability: ComposerCapability = ComposerCapability.MARKDOWN_FORMATTING
    override val priority: Int = 50

    override fun onPreviewKeyEvent(
        event: KeyEvent,
        state: ChatComposerState,
    ): Boolean {
        val format = resolveMarkdownShortcutFormat(event) ?: return false
        onApplyFormat(format)
        return true
    }
}

internal class MarkdownTrayPlugin(
    private val onApplyFormat: (ChatMarkdownFormat) -> Unit,
) : ComposerTrayPlugin {
    override val id: String = ChatComposerState.TRAY_MARKDOWN
    override val requiredCapability: ComposerCapability = ComposerCapability.MARKDOWN_FORMATTING
    override val priority: Int = 100

    override fun isVisible(state: ChatComposerState): Boolean = state.isFormatTrayOpen

    @Composable
    override fun Content(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier,
    ) {
        val activeFormats by remember(state.draft) {
            derivedStateOf {
                ChatMarkdownFormatter.activeFormats(
                    text = state.draft.text.toString(),
                    selectionStart = state.draft.selectionStart,
                    selectionEnd = state.draft.selectionEnd,
                )
            }
        }
        val canPreview by remember(state.draft) {
            derivedStateOf {
                ChatMarkdownParser.mightContainMarkdown(state.draft.text)
            }
        }
        ChatComposerMarkdownBar(
            activeFormats = activeFormats,
            style = style,
            onFormat = onApplyFormat,
            canPreview = canPreview,
            isPreviewOpen = state.isPreviewOpen,
            onTogglePreview = { state.togglePreview() },
            barHeight = 38.dp,
            buttonSize = 30.dp,
            iconSize = 18.dp,
            modifier = modifier,
        )
    }
}

@Immutable
internal class MarkdownPreviewPlugin(
    override val mode: ComposerPreviewMode = ComposerPreviewMode.LIVE_STRIP,
) : ComposerPreviewPlugin {
    override val id: String = "markdown_preview"
    override val requiredCapability: ComposerCapability = ComposerCapability.MARKDOWN_PREVIEW
    override val priority: Int = 100

    override fun isVisible(state: ChatComposerState): Boolean {
        val hasMd = !state.draft.isBlank && ChatMarkdownParser.mightContainMarkdown(state.draft.text)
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
        val raw = state.draft.text.toString()
        when (mode) {
            ComposerPreviewMode.LIVE_STRIP ->
                ChatComposerMarkdownPreviewStrip(
                    rawText = raw,
                    style = style,
                    isExpanded = state.isPreviewOpen,
                    onToggleCollapse = onToggleCollapse,
                    modifier = modifier,
                )
            ComposerPreviewMode.INLINE_TOGGLE ->
                ChatComposerMarkdownInlinePreview(
                    rawText = raw,
                    style = style,
                    onTapToEdit = onToggleCollapse,
                    modifier = modifier,
                )
        }
    }
}

internal object FormattingToolbarAction : ComposerToolbarAction {
    override val id: String = "toggle_formatting"
    override val slot: ComposerActionSlot = ComposerActionSlot.TRAILING
    override val requiredCapability: ComposerCapability = ComposerCapability.MARKDOWN_FORMATTING
    override val priority: Int = 30

    @Composable
    override fun Content(
        state: ChatComposerState,
        style: ChatComposerStyle,
        modifier: Modifier,
    ) {
        val isOpen = state.isFormatTrayOpen
        val hasSelection by remember(state.draft) { derivedStateOf { state.draft.hasSelection } }
        IconButton(
            onClick = { state.toggleTray(ChatComposerState.TRAY_MARKDOWN) },
            modifier = modifier.size(36.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.TextFormat,
                contentDescription = if (isOpen) "Hide formatting" else "Formatting options",
                tint = if (isOpen || hasSelection) style.accentColor else style.metaColor,
                modifier = Modifier.size(21.dp),
            )
        }
    }
}

internal class ChatMarkdownOutputTransformation(
    markerColor: Color,
    accentColor: Color,
    codeBackgroundColor: Color,
) : OutputTransformation {
    private val markerStyle = SpanStyle(color = markerColor)
    private val boldStyle = SpanStyle(fontWeight = FontWeight.Bold)
    private val italicStyle = SpanStyle(fontStyle = FontStyle.Italic)
    private val strikeStyle = SpanStyle(textDecoration = TextDecoration.LineThrough)
    private val codeStyle = SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackgroundColor)
    private val listMarkerStyle = SpanStyle(color = accentColor, fontWeight = FontWeight.Bold)

    private var cachedText: String = ""
    private var cachedSpans: List<ChatMarkdownEditorSpan> = emptyList()

    override fun TextFieldBuffer.transformOutput() {
        val seq = asCharSequence()
        if (seq.isEmpty() || !ChatMarkdownParser.mightContainMarkdown(seq)) return
        val raw = seq.toString()
        val spans =
            if (raw == cachedText) {
                cachedSpans
            } else {
                ChatMarkdownParser.parseForRawEditor(raw).also {
                    cachedText = raw
                    cachedSpans = it
                }
            }
        if (spans.isEmpty()) return
        for (i in spans.indices) {
            val span = spans[i]
            val start = span.start.coerceIn(0, length)
            val end = span.end.coerceIn(start, length)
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
}

internal class ChatMarkdownEnterInputTransformation : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        if (changes.changeCount != 1) return
        val range = changes.getRange(0)
        val seq = asCharSequence()
        val isSingleChar = range.length == 1
        val isNewlineInsert = isSingleChar && range.start in seq.indices && seq[range.start] == '\n'
        if (isNewlineInsert) {
            applyEnterTransform(seq, range.start, range.end)
        }
    }

    private fun TextFieldBuffer.applyEnterTransform(
        seq: CharSequence,
        newlinePos: Int,
        rangeEnd: Int,
    ) {
        val lineStart = findLineStart(seq, newlinePos)
        if (lineStart >= newlinePos) return

        val checklistMatch = ChatMarkdownParser.matchChecklistPrefix(seq, lineStart, newlinePos)
        val numPrefixLen =
            if (checklistMatch == null) {
                ChatMarkdownParser.matchNumberedListPrefix(seq, lineStart, newlinePos)
            } else {
                0
            }
        val prefixLen = resolvePrefixLen(seq, lineStart, newlinePos, checklistMatch != null, numPrefixLen)
        if (prefixLen == 0) return

        if (!hasNonWhitespace(seq, lineStart + prefixLen, newlinePos)) {
            if (isRestOfLineBlank(seq, rangeEnd)) {
                replace(lineStart, rangeEnd, "")
                selection = TextRange(lineStart)
            }
        } else {
            val nextPrefix = buildNextPrefix(seq, lineStart, prefixLen, checklistMatch != null, numPrefixLen)
            replace(rangeEnd, rangeEnd, nextPrefix)
            selection = TextRange(rangeEnd + nextPrefix.length)
        }
    }

    private fun findLineStart(
        seq: CharSequence,
        newlinePos: Int,
    ): Int {
        var lineStart = newlinePos
        while (lineStart > 0 && seq[lineStart - 1] != '\n') {
            lineStart--
        }
        return lineStart
    }

    private fun resolvePrefixLen(
        seq: CharSequence,
        lineStart: Int,
        newlinePos: Int,
        isChecklist: Boolean,
        numPrefixLen: Int,
    ): Int {
        val hasSpacePrefixedMarker =
            newlinePos - lineStart >= 2 &&
                seq[lineStart + 1] == ' ' &&
                (seq[lineStart] == '>' || seq[lineStart] == '-' || seq[lineStart] == '*')
        return when {
            isChecklist -> ChatMarkdownParser.matchChecklistPrefix(seq, lineStart, newlinePos)?.prefixLen ?: 0
            hasSpacePrefixedMarker -> 2
            numPrefixLen > 0 -> numPrefixLen
            else -> 0
        }
    }

    private fun hasNonWhitespace(
        seq: CharSequence,
        start: Int,
        end: Int,
    ): Boolean = (start until end).any { !seq[it].isWhitespace() }

    private fun isRestOfLineBlank(
        seq: CharSequence,
        from: Int,
    ): Boolean {
        var idx = from
        var blank = true
        while (idx < seq.length && seq[idx] != '\n') {
            if (!seq[idx].isWhitespace()) {
                blank = false
                break
            }
            idx++
        }
        return blank
    }

    private fun buildNextPrefix(
        seq: CharSequence,
        lineStart: Int,
        prefixLen: Int,
        isChecklist: Boolean,
        numPrefixLen: Int,
    ): String =
        when {
            isChecklist -> "- [ ] "
            numPrefixLen > 0 -> {
                var num = 0
                for (i in lineStart until (lineStart + numPrefixLen)) {
                    val c = seq[i]
                    if (c in '0'..'9') num = num * 10 + (c - '0') else break
                }
                "${(if (num > 0) num else 1) + 1}. "
            }
            else -> seq.subSequence(lineStart, lineStart + prefixLen).toString()
        }
}
