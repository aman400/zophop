package dev.zophop.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.LinkedHashMap
import java.util.Locale
import java.util.TimeZone

enum class DesktopContextualActionType(
    val priority: Int,
) {
    COPY_OTP(priority = 0),
    OPEN_MAPS(priority = 1),
    SAVE_CONTACT(priority = 2),
    ADD_CALENDAR_EVENT(priority = 3),
    OPEN_LINK(priority = 4),
}

data class DesktopContextualAction(
    val type: DesktopContextualActionType,
    val label: String,
    val primaryValue: String,
    val payload: Map<String, String> = emptyMap(),
)

/**
 * 1:1 pure-Kotlin desktop port of Android's ChatContextualActionEngine.
 * Extracts OTPs, maps/addresses/coordinates, contact intents, calendar events, and links
 * with a bounded LRU cache so message list scrolling stays smooth.
 */
@Suppress("TooManyFunctions")
object DesktopContextualActionEngine {
    private const val MAX_CONTEXTUAL_ACTIONS_DEFAULT = 3
    private const val MIN_BODY_LENGTH = 4
    private const val MAX_OTP_LENGTH = 8
    private const val MIN_OTP_LENGTH = 4
    private const val CONTEXT_LOOKBACK = 28
    private const val CONTEXT_LOOKAHEAD = 20
    private const val MIN_PHONE_DIGITS = 7
    private const val MAX_PHONE_DIGITS = 15
    private const val MIN_PLAIN_MOBILE_DIGITS = 10
    private const val PREFERRED_OTP_LENGTH = 6
    private const val MIN_ADDRESS_LENGTH = 6
    private const val MAX_CONTACT_LABEL_NAME_LEN = 18
    private const val MAX_CALENDAR_TITLE_LEN = 60
    private const val DEFAULT_EVENT_HOUR = 9
    private const val BASE_OTP_SCORE = 10
    private const val SIX_DIGIT_OTP_BONUS = 20
    private const val DIRECT_PREFIX_OTP_BONUS = 50
    private const val DIRECT_SUFFIX_OTP_BONUS = 20
    private const val HYPHEN_OTP_BONUS = 10
    private const val CACHE_CAPACITY = 256
    private const val MAX_CONTEXTUAL_SCAN_CHARS = 32_768
    private const val MAX_URLS_PER_MESSAGE = 100

    private val OTP_CONTEXT_REGEX =
        Regex(
            """\b(?:otp|one[- ]time(?:\s+(?:password|passcode|pin|code))?|verification\s+code|verify(?:ing)?\s+code|security\s+code|auth(?:entication)?\s+code|login\s+code|sign[- ]?in\s+code|passcode|2fa|mfa|totp|mpin|pin|do\s+not\s+share|never\s+share|valid\s+for\s+\d+\s*(?:min|mins|minute|minutes|sec|secs|second|seconds))\b""",
            RegexOption.IGNORE_CASE,
        )
    private val GOOGLE_OTP_REGEX = Regex("""\bG-(\d{4,8})\b""")
    private val HYPHEN_OTP_REGEX = Regex("""(?<![\d+-])(\d{3})-(\d{3})(?![\d-])""")
    private val NUMERIC_OTP_REGEX = Regex("""(?<![\w.+:/-])(\d{4,8})(?![\w:/-]|\.\d)""")

