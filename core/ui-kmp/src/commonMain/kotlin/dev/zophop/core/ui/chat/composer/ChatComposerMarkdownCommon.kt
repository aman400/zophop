package dev.zophop.core.ui.chat.composer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.FormatStrikethrough
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.zophop.data.ChatMarkdownFormat
import dev.zophop.data.ChatMarkdownParser
import dev.zophop.data.ChatMarkdownStyle

fun markdownFormatIcon(format: ChatMarkdownFormat): ImageVector =
    when (format) {
        ChatMarkdownFormat.BOLD -> Icons.Default.FormatBold
        ChatMarkdownFormat.ITALIC -> Icons.Default.FormatItalic
        ChatMarkdownFormat.STRIKETHROUGH -> Icons.Default.FormatStrikethrough
        ChatMarkdownFormat.INLINE_CODE -> Icons.Default.Code
        ChatMarkdownFormat.CODE_BLOCK -> Icons.Default.DataObject
        ChatMarkdownFormat.QUOTE -> Icons.Default.FormatQuote
        ChatMarkdownFormat.BULLET_LIST -> Icons.AutoMirrored.Filled.FormatListBulleted
        ChatMarkdownFormat.NUMBERED_LIST -> Icons.Default.FormatListNumbered
        ChatMarkdownFormat.CHECKLIST -> Icons.Default.CheckBox
    }

/**
 * Shared Ctrl/Cmd markdown keyboard shortcut resolver for Android hardware keyboards and Desktop.
 */
fun resolveMarkdownShortcutFormat(event: KeyEvent): ChatMarkdownFormat? {
    if (event.type != KeyEventType.KeyDown) return null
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

/**
 * Shared KMP Markdown formatting toolbar rendered inside the unified composer card.
 */
@Composable
fun ChatComposerMarkdownBar(
    activeFormats: Set<ChatMarkdownFormat>,
    style: ChatComposerStyle,
    onFormat: (ChatMarkdownFormat) -> Unit,
    modifier: Modifier = Modifier,
    barHeight: Dp = 36.dp,
    buttonSize: Dp = 28.dp,
    iconSize: Dp = 17.dp,
    canPreview: Boolean = false,
    isPreviewOpen: Boolean = false,
    onTogglePreview: (() -> Unit)? = null,
    tooltipWrapper: (@Composable (String, @Composable () -> Unit) -> Unit)? = null,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .height(barHeight)
                .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MarkdownFormatButton(ChatMarkdownFormat.BOLD, ChatMarkdownFormat.BOLD in activeFormats, style, buttonSize, iconSize, onFormat, tooltipWrapper)
            MarkdownFormatButton(ChatMarkdownFormat.ITALIC, ChatMarkdownFormat.ITALIC in activeFormats, style, buttonSize, iconSize, onFormat, tooltipWrapper)
            MarkdownFormatButton(
                ChatMarkdownFormat.STRIKETHROUGH,
                ChatMarkdownFormat.STRIKETHROUGH in activeFormats,
                style,
                buttonSize,
                iconSize,
                onFormat,
                tooltipWrapper,
            )
            ComposerToolbarDivider(style.dividerColor)
            MarkdownFormatButton(
                ChatMarkdownFormat.INLINE_CODE,
                ChatMarkdownFormat.INLINE_CODE in activeFormats,
                style,
                buttonSize,
                iconSize,
                onFormat,
                tooltipWrapper,
            )
            MarkdownFormatButton(
                ChatMarkdownFormat.CODE_BLOCK,
                ChatMarkdownFormat.CODE_BLOCK in activeFormats,
                style,
                buttonSize,
                iconSize,
                onFormat,
                tooltipWrapper,
            )
            ComposerToolbarDivider(style.dividerColor)
            MarkdownFormatButton(ChatMarkdownFormat.QUOTE, ChatMarkdownFormat.QUOTE in activeFormats, style, buttonSize, iconSize, onFormat, tooltipWrapper)
            MarkdownFormatButton(
                ChatMarkdownFormat.BULLET_LIST,
                ChatMarkdownFormat.BULLET_LIST in activeFormats,
                style,
                buttonSize,
                iconSize,
                onFormat,
                tooltipWrapper,
            )
            MarkdownFormatButton(
                ChatMarkdownFormat.NUMBERED_LIST,
                ChatMarkdownFormat.NUMBERED_LIST in activeFormats,
                style,
                buttonSize,
                iconSize,
                onFormat,
                tooltipWrapper,
            )
            MarkdownFormatButton(
                ChatMarkdownFormat.CHECKLIST,
                ChatMarkdownFormat.CHECKLIST in activeFormats,
                style,
                buttonSize,
                iconSize,
                onFormat,
                tooltipWrapper,
            )
        }
        if (canPreview && onTogglePreview != null) {
            ComposerToolbarDivider(style.dividerColor)
            val label = if (isPreviewOpen) "Hide preview" else "Preview formatted message"
            val buttonContent: @Composable () -> Unit = {
                Surface(
                    onClick = onTogglePreview,
                    shape = RoundedCornerShape(6.dp),
                    color = if (isPreviewOpen) style.accentColor.copy(alpha = 0.16f) else Color.Transparent,
                    modifier =
                        Modifier
                            .size(buttonSize)
                            .semantics { contentDescription = label },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPreviewOpen) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = null,
                            tint = if (isPreviewOpen) style.accentColor else style.metaColor,
                            modifier = Modifier.size(iconSize),
                        )
                    }
                }
            }
            if (tooltipWrapper != null) {
                tooltipWrapper(label, buttonContent)
            } else {
                buttonContent()
            }
        }
    }
}

