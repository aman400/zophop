package dev.zophop.core.ui

import android.content.Context
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme

fun resolveColorScheme(
    context: Context,
    palette: AppThemePalette,
    darkTheme: Boolean,
): ColorScheme {
    if (palette == AppThemePalette.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        return if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    return if (darkTheme) palette.darkColorScheme else palette.lightColorScheme
}

fun resolveUse24HourTime(
    timeFormat: AppTimeFormat,
    context: Context?,
): Boolean =
    resolveUse24HourTime(
        timeFormat = timeFormat,
        systemIs24Hour = context?.let { DateFormat.is24HourFormat(it) } ?: false,
    )
