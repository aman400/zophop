package dev.zophop.data

enum class ChatMarkdownStyle {
    BOLD,
    ITALIC,
    STRIKETHROUGH,
    INLINE_CODE,
    CODE_BLOCK,
    QUOTE,
    LIST_MARKER,
    CHECKLIST_UNCHECKED,
    CHECKLIST_CHECKED,
    CHECKLIST_TEXT_CHECKED,
}

enum class ChatMarkdownEditorRole {
    MARKER,
    BOLD,
    ITALIC,
    STRIKETHROUGH,
    INLINE_CODE,
    CODE_BLOCK,
    QUOTE,
    LIST_MARKER,
}

enum class ChatMarkdownFormat(
    val label: String,
    val tooltip: String,
    val shortcutHint: String = "",
) {
    BOLD("B", "Bold (**text**)", "⌘/Ctrl+B"),
    ITALIC("I", "Italic (_text_)", "⌘/Ctrl+I"),
    STRIKETHROUGH("S", "Strikethrough (~~text~~)", "⌘/Ctrl+Shift+X"),
    INLINE_CODE("</>", "Inline code (`code`)", "⌘/Ctrl+E"),
    CODE_BLOCK("{ }", "Code block (```code```)", "⌘/Ctrl+Shift+C"),
    QUOTE("❝", "Quote (> text)", "⌘/Ctrl+Shift+."),
    BULLET_LIST("•", "Bullet list (- item)", "⌘/Ctrl+Shift+8"),
    NUMBERED_LIST("1.", "Numbered list (1. item)", "⌘/Ctrl+Shift+7"),
    CHECKLIST("☑", "Checklist (- [ ] item)", "⌘/Ctrl+Shift+9"),
}

data class ChatMarkdownSpan(
    val start: Int,
    val end: Int,
    val style: ChatMarkdownStyle,
    val checklistLineIndex: Int = -1,
)

data class ChecklistPrefixMatch(
    val prefixLen: Int,
    val checked: Boolean,
)

sealed interface ChatChecklistBlock {
    data class TextBlock(
        val text: String,
    ) : ChatChecklistBlock

    data class Item(
        val lineIndex: Int,
        val checked: Boolean,
        val text: String,
    ) : ChatChecklistBlock
}

data class ChatMarkdownEditorSpan(
    val start: Int,
    val end: Int,
    val role: ChatMarkdownEditorRole,
)

data class ParsedChatMarkdown(
    val displayText: String,
    val spans: List<ChatMarkdownSpan>,
    /** Maps raw index [0..raw.length] -> displayText index [0..displayText.length]. */
    val origToDisplay: IntArray,
    val hasMarkdown: Boolean,
)

data class FormattedTextEdit(
    val text: String,
    val selectionStart: Int,
    val selectionEnd: Int,
)

/**
 * Pure-Kotlin, linear-time Markdown parser and composer formatter shared across Android,
 * Desktop, and iOS. Preserves raw markdown in message storage while exposing index mapping
 * so links, OTPs, mentions, and search highlights stay accurately aligned.
 */
object ChatMarkdownParser {
    private const val MAX_NESTING_DEPTH = 3
    private const val MAX_INLINE_DELIM_LOOKAHEAD = 512
    private const val MAX_EDITOR_HIGHLIGHT_LENGTH = 8_192
    private const val MAX_PREVIEW_INPUT_LENGTH = 512

    fun mightContainMarkdown(raw: CharSequence): Boolean {
        if (raw.isEmpty()) return false
        for (i in raw.indices) {
            when (raw[i]) {
                '*', '_', '~', '`' -> return true
                '>', '-' -> if (i == 0 || raw[i - 1] == '\n') return true
                in '0'..'9' -> if ((i == 0 || raw[i - 1] == '\n') && matchNumberedListPrefix(raw, i, raw.length) > 0) return true
            }
        }
        return false
    }

    fun parse(raw: String): ParsedChatMarkdown {
        if (raw.isEmpty() || !mightContainMarkdown(raw)) {
            return ParsedChatMarkdown(raw, emptyList(), IntArray(raw.length + 1) { it }, hasMarkdown = false)
        }
        val out = StringBuilder(raw.length)
        val spans = mutableListOf<ChatMarkdownSpan>()
        val origToDisplay = IntArray(raw.length + 1)
        var changed = false
        var i = 0
        var atLineStart = true
        var nextFence = raw.indexOf("```", 0).let { if (it == -1) raw.length else it }
        while (i < raw.length) {
            if (nextFence < i) {
                nextFence = raw.indexOf("```", i).let { if (it == -1) raw.length else it }
            }
            val fenceClose = if (nextFence == i) raw.indexOf("```", i + 3) else -1
            if (fenceClose != -1) {
                changed = true
                i = appendCodeBlock(raw, i, fenceClose, out, spans, origToDisplay)
                atLineStart = i > 0 && raw[i - 1] == '\n'
                continue
            }
            if (atLineStart) {
                val lineEnd = raw.indexOf('\n', i).let { if (it == -1) raw.length else it }
                val nextIdx = parseLinePrefixBlock(raw, i, lineEnd, out, spans, origToDisplay)
                if (nextIdx != null) {
                    changed = true
                    i = nextIdx
                    atLineStart = true
                    continue
                }
                atLineStart = false
            }
            val nextNl = raw.indexOf('\n', i).let { if (it == -1) raw.length else it }
            val segEnd = minOf(nextFence, nextNl)
            if (parseInlineRange(raw, i, segEnd, out, spans, origToDisplay, 0)) changed = true
            i = segEnd
            if (i < raw.length && raw[i] == '\n') {
                origToDisplay[i] = out.length
                out.append('\n')
                i++
                atLineStart = true
            }
        }
        origToDisplay[raw.length] = out.length
        return if (!changed && spans.isEmpty()) {
            ParsedChatMarkdown(raw, emptyList(), IntArray(raw.length + 1) { it }, hasMarkdown = false)
        } else {
            ParsedChatMarkdown(out.toString(), spans, origToDisplay, hasMarkdown = true)
        }
    }

