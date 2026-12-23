package dev.zophop.data

import dev.whyoleg.cryptography.CryptographyProvider
import dev.whyoleg.cryptography.algorithms.SHA256
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import platform.Foundation.NSDate
import platform.Foundation.NSLock
import platform.Foundation.NSUUID
import platform.Foundation.timeIntervalSince1970
import platform.Security.SecRandomCopyBytes
import platform.Security.errSecSuccess
import platform.Security.kSecRandomDefault

internal actual val ioDispatcher: CoroutineDispatcher = Dispatchers.IO

internal actual fun currentEpochMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

internal actual fun randomUuid(): String = NSUUID().UUIDString().lowercase()

@OptIn(ExperimentalForeignApi::class)
internal actual fun secureRandomBytes(size: Int): ByteArray {
    val bytes = ByteArray(size)
    if (size == 0) return bytes
    val status =
        bytes.usePinned { pinned ->
            SecRandomCopyBytes(kSecRandomDefault, size.toULong(), pinned.addressOf(0))
        }
    check(status == errSecSuccess) { "SecRandomCopyBytes failed with status $status" }
    return bytes
}

internal actual fun sha256Bytes(input: ByteArray): ByteArray {
    val hasher = CryptographyProvider.Default.get(SHA256).hasher()
    return hasher.hashBlocking(input)
}

internal actual fun platformCreateSynchronizedLock(): Any = NSLock()

internal actual inline fun <T> platformSynchronized(
    lock: Any,
    block: () -> T,
): T {
    val nsLock = lock as NSLock
    nsLock.lock()
    return try {
        block()
    } finally {
        nsLock.unlock()
    }
}
