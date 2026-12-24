package dev.zophop.ui.chats

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.icu.lang.UCharacter
import android.icu.lang.UProperty
import android.icu.text.BreakIterator
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.text.SpannableString
import android.text.style.URLSpan
import android.text.util.Linkify
import android.widget.Toast
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import dev.zophop.data.ChatMarkdownParser
import dev.zophop.data.ChatMarkdownStyle
import dev.zophop.data.PeerProfileImageStore
import dev.zophop.domain.engine.executors.ChatContextualAction
import dev.zophop.domain.engine.executors.ChatContextualActionType
import dev.zophop.plugin.p2p.P2pIdentity

private const val MIN_PHONE_DIGITS = 7
private const val MAX_PHONE_DIGITS = 15
private const val MIN_PLAIN_MOBILE_DIGITS = 10
private const val DEFAULT_CALENDAR_EVENT_DURATION_MS = 3_600_000L
private const val ENTITY_CACHE_CAPACITY = 256
private const val MAX_CACHED_ENTITY_TEXT_LENGTH = 16_384

private val ISO_DATE_REGEX = Regex("^\\d{4}[-/]\\d{1,2}[-/]\\d{1,2}$")
private val TIME_ONLY_REGEX = Regex("^\\d{1,2}:\\d{2}(?::\\d{2})?$")
private val PHONE_CANDIDATE_REGEX =
    Regex("(?<![\\w.@:/])(?:\\+\\d[\\d\\s().-]{5,18}\\d|\\(?\\d{2,5}\\)?[\\s.-]\\d{2,5}(?:[\\s.-]\\d{2,6})+|[1-9]\\d{9})(?![\\w.@:/])")
internal val MENTION_TOKEN_REGEX = Regex("@([a-z][a-z0-9_]{2,23})(?![a-z0-9_])")

data class ChatMentionCandidate(
    val peerId: String,
    val displayName: String,
    val username: String,
    val avatarUri: String = "",
    val isSelf: Boolean = false,
)

data class ActiveMentionToken(
    val start: Int,
    val end: Int,
    val query: String,
)

data class ChatMentionConfig(
    val knownUsernames: Set<String> = emptySet(),
    val mentionDisplayNames: Map<String, String> = emptyMap(),
    val selfUsername: String = "",
    val onMentionClick: ((String) -> Unit)? = null,
)

internal val LocalChatMentionConfig = staticCompositionLocalOf { ChatMentionConfig() }

internal val LocalChatChecklistToggleHandler = staticCompositionLocalOf<((messageId: String, newBody: String) -> Unit)?> { null }

fun buildChatMentionCandidates(
    connectedDevice: ConnectedChatDevice?,
    localIdentity: P2pIdentity?,
): List<ChatMentionCandidate> =
    buildList {
        val peer = connectedDevice?.peer
        if (peer != null && peer.username.isNotBlank()) {
            add(
                ChatMentionCandidate(
                    peerId = peer.peerId,
                    displayName = connectedDevice.displayName.ifBlank { peer.deviceName },
                    username = peer.username,
                    avatarUri = peer.avatarUri,
                    isSelf = false,
                ),
            )
        }
        if (localIdentity != null && localIdentity.username.isNotBlank()) {
            add(
                ChatMentionCandidate(
                    peerId = PeerProfileImageStore.SELF_PROFILE_ID,
                    displayName = localIdentity.deviceName,
                    username = localIdentity.username,
                    avatarUri = localIdentity.avatarUri,
                    isSelf = true,
                ),
            )
        }
    }

fun extractActiveMentionToken(
    text: CharSequence,
    cursorIndex: Int,
): ActiveMentionToken? {
    val cursor = cursorIndex.coerceIn(0, text.length)
    var index = cursor - 1
    while (index >= 0 && !text[index].isWhitespace()) {
        index--
    }
    val tokenStart = index + 1
    val query =
        if (tokenStart < cursor && text[tokenStart] == '@') {
            text.subSequence(tokenStart + 1, cursor).toString()
        } else {
            null
        }
    return if (query != null && !query.contains('@')) {
        ActiveMentionToken(start = tokenStart, end = cursor, query = query)
    } else {
        null
    }
}