    /**
     * Parses raw markdown into spans referencing original indices directly so composers can
     * style text live while keeping raw markers visible and cursor mapping 1:1.
     */
    fun parseForRawEditor(raw: String): List<ChatMarkdownEditorSpan> {
        if (raw.isEmpty() || raw.length > MAX_EDITOR_HIGHLIGHT_LENGTH || !mightContainMarkdown(raw)) {
            return emptyList()
        }
        val hasFence = raw.contains("```")
        val spans = mutableListOf<ChatMarkdownEditorSpan>()
        var i = 0
        var atLineStart = true
        var nextFence = if (hasFence) raw.indexOf("```", 0).let { if (it == -1) raw.length else it } else raw.length
        while (i < raw.length) {
            if (nextFence < i) {
                nextFence = raw.indexOf("```", i).let { if (it == -1) raw.length else it }
            }
            val fenceClose = if (nextFence == i) raw.indexOf("```", i + 3) else -1
            if (fenceClose != -1) {
                spans.add(ChatMarkdownEditorSpan(i, i + 3, ChatMarkdownEditorRole.MARKER))
                val contentStart = if (i + 3 < fenceClose && raw[i + 3] == '\n') i + 4 else i + 3
                val contentEnd = if (fenceClose > contentStart && raw[fenceClose - 1] == '\n') fenceClose - 1 else fenceClose
                if (contentEnd > contentStart) {
                    spans.add(ChatMarkdownEditorSpan(contentStart, contentEnd, ChatMarkdownEditorRole.CODE_BLOCK))
                }
                spans.add(ChatMarkdownEditorSpan(fenceClose, fenceClose + 3, ChatMarkdownEditorRole.MARKER))
                i = fenceClose + 3
                atLineStart = i > 0 && raw[i - 1] == '\n'
                continue
            }
            if (atLineStart) {
                val lineEnd = raw.indexOf('\n', i).let { if (it == -1) raw.length else it }
                val nextIdx = parseEditorLinePrefix(raw, i, lineEnd, spans)
                if (nextIdx != null) {
                    i = nextIdx
                    atLineStart = true
                    continue
                }
                atLineStart = false
            }
            val nextNl = raw.indexOf('\n', i).let { if (it == -1) raw.length else it }
            val segEnd = minOf(nextFence, nextNl)
            parseEditorInlineRange(raw, i, segEnd, spans, 0)
            i = segEnd
            if (i < raw.length && raw[i] == '\n') {
                i++
                atLineStart = true
            }
        }
        return spans
    }

    /**
     * Strips markdown syntax for single-line previews (chat list, reply quote, notifications).
     */
    fun stripToPlainPreview(raw: String): String {
        if (raw.isEmpty()) return raw
        val bounded = if (raw.length > MAX_PREVIEW_INPUT_LENGTH) raw.substring(0, MAX_PREVIEW_INPUT_LENGTH) else raw
        if (!mightContainMarkdown(bounded)) {
            return bounded.replace('\n', ' ').trim()
        }
        return parse(bounded).displayText
            .replace("▎ ", "")
            .replace('\n', ' ')
            .trim()
    }

    fun matchNumberedListPrefix(
        raw: CharSequence,
        start: Int,
        limit: Int,
    ): Int {
        var idx = start
        var digits = 0
        while (idx < limit && digits < 3 && raw[idx].isDigit()) {
            idx++
            digits++
        }
        return if (digits > 0 && idx + 1 < limit && raw[idx] == '.' && raw[idx + 1] == ' ') {
            (idx + 2) - start
        } else {
            0
        }
    }

    private fun appendCodeBlock(
        raw: String,
        start: Int,
        close: Int,
        out: StringBuilder,
        spans: MutableList<ChatMarkdownSpan>,
        origToDisplay: IntArray,
    ): Int {
        val blockStart = out.length
        var contentStart = start + 3
        if (contentStart < close && raw[contentStart] == '\n') contentStart++
        var contentEnd = close
        if (contentEnd > contentStart && raw[contentEnd - 1] == '\n') contentEnd--
        for (k in start until contentStart) origToDisplay[k] = out.length
        for (k in contentStart until contentEnd) {
            origToDisplay[k] = out.length
            out.append(raw[k])
        }
        val blockEnd = out.length
        for (k in contentEnd until (close + 3)) origToDisplay[k] = out.length
        if (blockEnd > blockStart) {
            spans.add(ChatMarkdownSpan(blockStart, blockEnd, ChatMarkdownStyle.CODE_BLOCK))
        }
        return close + 3
    }

