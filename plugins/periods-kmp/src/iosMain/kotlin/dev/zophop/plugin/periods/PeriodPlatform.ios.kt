package dev.zophop.plugin.periods

import platform.Foundation.NSDate
import platform.Foundation.NSTimeZone
import platform.Foundation.localTimeZone
import platform.Foundation.secondsFromGMT
import platform.Foundation.timeIntervalSince1970

internal actual fun periodCurrentEpochMillis(): Long =
    (NSDate().timeIntervalSince1970 * 1000.0).toLong()

internal actual fun periodCurrentTimeZoneOffsetSeconds(): Int =
    NSTimeZone.localTimeZone.secondsFromGMT.toInt()