fun filterMentionCandidates(
    candidates: List<ChatMentionCandidate>,
    query: String,
): List<ChatMentionCandidate> {
    val cleanQuery = query.trim().removePrefix("@")
    return candidates
        .filter { candidate ->
            candidate.username.isNotBlank() &&
                (
                    cleanQuery.isEmpty() ||
                        candidate.username.contains(cleanQuery, ignoreCase = true) ||
                        candidate.displayName.contains(cleanQuery, ignoreCase = true)
                )
        }.sortedWith(
            compareBy<ChatMentionCandidate>(
                { it.isSelf },
                {
                    if (cleanQuery.isEmpty()) {
                        0
                    } else if (
                        it.username.startsWith(cleanQuery, ignoreCase = true) ||
                        it.displayName.startsWith(cleanQuery, ignoreCase = true)
                    ) {
                        0
                    } else {
                        1
                    }
                },
                { it.displayName.lowercase() },
            ),
        )
}

fun applyMentionSelection(
    draftState: TextFieldState,
    token: ActiveMentionToken,
    username: String,
) {
    draftState.edit {
        val safeStart = token.start.coerceIn(0, length)
        val safeEnd = token.end.coerceIn(safeStart, length)
        val insertion = "@$username "
        replace(safeStart, safeEnd, insertion)
        selection = TextRange(safeStart + insertion.length)
    }
}

private val detectedEntityCache =
    object : LinkedHashMap<String, List<ChatDetectedEntity>>(ENTITY_CACHE_CAPACITY, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<ChatDetectedEntity>>?): Boolean =
            size > ENTITY_CACHE_CAPACITY
    }

enum class ChatEntityType {
    URL,
    EMAIL,
    PHONE,
}

data class ChatDetectedEntity(
    val type: ChatEntityType,
    val displayText: String,
    val uri: String,
    val start: Int,
    val end: Int,
)

fun getCachedChatEntities(text: String): List<ChatDetectedEntity>? =
    when {
        text.isBlank() -> emptyList()
        text.length <= MAX_CACHED_ENTITY_TEXT_LENGTH ->
            synchronized(detectedEntityCache) { detectedEntityCache[text] }
        else -> null
    }

private fun hasSchemeMarkerAt(
    text: String,
    index: Int,
): Boolean =
    text[index] == ':' &&
        index + 2 < text.length &&
        text[index + 1] == '/' &&
        text[index + 2] == '/'

private fun mayContainChatEntity(text: String): Boolean {
    var digits = 0
    var candidate = false
    var i = 0
    while (i < text.length && !candidate) {
        val ch = text[i]
        if (ch == '.' || ch == '@' || hasSchemeMarkerAt(text, i)) {
            candidate = true
        } else if (ch in '0'..'9') {
            digits++
            candidate = digits >= MIN_PHONE_DIGITS
        }
        i++
    }
    return candidate
}

fun detectChatEntities(text: String): List<ChatDetectedEntity> {
    if (text.isBlank() || !mayContainChatEntity(text)) return emptyList()
    val cached =
        if (text.length <= MAX_CACHED_ENTITY_TEXT_LENGTH) {
            synchronized(detectedEntityCache) { detectedEntityCache[text] }
        } else {
            null
        }
    if (cached != null) return cached
    val detected = mutableListOf<ChatDetectedEntity>()

    val spannable = SpannableString(text)
    Linkify.addLinks(
        spannable,
        Linkify.WEB_URLS or Linkify.EMAIL_ADDRESSES or Linkify.PHONE_NUMBERS,
    )
    val urlSpans = spannable.getSpans(0, spannable.length, URLSpan::class.java)
    for (span in urlSpans) {
        val start = spannable.getSpanStart(span)
        val end = spannable.getSpanEnd(span)
        if (start < 0 || end <= start || end > text.length) continue
        val rawSlice = text.substring(start, end)
        val uri = span.url.orEmpty()
        val entity = classifySpanEntity(rawSlice, uri, start, end) ?: continue
        detected.add(entity)
    }

    // Fallback phone matcher handles international / formatted / 10-digit numbers across all locales
    for (match in PHONE_CANDIDATE_REGEX.findAll(text)) {
        val start = match.range.first
        val end = match.range.last + 1
        if (overlapsAny(start, end, detected)) continue
        val candidate = match.value.trim()
        if (!isValidPhoneCandidate(candidate)) continue
        val normalizedTel = normalizeTelTarget(candidate)
        detected.add(
            ChatDetectedEntity(
                type = ChatEntityType.PHONE,
                displayText = candidate,
                uri = "tel:$normalizedTel",
                start = start,
                end = end,
            ),
        )
    }

    val sorted = if (detected.size <= 1) detected.toList() else detected.sortedBy { it.start }
    if (text.length <= MAX_CACHED_ENTITY_TEXT_LENGTH) {
        synchronized(detectedEntityCache) {
            detectedEntityCache[text] = sorted
        }
    }
    return sorted
}

