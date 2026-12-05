package dev.zophop.plugin.p2p

import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.api.UrlSecurityValidator
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.net.InetAddress
import java.net.URI
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

data class P2pDeliveryOutcome(
    val isSuccess: Boolean,
    val endpointUsed: String = "",
    val ack: P2pMessageAck? = null,
    val latencyMs: Long = 0L,
    val errorReason: String = "",
)

data class P2pPingPacketResult(
    val sequence: Int,
    val isSuccess: Boolean,
    val endpointUsed: String = "",
    val latencyMs: Long = 0L,
    val payloadBytes: Int = 0,
    val health: P2pHealthResponse? = null,
    val errorReason: String = "",
)

data class P2pMessageSendRequest(
    val peer: P2pPeerConfig,
    val localIdentity: P2pIdentity,
    val topic: String,
    val body: String,
    val transport: String = "HTTPS",
    val encryptPayload: Boolean = true,
    val requireVpn: Boolean = false,
    val endpointOverride: String = "",
    val localVpnEndpoint: String = "",
    val localLanEndpoint: String = "",
    val timeoutSeconds: Long = 10L,
)

class P2pClient {
    fun resolveCandidateEndpoints(
        peer: P2pPeerConfig,
        endpointOverride: String = "",
        requireVpn: Boolean = false,
    ): List<String> {
        val raw =
            if (endpointOverride.isNotBlank()) {
                listOf(endpointOverride.trim().trimEnd('/'))
            } else {
                listOf(peer.primaryEndpoint, peer.fallbackEndpoint)
                    .map { it.trim().trimEnd('/') }
                    .filter { it.isNotBlank() }
                    .distinct()
            }
        return raw.filter { endpoint ->
            UrlSecurityValidator.isValidUrl(endpoint, allowInsecurePrivateHttp = false) &&
                (!requireVpn || isVpnEndpointUrl(endpoint))
        }
    }

    fun isVpnEndpointUrl(endpoint: String): Boolean {
        val uri = runCatching { URI.create(endpoint) }.getOrNull() ?: return false
        val host = uri.host?.lowercase()?.removePrefix("[")?.removeSuffix("]") ?: return false
        if (host.endsWith(".ts.net") || host.endsWith(".tailscale.net")) return true
        val parsed = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
        return P2pNetworkUtils.isVpnAddress(parsed)
    }

    fun sendMessage(request: P2pMessageSendRequest): P2pDeliveryOutcome {
        val (endpoints, validationError) = validateAndResolveEndpoints(request)
        if (validationError != null) {
            return P2pDeliveryOutcome(false, errorReason = validationError)
        }

        val client = P2pOkHttpClientFactory.createPinnedClient(
            pinSha256 = request.peer.pinSha256,
            previousPinSha256 = request.peer.previousPinSha256,
            timeoutSeconds = request.timeoutSeconds,
        )

        var lastError = "Failed to connect to peer"
        var finalOutcome: P2pDeliveryOutcome? = null
        for (endpoint in endpoints) {
            val startMs = System.currentTimeMillis()
            val outcome = deliverToEndpoint(client, endpoint, request)
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            if (outcome.isSuccess) {
                finalOutcome = outcome.copy(latencyMs = elapsed)
                break
            }
            lastError = outcome.errorReason
        }
        return finalOutcome ?: P2pDeliveryOutcome(false, errorReason = lastError)
    }

    private fun validateAndResolveEndpoints(request: P2pMessageSendRequest): Pair<List<String>, String?> {
        val peer = request.peer
        val endpoints =
            resolveCandidateEndpoints(
                peer = peer,
                endpointOverride = request.endpointOverride,
                requireVpn = request.requireVpn,
            )
        val error =
            when {
                peer.pinSha256.isBlank() && peer.previousPinSha256.isBlank() ->
                    "Peer certificate pinSha256 is missing"
                peer.sharedSecret.isBlank() ->
                    "Peer sharedSecret is missing"
                endpoints.isEmpty() && request.requireVpn ->
                    "No valid VPN HTTPS endpoint configured for peer '${peer.name.ifBlank { peer.peerId }}'"
                endpoints.isEmpty() ->
                    "No valid HTTPS endpoint configured for peer '${peer.name.ifBlank { peer.peerId }}'"
                else -> null
            }
        return endpoints to error
    }

