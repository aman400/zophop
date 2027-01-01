package dev.zophop.plugin.api

import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

internal actual fun createThreadSafeStringAnyMap(initial: Map<String, Any>): MutableMap<String, Any> =
    ConcurrentHashMap(initial)

internal actual fun threadSafeSnapshot(map: MutableMap<String, Any>): Map<String, Any> = HashMap(map)

internal actual fun urlEncodeUtf8(value: String): String =
    try {
        URLEncoder.encode(value, Charsets.UTF_8.name())
    } catch (_: Exception) {
        value
    }

internal actual fun miniAppCurrentEpochMillis(): Long = System.currentTimeMillis()
