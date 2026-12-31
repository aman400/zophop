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
import dev.zophop.domain.engine.ContextualAction
import dev.zophop.domain.engine.ContextualActionExtractor
import dev.zophop.domain.engine.ContextualActionType
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

typealias DesktopContextualActionType = ContextualActionType
typealias DesktopContextualAction = ContextualAction

/**
 * Desktop wrapper delegating contextual action extraction to KMP [ContextualActionExtractor].
 */
object DesktopContextualActionEngine {
    fun extractActionsCached(
        message: ChatMessageEntity,
        displayBody: String,
    ): List<DesktopContextualAction> =
        ContextualActionExtractor.extractActionsCached(
            message = message,
            displayBody = displayBody,
        )

    fun extractFastActions(
        body: String,
        sender: String = "",
        topic: String = "",
        workflowName: String = "",
        direction: String = ChatDirection.INCOMING,
        maxActions: Int = ContextualActionExtractor.MAX_CONTEXTUAL_ACTIONS_DEFAULT,
    ): List<DesktopContextualAction> =
        ContextualActionExtractor.extractFastActions(
            body = body,
            sender = sender,
            topic = topic,
            workflowName = workflowName,
            direction = direction,
            maxActions = maxActions,
        )

    val EMAIL_REGEX: Regex get() = ContextualActionExtractor.EMAIL_REGEX
    val PHONE_REGEX: Regex get() = ContextualActionExtractor.PHONE_REGEX

    fun extractUrls(body: String): List<ContextualActionExtractor.UrlSpan> =
        ContextualActionExtractor.extractUrls(body)

    fun hasPhoneCandidateDigits(body: String): Boolean =
        ContextualActionExtractor.hasPhoneCandidateDigits(body)

    internal fun isValidPhoneCandidate(candidate: String): Boolean =
        ContextualActionExtractor.isValidPhoneCandidate(candidate)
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
            val url = resolveDesktopMapsUrl(action)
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

private fun resolveDesktopMapsUrl(action: DesktopContextualAction): String {
    val explicitUrl = action.payload["url"].orEmpty().trim()
    if (explicitUrl.startsWith("http://", ignoreCase = true) || explicitUrl.startsWith("https://", ignoreCase = true)) {
        return explicitUrl
    }
    val geoUri = action.payload["geoUri"].orEmpty().trim()
    if (geoUri.startsWith("http://", ignoreCase = true) || geoUri.startsWith("https://", ignoreCase = true)) {
        return geoUri
    }
    val query = action.payload["query"].orEmpty().ifBlank { action.primaryValue }.trim()
    val coordParts = query.split(',')
    if (coordParts.size == 2) {
        val lat = coordParts[0].trim().toDoubleOrNull()
        val lng = coordParts[1].trim().toDoubleOrNull()
        if (lat != null && lng != null) {
            return "https://www.openstreetmap.org/?mlat=$lat&mlon=$lng#map=16/$lat/$lng"
        }
    }
    val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name()).replace("+", "%20")
    return "https://www.openstreetmap.org/search?query=$encoded"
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