    private fun deliverToEndpoint(
        client: OkHttpClient,
        endpoint: String,
        request: P2pMessageSendRequest,
    ): P2pDeliveryOutcome =
        when (request.transport.uppercase()) {
            "WSS" -> sendViaWebSocket(client, endpoint, request)
            "AUTO" -> {
                val wsOutcome = sendViaWebSocket(client, endpoint, request)
                if (wsOutcome.isSuccess) wsOutcome else sendViaHttpsPost(client, endpoint, request)
            }
            else -> sendViaHttpsPost(client, endpoint, request)
        }

    private fun buildSignedEnvelope(
        request: P2pMessageSendRequest,
        canonicalPath: String,
    ): Pair<P2pEnvelope, ByteArray> {
        val peer = request.peer
        val timestamp = System.currentTimeMillis()
        val nonce = P2pCrypto.generateNonce()
        val messageId = UUID.randomUUID().toString()
        val (plainBody, encBody) =
            if (request.encryptPayload) {
                "" to P2pCrypto.encryptE2eePayload(request.body, peer.sharedSecret)
            } else {
                request.body to ""
            }
        val unsigned =
            P2pEnvelope(
                messageId = messageId,
                senderPeerId = request.localIdentity.peerId,
                targetPeerId = peer.peerId,
                topic = request.topic.ifBlank { "message" },
                body = plainBody,
                encryptedBody = encBody,
                isEncrypted = request.encryptPayload,
                timestamp = timestamp,
                nonce = nonce,
                keyVersion = peer.keyVersion,
                signature = "",
                senderVpnEndpoint = request.localVpnEndpoint,
                senderLanEndpoint = request.localLanEndpoint,
                senderDeviceName = request.localIdentity.deviceName,
            )
        val unsignedJson = AppJson.encodeToString(unsigned)
        val bodyBytes = unsignedJson.toByteArray(StandardCharsets.UTF_8)
        val canonical =
            P2pCrypto.buildCanonicalSignaturePayload(
                method = "POST",
                path = canonicalPath,
                peerId = request.localIdentity.peerId,
                timestamp = timestamp,
                nonce = nonce,
                keyVersion = peer.keyVersion,
                bodyBytes = bodyBytes,
            )
        val signature = P2pCrypto.signHmacSha256(peer.sharedSecret, canonical)
        val signedEnvelope = unsigned.copy(signature = signature)
        val signedBytes = AppJson.encodeToString(signedEnvelope).toByteArray(StandardCharsets.UTF_8)
        return signedEnvelope to signedBytes
    }

