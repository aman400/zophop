package dev.zophop.feature.location.map

import dev.zophop.data.AppSettings
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class MapLibreStyleConfig(
    val styleUrl: String,
    val apiKey: String = "",
    val authMode: String = MapLibreStyleResolver.AUTH_MODE_QUERY_PARAM,
    val keyParamName: String = MapLibreStyleResolver.DEFAULT_KEY_PARAM,
    val headers: Map<String, String> = emptyMap(),
) {
    /**
     * Returns [styleUrl] with query-param API key attached when [authMode] is [MapLibreStyleResolver.AUTH_MODE_QUERY_PARAM].
     */
    fun effectiveStyleUrl(): String {
        if (authMode != MapLibreStyleResolver.AUTH_MODE_QUERY_PARAM || apiKey.isBlank()) {
            return styleUrl
        }
        val paramName = keyParamName.ifBlank { MapLibreStyleResolver.DEFAULT_KEY_PARAM }
        val encodedName = URLEncoder.encode(paramName, StandardCharsets.UTF_8.name())
        val encodedValue = URLEncoder.encode(apiKey, StandardCharsets.UTF_8.name())
        if (styleUrl.contains("$encodedName=") || styleUrl.contains("$paramName=")) {
            return styleUrl
        }
        val separator = if ('?' in styleUrl) '&' else '?'
        return "$styleUrl$separator$encodedName=$encodedValue"
    }

    fun styleHost(): String? =
        runCatching { URI(styleUrl).host?.lowercase() }.getOrNull()
}

object MapLibreStyleResolver {
    const val DEFAULT_STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"
    const val AUTH_MODE_QUERY_PARAM = "QUERY_PARAM"
    const val AUTH_MODE_BEARER_HEADER = "BEARER_HEADER"
    const val DEFAULT_KEY_PARAM = "key"

    fun resolve(
        settings: AppSettings,
        credential: Credential?,
    ): MapLibreStyleConfig {
        val inlineStyleUrl = settings.mapLibreStyleUrl.trim().takeIf { it.isNotBlank() }
        if (credential == null) {
            return MapLibreStyleConfig(styleUrl = inlineStyleUrl ?: DEFAULT_STYLE_URL)
        }
        return when (credential.type) {
            CredentialType.MAPLIBRE_STYLE -> {
                val styleUrl =
                    credential.dataMap["styleUrl"]?.trim()?.takeIf { it.isNotBlank() }
                        ?: inlineStyleUrl
                        ?: DEFAULT_STYLE_URL
                val apiKey = credential.dataMap["apiKey"]?.trim().orEmpty()
                val authMode =
                    credential.dataMap["authMode"]?.trim()?.takeIf { it.isNotBlank() }
                        ?: AUTH_MODE_QUERY_PARAM
                val keyParamName =
                    credential.dataMap["keyParamName"]?.trim()?.takeIf { it.isNotBlank() }
                        ?: DEFAULT_KEY_PARAM
                MapLibreStyleConfig(
                    styleUrl = styleUrl,
                    apiKey = apiKey,
                    authMode = authMode,
                    keyParamName = keyParamName,
                )
            }
            CredentialType.BEARER_TOKEN -> {
                MapLibreStyleConfig(
                    styleUrl = inlineStyleUrl ?: DEFAULT_STYLE_URL,
                    apiKey = credential.dataMap["token"]?.trim().orEmpty(),
                    authMode = AUTH_MODE_BEARER_HEADER,
                )
            }
            CredentialType.HEADER_SET -> {
                MapLibreStyleConfig(
                    styleUrl = inlineStyleUrl ?: DEFAULT_STYLE_URL,
                    headers = credential.dataMap.filterKeys { it.isNotBlank() },
                )
            }
            else -> MapLibreStyleConfig(styleUrl = inlineStyleUrl ?: DEFAULT_STYLE_URL)
        }
    }
}