    /**
     * Fast zero-allocation check for whether [raw] contains at least one checklist line
     * (`- [ ] `, `- [x] `, `* [ ] `, `* [x] `).
     */
    fun containsChecklist(raw: String): Boolean {
        if (raw.length < 6 || !raw.contains('[')) return false
        var lineStart = 0
        var inCodeFence = false
        while (lineStart < raw.length) {
            val lineEnd = raw.indexOf('\n', lineStart).let { if (it == -1) raw.length else it }
            if (raw.startsWith("```", lineStart)) {
                inCodeFence = !inCodeFence
            } else if (!inCodeFence && matchChecklistPrefix(raw, lineStart, lineEnd) != null) {
                return true
            }
            lineStart = if (lineEnd < raw.length) lineEnd + 1 else raw.length
        }
        return false
    }

    /**
     * Splits [raw] into ordered prose blocks and interactive checklist items while preserving
     * original 0-based line indices for [toggleChecklistItem]. Code-fenced blocks stay as prose.
     */
    const val DEFAULT_COLLAPSED_CHECKLIST_ITEMS = 6

    fun takeChecklistBlocks(
        blocks: List<ChatChecklistBlock>,
        maxItems: Int = DEFAULT_COLLAPSED_CHECKLIST_ITEMS,
    ): List<ChatChecklistBlock> {
        if (maxItems <= 0) return blocks
        val result = mutableListOf<ChatChecklistBlock>()
        var itemCount = 0
        for (block in blocks) {
            if (block is ChatChecklistBlock.Item) {
                if (itemCount >= maxItems) break
                itemCount++
            }
            result.add(block)
        }
        return result
    }

    fun splitChecklistBlocks(raw: String): List<ChatChecklistBlock> {
        if (raw.isEmpty()) return emptyList()
        val lines = raw.split('\n')
        val blocks = mutableListOf<ChatChecklistBlock>()
        val textBuf = mutableListOf<String>()
        var inCodeFence = false

        fun flushText() {
            if (textBuf.isNotEmpty()) {
                val joined = textBuf.joinToString("\n")
                if (joined.isNotBlank()) {
                    blocks.add(ChatChecklistBlock.TextBlock(joined))
                }
                textBuf.clear()
            }
        }

        lines.forEachIndexed { idx, line ->
            if (line.startsWith("```")) {
                inCodeFence = !inCodeFence
                textBuf.add(line)
                return@forEachIndexed
            }
            val match = if (!inCodeFence) matchChecklistPrefix(line, 0, line.length) else null
            if (match != null) {
                flushText()
                blocks.add(
                    ChatChecklistBlock.Item(
                        lineIndex = idx,
                        checked = match.checked,
                        text = line.substring(match.prefixLen),
                    ),
                )
            } else {
                textBuf.add(line)
            }
        }
        flushText()
        return blocks
    }

    fun matchChecklistPrefix(
        raw: CharSequence,
        start: Int,
        lineEnd: Int,
    ): ChecklistPrefixMatch? {
        if (start + 6 > lineEnd) return null
        val marker = raw[start]
        if (marker != '-' && marker != '*') return null
        if (raw[start + 1] != ' ' || raw[start + 2] != '[' || raw[start + 4] != ']' || raw[start + 5] != ' ') {
            return null
        }
        val stateChar = raw[start + 3]
        return when (stateChar) {
            ' ' -> ChecklistPrefixMatch(prefixLen = 6, checked = false)
            'x', 'X' -> ChecklistPrefixMatch(prefixLen = 6, checked = true)
            else -> null
        }
    }

    /**
     * Toggles the `[ ]` <-> `[x]` state of the checklist item at [lineIndex] (0-based line index).
     * Returns null if [lineIndex] is out of bounds or not a valid checklist line.
     */
    fun toggleChecklistItem(
        raw: String,
        lineIndex: Int,
    ): String? {
        if (lineIndex < 0) return null
        val lines = raw.split('\n').toMutableList()
        if (lineIndex >= lines.size) return null
        val line = lines[lineIndex]
        val match = matchChecklistPrefix(line, 0, line.length) ?: return null
        val nextChar = if (match.checked) ' ' else 'x'
        lines[lineIndex] = line.substring(0, 3) + nextChar + line.substring(4)
        return lines.joinToString("\n")
    }

    /**
     * Returns true iff [newBody] differs from [oldBody] solely by toggling one or more
     * checklist checkboxes (`[ ]` <-> `[x]`/`[X]`). All other characters and line structure
     * must be identical.
     */
    fun isChecklistOnlyToggle(
        oldBody: String,
        newBody: String,
    ): Boolean {
        if (oldBody == newBody) return false
        val oldLines = oldBody.split('\n')
        val newLines = newBody.split('\n')
        if (oldLines.size != newLines.size) return false
        var toggleCount = 0
        for (i in oldLines.indices) {
            val oldLine = oldLines[i]
            val newLine = newLines[i]
            if (oldLine == newLine) continue
            val oldMatch = matchChecklistPrefix(oldLine, 0, oldLine.length) ?: return false
            val newMatch = matchChecklistPrefix(newLine, 0, newLine.length) ?: return false
            if (oldLine.substring(0, 2) != newLine.substring(0, 2)) return false
            if (oldLine.substring(oldMatch.prefixLen) != newLine.substring(newMatch.prefixLen)) return false
            if (oldMatch.checked == newMatch.checked) return false
            toggleCount++
        }
        return toggleCount > 0
    }

    private fun countLineBreaksBefore(
        raw: String,
        index: Int,
    ): Int {
        var count = 0
        val limit = index.coerceIn(0, raw.length)
        for (i in 0 until limit) {
            if (raw[i] == '\n') count++
        }
        return count
    }

