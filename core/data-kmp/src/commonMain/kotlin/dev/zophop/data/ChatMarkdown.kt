package dev.zophop.data

enum class ChatMarkdownStyle {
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
) {
    BOLD("B", "Bold (**text**)"),
    ITALIC("I", "Italic (_text_)"),
    STRIKETHROUGH("S", "Strikethrough (~~text~~)"),
    INLINE_CODE("</>", "Inline code (`code`)"),
    CODE_BLOCK("{ }", "Code block (```code```)"),
    QUOTE("❝", "Quote (> text)"),
    BULLET_LIST("•", "Bullet list (- item)"),
}

data class ChatMarkdownSpan(
    val start: Int,
    val end: Int,
    val style: ChatMarkdownStyle,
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

    fun mightContainMarkdown(raw: String): Boolean {
        if (raw.isEmpty()) return false
        for (i in raw.indices) {
            when (raw[i]) {
                '*', '_', '~', '`' -> return true
                '>', '-' -> if (i == 0 || raw[i - 1] == '\n') return true
            }
        }
        return false
    }

    fun parse(raw: String): ParsedChatMarkdown {
        if (raw.isEmpty() || !mightContainMarkdown(raw)) {
            val identity = IntArray(raw.length + 1) { it }
            return ParsedChatMarkdown(raw, emptyList(), identity, hasMarkdown = false)
        }

        val out = StringBuilder(raw.length)
        val spans = mutableListOf<ChatMarkdownSpan>()
        val origToDisplay = IntArray(raw.length + 1)
        var changed = false

        var i = 0
        var atLineStart = true
        while (i < raw.length) {
            // Fenced code block ```...```
            if (raw.startsWith("```", i)) {
                val close = raw.indexOf("```", i + 3)
                if (close != -1) {
                    changed = true
                    val blockStart = out.length
                    var contentStart = i + 3
                    if (contentStart < close && raw[contentStart] == '\n') contentStart++
                    var contentEnd = close
                    if (contentEnd > contentStart && raw[contentEnd - 1] == '\n') contentEnd--

                    for (k in i until contentStart) origToDisplay[k] = out.length
                    for (k in contentStart until contentEnd) {
                        origToDisplay[k] = out.length
                        out.append(raw[k])
                    }
                    val blockEnd = out.length
                    for (k in contentEnd until (close + 3)) origToDisplay[k] = out.length
                    if (blockEnd > blockStart) {
                        spans.add(ChatMarkdownSpan(blockStart, blockEnd, ChatMarkdownStyle.CODE_BLOCK))
                    }
                    i = close + 3
                    atLineStart = i > 0 && raw[i - 1] == '\n'
                    continue
                }
            }

            if (atLineStart) {
                val lineEnd = raw.indexOf('\n', i).let { if (it == -1) raw.length else it }
                if (raw.startsWith("> ", i) && lineEnd > i + 2) {
                    changed = true
                    origToDisplay[i] = out.length
                    origToDisplay[i + 1] = out.length
                    val quoteStart = out.length
                    out.append("▎ ")
                    val markerEnd = out.length
                    spans.add(ChatMarkdownSpan(quoteStart, markerEnd, ChatMarkdownStyle.LIST_MARKER))
                    val textStart = out.length
                    parseInlineRange(raw, i + 2, lineEnd, out, spans, origToDisplay, 0)
                    val textEnd = out.length
                    if (textEnd > textStart) {
                        spans.add(ChatMarkdownSpan(textStart, textEnd, ChatMarkdownStyle.QUOTE))
                    }
                    i = lineEnd
                    if (i < raw.length && raw[i] == '\n') {
                        origToDisplay[i] = out.length
                        out.append('\n')
                        i++
                    }
                    atLineStart = true
                    continue
                }
                if ((raw.startsWith("- ", i) || raw.startsWith("* ", i)) && lineEnd > i + 2) {
                    changed = true
                    origToDisplay[i] = out.length
                    origToDisplay[i + 1] = out.length
                    val markerStart = out.length
                    out.append("• ")
                    spans.add(ChatMarkdownSpan(markerStart, out.length, ChatMarkdownStyle.LIST_MARKER))
                    parseInlineRange(raw, i + 2, lineEnd, out, spans, origToDisplay, 0)
                    i = lineEnd
                    if (i < raw.length && raw[i] == '\n') {
                        origToDisplay[i] = out.length
                        out.append('\n')
                        i++
                    }
                    atLineStart = true
                    continue
                }
                atLineStart = false
            }

            val nextFence = raw.indexOf("```", i).let { if (it == -1) raw.length else it }
            val nextNl = raw.indexOf('\n', i).let { if (it == -1) raw.length else it }
            val segEnd = minOf(nextFence, nextNl)
            if (parseInlineRange(raw, i, segEnd, out, spans, origToDisplay, 0)) {
                changed = true
            }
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
     * Strips markdown syntax for single-line previews (chat list, reply quote, notifications).
     */
    fun stripToPlainPreview(raw: String): String {
        if (raw.isEmpty() || !mightContainMarkdown(raw)) return raw
        return parse(raw).displayText
            .replace("▎ ", "")
            .replace('\n', ' ')
            .trim()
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
            // Inline code `...`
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
                // Double delimiters: **bold**, ~~strike~~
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
                        if (spanEnd > spanStart) {
                            spans.add(ChatMarkdownSpan(spanStart, spanEnd, style))
                        }
                        i = close + 2
                        continue
                    }
                }

                // Single delimiters: *bold*, ~strike~, _italic_
                val singleStyle =
                    when (ch) {
                        '*' -> ChatMarkdownStyle.BOLD
                        '~' -> ChatMarkdownStyle.STRIKETHROUGH
                        '_' -> ChatMarkdownStyle.ITALIC
                        else -> null
                    }
                if (singleStyle != null) {
                    val requireWordBoundary = ch == '_'
                    val prevOk = !requireWordBoundary || i == 0 || !isWordChar(raw[i - 1])
                    if (prevOk) {
                        val delim = ch.toString()
                        val close = findClosingDelim(raw, i + 1, end, delim, requireBoundary = requireWordBoundary)
                        if (close != -1 && isValidOpenRun(raw, i + 1, close)) {
                            changed = true
                            origToDisplay[i] = out.length
                            val spanStart = out.length
                            parseInlineRange(raw, i + 1, close, out, spans, origToDisplay, depth + 1)
                            val spanEnd = out.length
                            origToDisplay[close] = out.length
                            if (spanEnd > spanStart) {
                                spans.add(ChatMarkdownSpan(spanStart, spanEnd, singleStyle))
                            }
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
        var idx = from
        while (idx + delim.length <= limit) {
            val found = raw.indexOf(delim, idx)
            if (found == -1 || found + delim.length > limit) return -1
            if (found > from) {
                val beforeClose = raw[found - 1]
                val afterIdx = found + delim.length
                val boundaryOk = !requireBoundary || afterIdx >= raw.length || !isWordChar(raw[afterIdx])
                val contentOk = !beforeClose.isWhitespace()
                if (contentOk && boundaryOk) return found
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
    fun applyFormat(
        text: String,
        selectionStart: Int,
        selectionEnd: Int,
        format: ChatMarkdownFormat,
    ): FormattedTextEdit {
        val start = minOf(selectionStart, selectionEnd).coerceIn(0, text.length)
        val end = maxOf(selectionStart, selectionEnd).coerceIn(0, text.length)
        return when (format) {
            ChatMarkdownFormat.BOLD -> toggleWrap(text, start, end, "**", "**")
            ChatMarkdownFormat.ITALIC -> toggleWrap(text, start, end, "_", "_")
            ChatMarkdownFormat.STRIKETHROUGH -> toggleWrap(text, start, end, "~~", "~~")
            ChatMarkdownFormat.INLINE_CODE -> toggleWrap(text, start, end, "`", "`")
            ChatMarkdownFormat.CODE_BLOCK -> toggleWrap(text, start, end, "```\n", "\n```")
            ChatMarkdownFormat.QUOTE -> toggleLinePrefix(text, start, end, "> ")
            ChatMarkdownFormat.BULLET_LIST -> toggleLinePrefix(text, start, end, "- ")
        }
    }

    private fun toggleWrap(
        text: String,
        start: Int,
        end: Int,
        prefix: String,
        suffix: String,
    ): FormattedTextEdit {
        // Case 1: selection already wrapped outside
        val hasOuterWrap =
            start >= prefix.length &&
                end + suffix.length <= text.length &&
                text.substring(start - prefix.length, start) == prefix &&
                text.substring(end, end + suffix.length) == suffix
        if (hasOuterWrap) {
            val updated =
                buildString {
                    append(text, 0, start - prefix.length)
                    append(text, start, end)
                    append(text, end + suffix.length, text.length)
                }
            val newStart = start - prefix.length
            return FormattedTextEdit(updated, newStart, newStart + (end - start))
        }

        // Case 2: selection itself starts & ends with delimiters
        val selected = text.substring(start, end)
        if (selected.length >= prefix.length + suffix.length &&
            selected.startsWith(prefix) &&
            selected.endsWith(suffix)
        ) {
            val inner = selected.substring(prefix.length, selected.length - suffix.length)
            val updated = text.replaceRange(start, end, inner)
            return FormattedTextEdit(updated, start, start + inner.length)
        }

        // Case 3: wrap selection or insert empty pair with cursor inside
        val replacement = "$prefix$selected$suffix"
        val updated = text.replaceRange(start, end, replacement)
        return if (start == end) {
            val cursor = start + prefix.length
            FormattedTextEdit(updated, cursor, cursor)
        } else {
            val innerStart = start + prefix.length
            FormattedTextEdit(updated, innerStart, innerStart + selected.length)
        }
    }

    private fun toggleLinePrefix(
        text: String,
        start: Int,
        end: Int,
        prefix: String,
    ): FormattedTextEdit {
        val lineStart = text.lastIndexOf('\n', (start - 1).coerceAtLeast(0)).let { if (start == 0 || it == -1) 0 else it + 1 }
        val lineEnd = text.indexOf('\n', end).let { if (it == -1) text.length else it }
        val block = text.substring(lineStart, lineEnd)
        val lines = block.split('\n')
        val allPrefixed = lines.all { it.startsWith(prefix) }
        val transformed =
            if (allPrefixed) {
                lines.joinToString("\n") { it.removePrefix(prefix) }
            } else {
                lines.joinToString("\n") { line ->
                    if (line.startsWith(prefix)) line else "$prefix$line"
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
}
