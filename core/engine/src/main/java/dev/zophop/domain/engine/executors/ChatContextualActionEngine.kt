package dev.zophop.domain.engine.executors

import android.content.Context
import android.os.Build
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextClassifier
import android.view.textclassifier.TextLinks
import dev.zophop.data.ChatDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

enum class ChatContextualActionType(
    val priority: Int,
) {
    COPY_OTP(priority = 0),
    OPEN_MAPS(priority = 1),
    SAVE_CONTACT(priority = 2),
    ADD_CALENDAR_EVENT(priority = 3),
    OPEN_LINK(priority = 4),
}

data class ChatContextualAction(
    val type: ChatContextualActionType,
    val label: String,
    val primaryValue: String,
    val payload: Map<String, String> = emptyMap(),
)

/**
 * Play-Services-free, 100% offline contextual action extractor combining deterministic
 * domain rules (OTPs, coordinates, Maps links, contact sharing) with AOSP [TextClassifier].
 */
@Suppress("TooManyFunctions")
object ChatContextualActionEngine {
    private const val TEXT_CLASSIFIER_TIMEOUT_MS = 450L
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
    private const val MAX_OS_CLASSIFIER_TEXT_LENGTH = 512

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

    private val URL_REGEX = Regex("""\bhttps?://[^\s<>"{}|\\^`\[\]]+""", RegexOption.IGNORE_CASE)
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

    private val EMAIL_REGEX =
        Regex("""(?<![A-Za-z0-9._%+-])[A-Za-z0-9._%+-]{1,64}+@[A-Za-z0-9.-]{1,253}\.[A-Za-z]{2,24}""")
    private val PHONE_REGEX =
        Regex("""(?<![\w.@:/])(?:\+\d[\d\s().-]{5,18}\d|\(?\d{2,5}\)?[\s.-]\d{2,5}(?:[\s.-]\d{2,6}){1,4}|[1-9]\d{9})(?![\w.@:/])""")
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

    fun extractFastActions(
        body: String,
        sender: String = "",
        topic: String = "",
        workflowName: String = "",
        direction: String = ChatDirection.INCOMING,
        maxActions: Int = MAX_CONTEXTUAL_ACTIONS_DEFAULT,
    ): List<ChatContextualAction> {
        val trimmed = body.trim()
        if (trimmed.length < MIN_BODY_LENGTH) return emptyList()

        val urls = extractUrls(trimmed)
        val actions = mutableListOf<ChatContextualAction>()

        extractOtpAction(
            body = trimmed,
            topic = topic,
            workflowName = workflowName,
            urls = urls,
        )?.let(actions::add)

        extractMapsAction(
            body = trimmed,
            urls = urls,
            classifierAddresses = emptyList(),
        )?.let(actions::add)

        extractContactAction(
            body = trimmed,
            sender = sender,
            direction = direction,
            hasOtp = actions.any { it.type == ChatContextualActionType.COPY_OTP },
        )?.let(actions::add)

        extractFallbackCalendarAction(trimmed)?.let(actions::add)

        extractOpenLinkAction(urls)?.let(actions::add)

        return finalizeActions(actions, maxActions)
    }

    fun mayNeedOsClassifier(
        body: String,
        fastActions: List<ChatContextualAction>? = null,
    ): Boolean {
        val trimmed = body.trim()
        if (trimmed.length < MIN_BODY_LENGTH || trimmed.length > MAX_OS_CLASSIFIER_TEXT_LENGTH) return false
        val hasMaps = fastActions?.any { it.type == ChatContextualActionType.OPEN_MAPS } == true
        val hasCalendar = fastActions?.any { it.type == ChatContextualActionType.ADD_CALENDAR_EVENT } == true
        val needsAddressLookup =
            !hasMaps &&
                trimmed.length >= MIN_ADDRESS_LENGTH &&
                ((trimmed.any { it.isDigit() } && trimmed.contains(' ')) || trimmed.contains(','))
        val needsCalendarLookup = !hasCalendar && EVENT_CUE_REGEX.containsMatchIn(trimmed)
        return needsAddressLookup || needsCalendarLookup
    }