private fun classifySpanEntity(
    rawSlice: String,
    uri: String,
    start: Int,
    end: Int,
): ChatDetectedEntity? =
    when {
        uri.startsWith("mailto:", ignoreCase = true) ->
            ChatDetectedEntity(
                type = ChatEntityType.EMAIL,
                displayText = rawSlice,
                uri = uri,
                start = start,
                end = end,
            )
        uri.startsWith("tel:", ignoreCase = true) ->
            if (isValidPhoneCandidate(rawSlice)) {
                ChatDetectedEntity(
                    type = ChatEntityType.PHONE,
                    displayText = rawSlice,
                    uri = "tel:${normalizeTelTarget(rawSlice)}",
                    start = start,
                    end = end,
                )
            } else {
                null
            }
        uri.startsWith("http://", ignoreCase = true) ||
            uri.startsWith("https://", ignoreCase = true) ->
            ChatDetectedEntity(
                type = ChatEntityType.URL,
                displayText = rawSlice,
                uri = uri,
                start = start,
                end = end,
            )
        else -> null
    }

private fun overlapsAny(
    start: Int,
    end: Int,
    existing: List<ChatDetectedEntity>,
): Boolean = existing.any { start < it.end && end > it.start }

private fun isValidPhoneCandidate(candidate: String): Boolean {
    val trimmed = candidate.trim()
    val digitsCount = trimmed.count { it.isDigit() }
    val hasFormatting =
        trimmed.startsWith("+") ||
            trimmed.contains('-') ||
            trimmed.contains(' ') ||
            trimmed.contains('(')
    return !ISO_DATE_REGEX.matches(trimmed) &&
        !TIME_ONLY_REGEX.matches(trimmed) &&
        digitsCount in MIN_PHONE_DIGITS..MAX_PHONE_DIGITS &&
        (hasFormatting || digitsCount >= MIN_PLAIN_MOBILE_DIGITS)
}

internal fun normalizeTelTarget(rawPhone: String): String =
    buildString {
        rawPhone.trim().forEachIndexed { idx, ch ->
            if (ch.isDigit() || (ch == '+' && idx == 0)) {
                append(ch)
            }
        }
    }

private val DEFAULT_ENTITY_HIGHLIGHT = Color(0xFF059669)

fun buildChatMessageAnnotatedText(
    body: String,
    entities: List<ChatDetectedEntity>,
    highlightQuery: String,
    linkColor: Color,
    enableLinkClicks: Boolean = true,
    highlightColor: Color = DEFAULT_ENTITY_HIGHLIGHT,
    highlightBackground: Color = DEFAULT_ENTITY_HIGHLIGHT.copy(alpha = 0.22f),
    knownUsernames: Set<String> = emptySet(),
    mentionDisplayNames: Map<String, String> = emptyMap(),
    selfUsername: String = "",
    onMentionClick: ((String) -> Unit)? = null,
    onChecklistToggle: ((Int) -> Unit)? = null,
    onEntityClick: (ChatDetectedEntity) -> Unit,
): AnnotatedString {
    val trimmedQuery = highlightQuery.trim()
    val allKnownUsernames = knownUsernames + mentionDisplayNames.keys
    val hasMentions = allKnownUsernames.isNotEmpty() && body.contains('@')
    val parsedMarkdown = ChatMarkdownParser.parse(body)
    val hasFormatting = entities.isNotEmpty() || trimmedQuery.isNotEmpty() || parsedMarkdown.hasMarkdown
    if (!hasFormatting && !hasMentions) {
        return AnnotatedString(body)
    }

    val mdBody = parsedMarkdown.displayText
    val resolvedMentions =
        if (hasMentions) {
            resolveDisplayMentions(mdBody, allKnownUsernames, mentionDisplayNames)
        } else {
            null
        }
    val displayBody = resolvedMentions?.displayBody ?: mdBody

    fun mapOrigIndex(rawIdx: Int): Int {
        val mdIdx = parsedMarkdown.origToDisplay[rawIdx.coerceIn(0, body.length)]
        return resolvedMentions?.origToDisplay?.getOrNull(mdIdx.coerceIn(0, mdBody.length)) ?: mdIdx
    }

    return buildAnnotatedString {
        append(displayBody)
        applyMarkdownStyles(
            spans = parsedMarkdown.spans,
            mdBodyLength = mdBody.length,
            displayBodyLength = displayBody.length,
            mentionOrigToDisplay = resolvedMentions?.origToDisplay,
            linkColor = linkColor,
            enableChecklistClicks = enableLinkClicks && onChecklistToggle != null,
            onChecklistToggle = onChecklistToggle,
        )
        applyEntityLinks(
            entities = entities,
            displayBodyLength = displayBody.length,
            linkColor = linkColor,
            enableLinkClicks = enableLinkClicks,
            mapOrigIndex = ::mapOrigIndex,
            onEntityClick = onEntityClick,
        )
        if (resolvedMentions != null && resolvedMentions.spans.isNotEmpty()) {
            addMentionStyles(
                spans = resolvedMentions.spans,
                selfUsername = selfUsername,
                linkColor = linkColor,
                highlightColor = highlightColor,
                enableLinkClicks = enableLinkClicks,
                onMentionClick = onMentionClick,
            )
        }
        applySearchHighlight(
            displayBody = displayBody,
            trimmedQuery = trimmedQuery,
            highlightColor = highlightColor,
            highlightBackground = highlightBackground,
        )
    }
}

