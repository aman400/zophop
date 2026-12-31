package dev.zophop.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.data.ChatChecklistBlock
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMarkdownParser
import dev.zophop.data.ChatMarkdownStyle
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.DecodedChatWire
import dev.zophop.domain.model.AppJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.text.BreakIterator

private const val MAX_LINKIFY_TEXT_LENGTH = 32_768
private const val MAX_LINKIFY_MATCHES_PER_TYPE = 100
private const val COLLAPSED_MESSAGE_MAX_CHARS = 600
private const val COLLAPSED_MESSAGE_PREVIEW_CHARS = 480
private const val COLLAPSED_MESSAGE_MAX_LINES = 6
private val URL_REGEX = Regex("""https?://[^\s<>()"]+""")
private const val CODEPOINT_COMBINING_KEYCAP = 0x20E3
private const val CODEPOINT_ZWJ = 0x200D
private const val CODEPOINT_SMP_EMOJI_MIN = 0x1F004
private const val CODEPOINT_SMP_EMOJI_MAX = 0x1FAFF
private const val CODEPOINT_BMP_MISC_MIN = 0x2600
private const val CODEPOINT_BMP_DINGBAT_MAX = 0x27BF
private const val CODEPOINT_BMP_ARROW_STARS_MIN = 0x2B05
private const val CODEPOINT_BMP_ARROW_STARS_MAX = 0x2B55
private const val CODEPOINT_WATCH_MIN = 0x231A
private const val CODEPOINT_WATCH_MAX = 0x231B
private const val CODEPOINT_MEDIA_MIN = 0x23E9
private const val CODEPOINT_MEDIA_MAX = 0x23FA
private const val CODEPOINT_ASCII_NON_EMOJI_LIMIT = 0x2000
private const val MAX_LARGE_EMOJI_COUNT = 6
private const val EMOJI_ONE_SIZE_SP = 42f
private const val EMOJI_ONE_LINE_SP = 48f
private const val EMOJI_TWO_SIZE_SP = 34f
private const val EMOJI_TWO_LINE_SP = 40f
private const val EMOJI_THREE_SIZE_SP = 28f
private const val EMOJI_THREE_LINE_SP = 34f
private const val EMOJI_FEW_SIZE_SP = 22f
private const val EMOJI_FEW_LINE_SP = 28f

internal data class DesktopEmojiOnlyStyle(
    val count: Int,
    val fontSizeSp: Float,
    val lineHeightSp: Float,
)

internal fun analyzeDesktopEmojiOnlyMessage(body: String): DesktopEmojiOnlyStyle? {
    val trimmed = body.trim()
    val emojiCount = if (trimmed.isEmpty()) 0 else countEmojiOnlyGraphemes(trimmed)
    return when (emojiCount) {
        1 -> DesktopEmojiOnlyStyle(emojiCount, EMOJI_ONE_SIZE_SP, EMOJI_ONE_LINE_SP)
        2 -> DesktopEmojiOnlyStyle(emojiCount, EMOJI_TWO_SIZE_SP, EMOJI_TWO_LINE_SP)
        3 -> DesktopEmojiOnlyStyle(emojiCount, EMOJI_THREE_SIZE_SP, EMOJI_THREE_LINE_SP)
        in 4..MAX_LARGE_EMOJI_COUNT -> DesktopEmojiOnlyStyle(emojiCount, EMOJI_FEW_SIZE_SP, EMOJI_FEW_LINE_SP)
        else -> null
    }
}

private fun countEmojiOnlyGraphemes(trimmed: String): Int {
    val iterator = BreakIterator.getCharacterInstance().apply { setText(trimmed) }
    var start = iterator.first()
    var end = iterator.next()
    var emojiCount = 0
    while (end != BreakIterator.DONE) {
        val grapheme = trimmed.substring(start, end)
        if (!isWhitespaceOnly(grapheme)) {
            if (!isEmojiGrapheme(grapheme) || emojiCount >= MAX_LARGE_EMOJI_COUNT) {
                return 0
            }
            emojiCount++
        }
        start = end
        end = iterator.next()
    }
    return emojiCount
}