    private fun parseLinePrefixBlock(
        raw: String,
        start: Int,
        lineEnd: Int,
        out: StringBuilder,
        spans: MutableList<ChatMarkdownSpan>,
        origToDisplay: IntArray,
    ): Int? {
        val checklistMatch = matchChecklistPrefix(raw, start, lineEnd)
        val numPrefixLen = matchNumberedListPrefix(raw, start, lineEnd)
        val kind =
            when {
                checklistMatch != null && lineEnd > start + checklistMatch.prefixLen -> LinePrefixKind.CHECKLIST
                raw.startsWith("> ", start) && lineEnd > start + 2 -> LinePrefixKind.QUOTE
                (raw.startsWith("- ", start) || raw.startsWith("* ", start)) && lineEnd > start + 2 -> LinePrefixKind.BULLET
                numPrefixLen > 0 && lineEnd > start + numPrefixLen -> LinePrefixKind.NUMBERED
                else -> return null
            }
        when (kind) {
            LinePrefixKind.CHECKLIST -> {
                val match = checklistMatch!!
                for (k in start until start + match.prefixLen) {
                    origToDisplay[k] = out.length
                }
                val markerStart = out.length
                val lineIndex = countLineBreaksBefore(raw, start)
                out.append(if (match.checked) "☑ " else "☐ ")
                val markerStyle =
                    if (match.checked) ChatMarkdownStyle.CHECKLIST_CHECKED else ChatMarkdownStyle.CHECKLIST_UNCHECKED
                spans.add(ChatMarkdownSpan(markerStart, out.length, markerStyle, checklistLineIndex = lineIndex))
                val textStart = out.length
                parseInlineRange(raw, start + match.prefixLen, lineEnd, out, spans, origToDisplay, 0)
                if (match.checked && out.length > textStart) {
                    spans.add(ChatMarkdownSpan(textStart, out.length, ChatMarkdownStyle.CHECKLIST_TEXT_CHECKED))
                }
            }
            LinePrefixKind.QUOTE -> {
                origToDisplay[start] = out.length
                origToDisplay[start + 1] = out.length
                val markerStart = out.length
                out.append("▎ ")
                spans.add(ChatMarkdownSpan(markerStart, out.length, ChatMarkdownStyle.LIST_MARKER))
                val textStart = out.length
                parseInlineRange(raw, start + 2, lineEnd, out, spans, origToDisplay, 0)
                if (out.length > textStart) {
                    spans.add(ChatMarkdownSpan(textStart, out.length, ChatMarkdownStyle.QUOTE))
                }
            }
            LinePrefixKind.BULLET -> {
                origToDisplay[start] = out.length
                origToDisplay[start + 1] = out.length
                val markerStart = out.length
                out.append("• ")
                spans.add(ChatMarkdownSpan(markerStart, out.length, ChatMarkdownStyle.LIST_MARKER))
                parseInlineRange(raw, start + 2, lineEnd, out, spans, origToDisplay, 0)
            }
            LinePrefixKind.NUMBERED -> {
                val markerStart = out.length
                for (k in start until start + numPrefixLen) {
                    origToDisplay[k] = out.length
                    out.append(raw[k])
                }
                spans.add(ChatMarkdownSpan(markerStart, out.length, ChatMarkdownStyle.LIST_MARKER))
                parseInlineRange(raw, start + numPrefixLen, lineEnd, out, spans, origToDisplay, 0)
            }
        }
        return if (lineEnd < raw.length && raw[lineEnd] == '\n') {
            origToDisplay[lineEnd] = out.length
            out.append('\n')
            lineEnd + 1
        } else {
            lineEnd
        }
    }

    private enum class LinePrefixKind { CHECKLIST, QUOTE, BULLET, NUMBERED }

    private fun parseEditorLinePrefix(
        raw: String,
        start: Int,
        lineEnd: Int,
        spans: MutableList<ChatMarkdownEditorSpan>,
    ): Int? {
        val checklistMatch = matchChecklistPrefix(raw, start, lineEnd)
        val numPrefixLen = matchNumberedListPrefix(raw, start, lineEnd)
        val prefixLen: Int
        val isQuote: Boolean
        when {
            checklistMatch != null -> {
                prefixLen = checklistMatch.prefixLen
                isQuote = false
            }
            raw.startsWith("> ", start) -> {
                prefixLen = 2
                isQuote = true
            }
            raw.startsWith("- ", start) || raw.startsWith("* ", start) -> {
                prefixLen = 2
                isQuote = false
            }
            numPrefixLen > 0 -> {
                prefixLen = numPrefixLen
                isQuote = false
            }
            else -> return null
        }
        spans.add(ChatMarkdownEditorSpan(start, start + prefixLen, ChatMarkdownEditorRole.LIST_MARKER))
        if (isQuote && lineEnd > start + prefixLen) {
            spans.add(ChatMarkdownEditorSpan(start + prefixLen, lineEnd, ChatMarkdownEditorRole.QUOTE))
        }
        parseEditorInlineRange(raw, start + prefixLen, lineEnd, spans, 0)
        return if (lineEnd < raw.length && raw[lineEnd] == '\n') lineEnd + 1 else lineEnd
    }