private fun AnnotatedString.Builder.applyMarkdownStyles(
    spans: List<dev.zophop.data.ChatMarkdownSpan>,
    mdBodyLength: Int,
    displayBodyLength: Int,
    mentionOrigToDisplay: IntArray?,
    linkColor: Color,
    enableChecklistClicks: Boolean = false,
    onChecklistToggle: ((Int) -> Unit)? = null,
) {
    for (mdSpan in spans) {
        val start = mentionOrigToDisplay?.getOrNull(mdSpan.start.coerceIn(0, mdBodyLength)) ?: mdSpan.start
        val end = mentionOrigToDisplay?.getOrNull(mdSpan.end.coerceIn(0, mdBodyLength)) ?: mdSpan.end
        if (start < 0 || end <= start || end > displayBodyLength) continue
        addStyle(style = markdownSpanStyle(mdSpan.style, linkColor), start = start, end = end)
        val isChecklistMarker =
            mdSpan.style == ChatMarkdownStyle.CHECKLIST_UNCHECKED ||
                mdSpan.style == ChatMarkdownStyle.CHECKLIST_CHECKED
        val shouldLinkChecklist =
            enableChecklistClicks && isChecklistMarker && mdSpan.checklistLineIndex >= 0
        if (shouldLinkChecklist && onChecklistToggle != null) {
            val targetLine = mdSpan.checklistLineIndex
            addLink(
                clickable =
                    LinkAnnotation.Clickable(
                        tag = "checklist_toggle:$targetLine",
                        linkInteractionListener = { onChecklistToggle(targetLine) },
                    ),
                start = start,
                end = end,
            )
        }
    }
}

private fun markdownSpanStyle(
    style: ChatMarkdownStyle,
    linkColor: Color,
): SpanStyle =
    when (style) {
        ChatMarkdownStyle.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
        ChatMarkdownStyle.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
        ChatMarkdownStyle.STRIKETHROUGH -> SpanStyle(textDecoration = TextDecoration.LineThrough)
        ChatMarkdownStyle.INLINE_CODE ->
            SpanStyle(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                background = linkColor.copy(alpha = 0.14f),
            )
        ChatMarkdownStyle.CODE_BLOCK ->
            SpanStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 13.5.sp,
                background = linkColor.copy(alpha = 0.12f),
            )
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
                color = Color.Gray,
            )
    }

private fun AnnotatedString.Builder.applyEntityLinks(
    entities: List<ChatDetectedEntity>,
    displayBodyLength: Int,
    linkColor: Color,
    enableLinkClicks: Boolean,
    mapOrigIndex: (Int) -> Int,
    onEntityClick: (ChatDetectedEntity) -> Unit,
) {
    val linkSpanStyle =
        SpanStyle(
            color = linkColor,
            textDecoration = TextDecoration.Underline,
            fontWeight = FontWeight.Medium,
        )
    val linkStyles = TextLinkStyles(style = linkSpanStyle)
    for (entity in entities) {
        val start = mapOrigIndex(entity.start)
        val end = mapOrigIndex(entity.end)
        if (start < 0 || end <= start || end > displayBodyLength) continue
        if (enableLinkClicks) {
            addLink(
                clickable =
                    LinkAnnotation.Clickable(
                        tag = "${entity.type.name}:${entity.uri}",
                        styles = linkStyles,
                        linkInteractionListener = { onEntityClick(entity) },
                    ),
                start = start,
                end = end,
            )
        } else {
            addStyle(
                style = linkSpanStyle,
                start = start,
                end = end,
            )
        }
    }
}