private fun isWhitespaceOnly(text: String): Boolean {
    var index = 0
    while (index < text.length) {
        val cp = text.codePointAt(index)
        if (!Character.isWhitespace(cp)) return false
        index += Character.charCount(cp)
    }
    return true
}

private fun isEmojiGrapheme(grapheme: String): Boolean {
    val codePoints =
        buildList {
            var index = 0
            while (index < grapheme.length) {
                val cp = grapheme.codePointAt(index)
                add(cp)
                index += Character.charCount(cp)
            }
        }
    if (codePoints.isEmpty()) return false
    val hasKeycap = CODEPOINT_COMBINING_KEYCAP in codePoints
    val hasZwj = CODEPOINT_ZWJ in codePoints
    val first = codePoints.first()
    val isAsciiKeycapBase = first in '0'.code..'9'.code || first == '#'.code || first == '*'.code
    return when {
        hasKeycap -> isAsciiKeycapBase
        isAsciiKeycapBase || first < CODEPOINT_ASCII_NON_EMOJI_LIMIT -> false
        hasZwj -> codePoints.any(::isStandaloneEmojiCodePoint)
        else -> isStandaloneEmojiCodePoint(first)
    }
}

private fun isStandaloneEmojiCodePoint(cp: Int): Boolean =
    cp in CODEPOINT_SMP_EMOJI_MIN..CODEPOINT_SMP_EMOJI_MAX ||
        cp in CODEPOINT_BMP_MISC_MIN..CODEPOINT_BMP_DINGBAT_MAX ||
        cp in CODEPOINT_BMP_ARROW_STARS_MIN..CODEPOINT_BMP_ARROW_STARS_MAX ||
        cp in CODEPOINT_WATCH_MIN..CODEPOINT_WATCH_MAX ||
        cp in CODEPOINT_MEDIA_MIN..CODEPOINT_MEDIA_MAX

private val WORKFLOW_PRIMARY_MESSAGE_KEYS = listOf("message", "body", "text", "content", "msg")

internal fun formatDesktopWorkflowBody(rawBody: String): String {
    val trimmed = rawBody.trim()
    if (trimmed.isEmpty()) return rawBody

    val decoded = ChatRichContentCodec.decodeWireBody(trimmed)
    if (decoded is DecodedChatWire.Message && decoded.body != trimmed) {
        val payloadJson = ChatRichContentCodec.encodePayload(decoded.payload)
        val preview = ChatRichContentFormatter.formatPreview(decoded.messageType, decoded.body, payloadJson)
        return preview.ifBlank { decoded.body }
    }

    if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return rawBody
    val jsonObj = runCatching { AppJson.parseToJsonElement(trimmed) as? JsonObject }.getOrNull() ?: return rawBody
    if (jsonObj.isEmpty()) return rawBody

    val primaryKey =
        WORKFLOW_PRIMARY_MESSAGE_KEYS.firstOrNull { key ->
            val value = jsonObj[key]
            value is JsonPrimitive && value !is JsonNull && value.content.isNotBlank()
        }

    val lines = mutableListOf<String>()
    if (primaryKey != null) {
        val primaryText = (jsonObj[primaryKey] as JsonPrimitive).content.trim()
        lines.add(primaryText)
    }

    jsonObj.entries.forEach { (key, value) ->
        if (key == primaryKey) return@forEach
        val formattedVal = formatJsonValueCompact(value)
        if (formattedVal.isNotBlank()) {
            val label =
                key
                    .replace('_', ' ')
                    .replace(Regex("([a-z])([A-Z])"), "$1 $2")
                    .split(' ')
                    .filter { it.isNotBlank() }
                    .joinToString(" ") { word -> word.replaceFirstChar { it.titlecase() } }
            lines.add("$label: $formattedVal")
        }
    }

    return if (lines.isEmpty()) rawBody else lines.joinToString("\n")
}

private fun formatJsonValueCompact(element: JsonElement): String =
    when (element) {
        is JsonNull -> ""
        is JsonPrimitive -> element.content.trim()
        is JsonArray -> element.mapNotNull { formatJsonValueCompact(it).takeIf { s -> s.isNotBlank() } }.joinToString(", ")
        is JsonObject -> element.entries.joinToString(", ") { (k, v) -> "$k=${formatJsonValueCompact(v)}" }
    }