    private fun parseEditorInlineRange(
        raw: String,
        start: Int,
        end: Int,
        spans: MutableList<ChatMarkdownEditorSpan>,
        depth: Int,
    ) {
        var i = start
        while (i < end) {
            val ch = raw[i]
            if (ch == '`') {
                val close = findClosingDelim(raw, i + 1, end, "`", requireBoundary = false)
                if (close != -1) {
                    spans.add(ChatMarkdownEditorSpan(i, i + 1, ChatMarkdownEditorRole.MARKER))
                    if (close > i + 1) spans.add(ChatMarkdownEditorSpan(i + 1, close, ChatMarkdownEditorRole.INLINE_CODE))
                    spans.add(ChatMarkdownEditorSpan(close, close + 1, ChatMarkdownEditorRole.MARKER))
                    i = close + 1
                    continue
                }
            }
            if (depth < MAX_NESTING_DEPTH) {
                val matchedEnd = tryParseEditorWrappedRun(raw, i, end, spans, depth)
                if (matchedEnd != null) {
                    i = matchedEnd
                    continue
                }
            }
            i++
        }
    }

    private fun tryParseEditorWrappedRun(
        raw: String,
        i: Int,
        end: Int,
        spans: MutableList<ChatMarkdownEditorSpan>,
        depth: Int,
    ): Int? {
        val ch = raw[i]
        val doubleMatch =
            when {
                i + 1 < end && ch == '*' && raw[i + 1] == '*' -> "**" to ChatMarkdownEditorRole.BOLD
                i + 1 < end && ch == '~' && raw[i + 1] == '~' -> "~~" to ChatMarkdownEditorRole.STRIKETHROUGH
                else -> null
            }
        if (doubleMatch != null) {
            val (delim, role) = doubleMatch
            val close = findClosingDelim(raw, i + 2, end, delim, requireBoundary = false)
            if (close != -1 && isValidOpenRun(raw, i + 2, close)) {
                spans.add(ChatMarkdownEditorSpan(i, i + 2, ChatMarkdownEditorRole.MARKER))
                spans.add(ChatMarkdownEditorSpan(i + 2, close, role))
                parseEditorInlineRange(raw, i + 2, close, spans, depth + 1)
                spans.add(ChatMarkdownEditorSpan(close, close + 2, ChatMarkdownEditorRole.MARKER))
                return close + 2
            }
        }
        val singleValid = (ch == '_' || ch == '*') && (i == 0 || !isWordChar(raw[i - 1]))
        if (singleValid) {
            val delim = ch.toString()
            val close = findClosingDelim(raw, i + 1, end, delim, requireBoundary = ch == '_')
            if (close != -1 && isValidOpenRun(raw, i + 1, close)) {
                spans.add(ChatMarkdownEditorSpan(i, i + 1, ChatMarkdownEditorRole.MARKER))
                spans.add(ChatMarkdownEditorSpan(i + 1, close, ChatMarkdownEditorRole.ITALIC))
                parseEditorInlineRange(raw, i + 1, close, spans, depth + 1)
                spans.add(ChatMarkdownEditorSpan(close, close + 1, ChatMarkdownEditorRole.MARKER))
                return close + 1
            }
        }
        return null
    }

    private fun parseInlineRange(
        raw: String,
        start: Int,
        end: Int,
        out: StringBuilder,
        spans: MutableList<ChatMarkdownSpan>,
        origToDisplay: IntArray,
        depth: Int,
    ): Boolean {
        var changed = false
        var i = start
        while (i < end) {
            val ch = raw[i]
            if (ch == '`') {
                val close = findClosingDelim(raw, i + 1, end, "`", requireBoundary = false)
                if (close != -1) {
                    changed = true
                    origToDisplay[i] = out.length
                    val spanStart = out.length
                    for (k in (i + 1) until close) {
                        origToDisplay[k] = out.length
                        out.append(raw[k])
                    }
                    val spanEnd = out.length
                    origToDisplay[close] = out.length
                    if (spanEnd > spanStart) {
                        spans.add(ChatMarkdownSpan(spanStart, spanEnd, ChatMarkdownStyle.INLINE_CODE))
                    }
                    i = close + 1
                    continue
                }
            }

            if (depth < MAX_NESTING_DEPTH) {
                val doubleMatch =
                    when {
                        i + 1 < end && ch == '*' && raw[i + 1] == '*' -> "**" to ChatMarkdownStyle.BOLD
                        i + 1 < end && ch == '~' && raw[i + 1] == '~' -> "~~" to ChatMarkdownStyle.STRIKETHROUGH
                        else -> null
                    }
                if (doubleMatch != null) {
                    val (delim, style) = doubleMatch
                    val close = findClosingDelim(raw, i + 2, end, delim, requireBoundary = false)
                    if (close != -1 && isValidOpenRun(raw, i + 2, close)) {
                        changed = true
                        origToDisplay[i] = out.length
                        origToDisplay[i + 1] = out.length
                        val spanStart = out.length
                        parseInlineRange(raw, i + 2, close, out, spans, origToDisplay, depth + 1)
                        val spanEnd = out.length
                        origToDisplay[close] = out.length
                        origToDisplay[close + 1] = out.length
                        if (spanEnd > spanStart) spans.add(ChatMarkdownSpan(spanStart, spanEnd, style))
                        i = close + 2
                        continue
                    }
                }

                if (ch == '_' || ch == '*') {
                    val prevOk = i == 0 || !isWordChar(raw[i - 1])
                    if (prevOk) {
                        val delim = ch.toString()
                        val close = findClosingDelim(raw, i + 1, end, delim, requireBoundary = ch == '_')
                        if (close != -1 && isValidOpenRun(raw, i + 1, close)) {
                            changed = true
                            origToDisplay[i] = out.length
                            val spanStart = out.length
                            parseInlineRange(raw, i + 1, close, out, spans, origToDisplay, depth + 1)
                            val spanEnd = out.length
                            origToDisplay[close] = out.length
                            if (spanEnd > spanStart) spans.add(ChatMarkdownSpan(spanStart, spanEnd, ChatMarkdownStyle.ITALIC))
                            i = close + 1
                            continue
                        }
                    }
                }
            }

            origToDisplay[i] = out.length
            out.append(ch)
            i++
        }
        return changed
    }

