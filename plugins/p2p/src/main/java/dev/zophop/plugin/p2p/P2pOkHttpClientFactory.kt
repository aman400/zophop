package dev.zophop.plugin.p2p

import dev.zophop.plugin.api.UrlSecurityValidator
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object P2pOkHttpClientFactory {
    private const val DEFAULT_TIMEOUT_SECONDS = 10L

    fun createPinnedClient(
        pinSha256: String,
        previousPinSha256: String = "",
        timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS,
    ): OkHttpClient {
        val allowedPins =
            listOf(pinSha256, previousPinSha256)
                .map { P2pCrypto.normalizePin(it) }
                .filter { it.isNotBlank() }
                .toSet()

        val (sslContext, trustManager) = P2pCrypto.createPinnedSslContext(allowedPins)
        val clampedTimeout = timeoutSeconds.coerceIn(2L, 60L)

        return OkHttpClient
            .Builder()
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .hostnameVerifier(P2pCrypto.createPinnedHostnameVerifier())
            .dns(UrlSecurityValidator.createSsrfDns { true })
            .addNetworkInterceptor(UrlSecurityValidator.createSsrfNetworkInterceptor { true })
            .connectTimeout(clampedTimeout, TimeUnit.SECONDS)
            .readTimeout(clampedTimeout, TimeUnit.SECONDS)
            .writeTimeout(clampedTimeout, TimeUnit.SECONDS)
            .build()
    }
}