internal fun formatDesktopMessagePreview(message: ChatMessageEntity): String =
    when {
        message.isDeleted ->
            ChatRichContentFormatter.formatDeletedLabel(message.direction == ChatDirection.OUTGOING)
        isDesktopWorkflowMessage(message) ->
            formatDesktopWorkflowBody(message.body)
        else ->
            ChatRichContentFormatter
                .formatPreview(message.messageType, message.body, message.payloadJson)
                .ifBlank { message.body }
    }

@Composable
internal fun DesktopWorkflowInnerBubble(
    message: ChatMessageEntity,
    bubbleColor: Color,
    textColor: Color,
    metaColor: Color,
    accentColor: Color,
    linkColor: Color,
    isOutgoing: Boolean,
    isDark: Boolean,
    onCopyText: ((text: String, notice: String) -> Unit)? = null,
) {
    val innerBgColor =
        if (isOutgoing) {
            lerp(bubbleColor, MaterialTheme.colorScheme.surface, if (isDark) 0.26f else 0.56f)
        } else {
            lerp(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surface, if (isDark) 0.36f else 0.62f)
        }
    val workflowTitle = message.workflowName.ifBlank { "Workflow" }
    val rawShortId = message.executionId.ifBlank { message.workflowId }.trim().removePrefix("#")
    val workflowIdTag = if (rawShortId.isNotBlank()) "#$rawShortId" else ""
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = innerBgColor,
        border = BorderStroke(0.75.dp, accentColor.copy(alpha = if (isDark) 0.34f else 0.24f)),
        modifier = Modifier.fillMaxWidth().padding(top = 1.dp, bottom = 2.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            Box(modifier = Modifier.width(3.dp).fillMaxHeight().background(accentColor))
            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 9.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        workflowTitle,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = accentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (workflowIdTag.isNotBlank()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = accentColor.copy(alpha = if (isDark) 0.24f else 0.12f),
                        ) {
                            Text(
                                workflowIdTag,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = accentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = accentColor.copy(alpha = if (isDark) 0.22f else 0.16f),
                )
                val displayBody = remember(message.body) { formatDesktopWorkflowBody(message.body) }
                DesktopLinkifiedText(
                    text = displayBody,
                    textColor = textColor,
                    linkColor = linkColor,
                    onCopyText = onCopyText,
                )
            }
        }
    }
}

