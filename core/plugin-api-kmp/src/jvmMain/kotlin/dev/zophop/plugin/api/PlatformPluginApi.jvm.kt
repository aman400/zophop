package dev.zophop.plugin.api

actual interface PlatformParcelable

actual annotation class CommonParcelize

actual interface PlatformParceler<T>

actual annotation class CommonTypeParceler<T, P : PlatformParceler<in T>>

actual object StringPairParceler : PlatformParceler<Pair<String, String>>

actual abstract class PlatformContext
