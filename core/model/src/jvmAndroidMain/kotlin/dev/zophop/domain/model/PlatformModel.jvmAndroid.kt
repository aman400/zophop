package dev.zophop.domain.model

import java.security.SecureRandom
import java.util.UUID

private val secureRandom = SecureRandom()

internal actual fun secureRandomInt(bound: Int): Int = secureRandom.nextInt(bound)

internal actual fun generateRandomUuid(): String = UUID.randomUUID().toString()

internal actual fun currentEpochMillis(): Long = System.currentTimeMillis()