@Composable
private fun DesktopChecklistBubbleContent(
    messageKey: String,
    rawBody: String,
    textColor: Color,
    linkColor: Color,
    highlightQuery: String,
    onCopyText: ((text: String, notice: String) -> Unit)?,
    onChecklistToggle: ((Int) -> Unit)?,
) {
    val parsedBlocks = remember(rawBody) { ChatMarkdownParser.splitChecklistBlocks(rawBody) }
    var pendingToggles by remember(messageKey) { mutableStateOf<Map<Int, Boolean>>(emptyMap()) }
    LaunchedEffect(parsedBlocks) {
        if (pendingToggles.isNotEmpty()) {
            val confirmed =
                pendingToggles.filter { (lineIdx, desired) ->
                    parsedBlocks.any { it is ChatChecklistBlock.Item && it.lineIndex == lineIdx && it.checked == desired }
                }.keys
            if (confirmed.isNotEmpty()) {
                pendingToggles = pendingToggles - confirmed
            }
        }
    }
    val blocks =
        remember(parsedBlocks, pendingToggles) {
            if (pendingToggles.isEmpty()) {
                parsedBlocks
            } else {
                parsedBlocks.map { block ->
                    if (block is ChatChecklistBlock.Item) {
                        pendingToggles[block.lineIndex]?.let { override -> block.copy(checked = override) } ?: block
                    } else {
                        block
                    }
                }
            }
        }
    val items = remember(blocks) { blocks.filterIsInstance<ChatChecklistBlock.Item>() }
    val totalCount = items.size
    val checkedCount = items.count { it.checked }
    val allDone = totalCount > 0 && checkedCount == totalCount
    val animatedProgress by animateFloatAsState(
        targetValue = if (totalCount > 0) checkedCount.toFloat() / totalCount.toFloat() else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
    )
    val accentDoneColor by animateColorAsState(
        targetValue = if (allDone) Color(0xFF16A34A) else linkColor,
        animationSpec = tween(durationMillis = 180),
    )
    var isExpanded by remember { mutableStateOf(false) }
    val hiddenItemCount = (totalCount - ChatMarkdownParser.DEFAULT_COLLAPSED_CHECKLIST_ITEMS).coerceAtLeast(0)
    val visibleBlocks =
        remember(blocks, isExpanded, totalCount) {
            if (isExpanded || hiddenItemCount == 0) {
                blocks
            } else {
                ChatMarkdownParser.takeChecklistBlocks(blocks, ChatMarkdownParser.DEFAULT_COLLAPSED_CHECKLIST_ITEMS)
            }
        }

    Column(
        modifier = Modifier.widthIn(min = 220.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (totalCount >= 2) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = if (allDone) Icons.Default.CheckCircle else Icons.Default.Checklist,
                            contentDescription = null,
                            tint = accentDoneColor,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = if (allDone) "All done" else "Checklist",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (allDone) accentDoneColor else textColor.copy(alpha = 0.88f),
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = accentDoneColor.copy(alpha = if (allDone) 0.16f else 0.10f),
                    ) {
                        Text(
                            text = "$checkedCount/$totalCount",
                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = accentDoneColor,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.widthIn(min = 40.dp).padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(textColor.copy(alpha = 0.10f)),
                ) {
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .fillMaxHeight()
                                .graphicsLayer {
                                    scaleX = animatedProgress.coerceIn(0f, 1f)
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                }.background(accentDoneColor),
                    )
                }
            }
            HorizontalDivider(
                thickness = 0.5.dp,
                color = textColor.copy(alpha = 0.08f),
                modifier = Modifier.padding(top = 4.dp, bottom = 3.dp),
            )
        }
        visibleBlocks.forEachIndexed { idx, block ->
            val itemKey =
                when (block) {
                    is ChatChecklistBlock.TextBlock -> "txt_$idx"
                    is ChatChecklistBlock.Item -> "item_${block.lineIndex}"
                }
            key(itemKey) {
                when (block) {
                    is ChatChecklistBlock.TextBlock ->
                        DesktopLinkifiedText(
                            text = block.text,
                            textColor = textColor,
                            linkColor = linkColor,
                            highlightQuery = highlightQuery,
                            onCopyText = onCopyText,
                        )
                    is ChatChecklistBlock.Item -> {
                        val boxFill by animateColorAsState(
                            targetValue = if (block.checked) accentDoneColor else Color.Transparent,
                            animationSpec = tween(durationMillis = 140),
                        )
                        val boxBorder by animateColorAsState(
                            targetValue = if (block.checked) accentDoneColor else linkColor.copy(alpha = 0.65f),
                            animationSpec = tween(durationMillis = 140),
                        )
                        val checkScale by animateFloatAsState(
                            targetValue = if (block.checked) 1f else 0.5f,
                            animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = Spring.DampingRatioMediumBouncy),
                        )
                        val checkAlpha by animateFloatAsState(
                            targetValue = if (block.checked) 1f else 0f,
                            animationSpec = tween(durationMillis = 110),
                        )
                        val rowBg by animateColorAsState(
                            targetValue = if (block.checked) textColor.copy(alpha = 0.045f) else Color.Transparent,
                            animationSpec = tween(durationMillis = 140),
                        )
                        val itemTextColor by animateColorAsState(
                            targetValue = if (block.checked) textColor.copy(alpha = 0.52f) else textColor,
                            animationSpec = tween(durationMillis = 140),
                        )
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 30.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(rowBg)
                                    .then(
                                        if (onChecklistToggle != null) {
                                            Modifier.clickable {
                                                pendingToggles = pendingToggles + (block.lineIndex to !block.checked)
                                                onChecklistToggle(block.lineIndex)
                                            }
                                        } else {
                                            Modifier
                                        },
                                    ).padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(5.dp),
                                color = boxFill,
                                border = BorderStroke(1.5.dp, boxBorder),
                                modifier = Modifier.size(17.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = if (block.checked) "Checked" else null,
                                        tint = Color.White,
                                        modifier =
                                            Modifier
                                                .size(12.dp)
                                                .graphicsLayer {
                                                    alpha = checkAlpha
                                                    scaleX = checkScale
                                                    scaleY = checkScale
                                                },
                                    )
                                }
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                DesktopLinkifiedText(
                                    text = block.text,
                                    textColor = itemTextColor,
                                    linkColor = linkColor,
                                    highlightQuery = highlightQuery,
                                    onCopyText = onCopyText,
                                    strikethrough = block.checked,
                                    selectable = false,
                                )
                            }
                        }
                    }
                }
            }
        }
        if (hiddenItemCount > 0) {
            val label =
                when {
                    isExpanded -> "Show less"
                    hiddenItemCount == 1 -> "Show 1 more item"
                    else -> "Show $hiddenItemCount more items"
                }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { isExpanded = !isExpanded }
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = linkColor,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = linkColor,
                )
            }
        }
    }
}

