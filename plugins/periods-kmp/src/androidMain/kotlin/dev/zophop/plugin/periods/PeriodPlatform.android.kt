package dev.zophop.plugin.periods

import java.util.TimeZone

internal actual fun periodCurrentEpochMillis(): Long = System.currentTimeMillis()

internal actual fun periodCurrentTimeZoneOffsetSeconds(): Int =
    TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000
