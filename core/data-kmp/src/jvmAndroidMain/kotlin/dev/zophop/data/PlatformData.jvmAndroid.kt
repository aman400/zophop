package dev.zophop.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

internal actual val ioDispatcher: CoroutineDispatcher = Dispatchers.IO

private val jvmSecureRandom = SecureRandom()

internal actual fun currentEpochMillis(): Long = System.currentTimeMillis()

internal actual fun randomUuid(): String = UUID.randomUUID().toString()

internal actual fun secureRandomBytes(size: Int): ByteArray =
    ByteArray(size).apply { jvmSecureRandom.nextBytes(this) }

internal actual fun sha256Bytes(input: ByteArray): ByteArray =
    MessageDigest.getInstance("SHA-256").digest(input)

internal actual fun platformCreateSynchronizedLock(): Any = Any()

internal actual inline fun <T> platformSynchronized(
    lock: Any,
    block: () -> T,
): T = kotlin.synchronized(lock, block)