    private fun findClosingDelim(
        raw: String,
        from: Int,
        limit: Int,
        delim: String,
        requireBoundary: Boolean,
    ): Int {
        val cappedLimit = minOf(limit, from + MAX_INLINE_DELIM_LOOKAHEAD)
        var idx = from
        while (idx + delim.length <= cappedLimit) {
            val found = raw.indexOf(delim, idx)
            if (found == -1 || found + delim.length > cappedLimit) return -1
            if (found > from) {
                val beforeClose = raw[found - 1]
                val afterIdx = found + delim.length
                val boundaryOk = !requireBoundary || afterIdx >= raw.length || !isWordChar(raw[afterIdx])
                if (!beforeClose.isWhitespace() && boundaryOk) return found
            }
            idx = found + 1
        }
        return -1
    }

    private fun isValidOpenRun(
        raw: String,
        contentStart: Int,
        contentEnd: Int,
    ): Boolean =
        contentEnd > contentStart &&
            !raw[contentStart].isWhitespace() &&
            !raw[contentEnd - 1].isWhitespace()

    private fun isWordChar(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_'
}

object ChatMarkdownFormatter {
    private val WRAP_SPECS =
        listOf(
            ChatMarkdownFormat.BOLD to ("**" to "**"),
            ChatMarkdownFormat.ITALIC to ("_" to "_"),
            ChatMarkdownFormat.STRIKETHROUGH to ("~~" to "~~"),
            ChatMarkdownFormat.INLINE_CODE to ("`" to "`"),
            ChatMarkdownFormat.CODE_BLOCK to ("```\n" to "\n```"),
        )

    fun applyFormat(
        text: String,
        selectionStart: Int,
        selectionEnd: Int,
        format: ChatMarkdownFormat,
    ): FormattedTextEdit {
        val start = minOf(selectionStart, selectionEnd).coerceIn(0, text.length)
        val end = maxOf(selectionStart, selectionEnd).coerceIn(0, text.length)
        return when (format) {
            ChatMarkdownFormat.BOLD -> toggleWrap(text, start, end, "**", "**", expandWord = true)
            ChatMarkdownFormat.ITALIC -> toggleWrap(text, start, end, "_", "_", expandWord = true)
            ChatMarkdownFormat.STRIKETHROUGH -> toggleWrap(text, start, end, "~~", "~~", expandWord = true)
            ChatMarkdownFormat.INLINE_CODE -> toggleWrap(text, start, end, "`", "`", expandWord = true)
            ChatMarkdownFormat.CODE_BLOCK -> toggleWrap(text, start, end, "```\n", "\n```", expandWord = false)
            ChatMarkdownFormat.QUOTE -> toggleLinePrefix(text, start, end, "> ")
            ChatMarkdownFormat.BULLET_LIST -> toggleLinePrefix(text, start, end, "- ")
            ChatMarkdownFormat.NUMBERED_LIST -> toggleNumberedList(text, start, end)
            ChatMarkdownFormat.CHECKLIST -> toggleChecklistPrefix(text, start, end)
        }
    }

    /**
     * Returns the markdown formats active at the current cursor/selection so composer toolbars
     * can visually highlight active toggles.
     */
    fun activeFormats(
        text: String,
        selectionStart: Int,
        selectionEnd: Int,
    ): Set<ChatMarkdownFormat> {
        if (text.isEmpty()) return emptySet()
        val start = minOf(selectionStart, selectionEnd).coerceIn(0, text.length)
        val end = maxOf(selectionStart, selectionEnd).coerceIn(0, text.length)
        return buildSet {
            WRAP_SPECS.forEach { (format, delims) ->
                val allowMultiline = format == ChatMarkdownFormat.CODE_BLOCK
                if (findEnclosingWrapper(text, start, end, delims.first, delims.second, allowMultiline) != null) {
                    add(format)
                }
            }
            val lines = selectedLines(text, start, end)
            val effectiveLines = lines.filter { it.isNotBlank() }.ifEmpty { lines }
            if (effectiveLines.all { it.startsWith("> ") }) add(ChatMarkdownFormat.QUOTE)
            val allChecklist = effectiveLines.all { ChatMarkdownParser.matchChecklistPrefix(it, 0, it.length) != null }
            if (allChecklist) {
                add(ChatMarkdownFormat.CHECKLIST)
            } else if (effectiveLines.all { it.startsWith("- ") || it.startsWith("* ") }) {
                add(ChatMarkdownFormat.BULLET_LIST)
            }
            if (effectiveLines.all { ChatMarkdownParser.matchNumberedListPrefix(it, 0, it.length) > 0 }) {
                add(ChatMarkdownFormat.NUMBERED_LIST)
            }
        }
    }

