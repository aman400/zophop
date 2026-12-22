package dev.zophop.feature.chat.domain

import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970

internal actual fun chatDomainCurrentEpochMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()