    private val CURRENCY_PREFIX_REGEX =
        Regex("""(?:rs\.?|inr|usd|eur|gbp|aud|cad|₹|\$|€|£)\s*$""", RegexOption.IGNORE_CASE)
    private val CARD_MASK_PREFIX_REGEX =
        Regex("""(?:xx+|\*{2,}|ending\s+(?:in|with)|card(?:\s+no\.?)?|a/?c(?:\s+no\.?)?|acct(?:\s+no\.?)?)\s*$""", RegexOption.IGNORE_CASE)
    private val NON_OTP_ID_PREFIX_REGEX =
        Regex("""(?:order|invoice|txn|transaction|ref(?:erence)?|utr|awb|ticket|tracking|pin\s*code|pincode|zip)\s*(?:no\.?|id|#|:)?\s*$""", RegexOption.IGNORE_CASE)
    private val DIRECT_OTP_PREFIX_REGEX =
        Regex("""(?:otp|passcode|verification\s+code|security\s+code|auth\s+code|2fa|code|pin)\s*(?:is|:|=|-)?\s*$""", RegexOption.IGNORE_CASE)
    private val DIRECT_OTP_SUFFIX_REGEX =
        Regex("""^\s*(?:is\s+(?:your|the)|valid\s+for|to\s+verify|to\s+complete|for\s+your)""", RegexOption.IGNORE_CASE)
    private val YEAR_PREFIX_REGEX = Regex("""(?:on|in|year|©)\s*$""", RegexOption.IGNORE_CASE)

    internal val URL_REGEX = Regex("""\bhttps?://[^\s<>"{}|\\^`\[\]]+""", RegexOption.IGNORE_CASE)
    internal val EMAIL_REGEX =
        Regex("""(?<![A-Za-z0-9._%+-])[A-Za-z0-9._%+-]{1,64}+@[A-Za-z0-9.-]{1,253}\.[A-Za-z]{2,24}""")
    internal val PHONE_REGEX =
        Regex("""(?<![\w.@:/])(?:\+\d[\d\s().-]{5,18}\d|\(?\d{2,5}\)?[\s.-]\d{2,5}(?:[\s.-]\d{2,6}){1,4}|[1-9]\d{9})(?![\w.@:/])""")
    internal val INLINE_CODE_REGEX = Regex("""`([^`\n]+)`""")

    private val COORD_REGEX =
        Regex(
            """(?<![\w.])(-?(?:[1-8]?\d\.\d{4,}|90\.0{4,}))\s*,\s*(-?(?:1[0-7]\d\.\d{4,}|[1-9]?\d\.\d{4,}|180\.0{4,}))(?![\w.])""",
        )
    private val EXPLICIT_ADDRESS_LINE_REGEX =
        Regex(
            """(?im)^\s*(?:address|location|venue|meet(?:ing)?\s+at|delivery?(?:\s+to)?|pickup(?:\s+(?:at|from))?|drop(?:\s+(?:at|off))?)\s*[:\-]\s*([^\n]{8,140})$""",
        )
    private val STREET_ADDRESS_REGEX =
        Regex(
            """\b\d{1,5}\s+[A-Z][A-Za-z0-9.\s]{2,40}\s(?:Street|St|Avenue|Ave|Road|Rd|Boulevard|Blvd|Lane|Ln|Drive|Dr|Court|Ct|Way|Parkway|Pkwy|Circle|Cir|Square|Sq|Sector|Phase|Block|Cross|Main)\b(?:,\s*[A-Za-z0-9\s-]{2,40}){0,3}""",
            RegexOption.IGNORE_CASE,
        )

    private val ISO_DATE_REGEX = Regex("""^\d{4}[-/]\d{1,2}[-/]\d{1,2}$""")
    private val TIME_ONLY_REGEX = Regex("""^\d{1,2}:\d{2}(?::\d{2})?$""")

    private val STRUCTURED_NAME_REGEX =
        Regex("""(?im)^\s*(?:name|contact(?:\s+name)?|full\s+name|fn)\s*[:\-]\s*([A-Za-z][A-Za-z .'-]{1,48})$""")
    private val STRUCTURED_COMPANY_REGEX =
        Regex("""(?im)^\s*(?:company|org(?:anization)?)\s*[:\-]\s*([A-Za-z0-9 &.,'-]{2,48})$""")
    private val CONTACT_PHRASE_REGEX =
        Regex(
            """(?i:save\s+(?:this|my|his|her)?\s*(?:number|contact|phone)|my\s+new\s+(?:number|phone|contact))|(?i:reach)\s+([A-Z][a-z]+(?:\s+[A-Z][a-z]+)?)\s+(?i:at)|(?i:contact)\s+([A-Z][a-z]+(?:\s+[A-Z][a-z]+)?)\s+(?i:at|on)|([A-Z][a-z]+(?:\s+[A-Z][a-z]+)?)'s\s+(?i:(?:new\s+)?(?:number|contact|phone|email))|(?i:share\s+contact)|BEGIN:VCARD""",
        )
    private val INLINE_NAME_BEFORE_CONTACT_REGEX =
        Regex("""(?m)^\s*([A-Z][a-z]{1,24}(?:\s+[A-Z][a-z]{1,24}){0,2})\s*(?:[-–:|]\s*|\n)""")