    /**
     * Handles Enter inside bullet lists, numbered lists, checklists, and quotes by continuing the prefix
     * (or exiting the list/quote when pressing Enter on an empty prefix line).
     * Returns null for normal lines so default Enter behavior runs untouched.
     */
    fun handleEnterKey(
        text: String,
        selectionStart: Int,
        selectionEnd: Int,
    ): FormattedTextEdit? {
        val start = minOf(selectionStart, selectionEnd).coerceIn(0, text.length)
        val end = maxOf(selectionStart, selectionEnd).coerceIn(0, text.length)
        if (start != end) return null
        val lineStart = findLineStart(text, start)
        val lineBeforeCursor = text.substring(lineStart, start)
        val checklistMatch = ChatMarkdownParser.matchChecklistPrefix(lineBeforeCursor, 0, lineBeforeCursor.length)
        val numPrefixLen = ChatMarkdownParser.matchNumberedListPrefix(lineBeforeCursor, 0, lineBeforeCursor.length)
        val currentPrefix =
            when {
                checklistMatch != null -> lineBeforeCursor.substring(0, checklistMatch.prefixLen)
                lineBeforeCursor.startsWith("> ") -> "> "
                lineBeforeCursor.startsWith("- ") -> "- "
                lineBeforeCursor.startsWith("* ") -> "* "
                numPrefixLen > 0 -> lineBeforeCursor.substring(0, numPrefixLen)
                else -> return null
            }
        val contentAfterPrefix = lineBeforeCursor.substring(currentPrefix.length)
        if (contentAfterPrefix.isBlank()) {
            val lineEnd = text.indexOf('\n', start).let { if (it == -1) text.length else it }
            val trailing = text.substring(start, lineEnd)
            return if (trailing.isBlank()) {
                val updated = text.replaceRange(lineStart, start, "")
                FormattedTextEdit(updated, lineStart, lineStart)
            } else {
                null
            }
        }
        val nextPrefix =
            when {
                checklistMatch != null -> "- [ ] "
                numPrefixLen > 0 -> {
                    val currentNum = currentPrefix.trim().removeSuffix(".").toIntOrNull() ?: 1
                    "${currentNum + 1}. "
                }
                else -> currentPrefix
            }
        val insertion = "\n$nextPrefix"
        val updated = text.replaceRange(start, end, insertion)
        val nextCursor = start + insertion.length
        return FormattedTextEdit(updated, nextCursor, nextCursor)
    }

    private fun toggleWrap(
        text: String,
        start: Int,
        end: Int,
        prefix: String,
        suffix: String,
        expandWord: Boolean,
    ): FormattedTextEdit {
        val allowMultiline = prefix.startsWith("```")
        val enclosing = findEnclosingWrapper(text, start, end, prefix, suffix, allowMultiline)
        if (enclosing != null) {
            val (wrapStart, wrapEnd) = enclosing
            val innerStart = wrapStart + prefix.length
            val innerEnd = wrapEnd - suffix.length
            val inner = text.substring(innerStart, innerEnd)
            val updated = text.replaceRange(wrapStart, wrapEnd, inner)
            val newStart = (start - prefix.length).coerceIn(wrapStart, wrapStart + inner.length)
            val newEnd = (end - prefix.length).coerceIn(newStart, wrapStart + inner.length)
            return FormattedTextEdit(updated, newStart, newEnd)
        }

        val selected = text.substring(start, end)
        if (selected.length >= prefix.length + suffix.length &&
            selected.startsWith(prefix) &&
            selected.endsWith(suffix)
        ) {
            val inner = selected.substring(prefix.length, selected.length - suffix.length)
            val updated = text.replaceRange(start, end, inner)
            return FormattedTextEdit(updated, start, start + inner.length)
        }

        val (targetStart, targetEnd) =
            if (start == end && expandWord) expandToWordBounds(text, start) else start to end
        val targetText = text.substring(targetStart, targetEnd)
        val replacement = "$prefix$targetText$suffix"
        val updated = text.replaceRange(targetStart, targetEnd, replacement)
        return if (targetStart == targetEnd) {
            val cursor = targetStart + prefix.length
            FormattedTextEdit(updated, cursor, cursor)
        } else {
            val innerStart = targetStart + prefix.length
            FormattedTextEdit(updated, innerStart, innerStart + targetText.length)
        }
    }

    private fun findEnclosingWrapper(
        text: String,
        start: Int,
        end: Int,
        prefix: String,
        suffix: String,
        allowMultiline: Boolean,
    ): Pair<Int, Int>? {
        val immediateOuter =
            start >= prefix.length &&
                end + suffix.length <= text.length &&
                text.substring(start - prefix.length, start) == prefix &&
                text.substring(end, end + suffix.length) == suffix
        if (immediateOuter) {
            return (start - prefix.length) to (end + suffix.length)
        }
        val searchFrom = if (allowMultiline) 0 else findLineStart(text, start)
        val searchTo =
            if (allowMultiline) {
                text.length
            } else {
                text.indexOf('\n', end).let { if (it == -1) text.length else it }
            }
        val openIdx = text.lastIndexOf(prefix, (start - prefix.length).coerceAtLeast(0))
        if (openIdx < searchFrom || openIdx + prefix.length > start) return null
        val closeIdx = text.indexOf(suffix, end)
        if (closeIdx == -1 || closeIdx + suffix.length > searchTo) return null
        val inner = text.substring(openIdx + prefix.length, closeIdx)
        val containsUnmatchedSame =
            !allowMultiline && (prefix == suffix) && inner.contains(prefix)
        return if (containsUnmatchedSame) null else openIdx to (closeIdx + suffix.length)
    }

    private fun expandToWordBounds(
        text: String,
        cursor: Int,
    ): Pair<Int, Int> {
        if (text.isEmpty()) return cursor to cursor
        var left = cursor.coerceIn(0, text.length)
        var right = left
        val leftIsWord = left > 0 && isFormatWordChar(text[left - 1])
        val rightIsWord = right < text.length && isFormatWordChar(text[right])
        if (!leftIsWord && !rightIsWord) return cursor to cursor
        while (left > 0 && isFormatWordChar(text[left - 1])) left--
        while (right < text.length && isFormatWordChar(text[right])) right++
        return left to right
    }