    suspend fun extractContextualActions(
        context: Context,
        body: String,
        sender: String = "",
        topic: String = "",
        workflowName: String = "",
        direction: String = ChatDirection.INCOMING,
        maxActions: Int = MAX_CONTEXTUAL_ACTIONS_DEFAULT,
    ): List<ChatContextualAction> =
        withContext(Dispatchers.Default) {
            val trimmed = body.trim()
            if (trimmed.length < MIN_BODY_LENGTH) return@withContext emptyList()

            val urls = extractUrls(trimmed)
            val fastActions =
                extractFastActions(
                    body = trimmed,
                    sender = sender,
                    topic = topic,
                    workflowName = workflowName,
                    direction = direction,
                    maxActions = maxActions,
                ).toMutableList()

            val hasMaps = fastActions.any { it.type == ChatContextualActionType.OPEN_MAPS }
            val hasCalendar = fastActions.any { it.type == ChatContextualActionType.ADD_CALENDAR_EVENT }
            val needsOsClassifier = mayNeedOsClassifier(trimmed, fastActions)
            val osEntities =
                if (needsOsClassifier && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    withTimeoutOrNull(TEXT_CLASSIFIER_TIMEOUT_MS.milliseconds) {
                        classifyWithOsTextClassifier(context, trimmed)
                    }
                } else {
                    null
                }

            if (osEntities != null) {
                if (!hasMaps && osEntities.addresses.isNotEmpty()) {
                    extractMapsAction(
                        body = trimmed,
                        urls = urls,
                        classifierAddresses = osEntities.addresses,
                    )?.let(fastActions::add)
                }
                if (!hasCalendar && osEntities.dateTexts.isNotEmpty() && EVENT_CUE_REGEX.containsMatchIn(trimmed)) {
                    buildCalendarAction(
                        body = trimmed,
                        dateSnippet = osEntities.dateTexts.first(),
                        beginMillis = parseBestEffortMillis(osEntities.dateTexts.first()),
                    ).let(fastActions::add)
                }
            }

            finalizeActions(fastActions, maxActions)
        }

