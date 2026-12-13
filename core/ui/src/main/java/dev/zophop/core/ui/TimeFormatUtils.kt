package dev.zophop.core.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun resolveUse24HourTime(
    timeFormat: AppTimeFormat,
    context: Context? = null,
): Boolean =
    when (timeFormat) {
        AppTimeFormat.HOUR_12 -> false
        AppTimeFormat.HOUR_24 -> true
        AppTimeFormat.SYSTEM -> context?.let { DateFormat.is24HourFormat(it) } ?: false
    }

@Composable
fun rememberUse24HourTime(): Boolean {
    val timeFormat = LocalAppTimeFormat.current
    val context = LocalContext.current
    return resolveUse24HourTime(timeFormat = timeFormat, context = context)
}

private val cachedDateFormats =
    object : ThreadLocal<MutableMap<String, SimpleDateFormat>>() {
        override fun initialValue(): MutableMap<String, SimpleDateFormat> = HashMap(8)
    }

fun formatWithCachedPattern(
    epochMillis: Long,
    pattern: String,
    locale: Locale = Locale.getDefault(),
): String {
    if (epochMillis <= 0L) return ""
    val key = "$pattern|${locale.toLanguageTag()}"
    val map = cachedDateFormats.get() ?: HashMap<String, SimpleDateFormat>(8).also { cachedDateFormats.set(it) }
    val formatter = map.getOrPut(key) { SimpleDateFormat(pattern, locale) }
    return formatter.format(Date(epochMillis))
}

fun formatClockTime(
    epochMillis: Long,
    use24Hour: Boolean = false,
    includeSeconds: Boolean = false,
    locale: Locale = Locale.getDefault(),
): String {
    if (epochMillis <= 0L) return ""
    val pattern =
        when {
            use24Hour && includeSeconds -> "HH:mm:ss"
            use24Hour -> "HH:mm"
            includeSeconds -> "h:mm:ss a"
            else -> "h:mm a"
        }
    return formatWithCachedPattern(epochMillis, pattern, locale)
}

fun formatShortDateTime(
    epochMillis: Long,
    use24Hour: Boolean = false,
    includeSeconds: Boolean = true,
    twoDigitDay: Boolean = false,
    locale: Locale = Locale.getDefault(),
): String {
    if (epochMillis <= 0L) return ""
    val dayPattern = if (twoDigitDay) "dd" else "d"
    val timePattern =
        when {
            use24Hour && includeSeconds -> "HH:mm:ss"
            use24Hour -> "HH:mm"
            includeSeconds -> "h:mm:ss a"
            else -> "h:mm a"
        }
    return formatWithCachedPattern(epochMillis, "MMM $dayPattern, $timePattern", locale)
}

fun formatFullDateTime(
    epochMillis: Long,
    use24Hour: Boolean = false,
    includeSeconds: Boolean = true,
    separator: String = " • ",
    locale: Locale = Locale.getDefault(),
): String {
    if (epochMillis <= 0L) return ""
    val timePattern =
        when {
            use24Hour && includeSeconds -> "HH:mm:ss"
            use24Hour -> "HH:mm"
            includeSeconds -> "h:mm:ss a"
            else -> "h:mm a"
        }
    return formatWithCachedPattern(epochMillis, "MMM d, yyyy$separator$timePattern", locale)
}