    private fun isFormatWordChar(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_' || ch == '\''

    private fun toggleLinePrefix(
        text: String,
        start: Int,
        end: Int,
        prefix: String,
    ): FormattedTextEdit {
        val lineStart = findLineStart(text, start)
        val lineEnd = text.indexOf('\n', end).let { if (it == -1) text.length else it }
        val block = text.substring(lineStart, lineEnd)
        val lines = block.split('\n')
        val hasNonBlank = lines.any { it.isNotBlank() }
        val effectiveLines = if (hasNonBlank) lines.filter { it.isNotBlank() } else lines
        val allPrefixed = effectiveLines.all { it.startsWith(prefix) }
        val transformed =
            if (allPrefixed) {
                lines.joinToString("\n") { it.removePrefix(prefix) }
            } else {
                lines.joinToString("\n") { line ->
                    when {
                        hasNonBlank && line.isBlank() -> line
                        line.startsWith(prefix) -> line
                        else -> "$prefix$line"
                    }
                }
            }
        val updated = text.replaceRange(lineStart, lineEnd, transformed)
        val delta = transformed.length - block.length
        return if (start == end) {
            val cursor = (end + delta).coerceIn(lineStart, updated.length)
            FormattedTextEdit(updated, cursor, cursor)
        } else {
            FormattedTextEdit(updated, lineStart, lineStart + transformed.length)
        }
    }

    private fun toggleChecklistPrefix(
        text: String,
        start: Int,
        end: Int,
    ): FormattedTextEdit {
        val lineStart = findLineStart(text, start)
        val lineEnd = text.indexOf('\n', end).let { if (it == -1) text.length else it }
        val block = text.substring(lineStart, lineEnd)
        val lines = block.split('\n')
        val hasNonBlank = lines.any { it.isNotBlank() }
        val effectiveLines = if (hasNonBlank) lines.filter { it.isNotBlank() } else lines
        val allChecklist =
            effectiveLines.all { ChatMarkdownParser.matchChecklistPrefix(it, 0, it.length) != null }
        val transformed =
            if (allChecklist) {
                lines.joinToString("\n") { line ->
                    val match = ChatMarkdownParser.matchChecklistPrefix(line, 0, line.length)
                    if (match != null) line.substring(match.prefixLen) else line
                }
            } else {
                lines.joinToString("\n") { line ->
                    when {
                        hasNonBlank && line.isBlank() -> line
                        ChatMarkdownParser.matchChecklistPrefix(line, 0, line.length) != null -> line
                        line.startsWith("- ") || line.startsWith("* ") -> "- [ ] ${line.substring(2)}"
                        else -> "- [ ] $line"
                    }
                }
            }
        val updated = text.replaceRange(lineStart, lineEnd, transformed)
        val delta = transformed.length - block.length
        return if (start == end) {
            val cursor = (end + delta).coerceIn(lineStart, updated.length)
            FormattedTextEdit(updated, cursor, cursor)
        } else {
            FormattedTextEdit(updated, lineStart, lineStart + transformed.length)
        }
    }

    private fun toggleNumberedList(
        text: String,
        start: Int,
        end: Int,
    ): FormattedTextEdit {
        val lineStart = findLineStart(text, start)
        val lineEnd = text.indexOf('\n', end).let { if (it == -1) text.length else it }
        val block = text.substring(lineStart, lineEnd)
        val lines = block.split('\n')
        val hasNonBlank = lines.any { it.isNotBlank() }
        val effectiveLines = if (hasNonBlank) lines.filter { it.isNotBlank() } else lines
        val allNumbered =
            effectiveLines.all { ChatMarkdownParser.matchNumberedListPrefix(it, 0, it.length) > 0 }
        val transformed =
            if (allNumbered) {
                lines.joinToString("\n") { line ->
                    val len = ChatMarkdownParser.matchNumberedListPrefix(line, 0, line.length)
                    if (len > 0) line.substring(len) else line
                }
            } else {
                var number = 1
                lines.joinToString("\n") { line ->
                    if (hasNonBlank && line.isBlank()) {
                        line
                    } else {
                        val existingLen = ChatMarkdownParser.matchNumberedListPrefix(line, 0, line.length)
                        val clean = if (existingLen > 0) line.substring(existingLen) else line
                        "${number++}. $clean"
                    }
                }
            }
        val updated = text.replaceRange(lineStart, lineEnd, transformed)
        val delta = transformed.length - block.length
        return if (start == end) {
            val cursor = (end + delta).coerceIn(lineStart, updated.length)
            FormattedTextEdit(updated, cursor, cursor)
        } else {
            FormattedTextEdit(updated, lineStart, lineStart + transformed.length)
        }
    }

    private fun findLineStart(
        text: String,
        index: Int,
    ): Int {
        if (index <= 0) return 0
        val prevNewline = text.lastIndexOf('\n', (index - 1).coerceAtLeast(0))
        return if (prevNewline == -1) 0 else prevNewline + 1
    }

    private fun selectedLines(
        text: String,
        start: Int,
        end: Int,
    ): List<String> {
        val lineStart = findLineStart(text, start)
        val lineEnd = text.indexOf('\n', end).let { if (it == -1) text.length else it }
        return text.substring(lineStart, lineEnd).split('\n')
    }
}