    private fun finalizeActions(
        raw: List<ChatContextualAction>,
        maxActions: Int,
    ): List<ChatContextualAction> {
        val dedupedByType = LinkedHashMap<ChatContextualActionType, ChatContextualAction>()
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
    ): ChatContextualAction? {
        val googleMatch = GOOGLE_OTP_REGEX.find(body)
        if (googleMatch != null) {
            val code = googleMatch.groupValues[1]
            return ChatContextualAction(
                type = ChatContextualActionType.COPY_OTP,
                label = "Copy OTP $code",
                primaryValue = code,
                payload = mapOf("otp" to code),
            )
        }

        val metaText = "$topic $workflowName"
        val hasOtpCue =
            OTP_CONTEXT_REGEX.containsMatchIn(body) ||
                OTP_CONTEXT_REGEX.containsMatchIn(metaText)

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
            if (!hasOtpCue) {
                null
            } else {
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
            }

        return best?.let {
            ChatContextualAction(
                type = ChatContextualActionType.COPY_OTP,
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
        classifierAddresses: List<String>,
    ): ChatContextualAction? {
        val mapsUrl = urls.firstOrNull { isMapsUrl(it.url) }
        val coordMatch = if (mapsUrl == null) COORD_REGEX.find(body) else null
        return when {
            mapsUrl != null ->
                ChatContextualAction(
                    type = ChatContextualActionType.OPEN_MAPS,
                    label = "Open Maps",
                    primaryValue = mapsUrl.url,
                    payload =
                        mapOf(
                            "query" to mapsUrl.url,
                            "geoUri" to mapsUrl.url,
                        ),
                )
            coordMatch != null -> {
                val lat = coordMatch.groupValues[1]
                val lng = coordMatch.groupValues[2]
                ChatContextualAction(
                    type = ChatContextualActionType.OPEN_MAPS,
                    label = "Open Maps",
                    primaryValue = "$lat, $lng",
                    payload =
                        mapOf(
                            "query" to "$lat,$lng",
                            "geoUri" to "geo:$lat,$lng?q=$lat,$lng",
                        ),
                )
            }
            else -> {
                val addressCandidate =
                    classifierAddresses.firstOrNull { it.length >= MIN_ADDRESS_LENGTH }
                        ?: EXPLICIT_ADDRESS_LINE_REGEX.find(body)?.groupValues?.getOrNull(1)?.trim()
                        ?: STREET_ADDRESS_REGEX.find(body)?.value?.trim()
                val cleanedAddress = addressCandidate?.trim()?.trimEnd('.', ',', ';').orEmpty()
                if (cleanedAddress.length < MIN_ADDRESS_LENGTH) {
                    null
                } else {
                    val encodedAddress = URLEncoder.encode(cleanedAddress, "UTF-8").replace("+", "%20")
                    ChatContextualAction(
                        type = ChatContextualActionType.OPEN_MAPS,
                        label = "Open Maps",
                        primaryValue = cleanedAddress,
                        payload =
                            mapOf(
                                "query" to cleanedAddress,
                                "geoUri" to "geo:0,0?q=$encodedAddress",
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
    ): ChatContextualAction? {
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
                (direction == ChatDirection.INCOMING &&
                    !hasOtp &&
                    phones.isNotEmpty() &&
                    body.contains("contact", ignoreCase = true))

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

        return if (!hasExplicitContactIntent) {
            null
        } else {
            ChatContextualAction(
                type = ChatContextualActionType.SAVE_CONTACT,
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
    }

    private fun extractFallbackCalendarAction(body: String): ChatContextualAction? {
        if (!EVENT_CUE_REGEX.containsMatchIn(body)) return null
        val match = FALLBACK_DATE_TIME_REGEX.find(body) ?: return null
        val snippet = match.value.trim()
        val millis = parseBestEffortMillis(snippet)
        return buildCalendarAction(body = body, dateSnippet = snippet, beginMillis = millis)
    }

    private fun buildCalendarAction(
        body: String,
        dateSnippet: String,
        beginMillis: Long?,
    ): ChatContextualAction {
        val suggestedTitle =
            body
                .lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotBlank() }
                ?.take(MAX_CALENDAR_TITLE_LEN)
                .orEmpty()
                .ifBlank { "Event" }
        return ChatContextualAction(
            type = ChatContextualActionType.ADD_CALENDAR_EVENT,
            label = "Add Event",
            primaryValue = dateSnippet,
            payload =
                buildMap {
                    put("title", suggestedTitle)
                    put("description", body)
                    put("dateText", dateSnippet)
                    if (beginMillis != null && beginMillis > 0L) {
                        put("beginMillis", beginMillis.toString())
                    }
                },
        )
    }

    private fun extractOpenLinkAction(urls: List<UrlSpan>): ChatContextualAction? {
        val nonMapUrl = urls.firstOrNull { !isMapsUrl(it.url) } ?: return null
        val host =
            runCatching { URI(nonMapUrl.url).host.orEmpty().removePrefix("www.") }
                .getOrDefault("")
        return ChatContextualAction(
            type = ChatContextualActionType.OPEN_LINK,
            label = "Open Link",
            primaryValue = nonMapUrl.url,
            payload =
                buildMap {
                    put("url", nonMapUrl.url)
                    if (host.isNotBlank()) put("host", host)
                },
        )
    }

    private data class UrlSpan(
        val url: String,
        val start: Int,
        val end: Int,
    )

    private fun extractUrls(body: String): List<UrlSpan> =
        URL_REGEX
            .findAll(body)
            .map { match ->
                val cleaned = match.value.trimEnd('.', ',', ';', ')', ']')
                UrlSpan(cleaned, match.range.first, match.range.first + cleaned.length)
            }.toList()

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

    private fun hasPhoneCandidateDigits(body: String): Boolean {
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
                "MMM d, yyyy HH:mm",
                "MMM d, yyyy",
            )
        val trimmedDate = rawDate.trim()
        return patterns.firstNotNullOfOrNull { pattern ->
            runCatching {
                SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }.parse(trimmedDate)
            }.getOrNull()?.let { parsed -> resolvePatternMillis(pattern, parsed) }
        }
    }

    private fun resolvePatternMillis(
        pattern: String,
        parsed: java.util.Date,
    ): Long =
        if (pattern == "yyyy-MM-dd" || pattern == "MMM d, yyyy") {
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

    private data class OsClassifierEntities(
        val addresses: List<String> = emptyList(),
        val dateTexts: List<String> = emptyList(),
    )

    private fun classifyWithOsTextClassifier(
        context: Context,
        text: String,
    ): OsClassifierEntities {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return OsClassifierEntities()
        return runCatching {
            val manager =
                context.getSystemService(TextClassificationManager::class.java)
                    ?: return OsClassifierEntities()
            val classifier = manager.textClassifier
            val request =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val entityConfig =
                        TextClassifier.EntityConfig
                            .Builder()
                            .setIncludedTypes(
                                listOf(
                                    TextClassifier.TYPE_ADDRESS,
                                    TextClassifier.TYPE_DATE,
                                    TextClassifier.TYPE_DATE_TIME,
                                ),
                            ).build()
                    TextLinks.Request
                        .Builder(text)
                        .setEntityConfig(entityConfig)
                        .build()
                } else {
                    TextLinks.Request
                        .Builder(text)
                        .build()
                }
            val links = classifier.generateLinks(request)
            val addresses = mutableListOf<String>()
            val dates = mutableListOf<String>()
            for (link in links.links) {
                val start = link.start.coerceIn(0, text.length)
                val end = link.end.coerceIn(start, text.length)
                if (end <= start) continue
                val slice = text.substring(start, end).trim()
                if (slice.isBlank()) continue
                var bestType = ""
                var bestScore = -1f
                for (idx in 0 until link.entityCount) {
                    val entityType = link.getEntity(idx)
                    val score = link.getConfidenceScore(entityType)
                    if (score > bestScore) {
                        bestScore = score
                        bestType = entityType
                    }
                }
                when (bestType) {
                    TextClassifier.TYPE_ADDRESS -> addresses.add(slice)
                    TextClassifier.TYPE_DATE, TextClassifier.TYPE_DATE_TIME -> dates.add(slice)
                }
            }
            OsClassifierEntities(addresses = addresses, dateTexts = dates)
        }.getOrDefault(OsClassifierEntities())
    }
}
