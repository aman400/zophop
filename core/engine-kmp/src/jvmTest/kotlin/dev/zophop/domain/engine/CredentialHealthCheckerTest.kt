package dev.zophop.domain.engine

import com.sun.net.httpserver.HttpServer
import dev.zophop.domain.model.CredentialType
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress

class CredentialHealthCheckerTest {
    private lateinit var server: HttpServer
    private lateinit var baseUrl: String

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/users/me") { ex ->
            val body = """{"id":"u1","name":"Alice","email":"alice@example.com"}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/v1/me") { ex ->
            val body = """{"handle":"@alice","storageBackend":"s3"}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/v1/health") { ex ->
            val body = """{"healthy":true}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.createContext("/health") { ex ->
            val body = """{"status":"ok"}""".toByteArray()
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun checkHealth_verifiesSupportedCredentialTypes() =
        runTest {
            val immich =
                CredentialHealthChecker.checkHealth(
                    CredentialType.IMMICH_AUTH,
                    mapOf("serverUrl" to baseUrl, "apiKey" to "key"),
                )
            assertTrue(immich.getOrThrow().contains("Alice"))

            val blob =
                CredentialHealthChecker.checkHealth(
                    CredentialType.BLOB_AUTH,
                    mapOf("serverUrl" to baseUrl, "token" to "tok"),
                )
            assertTrue(blob.getOrThrow().contains("@alice"))

            val ntfy =
                CredentialHealthChecker.checkHealth(
                    CredentialType.NTFY_AUTH,
                    mapOf("serverUrl" to baseUrl),
                )
            assertTrue(ntfy.getOrThrow().contains("healthy"))

            val gotify =
                CredentialHealthChecker.checkHealth(
                    CredentialType.GOTIFY_AUTH,
                    mapOf("serverUrl" to baseUrl, "appToken" to "tok"),
                )
            assertTrue(gotify.getOrThrow().contains("healthy"))

            val relay =
                CredentialHealthChecker.checkHealth(
                    CredentialType.RELAY_AUTH,
                    mapOf("relayUrl" to baseUrl.replace("http://", "ws://")),
                )
            assertTrue(relay.getOrThrow().contains("Relay reachable"))
        }
}