@Composable
internal fun DesktopLinkifiedText(
    text: String,
    textColor: Color,
    linkColor: Color,
    highlightQuery: String = "",
    messageKey: String = "",
    onCopyText: ((text: String, notice: String) -> Unit)? = null,
    onChecklistToggle: ((Int) -> Unit)? = null,
    strikethrough: Boolean = false,
    selectable: Boolean = true,
) {
    val isChecklist = remember(text) { ChatMarkdownParser.containsChecklist(text) }
    if (isChecklist) {
        DesktopChecklistBubbleContent(
            messageKey = messageKey.ifBlank { text.hashCode().toString() },
            rawBody = text,
            textColor = textColor,
            linkColor = linkColor,
            highlightQuery = highlightQuery,
            onCopyText = onCopyText,
            onChecklistToggle = onChecklistToggle,
        )
        return
    }
    val emojiStyle = remember(text) { analyzeDesktopEmojiOnlyMessage(text) }
    val baseStyle = MaterialTheme.typography.bodyMedium
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f)
    val effectiveStyle =
        remember(emojiStyle, baseStyle) {
            if (emojiStyle != null) {
                baseStyle.copy(
                    fontSize = emojiStyle.fontSizeSp.sp,
                    lineHeight = emojiStyle.lineHeightSp.sp,
                )
            } else {
                baseStyle
            }
        }
    val strikethroughStyle =
        remember(effectiveStyle) {
            effectiveStyle.copy(textDecoration = TextDecoration.LineThrough)
        }
    val hasCopyCallback = onCopyText != null
    val hasChecklistCallback = onChecklistToggle != null
    val latestOnCopyText by rememberUpdatedState(onCopyText)
    val latestOnChecklistToggle by rememberUpdatedState(onChecklistToggle)
    val isCollapsible =
        remember(text, highlightQuery) {
            highlightQuery.isBlank() && isCollapsibleDesktopMessage(text)
        }
    var isExpanded by remember(messageKey, text) { mutableStateOf(false) }
    val displayText =
        remember(text, isCollapsible, isExpanded) {
            if (!isCollapsible || isExpanded) {
                text
            } else {
                buildCollapsedDesktopPreview(text)
            }
        }
    val annotated =
        remember(displayText, linkColor, codeBg, emojiStyle, highlightQuery, hasCopyCallback, hasChecklistCallback) {
            if (emojiStyle != null || displayText.length > MAX_LINKIFY_TEXT_LENGTH) {
                buildAnnotatedString { append(if (emojiStyle != null) displayText.trim() else displayText) }
            } else {
                val parsedMd = ChatMarkdownParser.parse(displayText)
                val mdText = parsedMd.displayText
                val codeRanges = mutableListOf<IntRange>()
                buildAnnotatedString {
                    append(mdText)
                    val occupiedRanges = mutableListOf<IntRange>()

                    // 1. Markdown styles (bold, italic, strike, code, quote, list marker)
                    for (mdSpan in parsedMd.spans) {
                        val s = mdSpan.start.coerceIn(0, mdText.length)
                        val e = mdSpan.end.coerceIn(0, mdText.length)
                        if (e <= s) continue
                        val style =
                            when (mdSpan.style) {
                                ChatMarkdownStyle.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
                                ChatMarkdownStyle.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
                                ChatMarkdownStyle.STRIKETHROUGH -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                                ChatMarkdownStyle.INLINE_CODE -> {
                                    codeRanges.add(s until e)
                                    occupiedRanges.add(s until e)
                                    SpanStyle(
                                        fontFamily = FontFamily.Monospace,
                                        background = codeBg,
                                        fontSize = 12.5.sp,
                                    )
                                }
                                ChatMarkdownStyle.CODE_BLOCK -> {
                                    codeRanges.add(s until e)
                                    occupiedRanges.add(s until e)
                                    SpanStyle(
                                        fontFamily = FontFamily.Monospace,
                                        background = codeBg,
                                        fontSize = 12.sp,
                                    )
                                }
                                ChatMarkdownStyle.QUOTE -> SpanStyle(fontStyle = FontStyle.Italic)
                                ChatMarkdownStyle.LIST_MARKER ->
                                    SpanStyle(
                                        color = linkColor,
                                        fontWeight = FontWeight.Bold,
                                    )
                                ChatMarkdownStyle.CHECKLIST_UNCHECKED ->
                                    SpanStyle(
                                        color = linkColor,
                                        fontWeight = FontWeight.Bold,
                                    )
                                ChatMarkdownStyle.CHECKLIST_CHECKED ->
                                    SpanStyle(
                                        color = linkColor.copy(alpha = 0.85f),
                                        fontWeight = FontWeight.Bold,
                                    )
                                ChatMarkdownStyle.CHECKLIST_TEXT_CHECKED ->
                                    SpanStyle(
                                        textDecoration = TextDecoration.LineThrough,
                                        color = textColor.copy(alpha = 0.58f),
                                    )
                            }
                        addStyle(style, start = s, end = e)
                        val isChecklistMarker =
                            mdSpan.style == ChatMarkdownStyle.CHECKLIST_UNCHECKED ||
                                mdSpan.style == ChatMarkdownStyle.CHECKLIST_CHECKED
                        if (isChecklistMarker && mdSpan.checklistLineIndex >= 0 && hasChecklistCallback) {
                            val targetLine = mdSpan.checklistLineIndex
                            addLink(
                                clickable =
                                    LinkAnnotation.Clickable(
                                        tag = "checklist_toggle:$targetLine",
                                        linkInteractionListener = { latestOnChecklistToggle?.invoke(targetLine) },
                                    ),
                                start = s,
                                end = e,
                            )
                        }
                    }

                    fun mapRange(rawStart: Int, rawEnd: Int): IntRange {
                        val s = parsedMd.origToDisplay[rawStart.coerceIn(0, displayText.length)]
                        val e = parsedMd.origToDisplay[rawEnd.coerceIn(0, displayText.length)]
                        return s until e
                    }

                    // 2. HTTP/HTTPS URLs (trailing punctuation cleaned cleanly)
                    DesktopContextualActionEngine.extractUrls(displayText).forEach { span ->
                        val r = mapRange(span.start, span.end)
                        if (r.first <= r.last && occupiedRanges.none { r.first <= it.last && r.last >= it.first }) {
                            addLink(
                                LinkAnnotation.Url(
                                    url = span.url,
                                    styles =
                                        TextLinkStyles(
                                            style =
                                                SpanStyle(
                                                    color = linkColor,
                                                    textDecoration = TextDecoration.Underline,
                                                ),
                                        ),
                                ),
                                start = r.first,
                                end = r.last + 1,
                            )
                            occupiedRanges.add(r)
                        }
                    }

                    // 3. Email addresses (mailto: with clipboard fallback)
                    if (displayText.contains('@')) {
                        DesktopContextualActionEngine.EMAIL_REGEX.findAll(displayText).take(MAX_LINKIFY_MATCHES_PER_TYPE).forEach { match ->
                            val r = mapRange(match.range.first, match.range.last + 1)
                            if (r.first <= r.last && occupiedRanges.none { r.first <= it.last && r.last >= it.first }) {
                                val email = match.value
                                addLink(
                                    LinkAnnotation.Clickable(
                                        tag = "email",
                                        styles =
                                            TextLinkStyles(
                                                style =
                                                    SpanStyle(
                                                        color = linkColor,
                                                        textDecoration = TextDecoration.Underline,
                                                    ),
                                            ),
                                        linkInteractionListener = {
                                            if (!openDesktopMailTo(email)) {
                                                latestOnCopyText?.invoke(email, "Email copied: $email")
                                            }
                                        },
                                    ),
                                    start = r.first,
                                    end = r.last + 1,
                                )
                                occupiedRanges.add(r)
                            }
                        }
                    }

                    // 4. Phone numbers (click copies to clipboard)
                    if (DesktopContextualActionEngine.hasPhoneCandidateDigits(displayText)) {
                        DesktopContextualActionEngine.PHONE_REGEX.findAll(displayText).take(MAX_LINKIFY_MATCHES_PER_TYPE).forEach { match ->
                            val r = mapRange(match.range.first, match.range.last + 1)
                            val phone = match.value.trim()
                            if (r.first <= r.last &&
                                DesktopContextualActionEngine.isValidPhoneCandidate(phone) &&
                                occupiedRanges.none { r.first <= it.last && r.last >= it.first }
                            ) {
                                addLink(
                                    LinkAnnotation.Clickable(
                                        tag = "phone",
                                        styles =
                                            TextLinkStyles(
                                                style =
                                                    SpanStyle(
                                                        color = linkColor,
                                                        textDecoration = TextDecoration.Underline,
                                                    ),
                                            ),
                                        linkInteractionListener = {
                                            latestOnCopyText?.invoke(phone, "Phone copied: $phone")
                                        },
                                    ),
                                    start = r.first,
                                    end = r.last + 1,
                                )
                                occupiedRanges.add(r)
                            }
                        }
                    }

                    // 5. In-chat search match highlighting
                    val trimmedQuery = highlightQuery.trim()
                    if (trimmedQuery.isNotEmpty()) {
                        val lowerText = mdText.lowercase()
                        val lowerQuery = trimmedQuery.lowercase()
                        var startIdx = 0
                        while (startIdx < lowerText.length) {
                            val matchIdx = lowerText.indexOf(lowerQuery, startIdx)
                            if (matchIdx < 0) break
                            addStyle(
                                SpanStyle(
                                    background = Color(0xFFFBBF24).copy(alpha = 0.45f),
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                start = matchIdx,
                                end = matchIdx + lowerQuery.length,
                            )
                            startIdx = matchIdx + lowerQuery.length
                        }
                    }
                }
            }
        }
    val renderedStyle = if (strikethrough) strikethroughStyle else effectiveStyle
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (selectable) {
            SelectionContainer {
                Text(
                    text = annotated,
                    style = renderedStyle,
                    color = textColor,
                )
            }
        } else {
            Text(
                text = annotated,
                style = renderedStyle,
                color = textColor,
            )
        }
        if (isCollapsible) {
            Text(
                text = if (isExpanded) "Show less" else "Read more",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = linkColor,
                modifier =
                    Modifier
                        .clickable { isExpanded = !isExpanded }
                        .padding(top = 2.dp),
            )
        }
    }
}

private fun isCollapsibleDesktopMessage(text: String): Boolean {
    if (text.length > COLLAPSED_MESSAGE_MAX_CHARS) return true
    var lineBreaks = 0
    for (i in text.indices) {
        if (text[i] == '\n') {
            lineBreaks++
            if (lineBreaks >= COLLAPSED_MESSAGE_MAX_LINES) return true
        }
    }
    return false
}

private fun buildCollapsedDesktopPreview(text: String): String {
    var lineBreaks = 0
    var cutIdx = minOf(text.length, COLLAPSED_MESSAGE_PREVIEW_CHARS)
    for (i in 0 until cutIdx) {
        if (text[i] == '\n') {
            lineBreaks++
            if (lineBreaks >= COLLAPSED_MESSAGE_MAX_LINES) {
                cutIdx = i
                break
            }
        }
    }
    return text.substring(0, cutIdx).trimEnd() + "…"
}
