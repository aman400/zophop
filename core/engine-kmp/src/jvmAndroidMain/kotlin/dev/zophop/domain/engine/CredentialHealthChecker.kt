package dev.zophop.domain.engine

import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.optString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonObject
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocketFactory

data class CredentialHealthcheckReport(
    val ok: Boolean,
    val summary: String,
    val logs: List<String>,
    val latencyMs: Long,
)

/**
 * Shared connection/healthcheck probe for service credentials across Android and Desktop.
 */
object CredentialHealthChecker {
    private val defaultClient: OkHttpClient by lazy {
        OkHttpClient
            .Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    val SUPPORTED_TYPES: Set<String> =
        setOf(
            CredentialType.BLOB_AUTH,
            CredentialType.IMMICH_AUTH,
            CredentialType.NTFY_AUTH,
            CredentialType.GOTIFY_AUTH,
            CredentialType.RELAY_AUTH,
            CredentialType.MAPLIBRE_STYLE,
            CredentialType.TELEGRAM_AUTH,
            CredentialType.TELEGRAM_BOT,
            CredentialType.SMTP_AUTH,
        )

    fun supportsHealthcheck(type: String): Boolean =
        SUPPORTED_TYPES.any { it.equals(type, ignoreCase = true) }

    suspend fun checkHealth(
        type: String,
        dataMap: Map<String, String>,
        httpClient: OkHttpClient = defaultClient,
    ): Result<String> {
        val report = checkHealthWithLogs(type, dataMap, httpClient)
        return if (report.ok) {
            Result.success(report.summary)
        } else {
            Result.failure(IllegalStateException(report.summary))
        }
    }

    suspend fun checkHealthWithLogs(
        type: String,
        dataMap: Map<String, String>,
        httpClient: OkHttpClient = defaultClient,
        onLog: ((String) -> Unit)? = null,
    ): CredentialHealthcheckReport =
        withContext(Dispatchers.IO) {
            val startMs = System.currentTimeMillis()
            val logs = mutableListOf<String>()

            fun log(msg: String) {
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
                val line = "[+${elapsed}ms] $msg"
                synchronized(logs) {
                    logs += line
                }
                onLog?.invoke(line)
            }
            log("Starting healthcheck for ${type.uppercase(Locale.ROOT)}")
            val res =
                runCatching {
                    val intercepted =
                        dev.zophop.domain.engine.plugin.EnginePipelines.executeCredentialHealthChain(
                            request =
                                dev.zophop.domain.engine.plugin.CredentialHealthRequest(
                                    credential =
                                        dev.zophop.domain.model.Credential(
                                            id = "",
                                            name = type,
                                            type = type,
                                            dataMap = dataMap,
                                        ),
                                ),
                        ) {
                            dev.zophop.domain.engine.plugin.CredentialHealthProbeResult(handled = false)
                        }
                    if (intercepted.handled) {
                        if (intercepted.isHealthy) {
                            intercepted.message.ifBlank { "Healthy" }
                        } else {
                            throw IllegalStateException(intercepted.message.ifBlank { "Healthcheck failed" })
                        }
                    } else {
                        when (type.uppercase(Locale.ROOT)) {
                            CredentialType.IMMICH_AUTH -> checkImmich(dataMap, httpClient, ::log)
                            CredentialType.BLOB_AUTH -> checkZopHopServer(dataMap, httpClient, ::log)
                            CredentialType.NTFY_AUTH -> checkNtfy(dataMap, httpClient, ::log)
                            CredentialType.GOTIFY_AUTH -> checkGotify(dataMap, httpClient, ::log)
                            CredentialType.RELAY_AUTH -> checkRelay(dataMap, httpClient, ::log)
                            CredentialType.MAPLIBRE_STYLE -> checkMapLibreStyle(dataMap, httpClient, ::log)
                            CredentialType.TELEGRAM_AUTH, CredentialType.TELEGRAM_BOT -> checkTelegram(dataMap, httpClient, ::log)
                            CredentialType.SMTP_AUTH -> checkSmtp(dataMap, ::log)
                            "PING" -> checkPing(dataMap, ::log)
                            "HTTP", "HTTPS" -> checkGenericHttp(dataMap, httpClient, ::log)
                            else -> error("Healthcheck not supported for $type")
                        }
                    }
                }
            val totalMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
            res.fold(
                onSuccess = { summary ->
                    log("PASS: $summary (${totalMs}ms)")
                    CredentialHealthcheckReport(
                        ok = true,
                        summary = summary,
                        logs = logs.toList(),
                        latencyMs = totalMs,
                    )
                },
                onFailure = { err ->
                    val msg = err.message ?: err::class.simpleName ?: "Healthcheck failed"
                    log("FAIL: $msg (${totalMs}ms)")
                    CredentialHealthcheckReport(
                        ok = false,
                        summary = msg,
                        logs = logs.toList(),
                        latencyMs = totalMs,
                    )
                },
            )
        }

    private fun checkImmich(
        dataMap: Map<String, String>,
        httpClient: OkHttpClient,
        log: (String) -> Unit,
    ): String {
        val baseUrl = normalizeHttpUrl(dataMap["serverUrl"].orEmpty())
        val apiKey = firstNonBlank(dataMap, "apiKey", "token")
        if (apiKey.isBlank()) error("API key is required")
        val target = "$baseUrl/api/users/me"
        log("GET $target (x-api-key: ***)")
        val req =
            Request
                .Builder()
                .url(target)
                .addHeader("x-api-key", apiKey)
                .addHeader("Accept", "application/json")
                .get()
                .build()
        httpClient.newCall(req).execute().use { resp ->
            log("HTTP ${resp.code} ${resp.message}".trim())
            if (!resp.isSuccessful) error("Immich returned HTTP ${resp.code}")
            val json = AppJson.parseToJsonElement(resp.body.string()).jsonObject
            val who = json.optString("name").ifBlank { json.optString("email") }.ifBlank { "Connected" }
            return "Connected as $who"
        }
    }

    private fun checkZopHopServer(
        dataMap: Map<String, String>,
        httpClient: OkHttpClient,
        log: (String) -> Unit,
    ): String {
        val baseUrl = normalizeHttpUrl(firstNonBlank(dataMap, "serverUrl", "baseUrl", "url"))
        val token = firstNonBlank(dataMap, "token", "authToken", "apiKey")
        if (token.isNotBlank()) {
            for (path in listOf("/backup/v1/server-info", "/v1/me")) {
                val infoUrl = "$baseUrl$path"
                log("GET $infoUrl (Bearer ***)")
                val infoReq =
                    Request
                        .Builder()
                        .url(infoUrl)
                        .addHeader("Authorization", "Bearer $token")
                        .addHeader("X-Server-Token", token)
                        .addHeader("Accept", "application/json")
                        .get()
                        .build()
                httpClient.newCall(infoReq).execute().use { resp ->
                    log("HTTP ${resp.code} ${resp.message}".trim())
                    if (resp.isSuccessful) {
                        val json = runCatching { AppJson.parseToJsonElement(resp.body.string()).jsonObject }.getOrNull()
                        val handle = json?.optString("handle").orEmpty()
                        val backend =
                            json?.optString("storageBackend").orEmpty()
                                .ifBlank { json?.optString("backupStorageBackend").orEmpty() }
                                .uppercase(Locale.ROOT)
                        return buildString {
                            append("Connected")
                            if (handle.isNotBlank()) append(" ($handle)")
                            if (backend.isNotBlank()) append(" • Backend: $backend")
                        }
                    }
                    if (resp.code == 401 || resp.code == 403) {
                        error("Server rejected token (HTTP ${resp.code})")
                    }
                }
            }
        }
        val healthUrl = "$baseUrl/health"
        log("GET $healthUrl")
        val healthReq =
            Request
                .Builder()
                .url(healthUrl)
                .apply { if (token.isNotBlank()) addHeader("Authorization", "Bearer $token") }
                .get()
                .build()
        httpClient.newCall(healthReq).execute().use { resp ->
            log("HTTP ${resp.code} ${resp.message}".trim())
            if (!resp.isSuccessful) error("Server healthcheck failed (HTTP ${resp.code})")
            return "ZopHop server healthy (HTTP ${resp.code})"
        }
    }

    private fun checkNtfy(
        dataMap: Map<String, String>,
        httpClient: OkHttpClient,
        log: (String) -> Unit,
    ): String {
        val baseUrl = normalizeHttpUrl(firstNonBlank(dataMap, "serverUrl", "baseUrl", "url"))
        val token = firstNonBlank(dataMap, "token", "accessToken", "authToken")
        val username = dataMap["username"].orEmpty().trim()
        val password = dataMap["password"].orEmpty()
        val healthUrl = "$baseUrl/v1/health"
        val authLabel =
            when {
                token.isNotBlank() -> "Bearer ***"
                username.isNotBlank() -> "Basic $username:***"
                else -> "None"
            }
        log("GET $healthUrl (Auth: $authLabel)")
        val reqBuilder =
            Request
                .Builder()
                .url(healthUrl)
                .addHeader("Accept", "application/json")
                .get()
        when {
            token.isNotBlank() -> reqBuilder.addHeader("Authorization", "Bearer $token")
            username.isNotBlank() -> reqBuilder.addHeader("Authorization", Credentials.basic(username, password))
        }
        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            log("HTTP ${resp.code} ${resp.message}".trim())
            if (!resp.isSuccessful) error("ntfy healthcheck failed (HTTP ${resp.code})")
            val json = runCatching { AppJson.parseToJsonElement(resp.body.string()).jsonObject }.getOrNull()
            val healthy = json?.get("healthy")?.toString()?.equals("true", ignoreCase = true) ?: true
            return if (healthy) "ntfy server healthy" else "ntfy server reported unhealthy"
        }
    }

