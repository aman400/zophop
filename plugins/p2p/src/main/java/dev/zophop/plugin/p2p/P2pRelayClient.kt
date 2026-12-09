package dev.zophop.plugin.p2p

import android.util.Log
import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.api.UrlSecurityValidator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.milliseconds

data class P2pRelaySendOutcome(
    val isSuccess: Boolean,
    val deliveryStatus: String = "",
    val endpointUsed: String = "",
    val errorReason: String = "",
)

data class P2pRelayConnectionState(
    val isEnabled: Boolean = false,
    val isConnected: Boolean = false,
    val relayUrl: String = "",
    val lastError: String = "",
)

@Suppress("TooManyFunctions")
class P2pRelayClient(
    private val allowLoopbackEndpoints: Boolean = false,
    private val onInboundEnvelope: suspend (P2pEnvelope) -> Boolean = { false },
) {
    private val scopeExceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            Log.w(TAG, "Unhandled error in P2pRelayClient scope: ${throwable.message}", throwable)
        }
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob() + scopeExceptionHandler)
    private val _state = MutableStateFlow(P2pRelayConnectionState())
    val state: StateFlow<P2pRelayConnectionState> = _state.asStateFlow()

    private val lock = Any()
    private val generationCounter = AtomicLong(0L)
    private val reconnectAttempts = AtomicInteger(0)
    private val pendingAcks = ConcurrentHashMap<String, CompletableDeferred<P2pRelayFrame>>()
    private val inboundChannel =
        Channel<Pair<WebSocket, P2pEnvelope>>(
            capacity = INBOUND_CHANNEL_CAPACITY,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )

    init {
        scope.launch {
            for ((webSocket, envelope) in inboundChannel) {
                val accepted = runCatching { onInboundEnvelope(envelope) }.getOrDefault(false)
                if (accepted && envelope.messageId.isNotBlank()) {
                    val ackText =
                        AppJson.encodeToString(
                            P2pRelayFrame(
                                type = FRAME_ACK,
                                ackMessageId = envelope.messageId,
                                status = "ok",
                            ),
                        )
                    runCatching { webSocket.send(ackText) }
                }
            }
        }
    }

    @Volatile
    private var activeWebSocket: WebSocket? = null

    @Volatile
    private var activeConfig: ActiveRelayConfig? = null

    @Volatile
    private var reconnectJob: Job? = null

    private val persistentClient: OkHttpClient by lazy {
        OkHttpClient
            .Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(0L, TimeUnit.MILLISECONDS)
            .writeTimeout(IO_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .pingInterval(KEEPALIVE_PING_SECONDS, TimeUnit.SECONDS)
            .dns(UrlSecurityValidator.createSsrfDns { false })
            .addNetworkInterceptor(UrlSecurityValidator.createSsrfNetworkInterceptor { false })
            .retryOnConnectionFailure(true)
            .build()
    }

    private val oneShotClient: OkHttpClient by lazy {
        persistentClient
            .newBuilder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(IO_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(IO_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .pingInterval(0L, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    fun configure(
        enabled: Boolean,
        rawUrl: String,
        authToken: String,
        localPeerId: String,
    ) {
        val trimmedUrl = rawUrl.trim()
        val trimmedToken = authToken.trim()
        val cleanPeerId = localPeerId.trim()

        if (!enabled || trimmedUrl.isBlank() || cleanPeerId.isBlank()) {
            disconnect(
                enabled = enabled,
                relayUrl = trimmedUrl,
                lastError = "",
            )
            return
        }

        val normalizedUrl = normalizeRelayUrl(trimmedUrl, allowLoopback = allowLoopbackEndpoints)
        if (normalizedUrl == null) {
            disconnect(
                enabled = true,
                relayUrl = trimmedUrl,
                lastError = "Invalid WSS relay URL (expected wss://host/p2p/v1/relay)",
            )
            return
        }

        val desired =
            ActiveRelayConfig(
                relayUrl = normalizedUrl,
                authToken = trimmedToken,
                localPeerId = cleanPeerId,
            )

        val shouldConnect =
            synchronized(lock) {
                val sameConfig = activeConfig == desired
                if (sameConfig && (activeWebSocket != null || reconnectJob?.isActive == true)) {
                    false
                } else {
                    activeConfig = desired
                    reconnectJob?.cancel()
                    reconnectJob = null
                    reconnectAttempts.set(0)
                    closeActiveSocketLocked()
                    true
                }
            }

        if (shouldConnect) {
            _state.value =
                P2pRelayConnectionState(
                    isEnabled = true,
                    isConnected = false,
                    relayUrl = normalizedUrl,
                    lastError = "",
                )
            openPersistentSocket(desired)
        }
    }

    fun reconnectNow() {
        val currentConfig =
            synchronized(lock) {
                val cfg = activeConfig
                if (cfg != null && activeWebSocket == null) {
                    reconnectJob?.cancel()
                    reconnectJob = null
                    reconnectAttempts.set(0)
                }
                cfg
            } ?: return

        if (!_state.value.isConnected) {
            openPersistentSocket(currentConfig)
        }
    }

    fun disconnect() {
        disconnect(enabled = false, relayUrl = "", lastError = "")
    }

    private fun disconnect(
        enabled: Boolean,
        relayUrl: String,
        lastError: String,
    ) {
        synchronized(lock) {
            generationCounter.incrementAndGet()
            activeConfig = null
            reconnectJob?.cancel()
            reconnectJob = null
            reconnectAttempts.set(0)
            closeActiveSocketLocked()
        }
        failAllPendingAcks("WSS relay disconnected")
        _state.value =
            P2pRelayConnectionState(
                isEnabled = enabled,
                isConnected = false,
                relayUrl = relayUrl,
                lastError = lastError,
            )
    }

    suspend fun sendEnvelope(
        rawUrl: String,
        authToken: String,
        localPeerId: String,
        envelope: P2pEnvelope,
        timeoutSeconds: Long = DEFAULT_SEND_TIMEOUT_SECONDS,
    ): P2pRelaySendOutcome {
        val normalizedUrl =
            normalizeRelayUrl(rawUrl, allowLoopback = allowLoopbackEndpoints)
                ?: return P2pRelaySendOutcome(
                    isSuccess = false,
                    errorReason = "Invalid WSS relay URL",
                )

        val payloadJson = AppJson.encodeToString(P2pRelayFrame(type = FRAME_DELIVER, envelope = envelope))
        if (payloadJson.toByteArray(Charsets.UTF_8).size > MAX_RELAY_FRAME_BYTES) {
            return P2pRelaySendOutcome(
                isSuccess = false,
                endpointUsed = normalizedUrl,
                errorReason = "Payload exceeds WSS relay size limit",
            )
        }

        val cleanToken = authToken.trim()
        val currentSocket =
            synchronized(lock) {
                val cfg = activeConfig
                val matchesActive =
                    cfg != null &&
                        cfg.relayUrl == normalizedUrl &&
                        cfg.localPeerId == localPeerId.trim() &&
                        cfg.authToken == cleanToken
                if (matchesActive && _state.value.isConnected) activeWebSocket else null
            }

        val clampedTimeoutMs = timeoutSeconds.coerceIn(2L, 30L) * 1000L
        return if (currentSocket != null) {
            sendOverPersistentSocket(
                socket = currentSocket,
                normalizedUrl = normalizedUrl,
                messageId = envelope.messageId,
                payloadJson = payloadJson,
                timeoutMs = clampedTimeoutMs,
            )
        } else {
            sendOneShot(
                normalizedUrl = normalizedUrl,
                authToken = authToken.trim(),
                localPeerId = localPeerId.trim(),
                messageId = envelope.messageId,
                payloadJson = payloadJson,
                timeoutMs = clampedTimeoutMs,
            )
        }
    }

    private suspend fun sendOverPersistentSocket(
        socket: WebSocket,
        normalizedUrl: String,
        messageId: String,
        payloadJson: String,
        timeoutMs: Long,
    ): P2pRelaySendOutcome {
        val ackDeferred = CompletableDeferred<P2pRelayFrame>()
        pendingAcks[messageId] = ackDeferred
        return try {
            val enqueued = socket.send(payloadJson)
            if (!enqueued) {
                P2pRelaySendOutcome(
                    isSuccess = false,
                    endpointUsed = normalizedUrl,
                    errorReason = "WSS relay socket send buffer full",
                )
            } else {
                val ackFrame = withTimeoutOrNull(timeoutMs.milliseconds) { ackDeferred.await() }
                when {
                    ackFrame == null ->
                        P2pRelaySendOutcome(
                            isSuccess = false,
                            endpointUsed = normalizedUrl,
                            errorReason = "WSS relay send timed out",
                        )

                    ackFrame.type.equals(FRAME_ERROR, ignoreCase = true) ->
                        P2pRelaySendOutcome(
                            isSuccess = false,
                            endpointUsed = normalizedUrl,
                            errorReason = ackFrame.error.ifBlank { "Relay rejected frame" },
                        )

                    else ->
                        P2pRelaySendOutcome(
                            isSuccess = true,
                            deliveryStatus = ackFrame.status.ifBlank { STATUS_DELIVERED_LIVE },
                            endpointUsed = normalizedUrl,
                        )
                }
            }
        } finally {
            pendingAcks.remove(messageId, ackDeferred)
        }
    }

    private suspend fun sendOneShot(
        normalizedUrl: String,
        authToken: String,
        localPeerId: String,
        messageId: String,
        payloadJson: String,
        timeoutMs: Long,
    ): P2pRelaySendOutcome {
        val request = buildUpgradeRequest(normalizedUrl, authToken, localPeerId)
        val outcome =
            withTimeoutOrNull(timeoutMs.milliseconds) {
                suspendCancellableCoroutine { continuation ->
                    val settled = AtomicBoolean(false)
                    lateinit var webSocketRef: WebSocket
                    val listener =
                        object : WebSocketListener() {
                            override fun onOpen(
                                webSocket: WebSocket,
                                response: Response,
                            ) {
                                if (!webSocket.send(payloadJson)) {
                                    webSocket.close(CLOSE_NORMAL, "send failed")
                                    if (settled.compareAndSet(false, true) && continuation.isActive) {
                                        continuation.resume(
                                            P2pRelaySendOutcome(
                                                isSuccess = false,
                                                endpointUsed = normalizedUrl,
                                                errorReason = "Failed to queue WSS relay frame",
                                            ),
                                        )
                                    }
                                }
                            }

                            override fun onMessage(
                                webSocket: WebSocket,
                                text: String,
                            ) {
                                val frame =
                                    runCatching { AppJson.decodeFromString<P2pRelayFrame>(text) }.getOrNull() ?: return
                                if (frame.type.equals(FRAME_DELIVER, ignoreCase = true) && frame.envelope != null) {
                                    inboundChannel.trySend(webSocket to frame.envelope)
                                    return
                                }
                                val isAckOrError =
                                    frame.type.equals(FRAME_ACK, ignoreCase = true) ||
                                        frame.type.equals(FRAME_ERROR, ignoreCase = true)
                                val matchesMessageId =
                                    frame.ackMessageId.isBlank() || frame.ackMessageId == messageId
                                if (isAckOrError && matchesMessageId) {
                                    webSocket.close(CLOSE_NORMAL, "done")
                                    if (settled.compareAndSet(false, true) && continuation.isActive) {
                                        val res =
                                            if (frame.type.equals(FRAME_ERROR, ignoreCase = true)) {
                                                P2pRelaySendOutcome(
                                                    isSuccess = false,
                                                    endpointUsed = normalizedUrl,
                                                    errorReason = frame.error.ifBlank { "WSS relay rejected message" },
                                                )
                                            } else {
                                                P2pRelaySendOutcome(
                                                    isSuccess = true,
                                                    deliveryStatus = frame.status.ifBlank { STATUS_DELIVERED_LIVE },
                                                    endpointUsed = normalizedUrl,
                                                )
                                            }
                                        continuation.resume(res)
                                    }
                                }
                            }

                            override fun onFailure(
                                webSocket: WebSocket,
                                t: Throwable,
                                response: Response?,
                            ) {
                                if (settled.compareAndSet(false, true) && continuation.isActive) {
                                    val codeHint = response?.code?.let { "HTTP $it: " }.orEmpty()
                                    continuation.resume(
                                        P2pRelaySendOutcome(
                                            isSuccess = false,
                                            endpointUsed = normalizedUrl,
                                            errorReason = "WSS relay error: $codeHint${t.message ?: "connection failed"}",
                                        ),
                                    )
                                }
                            }

                            override fun onClosed(
                                webSocket: WebSocket,
                                code: Int,
                                reason: String,
                            ) {
                                if (settled.compareAndSet(false, true) && continuation.isActive) {
                                    continuation.resume(
                                        P2pRelaySendOutcome(
                                            isSuccess = false,
                                            endpointUsed = normalizedUrl,
                                            errorReason = "WSS relay closed ($code): $reason",
                                        ),
                                    )
                                }
                            }
                        }

                    webSocketRef = oneShotClient.newWebSocket(request, listener)
                    continuation.invokeOnCancellation {
                        settled.set(true)
                        webSocketRef.cancel()
                    }
                }
            }
        return outcome
            ?: P2pRelaySendOutcome(
                isSuccess = false,
                endpointUsed = normalizedUrl,
                errorReason = "WSS relay send timed out",
            )
    }

    private fun openPersistentSocket(config: ActiveRelayConfig) {
        val generation = generationCounter.incrementAndGet()
        val request = buildUpgradeRequest(config.relayUrl, config.authToken, config.localPeerId)
        val listener =
            PersistentSocketListener(
                generation = generation,
                config = config,
            )
        val ws = persistentClient.newWebSocket(request, listener)
        synchronized(lock) {
            if (generationCounter.get() == generation && activeConfig == config) {
                activeWebSocket = ws
            } else {
                ws.cancel()
            }
        }
    }

    private fun buildUpgradeRequest(
        normalizedUrl: String,
        authToken: String,
        localPeerId: String,
    ): Request {
        val builder =
            Request
                .Builder()
                .url(normalizedUrl)
                .addHeader(P2pConstants.HEADER_PEER_ID, localPeerId)
        if (authToken.isNotBlank()) {
            builder.addHeader("Authorization", "Bearer $authToken")
            builder.addHeader(P2pConstants.HEADER_RELAY_TOKEN, authToken)
        }
        return builder.build()
    }

    private fun scheduleReconnect(
        expectedGeneration: Long,
        config: ActiveRelayConfig,
        errorReason: String,
    ) {
        val attempt = reconnectAttempts.incrementAndGet()
        val delayMs = calculateBackoffMs(attempt)
        synchronized(lock) {
            if (generationCounter.get() != expectedGeneration || activeConfig != config) {
                return
            }
            activeWebSocket = null
            reconnectJob?.cancel()
            reconnectJob =
                scope.launch {
                    delay(delayMs)
                    val shouldOpen =
                        synchronized(lock) {
                            generationCounter.get() == expectedGeneration &&
                                activeConfig == config &&
                                activeWebSocket == null
                        }
                    if (shouldOpen) {
                        openPersistentSocket(config)
                    }
                }
        }
        failAllPendingAcks(errorReason)
        _state.value =
            P2pRelayConnectionState(
                isEnabled = true,
                isConnected = false,
                relayUrl = config.relayUrl,
                lastError = errorReason,
            )
    }

    private fun closeActiveSocketLocked() {
        val existing = activeWebSocket
        activeWebSocket = null
        if (existing != null) {
            runCatching { existing.close(CLOSE_NORMAL, "reconfiguring") }
        }
    }

    private fun failAllPendingAcks(reason: String) {
        pendingAcks.entries.forEach { (id, deferred) ->
            if (pendingAcks.remove(id, deferred)) {
                deferred.complete(
                    P2pRelayFrame(
                        type = FRAME_ERROR,
                        ackMessageId = id,
                        error = reason,
                    ),
                )
            }
        }
    }

    private inner class PersistentSocketListener(
        private val generation: Long,
        private val config: ActiveRelayConfig,
    ) : WebSocketListener() {
        private val closedNotified = AtomicBoolean(false)

        override fun onOpen(
            webSocket: WebSocket,
            response: Response,
        ) {
            val isCurrent =
                synchronized(lock) {
                    generationCounter.get() == generation && activeConfig == config
                }
            if (!isCurrent) {
                webSocket.close(CLOSE_NORMAL, "stale")
                return
            }
            reconnectAttempts.set(0)
            _state.value =
                P2pRelayConnectionState(
                    isEnabled = true,
                    isConnected = true,
                    relayUrl = config.relayUrl,
                    lastError = "",
                )
        }

        override fun onMessage(
            webSocket: WebSocket,
            text: String,
        ) {
            val frame = runCatching { AppJson.decodeFromString<P2pRelayFrame>(text) }.getOrNull() ?: return
            when {
                frame.type.equals(FRAME_DELIVER, ignoreCase = true) && frame.envelope != null -> {
                    inboundChannel.trySend(webSocket to frame.envelope)
                }
                frame.type.equals(FRAME_ACK, ignoreCase = true) ||
                    frame.type.equals(FRAME_ERROR, ignoreCase = true) -> {
                    if (frame.ackMessageId.isNotBlank()) {
                        pendingAcks.remove(frame.ackMessageId)?.complete(frame)
                    } else if (frame.type.equals(FRAME_ERROR, ignoreCase = true) && frame.error.isNotBlank()) {
                        Log.w(TAG, "WSS relay error frame: ${frame.error}")
                    }
                }
            }
        }

        override fun onClosing(
            webSocket: WebSocket,
            code: Int,
            reason: String,
        ) {
            webSocket.close(code, reason)
        }

        override fun onClosed(
            webSocket: WebSocket,
            code: Int,
            reason: String,
        ) {
            if (!closedNotified.compareAndSet(false, true)) return
            val detail = if (reason.isNotBlank()) "Closed ($code): $reason" else "Disconnected ($code)"
            scheduleReconnect(generation, config, detail)
        }

        override fun onFailure(
            webSocket: WebSocket,
            t: Throwable,
            response: Response?,
        ) {
            if (!closedNotified.compareAndSet(false, true)) return
            val httpPrefix = response?.code?.let { "HTTP $it: " }.orEmpty()
            val detail = "$httpPrefix${t.message ?: t::class.java.simpleName}"
            Log.w(TAG, "WSS relay connection failure: $detail")
            scheduleReconnect(generation, config, detail)
        }
    }

    private data class ActiveRelayConfig(
        val relayUrl: String,
        val authToken: String,
        val localPeerId: String,
    )

    companion object {
        private const val TAG = "P2pRelayClient"
        private const val INBOUND_CHANNEL_CAPACITY = 256
        private const val CONNECT_TIMEOUT_SECONDS = 8L
        private const val IO_TIMEOUT_SECONDS = 12L
        private const val KEEPALIVE_PING_SECONDS = 25L
        private const val DEFAULT_SEND_TIMEOUT_SECONDS = 6L
        private const val MAX_RELAY_FRAME_BYTES = 1048576
        private const val CLOSE_NORMAL = 1000
        private const val MAX_BACKOFF_MS = 30_000L
        private const val BASE_BACKOFF_MS = 1_500L

        private const val FRAME_DELIVER = "deliver"
        private const val FRAME_ACK = "ack"
        private const val FRAME_ERROR = "error"
        private const val STATUS_DELIVERED_LIVE = "delivered_live"

        private fun calculateBackoffMs(attempt: Int): Long {
            val shift = (attempt - 1).coerceIn(0, 4)
            return (BASE_BACKOFF_MS shl shift).coerceAtMost(MAX_BACKOFF_MS)
        }

        fun normalizeRelayUrl(
            rawUrl: String,
            allowLoopback: Boolean = false,
        ): String? {
            val trimmed = rawUrl.trim()
            val parsed = trimmed.takeIf { it.isNotBlank() }?.let { runCatching { URI.create(it) }.getOrNull() }
            val wsScheme =
                when (parsed?.scheme?.lowercase()) {
                    "wss", "https" -> "wss"
                    "ws", "http" -> if (allowLoopback) "ws" else null
                    else -> null
                }
            val authority = parsed?.rawAuthority?.takeIf { it.isNotBlank() }
            var normalized: String? = null
            if (parsed != null && wsScheme != null && authority != null) {
                val httpEquivalentScheme = if (wsScheme == "wss") "https" else "http"
                val path =
                    parsed.rawPath
                        .orEmpty()
                        .trimEnd('/')
                        .ifBlank { P2pConstants.PATH_RELAY_WS }
                val querySuffix = parsed.rawQuery?.takeIf { it.isNotBlank() }?.let { "?$it" }.orEmpty()
                val httpEquivalent = "$httpEquivalentScheme://$authority$path$querySuffix"
                val validHttp =
                    UrlSecurityValidator.isValidUrl(httpEquivalent, allowInsecurePrivateHttp = false) &&
                        (allowLoopback || !P2pNetworkUtils.isLoopbackUrl(httpEquivalent))
                if (validHttp) {
                    normalized = "$wsScheme://$authority$path$querySuffix"
                }
            }
            return normalized
        }

        fun isValidRelayUrl(
            rawUrl: String,
            allowLoopback: Boolean = false,
        ): Boolean = normalizeRelayUrl(rawUrl, allowLoopback) != null
    }
}
