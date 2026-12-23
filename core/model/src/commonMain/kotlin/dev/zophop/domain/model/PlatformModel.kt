package dev.zophop.domain.model

internal expect fun secureRandomInt(bound: Int): Int

internal expect fun generateRandomUuid(): String

internal expect fun currentEpochMillis(): Long
