package dev.zophop.core.ui

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

@Composable
internal actual fun platformIs24HourFormat(): Boolean =
    DateFormat.is24HourFormat(LocalContext.current)