    private fun checkGotify(
        dataMap: Map<String, String>,
        httpClient: OkHttpClient,
        log: (String) -> Unit,
    ): String {
        val baseUrl = normalizeHttpUrl(firstNonBlank(dataMap, "serverUrl", "baseUrl", "url"))
        val appToken = firstNonBlank(dataMap, "appToken", "token", "clientToken")
        val healthUrl = "$baseUrl/health"
        log("GET $healthUrl (X-Gotify-Key: ${if (appToken.isNotBlank()) "***" else "None"})")
        val req =
            Request
                .Builder()
                .url(healthUrl)
                .apply { if (appToken.isNotBlank()) addHeader("X-Gotify-Key", appToken) }
                .addHeader("Accept", "application/json")
                .get()
                .build()
        httpClient.newCall(req).execute().use { resp ->
            log("HTTP ${resp.code} ${resp.message}".trim())
            if (!resp.isSuccessful) error("Gotify healthcheck failed (HTTP ${resp.code})")
            return "Gotify server healthy"
        }
    }

    private val WSS_SCHEME_REGEX = Regex("^wss://", RegexOption.IGNORE_CASE)
    private val WS_SCHEME_REGEX = Regex("^ws://", RegexOption.IGNORE_CASE)

    private fun checkRelay(
        dataMap: Map<String, String>,
        httpClient: OkHttpClient,
        log: (String) -> Unit,
    ): String {
        val rawUrl = firstNonBlank(dataMap, "relayUrl", "serverUrl", "url")
        val httpUrl =
            rawUrl
                .trim()
                .replaceFirst(WSS_SCHEME_REGEX, "https://")
                .replaceFirst(WS_SCHEME_REGEX, "http://")
        val parsed = runCatching { URI(httpUrl) }.getOrNull() ?: error("Invalid relay URL")
        val scheme = parsed.scheme?.lowercase(Locale.ROOT) ?: error("Invalid relay URL")
        if (scheme != "http" && scheme != "https") error("Relay URL must use wss:// or https://")
        val origin =
            buildString {
                append(scheme)
                append("://")
                append(parsed.host ?: error("Invalid relay host"))
                if (parsed.port > 0) append(":${parsed.port}")
            }
        val token = firstNonBlank(dataMap, "token", "authToken")
        val healthUrl = "$origin/health"
        log("GET $healthUrl (Auth: ${if (token.isNotBlank()) "Bearer ***" else "None"})")
        val req =
            Request
                .Builder()
                .url(healthUrl)
                .apply { if (token.isNotBlank()) addHeader("Authorization", "Bearer $token") }
                .get()
                .build()
        httpClient.newCall(req).execute().use { resp ->
            log("HTTP ${resp.code} ${resp.message}".trim())
            if (resp.isSuccessful || resp.code == 404 || resp.code == 426) {
                return "Relay reachable (HTTP ${resp.code})"
            }
            error("Relay healthcheck failed (HTTP ${resp.code})")
        }
    }