@Composable
private fun ComposerToolbarDivider(color: Color) {
    Box(
        modifier =
            Modifier
                .padding(horizontal = 4.dp)
                .width(1.dp)
                .height(15.dp)
                .background(color),
    )
}

@Composable
private fun MarkdownFormatButton(
    format: ChatMarkdownFormat,
    isActive: Boolean,
    style: ChatComposerStyle,
    buttonSize: Dp,
    iconSize: Dp,
    onFormat: (ChatMarkdownFormat) -> Unit,
    tooltipWrapper: (@Composable (String, @Composable () -> Unit) -> Unit)?,
) {
    val label =
        if (format.shortcutHint.isNotBlank()) "${format.tooltip} (${format.shortcutHint})" else format.tooltip
    val content: @Composable () -> Unit = {
        Surface(
            onClick = { onFormat(format) },
            shape = RoundedCornerShape(7.dp),
            color = if (isActive) style.accentColor.copy(alpha = 0.16f) else Color.Transparent,
            modifier =
                Modifier
                    .size(buttonSize)
                    .semantics { contentDescription = label },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = markdownFormatIcon(format),
                    contentDescription = null,
                    tint = if (isActive) style.accentColor else style.textColor.copy(alpha = 0.85f),
                    modifier = Modifier.size(iconSize),
                )
            }
        }
    }
    if (tooltipWrapper != null) {
        tooltipWrapper(label, content)
    } else {
        content()
    }
}

/**
 * Shared helper converting raw markdown text into a styled [AnnotatedString] preview.
 */
@Composable
fun rememberChatMarkdownPreviewAnnotated(
    rawText: String,
    accentColor: Color,
    textColor: Color,
): AnnotatedString =
    remember(rawText, accentColor, textColor) {
        val parsed = ChatMarkdownParser.parse(rawText)
        val mdText = parsed.displayText
        val codeBg = accentColor.copy(alpha = 0.14f)
        buildAnnotatedString {
            append(mdText)
            for (span in parsed.spans) {
                val s = span.start.coerceIn(0, mdText.length)
                val e = span.end.coerceIn(s, mdText.length)
                if (e <= s) continue
                val spanStyle =
                    when (span.style) {
                        ChatMarkdownStyle.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
                        ChatMarkdownStyle.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
                        ChatMarkdownStyle.STRIKETHROUGH -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                        ChatMarkdownStyle.INLINE_CODE,
                        ChatMarkdownStyle.CODE_BLOCK,
                        -> SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)
                        ChatMarkdownStyle.QUOTE -> SpanStyle(fontStyle = FontStyle.Italic)
                        ChatMarkdownStyle.LIST_MARKER -> SpanStyle(color = accentColor, fontWeight = FontWeight.Bold)
                        ChatMarkdownStyle.CHECKLIST_UNCHECKED -> SpanStyle(color = accentColor, fontWeight = FontWeight.Bold)
                        ChatMarkdownStyle.CHECKLIST_CHECKED ->
                            SpanStyle(color = accentColor.copy(alpha = 0.85f), fontWeight = FontWeight.Bold)
                        ChatMarkdownStyle.CHECKLIST_TEXT_CHECKED ->
                            SpanStyle(
                                textDecoration = TextDecoration.LineThrough,
                                color = textColor.copy(alpha = 0.56f),
                            )
                    }
                addStyle(spanStyle, start = s, end = e)
            }
        }
    }

/**
 * Collapsible live markdown preview strip docked directly above the editor inside the unified card.
 */
@Composable
fun ChatComposerMarkdownPreviewStrip(
    rawText: String,
    style: ChatComposerStyle,
    isExpanded: Boolean,
    onToggleCollapse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val previewAnnotated =
        rememberChatMarkdownPreviewAnnotated(
            rawText = rawText,
            accentColor = style.accentColor,
            textColor = style.textColor,
        )
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(style.previewBg),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleCollapse)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Visibility,
                contentDescription = null,
                tint = style.accentColor,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = "Live preview",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = style.accentColor,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (isExpanded) "Collapse preview" else "Expand preview",
                tint = style.metaColor,
                modifier = Modifier.size(16.dp),
            )
        }
        if (isExpanded) {
            Text(
                text = previewAnnotated,
                style = MaterialTheme.typography.bodySmall,
                color = style.textColor,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 88.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(start = 14.dp, end = 14.dp, bottom = 7.dp),
            )
        }
    }
}

/**
 * In-field rendered markdown preview used when [ComposerPreviewMode.INLINE_TOGGLE] is selected.
 */
@Composable
fun ChatComposerMarkdownInlinePreview(
    rawText: String,
    style: ChatComposerStyle,
    onTapToEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val previewAnnotated =
        rememberChatMarkdownPreviewAnnotated(
            rawText = rawText,
            accentColor = style.accentColor,
            textColor = style.textColor,
        )
    Text(
        text = previewAnnotated,
        style = MaterialTheme.typography.bodyMedium,
        color = style.textColor,
        maxLines = 4,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.fillMaxWidth().clickable(onClick = onTapToEdit),
    )
}
