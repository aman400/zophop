package dev.zophop.feature.location.map

import android.content.Context
import dev.zophop.plugin.api.SharedHttpClient
import okhttp3.Cache
import org.maplibre.android.MapLibre
import org.maplibre.android.WellKnownTileServer
import org.maplibre.android.module.http.HttpRequestUtil
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Thread-safe one-time initializer for MapLibre Android SDK and its OkHttp disk cache + auth interceptor.
 */
object MapLibreInitializer {
    private const val TILE_CACHE_DIR = "maplibre_tiles"
    private const val TILE_CACHE_MAX_BYTES = 40L * 1024L * 1024L // 40 MB

    private val activeConfig = AtomicReference<MapLibreStyleConfig?>(null)

    @Volatile
    private var initialized = false

    fun ensureInitialized(
        context: Context,
        styleConfig: MapLibreStyleConfig? = null,
    ) {
        val appContext = context.applicationContext
        if (styleConfig != null) {
            activeConfig.set(styleConfig)
        }
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val cacheDir = File(appContext.cacheDir, TILE_CACHE_DIR)
            val okHttpClient =
                SharedHttpClient.newBuilder()
                    .cache(Cache(cacheDir, TILE_CACHE_MAX_BYTES))
                    .connectTimeout(15, TimeUnit.SECONDS)
                    .readTimeout(20, TimeUnit.SECONDS)
                    .addInterceptor { chain ->
                        val request = chain.request()
                        val config = activeConfig.get()
                        if (config == null || !shouldAttachAuth(request.url, config)) {
                            return@addInterceptor chain.proceed(request)
                        }
                        val builder = request.newBuilder()
                        if (config.headers.isNotEmpty()) {
                            config.headers.forEach { (k, v) ->
                                if (k.isNotBlank() && v.isNotBlank()) {
                                    builder.header(k, v)
                                }
                            }
                        }
                        if (config.apiKey.isNotBlank()) {
                            when (config.authMode) {
                                MapLibreStyleResolver.AUTH_MODE_BEARER_HEADER -> {
                                    builder.header("Authorization", "Bearer ${config.apiKey}")
                                }
                                MapLibreStyleResolver.AUTH_MODE_QUERY_PARAM -> {
                                    val paramName =
                                        config.keyParamName.ifBlank { MapLibreStyleResolver.DEFAULT_KEY_PARAM }
                                    if (request.url.queryParameter(paramName) == null) {
                                        val newUrl =
                                            request.url.newBuilder()
                                                .addQueryParameter(paramName, config.apiKey)
                                                .build()
                                        builder.url(newUrl)
                                    }
                                }
                            }
                        }
                        chain.proceed(builder.build())
                    }
                    .build()
            MapLibre.getInstance(appContext, null, WellKnownTileServer.MapLibre)
            HttpRequestUtil.setOkHttpClient(okHttpClient)
            initialized = true
        }
    }

    internal fun shouldAttachAuth(
        requestUrl: okhttp3.HttpUrl,
        config: MapLibreStyleConfig,
    ): Boolean {
        val targetHost = config.styleHost() ?: return false
        if (!requestUrl.isHttps) return false
        val host = requestUrl.host.lowercase()
        return host == targetHost || host.endsWith(".$targetHost")
    }

    fun updateActiveConfig(config: MapLibreStyleConfig) {
        activeConfig.set(config)
    }
}