    private fun checkTelegram(
        dataMap: Map<String, String>,
        httpClient: OkHttpClient,
        log: (String) -> Unit,
    ): String {
        val botToken = firstNonBlank(dataMap, "botToken", "token")
        if (botToken.isBlank()) error("Bot token is required")
        log("GET https://api.telegram.org/bot***/getMe")
        val req =
            Request
                .Builder()
                .url("https://api.telegram.org/bot$botToken/getMe")
                .addHeader("Accept", "application/json")
                .get()
                .build()
        httpClient.newCall(req).execute().use { resp ->
            log("HTTP ${resp.code} ${resp.message}".trim())
            if (!resp.isSuccessful) error("Telegram API returned HTTP ${resp.code}")
            val root = AppJson.parseToJsonElement(resp.body.string()).jsonObject
            val username = root["result"]?.jsonObject?.optString("username").orEmpty()
            return if (username.isNotBlank()) "Connected (@$username)" else "Telegram bot connected"
        }
    }

    private fun checkMapLibreStyle(
        dataMap: Map<String, String>,
        httpClient: OkHttpClient,
        log: (String) -> Unit,
    ): String {
        val styleUrl = normalizeHttpUrl(firstNonBlank(dataMap, "styleUrl", "url", "serverUrl"))
        val token = firstNonBlank(dataMap, "apiKey", "token")
        log("GET $styleUrl")
        val req =
            Request
                .Builder()
                .url(styleUrl)
                .apply { if (token.isNotBlank()) addHeader("Authorization", "Bearer $token") }
                .get()
                .build()
        httpClient.newCall(req).execute().use { resp ->
            log("HTTP ${resp.code} ${resp.message}".trim())
            if (!resp.isSuccessful) error("Style URL returned HTTP ${resp.code}")
            return "Map style reachable (HTTP ${resp.code})"
        }
    }

