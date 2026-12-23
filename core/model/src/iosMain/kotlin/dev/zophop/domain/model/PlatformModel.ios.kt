package dev.zophop.domain.model

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSDate
import platform.Foundation.NSUUID
import platform.Foundation.timeIntervalSince1970
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault

@OptIn(ExperimentalForeignApi::class)
internal actual fun secureRandomInt(bound: Int): Int {
    require(bound > 0) { "bound must be positive: $bound" }
    val uBound = bound.toUInt()
    val limit = UInt.MAX_VALUE - (UInt.MAX_VALUE % uBound)
    val bytes = ByteArray(4)
    while (true) {
        val status =
            bytes.usePinned { pinned ->
                SecRandomCopyBytes(kSecRandomDefault, bytes.size.toULong(), pinned.addressOf(0))
            }
        check(status == errSecSuccess) { "SecRandomCopyBytes failed with status $status" }
        val value =
            ((bytes[0].toUInt() and 0xFFu) shl 24) or
                ((bytes[1].toUInt() and 0xFFu) shl 16) or
                ((bytes[2].toUInt() and 0xFFu) shl 8) or
                (bytes[3].toUInt() and 0xFFu)
        if (value < limit) {
            return (value % uBound).toInt()
        }
    }
}

internal actual fun generateRandomUuid(): String = NSUUID().UUIDString().lowercase()

internal actual fun currentEpochMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()