    private val EVENT_CUE_REGEX =
        Regex(
            """\b(?:meeting|meet|appointment|interview|flight|reminder|schedule|scheduled|dinner|lunch|webinar|session|conference|event|deadline|due\s+(?:on|by))\b""",
            RegexOption.IGNORE_CASE,
        )
    private val FALLBACK_DATE_TIME_REGEX =
        Regex(
            """\b(\d{4}-\d{2}-\d{2})(?:\s+(?:at\s+)?(\d{1,2}:\d{2}))?\b""",
            RegexOption.IGNORE_CASE,
        )

    private val MAPS_HOSTS =
        setOf(
            "maps.google.com",
            "maps.app.goo.gl",
            "maps.apple.com",
            "www.openstreetmap.org",
            "openstreetmap.org",
            "waze.com",
        )

    private val actionCache =
        object : LinkedHashMap<String, List<DesktopContextualAction>>(CACHE_CAPACITY, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<DesktopContextualAction>>?): Boolean =
                size > CACHE_CAPACITY
        }

    fun extractActionsCached(
        message: ChatMessageEntity,
        displayBody: String,
    ): List<DesktopContextualAction> {
        val typeUpper = message.messageType.uppercase(Locale.ROOT)
        if (typeUpper == ChatMessageType.CONTACT || typeUpper == ChatMessageType.LOCATION || typeUpper == ChatMessageType.AUDIO) {
            return emptyList()
        }
        val key = "${message.id}|${message.topic}|${message.workflowName}|${message.direction}|${displayBody.hashCode()}"
        synchronized(actionCache) {
            actionCache[key]?.let { return it }
        }
        val extracted =
            extractFastActions(
                body = displayBody,
                sender = message.sender,
                topic = message.topic,
                workflowName = message.workflowName,
                direction = message.direction,
            )
        synchronized(actionCache) {
            actionCache[key] = extracted
        }
        return extracted
    }

    fun extractFastActions(
        body: String,
        sender: String = "",
        topic: String = "",
        workflowName: String = "",
        direction: String = ChatDirection.INCOMING,
        maxActions: Int = MAX_CONTEXTUAL_ACTIONS_DEFAULT,
    ): List<DesktopContextualAction> {
        val trimmed = body.trim()
        if (trimmed.length < MIN_BODY_LENGTH) return emptyList()
        val scanBody = if (trimmed.length > MAX_CONTEXTUAL_SCAN_CHARS) trimmed.substring(0, MAX_CONTEXTUAL_SCAN_CHARS) else trimmed

        val urls = extractUrls(scanBody)
        val actions = mutableListOf<DesktopContextualAction>()

        extractOtpAction(
            body = scanBody,
            topic = topic,
            workflowName = workflowName,
            urls = urls,
        )?.let(actions::add)

        extractMapsAction(
            body = scanBody,
            urls = urls,
        )?.let(actions::add)

        extractContactAction(
            body = scanBody,
            sender = sender,
            direction = direction,
            hasOtp = actions.any { it.type == DesktopContextualActionType.COPY_OTP },
        )?.let(actions::add)

        extractFallbackCalendarAction(scanBody)?.let(actions::add)

        extractOpenLinkAction(urls)?.let(actions::add)

        return finalizeActions(actions, maxActions)
    }

    internal fun isValidPhoneCandidate(candidate: String): Boolean {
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

    internal fun hasPhoneCandidateDigits(body: String): Boolean {
        var digits = 0
        for (i in body.indices) {
            val ch = body[i]
            if (ch in '0'..'9') {
                digits++
                if (digits >= MIN_PHONE_DIGITS) return true
            }
        }
        return false
    }

    internal fun extractUrls(body: String): List<UrlSpan> =
        if (!body.contains("://")) {
            emptyList()
        } else {
            URL_REGEX
                .findAll(body)
                .take(MAX_URLS_PER_MESSAGE)
                .map { match ->
                    val cleaned = match.value.trimEnd('.', ',', ';', ')', ']')
                    UrlSpan(cleaned, match.range.first, match.range.first + cleaned.length)
                }.toList()
        }

    internal data class UrlSpan(
        val url: String,
        val start: Int,
        val end: Int,
    )

    private fun finalizeActions(
        raw: List<DesktopContextualAction>,
        maxActions: Int,
    ): List<DesktopContextualAction> {
        val dedupedByType = LinkedHashMap<DesktopContextualActionType, DesktopContextualAction>()
        raw
            .sortedBy { it.type.priority }
            .forEach { action ->
                if (!dedupedByType.containsKey(action.type)) {
                    dedupedByType[action.type] = action
                }
            }
        return dedupedByType.values.take(maxActions.coerceAtLeast(1))
    }

    private fun extractOtpAction(
        body: String,
        topic: String,
        workflowName: String,
        urls: List<UrlSpan>,
    ): DesktopContextualAction? {
        val googleMatch = GOOGLE_OTP_REGEX.find(body)
        if (googleMatch != null) {
            val code = googleMatch.groupValues[1]
            return DesktopContextualAction(
                type = DesktopContextualActionType.COPY_OTP,
                label = "Copy OTP $code",
                primaryValue = code,
                payload = mapOf("otp" to code),
            )
        }

        val metaText = "$topic $workflowName"
        val hasOtpCue =
            OTP_CONTEXT_REGEX.containsMatchIn(body) ||
                OTP_CONTEXT_REGEX.containsMatchIn(metaText)
        if (!hasOtpCue) return null

        val excludedRanges =
            buildList {
                urls.forEach { add(it.start until it.end) }
                if (body.contains('@')) {
                    EMAIL_REGEX.findAll(body).forEach { add(it.range) }
                }
                if (hasPhoneCandidateDigits(body)) {
                    PHONE_REGEX.findAll(body).forEach { m ->
                        if (isValidPhoneCandidate(m.value)) add(m.range)
                    }
                }
            }

        data class ScoredCandidate(
            val code: String,
            val score: Int,
            val start: Int,
        )

        val best =
            buildList {
                HYPHEN_OTP_REGEX.findAll(body).forEach { m ->
                    if (!overlapsAny(m.range, excludedRanges)) {
                        val combined = m.groupValues[1] + m.groupValues[2]
                        val score = scoreOtpCandidate(body, m.range.first, m.range.last + 1, combined)
                        if (score > 0) add(ScoredCandidate(combined, score + HYPHEN_OTP_BONUS, m.range.first))
                    }
                }
                NUMERIC_OTP_REGEX.findAll(body).forEach { m ->
                    if (!overlapsAny(m.range, excludedRanges)) {
                        val digits = m.groupValues[1]
                        val score = scoreOtpCandidate(body, m.range.first, m.range.last + 1, digits)
                        if (score > 0) add(ScoredCandidate(digits, score, m.range.first))
                    }
                }
            }.maxWithOrNull(compareBy<ScoredCandidate> { it.score }.thenByDescending { -it.start })

        return best?.let {
            DesktopContextualAction(
                type = DesktopContextualActionType.COPY_OTP,
                label = "Copy OTP ${it.code}",
                primaryValue = it.code,
                payload = mapOf("otp" to it.code),
            )
        }
    }

    private fun scoreOtpCandidate(
        body: String,
        start: Int,
        end: Int,
        digits: String,
    ): Int {
        if (digits.length !in MIN_OTP_LENGTH..MAX_OTP_LENGTH) return -1
        val prefix = body.substring((start - CONTEXT_LOOKBACK).coerceAtLeast(0), start)
        val suffix = body.substring(end, (end + CONTEXT_LOOKAHEAD).coerceAtMost(body.length))

        val isYearToken =
            digits.length == MIN_OTP_LENGTH &&
                (digits.startsWith("19") || digits.startsWith("20")) &&
                YEAR_PREFIX_REGEX.containsMatchIn(prefix) &&
                !DIRECT_OTP_PREFIX_REGEX.containsMatchIn(prefix)
        val isExplicitNonOtpId =
            NON_OTP_ID_PREFIX_REGEX.containsMatchIn(prefix) &&
                !DIRECT_OTP_PREFIX_REGEX.containsMatchIn(prefix)

        val blocked =
            CURRENCY_PREFIX_REGEX.containsMatchIn(prefix) ||
                CARD_MASK_PREFIX_REGEX.containsMatchIn(prefix) ||
                isYearToken ||
                isExplicitNonOtpId

        return if (blocked) {
            -1
        } else {
            var score = BASE_OTP_SCORE
            if (digits.length == PREFERRED_OTP_LENGTH) score += SIX_DIGIT_OTP_BONUS
            if (DIRECT_OTP_PREFIX_REGEX.containsMatchIn(prefix)) score += DIRECT_PREFIX_OTP_BONUS
            if (DIRECT_OTP_SUFFIX_REGEX.containsMatchIn(suffix)) score += DIRECT_SUFFIX_OTP_BONUS
            score
        }
    }

    private fun extractMapsAction(
        body: String,
        urls: List<UrlSpan>,
    ): DesktopContextualAction? {
        val mapsUrl = urls.firstOrNull { isMapsUrl(it.url) }
        val coordMatch = if (mapsUrl == null) COORD_REGEX.find(body) else null
        return when {
            mapsUrl != null ->
                DesktopContextualAction(
                    type = DesktopContextualActionType.OPEN_MAPS,
                    label = "Open Maps",
                    primaryValue = mapsUrl.url,
                    payload = mapOf("query" to mapsUrl.url, "url" to mapsUrl.url),
                )
            coordMatch != null -> {
                val lat = coordMatch.groupValues[1]
                val lng = coordMatch.groupValues[2]
                DesktopContextualAction(
                    type = DesktopContextualActionType.OPEN_MAPS,
                    label = "Open Maps",
                    primaryValue = "$lat, $lng",
                    payload =
                        mapOf(
                            "query" to "$lat,$lng",
                            "url" to "https://www.openstreetmap.org/?mlat=$lat&mlon=$lng#map=16/$lat/$lng",
                        ),
                )
            }
            else -> {
                val addressCandidate =
                    EXPLICIT_ADDRESS_LINE_REGEX.find(body)?.groupValues?.getOrNull(1)?.trim()
                        ?: STREET_ADDRESS_REGEX.find(body)?.value?.trim()
                val cleanedAddress = addressCandidate?.trim()?.trimEnd('.', ',', ';').orEmpty()
                if (cleanedAddress.length < MIN_ADDRESS_LENGTH) {
                    null
                } else {
                    val encoded = URLEncoder.encode(cleanedAddress, StandardCharsets.UTF_8)
                    DesktopContextualAction(
                        type = DesktopContextualActionType.OPEN_MAPS,
                        label = "Open Maps",
                        primaryValue = cleanedAddress,
                        payload =
                            mapOf(
                                "query" to cleanedAddress,
                                "url" to "https://www.google.com/maps/search/?api=1&query=$encoded",
                            ),
                    )
                }
            }
        }
    }

    private fun extractContactAction(
        body: String,
        sender: String,
        direction: String,
        hasOtp: Boolean,
    ): DesktopContextualAction? {
        val phones =
            if (hasPhoneCandidateDigits(body)) {
                PHONE_REGEX
                    .findAll(body)
                    .map { it.value.trim() }
                    .filter(::isValidPhoneCandidate)
                    .toList()
            } else {
                emptyList()
            }
        val emails =
            if (body.contains('@')) {
                EMAIL_REGEX.findAll(body).map { it.value.trim() }.toList()
            } else {
                emptyList()
            }
        if (phones.isEmpty() && emails.isEmpty()) return null

        val structuredName = STRUCTURED_NAME_REGEX.find(body)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val company = STRUCTURED_COMPANY_REGEX.find(body)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val phraseMatch = CONTACT_PHRASE_REGEX.find(body)
        val phraseName =
            phraseMatch
                ?.groupValues
                ?.asSequence()
                ?.drop(1)
                ?.firstOrNull { it.isNotBlank() }
                ?.trim()
                .orEmpty()
        val inlineName =
            if (structuredName.isBlank() && phraseName.isBlank()) {
                INLINE_NAME_BEFORE_CONTACT_REGEX
                    .find(body)
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.trim()
                    .orEmpty()
            } else {
                ""
            }

        val hasExplicitContactIntent =
            structuredName.isNotBlank() ||
                phraseMatch != null ||
                (inlineName.isNotBlank() && !hasOtp) ||
                (
                    direction == ChatDirection.INCOMING &&
                        !hasOtp &&
                        phones.isNotEmpty() &&
                        body.contains("contact", ignoreCase = true)
                )

        if (!hasExplicitContactIntent) return null

        val resolvedName =
            structuredName
                .ifBlank { phraseName }
                .ifBlank { inlineName }
                .ifBlank {
                    sender
                        .takeIf {
                            it.isNotBlank() &&
                                !it.equals("You", ignoreCase = true) &&
                                !it.equals("System", ignoreCase = true)
                        }.orEmpty()
                }
        val primaryPhone = phones.firstOrNull().orEmpty()
        val primaryEmail = emails.firstOrNull().orEmpty()
        val label =
            if (resolvedName.isNotBlank()) {
                "Save ${resolvedName.take(MAX_CONTACT_LABEL_NAME_LEN)}"
            } else {
                "Save Contact"
            }

        return DesktopContextualAction(
            type = DesktopContextualActionType.SAVE_CONTACT,
            label = label,
            primaryValue = primaryPhone.ifBlank { primaryEmail },
            payload =
                buildMap {
                    if (resolvedName.isNotBlank()) put("name", resolvedName)
                    if (primaryPhone.isNotBlank()) put("phone", primaryPhone)
                    if (primaryEmail.isNotBlank()) put("email", primaryEmail)
                    if (company.isNotBlank()) put("company", company)
                },
        )
    }

    private fun extractFallbackCalendarAction(body: String): DesktopContextualAction? {
        if (!EVENT_CUE_REGEX.containsMatchIn(body)) return null
        val match = FALLBACK_DATE_TIME_REGEX.find(body) ?: return null
        val snippet = match.value.trim()
        val millis = parseBestEffortMillis(snippet)
        val suggestedTitle =
            body
                .lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotBlank() }
                ?.take(MAX_CALENDAR_TITLE_LEN)
                .orEmpty()
                .ifBlank { "Event" }
        return DesktopContextualAction(
            type = DesktopContextualActionType.ADD_CALENDAR_EVENT,
            label = "Add Event",
            primaryValue = snippet,
            payload =
                buildMap {
                    put("title", suggestedTitle)
                    put("description", body)
                    put("dateText", snippet)
                    if (millis != null && millis > 0L) {
                        put("beginMillis", millis.toString())
                    }
                },
        )
    }

    private fun extractOpenLinkAction(urls: List<UrlSpan>): DesktopContextualAction? {
        val nonMapUrl = urls.firstOrNull { !isMapsUrl(it.url) } ?: return null
        val host =
            runCatching { URI(nonMapUrl.url).host.orEmpty().removePrefix("www.") }
                .getOrDefault("")
        return DesktopContextualAction(
            type = DesktopContextualActionType.OPEN_LINK,
            label = if (host.isNotBlank()) "Open $host" else "Open Link",
            primaryValue = nonMapUrl.url,
            payload =
                buildMap {
                    put("url", nonMapUrl.url)
                    if (host.isNotBlank()) put("host", host)
                },
        )
    }

    private fun isMapsUrl(rawUrl: String): Boolean {
        val lower = rawUrl.lowercase(Locale.ROOT)
        val parsed = if (lower.startsWith("geo:")) null else runCatching { URI(rawUrl) }.getOrNull()
        val host = parsed?.host?.lowercase(Locale.ROOT).orEmpty()
        val path = parsed?.path?.lowercase(Locale.ROOT).orEmpty()
        return lower.startsWith("geo:") ||
            host in MAPS_HOSTS ||
            (host.contains("google.") && (path.startsWith("/maps") || host.startsWith("maps."))) ||
            (host == "goo.gl" && path.startsWith("/maps"))
    }

    private fun overlapsAny(
        candidate: IntRange,
        excluded: List<IntRange>,
    ): Boolean = excluded.any { candidate.first <= it.last && candidate.last >= it.first }

    private fun parseBestEffortMillis(rawDate: String): Long? {
        val patterns =
            listOf(
                "yyyy-MM-dd HH:mm",
                "yyyy-MM-dd 'at' HH:mm",
                "yyyy-MM-dd",
            )
        val trimmedDate = rawDate.trim()
        return patterns.firstNotNullOfOrNull { pattern ->
            runCatching {
                SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }.parse(trimmedDate)
            }.getOrNull()?.let { parsed ->
                if (pattern == "yyyy-MM-dd") {
                    Calendar
                        .getInstance()
                        .apply {
                            time = parsed
                            set(Calendar.HOUR_OF_DAY, DEFAULT_EVENT_HOUR)
                            set(Calendar.MINUTE, 0)
                        }.timeInMillis
                } else {
                    parsed.time
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DesktopContextualActionsRow(
    actions: List<DesktopContextualAction>,
    isOutgoing: Boolean,
    isDark: Boolean,
    onActionClick: (DesktopContextualAction) -> Unit,
) {
    if (actions.isEmpty()) return

    val chipBackground =
        if (isOutgoing) {
            lerp(
                MaterialTheme.colorScheme.primaryContainer,
                MaterialTheme.colorScheme.surface,
                if (isDark) 0.22f else 0.62f,
            )
        } else if (isDark) {
            lerp(
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.surface,
                0.30f,
            )
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }
    val borderColor = MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.38f else 0.28f)

    FlowRow(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 1.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        actions.forEach { action ->
            val icon =
                when (action.type) {
                    DesktopContextualActionType.COPY_OTP -> Icons.Default.ContentCopy
                    DesktopContextualActionType.OPEN_MAPS -> Icons.Default.Place
                    DesktopContextualActionType.SAVE_CONTACT -> Icons.Default.PersonAdd
                    DesktopContextualActionType.ADD_CALENDAR_EVENT -> Icons.Default.Event
                    DesktopContextualActionType.OPEN_LINK -> Icons.AutoMirrored.Filled.OpenInNew
                }
            val shape = RoundedCornerShape(999.dp)
            Surface(
                shape = shape,
                color = chipBackground,
                border = BorderStroke(0.75.dp, borderColor),
                modifier =
                    Modifier
                        .clip(shape)
                        .clickable { onActionClick(action) },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = action.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

internal fun executeDesktopContextualAction(
    action: DesktopContextualAction,
    onCopyText: (text: String, notice: String) -> Unit,
    onNotice: (String) -> Unit,
) {
    when (action.type) {
        DesktopContextualActionType.COPY_OTP -> {
            val otp = action.payload["otp"].orEmpty().ifBlank { action.primaryValue }
            onCopyText(otp, "OTP copied: $otp")
        }
        DesktopContextualActionType.OPEN_LINK -> {
            val url = action.payload["url"].orEmpty().ifBlank { action.primaryValue }
            if (!openDesktopSafeBrowserUrl(url)) {
                onCopyText(url, "Link copied")
            }
        }
        DesktopContextualActionType.OPEN_MAPS -> {
            val url = action.payload["url"].orEmpty().ifBlank { action.primaryValue }
            if (!openDesktopSafeBrowserUrl(url)) {
                onCopyText(action.primaryValue, "Location copied")
            }
        }
        DesktopContextualActionType.SAVE_CONTACT -> {
            val saved = saveDesktopContextualContactVcf(action.payload)
            if (saved) {
                onNotice("Contact saved (.vcf)")
            } else {
                onCopyText(action.primaryValue, "Contact info copied")
            }
        }
        DesktopContextualActionType.ADD_CALENDAR_EVENT -> {
            val opened = openDesktopCalendarIcs(action.payload)
            if (opened) {
                onNotice("Opened event in Calendar")
            } else {
                onCopyText(action.primaryValue, "Event details copied")
            }
        }
    }
}

internal fun openDesktopSafeBrowserUrl(rawUrl: String): Boolean {
    val trimmed = rawUrl.trim()
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
    if (scheme != "http" && scheme != "https") return false
    return runCatching {
        if (Desktop.isDesktopSupported()) {
            Desktop.getDesktop().browse(uri)
            true
        } else {
            false
        }
    }.getOrDefault(false)
}

internal fun openDesktopMailTo(email: String): Boolean {
    val clean = email.trim()
    if (clean.isBlank()) return false
    return runCatching {
        if (Desktop.isDesktopSupported()) {
            Desktop.getDesktop().mail(URI("mailto:$clean"))
            true
        } else {
            false
        }
    }.getOrDefault(false)
}

private fun saveDesktopContextualContactVcf(payload: Map<String, String>): Boolean {
    val name = payload["name"].orEmpty().ifBlank { "Contact" }
    val phone = payload["phone"].orEmpty()
    val email = payload["email"].orEmpty()
    val company = payload["company"].orEmpty()
    val vcard =
        buildString {
            appendLine("BEGIN:VCARD")
            appendLine("VERSION:3.0")
            appendLine("FN:$name")
            if (company.isNotBlank()) appendLine("ORG:$company")
            if (phone.isNotBlank()) appendLine("TEL:$phone")
            if (email.isNotBlank()) appendLine("EMAIL:$email")
            appendLine("END:VCARD")
        }
    val safeName = name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
    val dialog =
        FileDialog(null as Frame?, "Save Contact", FileDialog.SAVE).apply {
            file = "$safeName.vcf"
            isVisible = true
        }
    val dir = dialog.directory ?: return false
    val chosen = dialog.file ?: return false
    return runCatching {
        File(dir, chosen).writeText(vcard)
        true
    }.getOrDefault(false)
}

private fun openDesktopCalendarIcs(payload: Map<String, String>): Boolean {
    val title = payload["title"].orEmpty().ifBlank { "Event" }.replace("\n", " ")
    val description = payload["description"].orEmpty().replace("\r", "").replace("\n", "\\n")
    val startMs = payload["beginMillis"]?.toLongOrNull() ?: (System.currentTimeMillis() + 3_600_000L)
    val endMs = startMs + 3_600_000L
    val fmt = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    val ics =
        buildString {
            appendLine("BEGIN:VCALENDAR")
            appendLine("VERSION:2.0")
            appendLine("PRODID:-//ZopHop//Desktop//EN")
            appendLine("BEGIN:VEVENT")
            appendLine("UID:${System.currentTimeMillis()}@zophop.desktop")
            appendLine("DTSTAMP:${fmt.format(Date())}")
            appendLine("DTSTART:${fmt.format(Date(startMs))}")
            appendLine("DTEND:${fmt.format(Date(endMs))}")
            appendLine("SUMMARY:$title")
            appendLine("DESCRIPTION:$description")
            appendLine("END:VEVENT")
            appendLine("END:VCALENDAR")
        }
    return runCatching {
        val tempFile = File.createTempFile("zophop_event_", ".ics")
        tempFile.deleteOnExit()
        tempFile.writeText(ics)
        if (Desktop.isDesktopSupported()) {
            Desktop.getDesktop().open(tempFile)
            true
        } else {
            false
        }
    }.getOrDefault(false)
}