    private fun checkSmtp(
        dataMap: Map<String, String>,
        log: (String) -> Unit,
    ): String {
        val host = firstNonBlank(dataMap, "host", "smtpHost", "server")
        if (host.isBlank()) error("SMTP host is required")
        val port = dataMap["port"]?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 } ?: 587
        val useImplicitTls = port == 465 || dataMap["tls"]?.equals("true", ignoreCase = true) == true
        log("Resolving $host...")
        val addr = InetAddress.getByName(host)
        log("Resolved ${addr.hostAddress}; connecting TCP $host:$port (timeout 8s)")
        val plainSocket = Socket()
        plainSocket.connect(InetSocketAddress(addr, port), 8_000)
        val socket: Socket =
            if (useImplicitTls) {
                log("Starting implicit TLS handshake (port $port)...")
                val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
                (sslFactory.createSocket(plainSocket, host, port, true) as javax.net.ssl.SSLSocket).apply {
                    soTimeout = 5_000
                    startHandshake()
                    log("TLS handshake complete (${session.protocol} / ${session.cipherSuite})")
                }
            } else {
                plainSocket.apply { soTimeout = 5_000 }
            }

        socket.use { s ->
            val reader = BufferedReader(InputStreamReader(s.getInputStream()))
            val writer = s.getOutputStream().bufferedWriter()
            val greeting = runCatching { reader.readLine() }.getOrNull()
            if (!greeting.isNullOrBlank()) {
                log("< $greeting")
                runCatching {
                    writer.write("EHLO zophop.local\r\n")
                    writer.flush()
                    log("> EHLO zophop.local")
                    var lineCount = 0
                    while (lineCount < 12) {
                        val resp = reader.readLine() ?: break
                        log("< $resp")
                        lineCount++
                        if (resp.length >= 4 && resp[3] == ' ') break
                    }
                    writer.write("QUIT\r\n")
                    writer.flush()
                    log("> QUIT")
                }
            } else {
                log("TCP handshake succeeded (no banner within 5s)")
            }
        }
        return "SMTP reachable ($host:$port)"
    }

    private fun checkPing(
        dataMap: Map<String, String>,
        log: (String) -> Unit,
    ): String {
        val host = firstNonBlank(dataMap, "host", "server", "ip")
        if (host.isBlank()) error("Host is required for ping")
        val port = dataMap["port"]?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 }
        val count = dataMap["count"]?.trim()?.toIntOrNull()?.coerceIn(1, 10) ?: 4
        val addr = InetAddress.getByName(host)
        log("PING $host (${addr.hostAddress})${if (port != null) " port=$port" else ""}")
        var okCount = 0
        val rtts = mutableListOf<Long>()
        repeat(count) { idx ->
            val seq = idx + 1
            val t0 = System.currentTimeMillis()
            val reachable =
                if (port != null) {
                    runCatching {
                        Socket().use { it.connect(InetSocketAddress(addr, port), 3_000) }
                        true
                    }.getOrDefault(false)
                } else {
                    runCatching { addr.isReachable(3_000) }.getOrDefault(false)
                }
            val rtt = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            if (reachable) {
                okCount++
                rtts += rtt
                log("seq=$seq reachable from ${addr.hostAddress} time=${rtt}ms")
            } else {
                log("seq=$seq timeout after ${rtt}ms")
            }
        }
        if (okCount == 0) error("0/$count probes succeeded for $host")
        val avg = rtts.sum() / rtts.size
        return "$okCount/$count probes succeeded (avg ${avg}ms)"
    }

    private fun checkGenericHttp(
        dataMap: Map<String, String>,
        httpClient: OkHttpClient,
        log: (String) -> Unit,
    ): String {
        val url = normalizeHttpUrl(firstNonBlank(dataMap, "url", "serverUrl", "baseUrl"))
        val token = firstNonBlank(dataMap, "token", "authToken", "apiKey")
        log("GET $url (Auth: ${if (token.isNotBlank()) "Bearer ***" else "None"})")
        val req =
            Request
                .Builder()
                .url(url)
                .apply { if (token.isNotBlank()) addHeader("Authorization", "Bearer $token") }
                .get()
                .build()
        httpClient.newCall(req).execute().use { resp ->
            log("HTTP ${resp.code} ${resp.message}".trim())
            if (!resp.isSuccessful) error("HTTP ${resp.code} ${resp.message}".trim())
            return "HTTP ${resp.code} ${resp.message}".trim()
        }
    }

    private fun normalizeHttpUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        if (trimmed.isBlank()) error("Server URL is required")
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: error("Invalid server URL")
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        if ((scheme != "http" && scheme != "https") || uri.host.isNullOrBlank()) {
            error("Server URL must be a valid http(s) URL")
        }
        return trimmed
    }

    private fun firstNonBlank(
        dataMap: Map<String, String>,
        vararg keys: String,
    ): String = keys.firstNotNullOfOrNull { k -> dataMap[k]?.trim()?.takeIf { it.isNotBlank() } } ?: ""
}
