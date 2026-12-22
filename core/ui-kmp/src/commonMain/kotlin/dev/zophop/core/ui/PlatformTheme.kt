package dev.zophop.core.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable

internal expect fun platformSupportsDynamicColor(): Boolean

@Composable
internal expect fun platformDynamicColorScheme(darkTheme: Boolean): ColorScheme?
