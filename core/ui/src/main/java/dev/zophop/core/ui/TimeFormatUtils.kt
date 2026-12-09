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
    return SimpleDateFormat(pattern, locale).format(Date(epochMillis))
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
    return SimpleDateFormat("MMM $dayPattern, $timePattern", locale).format(Date(epochMillis))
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
    return SimpleDateFormat("MMM d, yyyy$separator$timePattern", locale).format(Date(epochMillis))
}