private fun AnnotatedString.Builder.applySearchHighlight(
    displayBody: String,
    trimmedQuery: String,
    highlightColor: Color,
    highlightBackground: Color,
) {
    if (trimmedQuery.isEmpty()) return
    var startIndex = 0
    while (startIndex < displayBody.length) {
        val matchIndex = displayBody.indexOf(trimmedQuery, startIndex = startIndex, ignoreCase = true)
        if (matchIndex < 0) break
        val endIndex = matchIndex + trimmedQuery.length
        addStyle(
            style =
                SpanStyle(
                    fontWeight = FontWeight.Bold,
                    color = highlightColor,
                    background = highlightBackground,
                ),
            start = matchIndex,
            end = endIndex,
        )
        startIndex = endIndex
    }
}

private data class ResolvedMentionSpan(
    val username: String,
    val start: Int,
    val end: Int,
)

private data class ResolvedBodyMentions(
    val displayBody: String,
    val origToDisplay: IntArray,
    val spans: List<ResolvedMentionSpan>,
)

private fun resolveDisplayMentions(
    body: String,
    knownUsernames: Set<String>,
    mentionDisplayNames: Map<String, String>,
): ResolvedBodyMentions {
    val matches =
        MENTION_TOKEN_REGEX
            .findAll(body)
            .filter { match ->
                val start = match.range.first
                val validBoundary = start == 0 || !body[start - 1].isLetterOrDigit()
                validBoundary && match.groupValues[1] in knownUsernames
            }.toList()
    if (matches.isEmpty()) {
        return ResolvedBodyMentions(
            displayBody = body,
            origToDisplay = IntArray(body.length + 1) { it },
            spans = emptyList(),
        )
    }

    val out = StringBuilder(body.length)
    val origToDisplay = IntArray(body.length + 1)
    val spans = ArrayList<ResolvedMentionSpan>(matches.size)
    var cursor = 0
    for (match in matches) {
        val origStart = match.range.first
        val origEnd = match.range.last + 1
        while (cursor < origStart) {
            origToDisplay[cursor] = out.length
            out.append(body[cursor])
            cursor++
        }
        val username = match.groupValues[1]
        val friendlyName = mentionDisplayNames[username]?.trim().orEmpty()
        val replacement = if (friendlyName.isNotEmpty()) "@$friendlyName" else match.value
        val displayStart = out.length
        origToDisplay[origStart] = displayStart
        out.append(replacement)
        val displayEnd = out.length
        for (idx in (origStart + 1) until origEnd) {
            origToDisplay[idx] = displayEnd
        }
        cursor = origEnd
        spans += ResolvedMentionSpan(username = username, start = displayStart, end = displayEnd)
    }
    while (cursor < body.length) {
        origToDisplay[cursor] = out.length
        out.append(body[cursor])
        cursor++
    }
    origToDisplay[body.length] = out.length
    return ResolvedBodyMentions(
        displayBody = out.toString(),
        origToDisplay = origToDisplay,
        spans = spans,
    )
}

@Suppress("LongParameterList")
private fun AnnotatedString.Builder.addMentionStyles(
    spans: List<ResolvedMentionSpan>,
    selfUsername: String,
    linkColor: Color,
    highlightColor: Color,
    enableLinkClicks: Boolean,
    onMentionClick: ((String) -> Unit)?,
) {
    for (span in spans) {
        val isSelf = selfUsername.isNotBlank() && span.username.equals(selfUsername, ignoreCase = true)
        val mentionTint = if (isSelf) highlightColor else linkColor
        val mentionStyle =
            SpanStyle(
                color = mentionTint,
                fontWeight = FontWeight.SemiBold,
                background = mentionTint.copy(alpha = 0.14f),
            )
        if (enableLinkClicks && onMentionClick != null) {
            addLink(
                clickable =
                    LinkAnnotation.Clickable(
                        tag = "mention:${span.username}",
                        styles = TextLinkStyles(style = mentionStyle),
                        linkInteractionListener = { onMentionClick(span.username) },
                    ),
                start = span.start,
                end = span.end,
            )
        } else {
            addStyle(
                style = mentionStyle,
                start = span.start,
                end = span.end,
            )
        }
    }
}

