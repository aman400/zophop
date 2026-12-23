package dev.zophop.core.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable

internal actual fun platformSupportsDynamicColor(): Boolean = false

@Composable
internal actual fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme? = null
