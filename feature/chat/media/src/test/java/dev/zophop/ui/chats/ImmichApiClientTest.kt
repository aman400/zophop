package dev.zophop.ui.chats

import com.sun.net.httpserver.HttpServer
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress

class ImmichApiClientTest {
    private lateinit var server: HttpServer
    private var baseUrl: String = ""

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun urlSecurity_allowsHttpsAndLocalhost_allowsTailscaleOnlyInDebug() {
        assertEquals(
            "https://photos.example.com",
            ImmichUrlSecurity.normalizeAndValidate("https://photos.example.com/", allowDebugHttp = false),
        )
        assertEquals(
            "http://127.0.0.1:2283",
            ImmichUrlSecurity.normalizeAndValidate("http://127.0.0.1:2283/", allowDebugHttp = false),
        )
        assertNull(ImmichUrlSecurity.normalizeAndValidate("http://100.64.0.13:2283", allowDebugHttp = false))
        assertEquals(
            "http://100.64.0.13:2283",
            ImmichUrlSecurity.normalizeAndValidate("http://100.64.0.13:2283/", allowDebugHttp = true),
        )
        assertEquals(
            "http://immich.tailnet.ts.net:2283",
            ImmichUrlSecurity.normalizeAndValidate("http://immich.tailnet.ts.net:2283", allowDebugHttp = true),
        )
        assertNull(ImmichUrlSecurity.normalizeAndValidate("http://photos.example.com", allowDebugHttp = true))
    }

    @Test
    fun resolveConfig_selectsPreferredImmichCredential() {
        val creds =
            listOf(
                Credential(
                    id = "c1",
                    name = "Immich 1",
                    type = CredentialType.IMMICH_AUTH,
                    dataMap = mapOf("serverUrl" to "https://immich1.example.com", "apiKey" to "key1"),
                ),
                Credential(
                    id = "c2",
                    name = "Immich 2",
                    type = CredentialType.IMMICH_AUTH,
                    dataMap = mapOf("serverUrl" to "https://immich2.example.com", "apiKey" to "key2"),
                ),
            )
        val resolved = ImmichApiClient.resolveConfig(creds, preferredCredentialId = "c2")
        assertNotNull(resolved)
        assertEquals("https://immich2.example.com", resolved?.serverUrl)
        assertEquals("key2", resolved?.apiKey)
    }

    @Test
    fun verifyConnection_parsesUser() {
        server.createContext("/api/users/me") { exchange ->
            assertEquals("secret-key", exchange.requestHeaders.getFirst("x-api-key"))
            val body = """{"id":"u1","email":"alice@example.com","name":"Alice"}""".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        val res = ImmichApiClient.verifyConnection(baseUrl, "secret-key")
        assertTrue(res.isSuccess)
        assertEquals("Alice", res.getOrThrow().name)
        assertEquals("alice@example.com", res.getOrThrow().email)
    }

    @Test
    fun checkBulkUpload_parsesDuplicateAndAcceptResults() {
        server.createContext("/api/assets/bulk-upload-check") { exchange ->
            val reqText = exchange.requestBody.readBytes().toString(Charsets.UTF_8)
            assertTrue(reqText.contains("media_1"))
            assertTrue(reqText.contains("media_2"))
            val resp =
                """
                {
                  "results": [
                    {"id":"media_1","action":"reject","reason":"duplicate","assetId":"immich_1"},
                    {"id":"media_2","action":"accept","reason":"","assetId":""}
                  ]
                }
                """.trimIndent().toByteArray()
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        val res =
            ImmichApiClient.checkBulkUpload(
                serverUrl = baseUrl,
                apiKey = "secret-key",
                items =
                    listOf(
                        ImmichBulkCheckItem("media_1", "abc"),
                        ImmichBulkCheckItem("media_2", "def"),
                    ),
            )
        assertTrue(res.isSuccess)
        val list = res.getOrThrow()
        assertEquals(2, list.size)
        assertTrue(list[0].isDuplicate)
        assertEquals("immich_1", list[0].assetId)
        assertFalse(list[1].isDuplicate)
    }

    @Test
    fun uploadAsset_sendsMultipartAndParsesAssetId() {
        server.createContext("/api/assets") { exchange ->
            val reqBytes = exchange.requestBody.readBytes()
            val reqStr = reqBytes.toString(Charsets.UTF_8)
            assertTrue(reqStr.contains("zophop_m1"))
            assertTrue(reqStr.contains("photo.jpg"))
            val resp = """{"id":"new_asset_42","status":"created"}""".toByteArray()
            exchange.sendResponseHeaders(201, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        val tmp = File.createTempFile("immich_test_", ".jpg")
        try {
            tmp.writeBytes(byteArrayOf(1, 2, 3, 4))
            val res =
                ImmichApiClient.uploadAsset(
                    serverUrl = baseUrl,
                    apiKey = "secret-key",
                    file = tmp,
                    fileName = "photo.jpg",
                    mimeType = "image/jpeg",
                    deviceAssetId = "zophop_m1",
                )
            assertTrue(res.isSuccess)
            assertEquals("new_asset_42", res.getOrThrow().assetId)
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun formatDuration_supportsMillisecondsColonAndIsoFormats() {
        assertEquals("", ImmichApiClient.formatDuration(""))
        assertEquals("", ImmichApiClient.formatDuration("null"))
        assertEquals("", ImmichApiClient.formatDuration("0"))
        assertEquals("", ImmichApiClient.formatDuration("0:00:00.00000"))
        assertEquals("0:01", ImmichApiClient.formatDuration("400"))
        assertEquals("0:05", ImmichApiClient.formatDuration("5217"))
        assertEquals("1:05", ImmichApiClient.formatDuration("65000"))
        assertEquals("1:02:05", ImmichApiClient.formatDuration("3725000"))
        assertEquals("0:13", ImmichApiClient.formatDuration("0:00:12.600000"))
        assertEquals("2:04", ImmichApiClient.formatDuration("02:04"))
        assertEquals("1:02:03", ImmichApiClient.formatDuration("PT1H2M3S"))
        assertEquals("", ImmichApiClient.formatDuration("invalid"))
    }
}