internal fun openExternalUrl(
    context: Context,
    url: String,
): Boolean {
    val intent =
        Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    return launchIntentSafely(context, intent, fallbackCopyText = url, failureLabel = "No app found to open link; copied URL")
}

internal fun dialPhoneNumber(
    context: Context,
    phoneUriOrRaw: String,
): Boolean {
    val telUri =
        if (phoneUriOrRaw.startsWith("tel:", ignoreCase = true)) {
            phoneUriOrRaw
        } else {
            "tel:${normalizeTelTarget(phoneUriOrRaw)}"
        }
    val intent =
        Intent(Intent.ACTION_DIAL, telUri.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    return launchIntentSafely(
        context = context,
        intent = intent,
        fallbackCopyText = telUri.removePrefix("tel:"),
        failureLabel = "No phone dialer found; copied number",
    )
}

internal fun composeSmsToNumber(
    context: Context,
    rawPhone: String,
): Boolean {
    val normalized = normalizeTelTarget(rawPhone)
    val intent =
        Intent(Intent.ACTION_SENDTO, "smsto:$normalized".toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    return launchIntentSafely(
        context = context,
        intent = intent,
        fallbackCopyText = rawPhone,
        failureLabel = "No SMS app found; copied number",
    )
}

internal fun composeEmailToAddress(
    context: Context,
    emailUriOrRaw: String,
): Boolean {
    val mailUri =
        if (emailUriOrRaw.startsWith("mailto:", ignoreCase = true)) {
            emailUriOrRaw
        } else {
            "mailto:${emailUriOrRaw.trim()}"
        }
    val intent =
        Intent(Intent.ACTION_SENDTO, mailUri.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    return launchIntentSafely(
        context = context,
        intent = intent,
        fallbackCopyText = mailUri.removePrefix("mailto:"),
        failureLabel = "No email app found; copied email",
    )
}

internal fun shareChatText(
    context: Context,
    text: String,
) {
    if (text.isBlank()) return
    val sendIntent =
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
    val chooser =
        Intent.createChooser(sendIntent, "Share message").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    launchIntentSafely(
        context = context,
        intent = chooser,
        fallbackCopyText = text,
        failureLabel = "No share target found; copied to clipboard",
    )
}

internal fun copyOtpToClipboard(
    context: Context,
    otp: String,
) {
    copyTextToClipboard(
        context = context,
        text = otp,
        toastMessage = "OTP copied",
        isSensitive = true,
    )
}

internal fun openMapsLocation(
    context: Context,
    query: String,
    geoUri: String,
): Boolean {
    val targetUri = geoUri.ifBlank { "geo:0,0?q=${Uri.encode(query)}" }
    val geoIntent =
        Intent(Intent.ACTION_VIEW, targetUri.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    return try {
        context.startActivity(geoIntent)
        true
    } catch (_: ActivityNotFoundException) {
        val webMapsUrl = "https://maps.google.com/?q=${Uri.encode(query.ifBlank { targetUri })}"
        openExternalUrl(context, webMapsUrl)
    } catch (_: SecurityException) {
        copyTextToClipboard(context, query.ifBlank { targetUri }, "Copied location")
        false
    }
}

internal fun saveContactFromAction(
    context: Context,
    name: String,
    phone: String,
    email: String,
    company: String,
): Boolean {
    val intent =
        Intent(ContactsContract.Intents.Insert.ACTION).apply {
            type = ContactsContract.RawContacts.CONTENT_TYPE
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (name.isNotBlank()) putExtra(ContactsContract.Intents.Insert.NAME, name)
            if (phone.isNotBlank()) putExtra(ContactsContract.Intents.Insert.PHONE, phone)
            if (email.isNotBlank()) putExtra(ContactsContract.Intents.Insert.EMAIL, email)
            if (company.isNotBlank()) putExtra(ContactsContract.Intents.Insert.COMPANY, company)
        }
    val fallbackCopy = listOf(name, phone, email).filter { it.isNotBlank() }.joinToString(" • ")
    return launchIntentSafely(
        context = context,
        intent = intent,
        fallbackCopyText = fallbackCopy,
        failureLabel = "No Contacts app found; copied contact info",
    )
}

internal fun addCalendarEventFromAction(
    context: Context,
    title: String,
    description: String,
    beginMillis: Long?,
): Boolean {
    val intent =
        Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(CalendarContract.Events.TITLE, title.ifBlank { "Event" })
            if (description.isNotBlank()) {
                putExtra(CalendarContract.Events.DESCRIPTION, description)
            }
            if (beginMillis != null && beginMillis > 0L) {
                putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, beginMillis)
                putExtra(CalendarContract.EXTRA_EVENT_END_TIME, beginMillis + DEFAULT_CALENDAR_EVENT_DURATION_MS)
            }
        }
    return launchIntentSafely(
        context = context,
        intent = intent,
        fallbackCopyText = title,
        failureLabel = "No Calendar app found; copied event details",
    )
}

internal fun executeChatContextualAction(
    context: Context,
    action: ChatContextualAction,
) {
    when (action.type) {
        ChatContextualActionType.COPY_OTP ->
            copyOtpToClipboard(
                context = context,
                otp = action.payload["otp"].orEmpty().ifBlank { action.primaryValue },
            )
        ChatContextualActionType.OPEN_MAPS ->
            openMapsLocation(
                context = context,
                query = action.payload["query"].orEmpty().ifBlank { action.primaryValue },
                geoUri = action.payload["geoUri"].orEmpty(),
            )
        ChatContextualActionType.SAVE_CONTACT ->
            saveContactFromAction(
                context = context,
                name = action.payload["name"].orEmpty(),
                phone = action.payload["phone"].orEmpty(),
                email = action.payload["email"].orEmpty(),
                company = action.payload["company"].orEmpty(),
            )
        ChatContextualActionType.ADD_CALENDAR_EVENT ->
            addCalendarEventFromAction(
                context = context,
                title = action.payload["title"].orEmpty().ifBlank { "Event" },
                description = action.payload["description"].orEmpty(),
                beginMillis = action.payload["beginMillis"]?.toLongOrNull(),
            )
        ChatContextualActionType.OPEN_LINK ->
            openExternalUrl(
                context = context,
                url = action.payload["url"].orEmpty().ifBlank { action.primaryValue },
            )
    }
}

internal fun copyTextToClipboard(
    context: Context,
    text: String,
    toastMessage: String,
    isSensitive: Boolean = false,
) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val clip =
        ClipData.newPlainText("ZopHop Chat", text).apply {
            if (isSensitive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                description.extras =
                    PersistableBundle().apply {
                        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                    }
            }
        }
    cm?.setPrimaryClip(clip)
    Toast.makeText(context, toastMessage, Toast.LENGTH_SHORT).show()
}

private fun launchIntentSafely(
    context: Context,
    intent: Intent,
    fallbackCopyText: String,
    failureLabel: String,
): Boolean =
    try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        copyTextToClipboard(context, fallbackCopyText, failureLabel)
        false
    } catch (_: SecurityException) {
        copyTextToClipboard(context, fallbackCopyText, failureLabel)
        false
    }