    private fun sendViaHttpsPost(
        client: OkHttpClient,
        baseEndpoint: String,
        request: P2pMessageSendRequest,
    ): P2pDeliveryOutcome {
        val url = "$baseEndpoint${P2pConstants.PATH_MESSAGE}"
        val (envelope, signedBytes) = buildSignedEnvelope(request, P2pConstants.PATH_MESSAGE)
        val canonical =
            P2pCrypto.buildCanonicalSignaturePayload(
                method = "POST",
                path = P2pConstants.PATH_MESSAGE,
                peerId = envelope.senderPeerId,
                timestamp = envelope.timestamp,
                nonce = envelope.nonce,
                keyVersion = envelope.keyVersion,
                bodyBytes = signedBytes,
            )
        val httpSig = P2pCrypto.signHmacSha256(request.peer.sharedSecret, canonical)
        val httpReq =
            Request
                .Builder()
                .url(url)
                .post(signedBytes.toRequestBody(JSON_MEDIA_TYPE))
                .addHeader(P2pConstants.HEADER_PEER_ID, envelope.senderPeerId)
                .addHeader(P2pConstants.HEADER_TIMESTAMP, envelope.timestamp.toString())
                .addHeader(P2pConstants.HEADER_NONCE, envelope.nonce)
                .addHeader(P2pConstants.HEADER_KEY_VERSION, envelope.keyVersion.toString())
                .addHeader(P2pConstants.HEADER_SIGNATURE, httpSig)
                .build()

        return try {
            client.newCall(httpReq).execute().use { resp ->
                val respBody = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val ack = runCatching { AppJson.decodeFromString<P2pMessageAck>(respBody) }.getOrNull()
                    P2pDeliveryOutcome(
                        isSuccess = true,
                        endpointUsed = baseEndpoint,
                        ack = ack,
                    )
                } else {
                    P2pDeliveryOutcome(
                        isSuccess = false,
                        endpointUsed = baseEndpoint,
                        errorReason = "HTTP ${resp.code}: ${respBody.take(240)}",
                    )
                }
            }
        } catch (e: IOException) {
            P2pDeliveryOutcome(false, endpointUsed = baseEndpoint, errorReason = "Network error ($baseEndpoint): ${e.message}")
        } catch (e: IllegalArgumentException) {
            P2pDeliveryOutcome(false, endpointUsed = baseEndpoint, errorReason = "Invalid request ($baseEndpoint): ${e.message}")
        }
    }

    private fun sendViaWebSocket(
        client: OkHttpClient,
        baseEndpoint: String,
        request: P2pMessageSendRequest,
    ): P2pDeliveryOutcome {
        val wsUrl =
            baseEndpoint
                .replaceFirst("https://", "wss://", ignoreCase = true)
                .plus(P2pConstants.PATH_WS)
        val (envelope, _) = buildSignedEnvelope(request, P2pConstants.PATH_WS)
        val payloadText = AppJson.encodeToString(envelope)
        val latch = CountDownLatch(1)
        val ackRef = AtomicReference<P2pMessageAck?>(null)
        val errRef = AtomicReference<String?>(null)

        val wsRequest =
            Request
                .Builder()
                .url(wsUrl)
                .addHeader(P2pConstants.HEADER_PEER_ID, envelope.senderPeerId)
                .build()

        val ws =
            client.newWebSocket(
                wsRequest,
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        webSocket.send(payloadText)
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        text: String,
                    ) {
                        val ack = runCatching { AppJson.decodeFromString<P2pMessageAck>(text) }.getOrNull()
                        if (ack != null && ack.status.equals("ok", ignoreCase = true)) {
                            ackRef.set(ack)
                        } else {
                            errRef.set("Peer rejected WebSocket message: ${text.take(200)}")
                        }
                        webSocket.close(1000, "done")
                        latch.countDown()
                    }

                    override fun onFailure(
                        webSocket: WebSocket,
                        t: Throwable,
                        response: Response?,
                    ) {
                        errRef.compareAndSet(null, "WebSocket error ($baseEndpoint): ${t.message}")
                        latch.countDown()
                    }

                    override fun onClosed(
                        webSocket: WebSocket,
                        code: Int,
                        reason: String,
                    ) {
                        if (ackRef.get() == null && errRef.get() == null) {
                            errRef.set("WebSocket closed ($code): $reason")
                        }
                        latch.countDown()
                    }
                },
            )

        val awaited = latch.await(request.timeoutSeconds.coerceIn(2L, 60L), TimeUnit.SECONDS)
        if (!awaited) {
            ws.cancel()
            return P2pDeliveryOutcome(false, endpointUsed = baseEndpoint, errorReason = "WebSocket timed out ($baseEndpoint)")
        }
        val ack = ackRef.get()
        return if (ack != null) {
            P2pDeliveryOutcome(isSuccess = true, endpointUsed = baseEndpoint, ack = ack)
        } else {
            P2pDeliveryOutcome(isSuccess = false, endpointUsed = baseEndpoint, errorReason = errRef.get() ?: "WebSocket failed")
        }
    }

    fun sendPairHandshake(
        targetEndpoint: String,
        targetPinSha256: String,
        hmacSecret: String,
        pairingToken: String,
        proposedSharedSecret: String = "",
        localIdentity: P2pIdentity,
        localVpnEndpoint: String,
        localLanEndpoint: String,
    ): Result<P2pPairResponse> {
        val cleanEndpoint = targetEndpoint.trim().trimEnd('/')
        if (!UrlSecurityValidator.isValidUrl(cleanEndpoint, allowInsecurePrivateHttp = false)) {
            return Result.failure(IllegalArgumentException("Invalid HTTPS pairing endpoint"))
        }
        val client = P2pOkHttpClientFactory.createPinnedClient(pinSha256 = targetPinSha256)
        val timestamp = System.currentTimeMillis()
        val nonce = P2pCrypto.generateNonce()
        val unsigned =
            P2pPairRequest(
                senderPeerId = localIdentity.peerId,
                senderDeviceName = localIdentity.deviceName,
                senderPinSha256 = localIdentity.pinSha256,
                senderVpnEndpoint = localVpnEndpoint,
                senderLanEndpoint = localLanEndpoint,
                pairingToken = pairingToken,
                proposedSharedSecret = proposedSharedSecret,
                timestamp = timestamp,
                nonce = nonce,
                keyVersion = localIdentity.keyVersion,
            )
        val unsignedBytes = AppJson.encodeToString(unsigned).toByteArray(StandardCharsets.UTF_8)
        val sig =
            P2pCrypto.signHmacSha256(
                hmacSecret,
                P2pCrypto.buildCanonicalSignaturePayload(
                    method = "POST",
                    path = P2pConstants.PATH_PAIR,
                    peerId = localIdentity.peerId,
                    timestamp = timestamp,
                    nonce = nonce,
                    keyVersion = localIdentity.keyVersion,
                    bodyBytes = unsignedBytes,
                ),
            )
        val signedBytes = AppJson.encodeToString(unsigned.copy(signature = sig)).toByteArray(StandardCharsets.UTF_8)
        val req =
            Request
                .Builder()
                .url("$cleanEndpoint${P2pConstants.PATH_PAIR}")
                .post(signedBytes.toRequestBody(JSON_MEDIA_TYPE))
                .addHeader(P2pConstants.HEADER_PEER_ID, localIdentity.peerId)
                .addHeader(P2pConstants.HEADER_TIMESTAMP, timestamp.toString())
                .addHeader(P2pConstants.HEADER_NONCE, nonce)
                .addHeader(P2pConstants.HEADER_KEY_VERSION, localIdentity.keyVersion.toString())
                .addHeader(P2pConstants.HEADER_SIGNATURE, sig)
                .build()

        return runCatching {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IOException("Pairing rejected: HTTP ${resp.code} $body")
                }
                AppJson.decodeFromString<P2pPairResponse>(body)
            }
        }
    }

    fun sendHello(
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        localVpnEndpoint: String,
        localLanEndpoint: String,
    ): Result<P2pHelloResponse> {
        val helloReq =
            P2pHelloRequest(
                senderPeerId = localIdentity.peerId,
                senderDeviceName = localIdentity.deviceName,
                senderVpnEndpoint = localVpnEndpoint,
                senderLanEndpoint = localLanEndpoint,
                senderPinSha256 = localIdentity.pinSha256,
                timestamp = System.currentTimeMillis(),
                nonce = P2pCrypto.generateNonce(),
                keyVersion = peer.keyVersion,
            )
        val bodyBytes = AppJson.encodeToString(helloReq).toByteArray(StandardCharsets.UTF_8)
        return postSignedJson(
            peer = peer,
            path = P2pConstants.PATH_HELLO,
            senderPeerId = localIdentity.peerId,
            timestamp = helloReq.timestamp,
            nonce = helloReq.nonce,
            keyVersion = peer.keyVersion,
            bodyBytes = bodyBytes,
        ) { respBody -> AppJson.decodeFromString<P2pHelloResponse>(respBody) }
    }

    fun sendRotateKey(
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        newSharedSecret: String = "",
        newPinSha256: String = "",
        newKeyVersion: Int,
    ): Result<P2pRotateKeyResponse> {
        val rotateReq =
            P2pRotateKeyRequest(
                senderPeerId = localIdentity.peerId,
                newSharedSecret = newSharedSecret,
                newPinSha256 = newPinSha256,
                newKeyVersion = newKeyVersion,
                timestamp = System.currentTimeMillis(),
                nonce = P2pCrypto.generateNonce(),
            )
        val bodyBytes = AppJson.encodeToString(rotateReq).toByteArray(StandardCharsets.UTF_8)
        return postSignedJson(
            peer = peer,
            path = P2pConstants.PATH_ROTATE_KEY,
            senderPeerId = localIdentity.peerId,
            timestamp = rotateReq.timestamp,
            nonce = rotateReq.nonce,
            keyVersion = peer.keyVersion,
            bodyBytes = bodyBytes,
        ) { respBody -> AppJson.decodeFromString<P2pRotateKeyResponse>(respBody) }
    }

    fun createPingClient(
        peer: P2pPeerConfig,
        timeoutSeconds: Long = 5L,
    ): OkHttpClient = P2pOkHttpClientFactory.createPinnedClient(peer.pinSha256, peer.previousPinSha256, timeoutSeconds)

    fun pingPeer(
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
    ): Result<Pair<P2pHealthResponse, Long>> {
        val sample = pingSinglePacket(peer = peer, localIdentity = localIdentity, sequence = 1)
        return if (sample.isSuccess && sample.health != null) {
            Result.success(sample.health to sample.latencyMs)
        } else {
            Result.failure(IOException(sample.errorReason.ifBlank { "Ping failed" }))
        }
    }

    fun pingSinglePacket(
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        sequence: Int,
        existingClient: OkHttpClient? = null,
    ): P2pPingPacketResult {
        val endpoints = resolveCandidateEndpoints(peer)
        val hasPins = peer.pinSha256.isNotBlank() || peer.previousPinSha256.isNotBlank()
        val hasSecret = peer.sharedSecret.isNotBlank()

        var finalSample =
            P2pPingPacketResult(
                sequence = sequence,
                isSuccess = false,
                errorReason =
                    when {
                        !hasPins -> "Peer certificate SPKI pin is missing"
                        !hasSecret -> "Peer shared secret is missing"
                        else -> "No valid HTTPS endpoint configured for peer"
                    },
            )

        if (endpoints.isNotEmpty() && hasPins && hasSecret) {
            val client = existingClient ?: createPingClient(peer)
            val errors = mutableListOf<String>()
            for (endpoint in endpoints) {
                val attempt =
                    pingSingleEndpoint(
                        client = client,
                        endpoint = endpoint,
                        peer = peer,
                        localIdentity = localIdentity,
                        closeConnection = existingClient == null,
                    ).copy(sequence = sequence)
                if (attempt.isSuccess) {
                    finalSample = attempt
                    break
                }
                errors += "[$endpoint] ${attempt.errorReason}"
            }
            if (!finalSample.isSuccess && errors.isNotEmpty()) {
                finalSample = finalSample.copy(errorReason = errors.joinToString(" | "))
            }
        }
        return finalSample
    }

    private fun pingSingleEndpoint(
        client: OkHttpClient,
        endpoint: String,
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        closeConnection: Boolean,
    ): P2pPingPacketResult {
        val timestamp = System.currentTimeMillis()
        val nonce = P2pCrypto.generateNonce()
        val canonical =
            P2pCrypto.buildCanonicalSignaturePayload(
                method = "GET",
                path = P2pConstants.PATH_HEALTH,
                peerId = localIdentity.peerId,
                timestamp = timestamp,
                nonce = nonce,
                keyVersion = peer.keyVersion,
                bodyBytes = ByteArray(0),
            )
        val sig = P2pCrypto.signHmacSha256(peer.sharedSecret, canonical)
        val reqBuilder =
            Request
                .Builder()
                .url("$endpoint${P2pConstants.PATH_HEALTH}")
                .get()
                .addHeader(P2pConstants.HEADER_PEER_ID, localIdentity.peerId)
                .addHeader(P2pConstants.HEADER_TIMESTAMP, timestamp.toString())
                .addHeader(P2pConstants.HEADER_NONCE, nonce)
                .addHeader(P2pConstants.HEADER_KEY_VERSION, peer.keyVersion.toString())
                .addHeader(P2pConstants.HEADER_SIGNATURE, sig)
        if (closeConnection) {
            reqBuilder.addHeader("Connection", "close")
        }
        val req = reqBuilder.build()
        val start = System.currentTimeMillis()
        return try {
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                if (!resp.isSuccessful) {
                    P2pPingPacketResult(
                        sequence = 0,
                        isSuccess = false,
                        endpointUsed = endpoint,
                        latencyMs = elapsed,
                        errorReason = "HTTP ${resp.code}: ${body.take(120)}",
                    )
                } else {
                    val health = AppJson.decodeFromString<P2pHealthResponse>(body)
                    P2pPingPacketResult(
                        sequence = 0,
                        isSuccess = true,
                        endpointUsed = endpoint,
                        latencyMs = elapsed,
                        payloadBytes = body.toByteArray(StandardCharsets.UTF_8).size,
                        health = health,
                    )
                }
            }
        } catch (e: IOException) {
            P2pPingPacketResult(
                sequence = 0,
                isSuccess = false,
                endpointUsed = endpoint,
                latencyMs = (System.currentTimeMillis() - start).coerceAtLeast(1L),
                errorReason = e.message ?: e::class.java.simpleName,
            )
        } catch (e: IllegalArgumentException) {
            P2pPingPacketResult(
                sequence = 0,
                isSuccess = false,
                endpointUsed = endpoint,
                latencyMs = (System.currentTimeMillis() - start).coerceAtLeast(1L),
                errorReason = e.message ?: "Malformed response",
            )
        }
    }

    private fun <T> postSignedJson(
        peer: P2pPeerConfig,
        path: String,
        senderPeerId: String,
        timestamp: Long,
        nonce: String,
        keyVersion: Int,
        bodyBytes: ByteArray,
        parser: (String) -> T,
    ): Result<T> {
        val endpoints = resolveCandidateEndpoints(peer)
        var outcome: Result<T> = Result.failure(IllegalArgumentException("No valid endpoint for peer"))
        if (endpoints.isNotEmpty()) {
            val client = P2pOkHttpClientFactory.createPinnedClient(peer.pinSha256, peer.previousPinSha256)
            val canonical =
                P2pCrypto.buildCanonicalSignaturePayload(
                    method = "POST",
                    path = path,
                    peerId = senderPeerId,
                    timestamp = timestamp,
                    nonce = nonce,
                    keyVersion = keyVersion,
                    bodyBytes = bodyBytes,
                )
            val sig = P2pCrypto.signHmacSha256(peer.sharedSecret, canonical)
            for (endpoint in endpoints) {
                val req =
                    Request
                        .Builder()
                        .url("$endpoint$path")
                        .post(bodyBytes.toRequestBody(JSON_MEDIA_TYPE))
                        .addHeader(P2pConstants.HEADER_PEER_ID, senderPeerId)
                        .addHeader(P2pConstants.HEADER_TIMESTAMP, timestamp.toString())
                        .addHeader(P2pConstants.HEADER_NONCE, nonce)
                        .addHeader(P2pConstants.HEADER_KEY_VERSION, keyVersion.toString())
                        .addHeader(P2pConstants.HEADER_SIGNATURE, sig)
                        .build()
                outcome =
                    runCatching {
                        client.newCall(req).execute().use { resp ->
                            val body = resp.body?.string().orEmpty()
                            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}: $body")
                            parser(body)
                        }
                    }
                if (outcome.isSuccess) break
            }
        }
        return outcome
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
