package dev.zophop.feature.location

import dev.zophop.data.AppSettings
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.feature.location.map.MapLibreStyleResolver
import org.junit.Assert.assertEquals
import org.junit.Test

class MapLibreStyleResolverTest {
    @Test
    fun `resolve uses default OpenFreeMap style when unconfigured`() {
        val config = MapLibreStyleResolver.resolve(AppSettings(), null)
        assertEquals(MapLibreStyleResolver.DEFAULT_STYLE_URL, config.styleUrl)
        assertEquals(MapLibreStyleResolver.DEFAULT_STYLE_URL, config.effectiveStyleUrl())
    }

    @Test
    fun `resolve uses inline style url when no credential is selected`() {
        val settings = AppSettings(mapLibreStyleUrl = "https://example.com/style.json")
        val config = MapLibreStyleResolver.resolve(settings, null)
        assertEquals("https://example.com/style.json", config.styleUrl)
        assertEquals("https://example.com/style.json", config.effectiveStyleUrl())
    }

    @Test
    fun `resolve attaches query param api key for MAPLIBRE_STYLE credential`() {
        val cred =
            Credential(
                id = "cred-1",
                name = "MapTiler",
                type = CredentialType.MAPLIBRE_STYLE,
                dataMap =
                    mapOf(
                        "styleUrl" to "https://api.maptiler.com/maps/streets-v2/style.json",
                        "apiKey" to "secret123",
                        "authMode" to "QUERY_PARAM",
                        "keyParamName" to "key",
                    ),
            )
        val config = MapLibreStyleResolver.resolve(AppSettings(), cred)
        assertEquals(
            "https://api.maptiler.com/maps/streets-v2/style.json?key=secret123",
            config.effectiveStyleUrl(),
        )
    }

    @Test
    fun `resolve uses bearer header mode for BEARER_TOKEN credential`() {
        val cred =
            Credential(
                id = "cred-2",
                name = "Bearer Style",
                type = CredentialType.BEARER_TOKEN,
                dataMap = mapOf("token" to "tok_abc"),
            )
        val settings = AppSettings(mapLibreStyleUrl = "https://tiles.example.com/style.json")
        val config = MapLibreStyleResolver.resolve(settings, cred)
        assertEquals("https://tiles.example.com/style.json", config.effectiveStyleUrl())
        assertEquals("tok_abc", config.apiKey)
        assertEquals(MapLibreStyleResolver.AUTH_MODE_BEARER_HEADER, config.authMode)
    }

    @Test
    fun `shouldAttachAuth requires valid matching https host`() {
        val validConfig =
            dev.zophop.feature.location.map.MapLibreStyleConfig(
                styleUrl = "https://api.maptiler.com/maps/streets-v2/style.json",
                apiKey = "secret",
            )
        val invalidConfig =
            dev.zophop.feature.location.map.MapLibreStyleConfig(
                styleUrl = "not a valid uri",
                apiKey = "secret",
            )
        val matchingUrl = "https://tiles.api.maptiler.com/v4/1/2/3.pbf".let { okhttp3.HttpUrl.Companion.run { it.toHttpUrl() } }
        val cleartextUrl = "http://api.maptiler.com/style.json".let { okhttp3.HttpUrl.Companion.run { it.toHttpUrl() } }
        val otherHostUrl = "https://evil.example.com/style.json".let { okhttp3.HttpUrl.Companion.run { it.toHttpUrl() } }

        org.junit.Assert.assertTrue(
            dev.zophop.feature.location.map.MapLibreInitializer.shouldAttachAuth(matchingUrl, validConfig),
        )
        org.junit.Assert.assertFalse(
            dev.zophop.feature.location.map.MapLibreInitializer.shouldAttachAuth(cleartextUrl, validConfig),
        )
        org.junit.Assert.assertFalse(
            dev.zophop.feature.location.map.MapLibreInitializer.shouldAttachAuth(otherHostUrl, validConfig),
        )
        org.junit.Assert.assertFalse(
            dev.zophop.feature.location.map.MapLibreInitializer.shouldAttachAuth(otherHostUrl, invalidConfig),
        )
    }
}