private const val CODEPOINT_VARIATION_SELECTOR_16 = 0xFE0F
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

data class EmojiOnlyStyle(
    val count: Int,
    val fontSizeSp: Float,
    val lineHeightSp: Float,
)

private val HEART_EMOJIS = setOf(
    "❤️", "💖", "💗", "💓", "💕", "❤️‍🔥", "❤️‍🩹", "❣", "💙", "💚", "💛", "💜", "🧡", "🖤", "🤍", "🤎", "💘", "💝", "💞"
)

fun isSingleHeartEmoji(body: String): Boolean {
    val trimmed = body.trim()
    val style = analyzeEmojiOnlyMessage(trimmed)
    return style?.count == 1 && (HEART_EMOJIS.any { trimmed.contains(it) } || trimmed.startsWith("❤"))
}

fun analyzeEmojiOnlyMessage(body: String): EmojiOnlyStyle? {
    val trimmed = body.trim()
    val emojiCount = if (trimmed.isEmpty()) 0 else countEmojiOnlyGraphemes(trimmed)
    return when (emojiCount) {
        1 -> EmojiOnlyStyle(emojiCount, EMOJI_ONE_SIZE_SP, EMOJI_ONE_LINE_SP)
        2 -> EmojiOnlyStyle(emojiCount, EMOJI_TWO_SIZE_SP, EMOJI_TWO_LINE_SP)
        3 -> EmojiOnlyStyle(emojiCount, EMOJI_THREE_SIZE_SP, EMOJI_THREE_LINE_SP)
        in 4..MAX_LARGE_EMOJI_COUNT -> EmojiOnlyStyle(emojiCount, EMOJI_FEW_SIZE_SP, EMOJI_FEW_LINE_SP)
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
    val codePoints = buildList {
        var index = 0
        while (index < grapheme.length) {
            val cp = grapheme.codePointAt(index)
            add(cp)
            index += Character.charCount(cp)
        }
    }
    if (codePoints.isEmpty()) return false
    val hasKeycap = CODEPOINT_COMBINING_KEYCAP in codePoints
    val hasVs16 = CODEPOINT_VARIATION_SELECTOR_16 in codePoints
    val hasZwj = CODEPOINT_ZWJ in codePoints
    val first = codePoints.first()
    val isAsciiKeycapBase = first in '0'.code..'9'.code || first == '#'.code || first == '*'.code
    return when {
        hasKeycap -> isAsciiKeycapBase
        isAsciiKeycapBase || first < CODEPOINT_ASCII_NON_EMOJI_LIMIT -> false
        hasZwj -> codePoints.any(::isStandaloneEmojiCodePoint)
        else -> isStandaloneEmojiCodePoint(first) || (hasVs16 && isEmojiWithVariationSelector(first))
    }
}

private fun isStandaloneEmojiCodePoint(cp: Int): Boolean {
    val inKnownRanges =
        cp in CODEPOINT_SMP_EMOJI_MIN..CODEPOINT_SMP_EMOJI_MAX ||
            cp in CODEPOINT_BMP_MISC_MIN..CODEPOINT_BMP_DINGBAT_MAX ||
            cp in CODEPOINT_BMP_ARROW_STARS_MIN..CODEPOINT_BMP_ARROW_STARS_MAX ||
            cp in CODEPOINT_WATCH_MIN..CODEPOINT_WATCH_MAX ||
            cp in CODEPOINT_MEDIA_MIN..CODEPOINT_MEDIA_MAX
    val icuPresentation =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            UCharacter.hasBinaryProperty(cp, UProperty.EMOJI_PRESENTATION)
    return inKnownRanges || icuPresentation
}

private fun isEmojiWithVariationSelector(cp: Int): Boolean {
    val icuEmoji =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            UCharacter.hasBinaryProperty(cp, UProperty.EMOJI)
    return icuEmoji || isStandaloneEmojiCodePoint(cp)
}

fun insertTextAtSelection(
    value: TextFieldValue,
    insertion: String,
): TextFieldValue {
    val text = value.text
    val start = value.selection.min.coerceIn(0, text.length)
    val end = value.selection.max.coerceIn(0, text.length)
    val updatedText = text.replaceRange(start, end, insertion)
    val cursor = start + insertion.length
    return TextFieldValue(
        text = updatedText,
        selection = TextRange(cursor),
    )
}

fun deleteGraphemeBeforeSelection(value: TextFieldValue): TextFieldValue {
    val text = value.text
    val start = value.selection.min.coerceIn(0, text.length)
    val end = value.selection.max.coerceIn(0, text.length)
    return when {
        text.isEmpty() -> value
        start != end ->
            TextFieldValue(
                text = text.removeRange(start, end),
                selection = TextRange(start),
            )
        start == 0 -> value
        else -> {
            val iterator = BreakIterator.getCharacterInstance().apply { setText(text) }
            val deleteFrom = iterator.preceding(start).takeIf { it != BreakIterator.DONE } ?: (start - 1)
            TextFieldValue(
                text = text.removeRange(deleteFrom, start),
                selection = TextRange(deleteFrom),
            )
        }
    }
}

fun insertTextIntoState(
    state: TextFieldState,
    insertion: String,
) {
    state.edit {
        val start = selection.min.coerceIn(0, length)
        val end = selection.max.coerceIn(0, length)
        replace(start, end, insertion)
        selection = TextRange(start + insertion.length)
    }
}

fun deleteGraphemeFromState(state: TextFieldState) {
    state.edit {
        val text = toString()
        val start = selection.min.coerceIn(0, text.length)
        val end = selection.max.coerceIn(0, text.length)
        when {
            text.isEmpty() -> Unit
            start != end -> {
                replace(start, end, "")
                selection = TextRange(start)
            }
            start == 0 -> Unit
            else -> {
                val iterator = BreakIterator.getCharacterInstance().apply { setText(text) }
                val deleteFrom =
                    iterator.preceding(start).takeIf { it != BreakIterator.DONE } ?: (start - 1)
                replace(deleteFrom, start, "")
                selection = TextRange(deleteFrom)
            }
        }
    }
}
