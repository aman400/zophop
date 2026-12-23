package dev.zophop.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

internal expect val ioDispatcher: CoroutineDispatcher

internal expect fun currentEpochMillis(): Long

internal expect fun randomUuid(): String

internal expect fun secureRandomBytes(size: Int): ByteArray

internal expect fun sha256Bytes(input: ByteArray): ByteArray

@OptIn(ExperimentalEncodingApi::class)
internal fun base64Encode(bytes: ByteArray): String = Base64.encode(bytes)

@OptIn(ExperimentalEncodingApi::class)
internal fun base64Decode(encoded: String): ByteArray = Base64.decode(encoded)

internal fun sha256Hex(input: ByteArray): String {
    val digest = sha256Bytes(input)
    val hexChars = "0123456789abcdef"
    return buildString(digest.size * 2) {
        for (byte in digest) {
            val v = byte.toInt() and 0xFF
            append(hexChars[v ushr 4])
            append(hexChars[v and 0x0F])
        }
    }
}

internal expect fun platformCreateSynchronizedLock(): Any

internal expect inline fun <T> platformSynchronized(
    lock: Any,
    block: () -> T,
): T
