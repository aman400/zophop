package dev.zophop.plugin.api

import okhttp3.OkHttpClient

/**
 * Process-wide shared base [OkHttpClient] so all feature modules and workers reuse
 * the same [okhttp3.ConnectionPool], [okhttp3.Dispatcher] thread pool, and TLS session cache.
 * Call [newBuilder] when per-caller timeouts, caches, or interceptors are required.
 */
object SharedHttpClient {
    val baseClient: OkHttpClient by lazy { OkHttpClient() }

    fun newBuilder(): OkHttpClient.Builder = baseClient.newBuilder()
}
