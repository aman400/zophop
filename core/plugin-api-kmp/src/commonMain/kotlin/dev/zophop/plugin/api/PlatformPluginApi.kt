package dev.zophop.plugin.api

expect interface PlatformParcelable

expect annotation class CommonParcelize()

expect interface PlatformParceler<T>

expect annotation class CommonTypeParceler<T, P : PlatformParceler<in T>>()

expect object StringPairParceler : PlatformParceler<Pair<String, String>>

expect abstract class PlatformContext

internal expect fun createThreadSafeStringAnyMap(initial: Map<String, Any>): MutableMap<String, Any>

internal expect fun threadSafeSnapshot(map: MutableMap<String, Any>): Map<String, Any>

internal expect fun urlEncodeUtf8(value: String): String

internal expect fun miniAppCurrentEpochMillis(): Long
