package dev.zophop.plugin.p2p

import dev.zophop.plugin.api.UrlSecurityValidator
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object P2pOkHttpClientFactory {
    private const val DEFAULT_TIMEOUT_SECONDS = 10L
    private const val DEFAULT_CONNECT_TIMEOUT_SECONDS = 3L
    private const val MAX_IDLE_CONNECTIONS = 16
    private const val KEEP_ALIVE_MINUTES = 2L
    private const val MAX_CACHED_CLIENTS = 32

    private data class ClientCacheKey(
        val allowedPins: Set<String>,
        val connectTimeoutSeconds: Long,
        val ioTimeoutSeconds: Long,
    )

    private val sharedConnectionPool = ConnectionPool(MAX_IDLE_CONNECTIONS, KEEP_ALIVE_MINUTES, TimeUnit.MINUTES)
    private val baseClient: OkHttpClient by lazy {
        OkHttpClient
            .Builder()
            .connectionPool(sharedConnectionPool)
            .hostnameVerifier(P2pCrypto.createPinnedHostnameVerifier())
            .dns(UrlSecurityValidator.createSsrfDns { true })
            .addNetworkInterceptor(UrlSecurityValidator.createSsrfNetworkInterceptor { true })
            .retryOnConnectionFailure(true)
            .build()
    }
    private val clientCache = ConcurrentHashMap<ClientCacheKey, OkHttpClient>()

    fun createPinnedClient(
        pinSha256: String,
        previousPinSha256: String = "",
        timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS,
        connectTimeoutSeconds: Long = minOf(timeoutSeconds.coerceIn(2L, 60L), DEFAULT_CONNECT_TIMEOUT_SECONDS),
    ): OkHttpClient {
        val allowedPins =
            listOf(pinSha256, previousPinSha256)
                .map { P2pCrypto.normalizePin(it) }
                .filter { it.isNotBlank() }
                .toSet()

        val clampedIoTimeout = timeoutSeconds.coerceIn(2L, 60L)
        val clampedConnectTimeout = connectTimeoutSeconds.coerceIn(1L, clampedIoTimeout)
        val key =
            ClientCacheKey(
                allowedPins = allowedPins,
                connectTimeoutSeconds = clampedConnectTimeout,
                ioTimeoutSeconds = clampedIoTimeout,
            )

        clientCache[key]?.let { return it }

        val (sslContext, trustManager) = P2pCrypto.createPinnedSslContext(allowedPins)
        val built =
            baseClient
                .newBuilder()
                .sslSocketFactory(sslContext.socketFactory, trustManager)
                .connectTimeout(clampedConnectTimeout, TimeUnit.SECONDS)
                .readTimeout(clampedIoTimeout, TimeUnit.SECONDS)
                .writeTimeout(clampedIoTimeout, TimeUnit.SECONDS)
                .build()

        if (clientCache.size >= MAX_CACHED_CLIENTS) {
            clientCache.clear()
        }
        return clientCache.putIfAbsent(key, built) ?: built
    }
}
