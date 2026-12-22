package dev.zophop.plugin.p2p

import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.api.UrlSecurityValidator
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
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
    val messageId: String = "",
    val transport: String = "HTTPS",
    val encryptPayload: Boolean = true,
    val requireVpn: Boolean = false,
    val endpointOverride: String = "",
    val extraEndpoints: List<String> = emptyList(),
    val localVpnEndpoint: String = "",
    val localLanEndpoint: String = "",
    val timeoutSeconds: Long = 10L,
    val onTransportSent: (() -> Unit)? = null,
)

class P2pClient(
    private val allowLoopbackEndpoints: Boolean = false,
) {
    private val lastWorkingEndpointByPeer = ConcurrentHashMap<String, String>()

    fun isLoopbackEndpointsAllowed(): Boolean = allowLoopbackEndpoints

    fun resolveCandidateEndpoints(
        peer: P2pPeerConfig,
        endpointOverride: String = "",
        requireVpn: Boolean = false,
        extraEndpoints: List<String> = emptyList(),
    ): List<String> {
        val raw =
            if (endpointOverride.isNotBlank()) {
                listOf(endpointOverride.trim().trimEnd('/'))
            } else {
                val configured =
                    (listOf(peer.primaryEndpoint, peer.fallbackEndpoint) + extraEndpoints)
                        .map { it.trim().trimEnd('/') }
                        .filter { it.isNotBlank() }
                        .distinct()
                val remembered = lastWorkingEndpointByPeer[peer.peerId]
                if (remembered != null && remembered in configured) {
                    listOf(remembered) + configured.filterNot { it == remembered }
                } else {
                    configured
                }
            }
        return raw.filter { endpoint ->
            UrlSecurityValidator.isValidUrl(endpoint, allowInsecurePrivateHttp = false) &&
                (allowLoopbackEndpoints || !P2pNetworkUtils.isLoopbackUrl(endpoint)) &&
                (!requireVpn || isVpnEndpointUrl(endpoint))
        }
    }

    fun isVpnEndpointUrl(endpoint: String): Boolean = P2pNetworkUtils.isVpnEndpointUrl(endpoint)

    fun uploadCompanionMedia(
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        mediaId: String,
        fileName: String,
        file: File,
        timeoutSeconds: Long = 120L,
    ): Result<String> {
        val endpoints = resolveCandidateEndpoints(peer = peer)
        if (endpoints.isEmpty() || !file.exists() || !file.isFile) {
            return Result.failure(IllegalStateException("No direct endpoint or media file missing"))
        }
        val client =
            P2pOkHttpClientFactory.createPinnedClient(
                pinSha256 = peer.pinSha256,
                previousPinSha256 = peer.previousPinSha256,
                timeoutSeconds = timeoutSeconds,
            )
        val signedBodyBytes = mediaId.toByteArray(StandardCharsets.UTF_8)
        var lastError = "Direct upload failed"
        for (baseEndpoint in endpoints) {
            val timestamp = System.currentTimeMillis()
            val nonce = UUID.randomUUID().toString()
            val canonical =
                P2pCrypto.buildCanonicalSignaturePayload(
                    method = "POST",
                    path = P2pConstants.PATH_COMPANION_MEDIA_UPLOAD,
                    peerId = localIdentity.peerId,
                    timestamp = timestamp,
                    nonce = nonce,
                    keyVersion = localIdentity.keyVersion,
                    bodyBytes = signedBodyBytes,
                )
            val signature = P2pCrypto.signHmacSha256(peer.sharedSecret, canonical)
            val req =
                Request
                    .Builder()
                    .url("$baseEndpoint${P2pConstants.PATH_COMPANION_MEDIA_UPLOAD}")
                    .post(file.asRequestBody("application/octet-stream".toMediaType()))
                    .addHeader(P2pConstants.HEADER_PEER_ID, localIdentity.peerId)
                    .addHeader(P2pConstants.HEADER_TIMESTAMP, timestamp.toString())
                    .addHeader(P2pConstants.HEADER_NONCE, nonce)
                    .addHeader(P2pConstants.HEADER_KEY_VERSION, localIdentity.keyVersion.toString())
                    .addHeader(P2pConstants.HEADER_SIGNATURE, signature)
                    .addHeader(P2pConstants.HEADER_MEDIA_ID, mediaId)
                    .addHeader(P2pConstants.HEADER_FILE_NAME, fileName)
                    .build()
            val ok =
                runCatching {
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            true
                        } else {
                            lastError = "HTTP ${resp.code}: ${resp.body.string()}"
                            false
                        }
                    }
                }.getOrElse { err ->
                    lastError = err.message ?: "Upload failed"
                    false
                }
            if (ok) {
                lastWorkingEndpointByPeer[peer.peerId] = baseEndpoint
                return Result.success(baseEndpoint)
            }
        }
        return Result.failure(IllegalStateException(lastError))
    }

    fun downloadCompanionMedia(
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        mediaId: String,
        targetFile: File,
        timeoutSeconds: Long = 120L,
    ): Result<File> {
        val endpoints = resolveCandidateEndpoints(peer = peer)
        if (endpoints.isEmpty()) {
            return Result.failure(IllegalStateException("No direct endpoint available"))
        }
        val client =
            P2pOkHttpClientFactory.createPinnedClient(
                pinSha256 = peer.pinSha256,
                previousPinSha256 = peer.previousPinSha256,
                timeoutSeconds = timeoutSeconds,
            )
        val signedBodyBytes = mediaId.toByteArray(StandardCharsets.UTF_8)
        var lastError = "Direct download failed"
        for (baseEndpoint in endpoints) {
            val timestamp = System.currentTimeMillis()
            val nonce = UUID.randomUUID().toString()
            val canonical =
                P2pCrypto.buildCanonicalSignaturePayload(
                    method = "GET",
                    path = P2pConstants.PATH_COMPANION_MEDIA_DOWNLOAD,
                    peerId = localIdentity.peerId,
                    timestamp = timestamp,
                    nonce = nonce,
                    keyVersion = localIdentity.keyVersion,
                    bodyBytes = signedBodyBytes,
                )
            val signature = P2pCrypto.signHmacSha256(peer.sharedSecret, canonical)
            val req =
                Request
                    .Builder()
                    .url("$baseEndpoint${P2pConstants.PATH_COMPANION_MEDIA_DOWNLOAD}")
                    .get()
                    .addHeader(P2pConstants.HEADER_PEER_ID, localIdentity.peerId)
                    .addHeader(P2pConstants.HEADER_TIMESTAMP, timestamp.toString())
                    .addHeader(P2pConstants.HEADER_NONCE, nonce)
                    .addHeader(P2pConstants.HEADER_KEY_VERSION, localIdentity.keyVersion.toString())
                    .addHeader(P2pConstants.HEADER_SIGNATURE, signature)
                    .addHeader(P2pConstants.HEADER_MEDIA_ID, mediaId)
                    .build()
            val tempFile = File(targetFile.parentFile, "${targetFile.name}.part")
            val ok =
                runCatching {
                    targetFile.parentFile?.mkdirs()
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            var written = 0L
                            resp.body.byteStream().use { input ->
                                tempFile.outputStream().use { out ->
                                    written = input.copyTo(out)
                                }
                            }
                            if (written > 0L) {
                                if (targetFile.exists()) targetFile.delete()
                                val moved =
                                    tempFile.renameTo(targetFile) ||
                                        runCatching {
                                            tempFile.copyTo(targetFile, overwrite = true)
                                            tempFile.delete()
                                            true
                                        }.getOrDefault(false)
                                if (!moved) {
                                    tempFile.delete()
                                    lastError = "Failed to finalize downloaded media file"
                                }
                                moved
                            } else {
                                tempFile.delete()
                                lastError = "Empty media stream"
                                false
                            }
                        } else {
                            lastError = "HTTP ${resp.code}"
                            false
                        }
                    }
                }.getOrElse { err ->
                    tempFile.delete()
                    lastError = err.message ?: "Download failed"
                    false
                }
            if (ok) {
                lastWorkingEndpointByPeer[peer.peerId] = baseEndpoint
                return Result.success(targetFile)
            }
        }
        return Result.failure(IllegalStateException(lastError))
    }

    fun sendMessage(request: P2pMessageSendRequest): P2pDeliveryOutcome {
        val (endpoints, validationError) = validateAndResolveEndpoints(request)
        if (validationError != null) {
            return P2pDeliveryOutcome(false, errorReason = validationError)
        }

        val sentNotified = AtomicBoolean(false)
        val stableRequest =
            request.copy(
                messageId = request.messageId.ifBlank { UUID.randomUUID().toString() },
                onTransportSent =
                    request.onTransportSent?.let { cb ->
                        {
                            if (sentNotified.compareAndSet(false, true)) {
                                cb()
                            }
                        }
                    },
            )
        val client =
            P2pOkHttpClientFactory.createPinnedClient(
                pinSha256 = stableRequest.peer.pinSha256,
                previousPinSha256 = stableRequest.peer.previousPinSha256,
                timeoutSeconds = stableRequest.timeoutSeconds,
            )

        val raceResult =
            executeStaggered(endpoints) { endpoint, registerCancel ->
                val startMs = System.currentTimeMillis()
                val outcome = deliverToEndpoint(client, endpoint, stableRequest, registerCancel)
                val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                if (outcome.isSuccess) {
                    AttemptResult.Success(endpoint, outcome.copy(latencyMs = elapsed))
                } else {
                    AttemptResult.Failure(endpoint, outcome.errorReason)
                }
            }

        return when (raceResult) {
            is AttemptResult.Success -> {
                if (stableRequest.peer.peerId.isNotBlank()) {
                    lastWorkingEndpointByPeer[stableRequest.peer.peerId] = raceResult.endpoint
                }
                raceResult.value
            }
            is AttemptResult.Failure -> P2pDeliveryOutcome(false, errorReason = raceResult.errorReason)
        }
    }

    private fun validateAndResolveEndpoints(request: P2pMessageSendRequest): Pair<List<String>, String?> {
        val peer = request.peer
        val endpoints =
            resolveCandidateEndpoints(
                peer = peer,
                endpointOverride = request.endpointOverride,
                requireVpn = request.requireVpn,
                extraEndpoints = request.extraEndpoints,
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
        registerCancel: (() -> Unit) -> Unit,
    ): P2pDeliveryOutcome =
        when (request.transport.uppercase()) {
            "WSS" -> sendViaWebSocket(client, endpoint, request, registerCancel)
            "AUTO" -> {
                val wsOutcome = sendViaWebSocket(client, endpoint, request, registerCancel)
                if (wsOutcome.isSuccess) wsOutcome else sendViaHttpsPost(client, endpoint, request, registerCancel)
            }
            else -> sendViaHttpsPost(client, endpoint, request, registerCancel)
        }

    private fun buildSignedEnvelope(
        request: P2pMessageSendRequest,
        canonicalPath: String,
    ): Pair<P2pEnvelope, ByteArray> {
        val peer = request.peer
        val timestamp = System.currentTimeMillis()
        val nonce = P2pCrypto.generateNonce()
        val messageId = request.messageId.ifBlank { UUID.randomUUID().toString() }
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
        registerCancel: (() -> Unit) -> Unit,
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
            val call = client.newCall(httpReq)
            registerCancel { call.cancel() }
            call.execute().use { resp ->
                val respBody = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    request.onTransportSent?.invoke()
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
        registerCancel: (() -> Unit) -> Unit,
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
                        request.onTransportSent?.invoke()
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
        registerCancel {
            ws.cancel()
            latch.countDown()
        }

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

    @Suppress("LongParameterList")
    fun sendPairHandshake(
        targetEndpoint: String,
        targetPinSha256: String,
        hmacSecret: String,
        pairingToken: String,
        proposedSharedSecret: String = "",
        localIdentity: P2pIdentity,
        localVpnEndpoint: String,
        localLanEndpoint: String,
        localProfileUpdatedAt: Long = localIdentity.profileUpdatedAt,
        localAvatarBase64: String = "",
        localCoverBase64: String = "",
        role: String = P2pConstants.PAIRING_ROLE_PEER,
        platform: String = "",
    ): Result<P2pPairResponse> {
        val cleanEndpoint = targetEndpoint.trim().trimEnd('/')
        val validUrl =
            UrlSecurityValidator.isValidUrl(cleanEndpoint, allowInsecurePrivateHttp = false) &&
                (allowLoopbackEndpoints || !P2pNetworkUtils.isLoopbackUrl(cleanEndpoint))
        if (!validUrl) {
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
                senderListenPort = localIdentity.listenPort,
                pairingToken = pairingToken,
                proposedSharedSecret = proposedSharedSecret,
                timestamp = timestamp,
                nonce = nonce,
                keyVersion = localIdentity.keyVersion,
                senderUsername = localIdentity.username,
                senderProfileUpdatedAt = localProfileUpdatedAt,
                senderAvatarBase64 = localAvatarBase64,
                senderCoverBase64 = localCoverBase64,
                role = role,
                platform = platform,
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

    @Suppress("LongParameterList")
    fun sendHello(
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        localVpnEndpoint: String,
        localLanEndpoint: String,
        extraEndpoints: List<String> = emptyList(),
        requireVpn: Boolean = false,
    ): Result<P2pHelloResponse> =
        postSignedJson(
            peer = peer,
            path = P2pConstants.PATH_HELLO,
            senderPeerId = localIdentity.peerId,
            keyVersion = peer.keyVersion,
            extraEndpoints = extraEndpoints,
            requireVpn = requireVpn,
            payloadBuilder = { timestamp, nonce ->
                val helloReq =
                    P2pHelloRequest(
                        senderPeerId = localIdentity.peerId,
                        senderDeviceName = localIdentity.deviceName,
                        senderVpnEndpoint = localVpnEndpoint,
                        senderLanEndpoint = localLanEndpoint,
                        senderListenPort = localIdentity.listenPort,
                        senderPinSha256 = localIdentity.pinSha256,
                        timestamp = timestamp,
                        nonce = nonce,
                        keyVersion = peer.keyVersion,
                        senderProfileUpdatedAt = localIdentity.profileUpdatedAt,
                        senderUsername = localIdentity.username,
                    )
                AppJson.encodeToString(helloReq).toByteArray(StandardCharsets.UTF_8)
            },
            parser = { respBody -> AppJson.decodeFromString<P2pHelloResponse>(respBody) },
        )

    @Suppress("LongParameterList")
    fun sendRotateKey(
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        newSharedSecret: String = "",
        newPinSha256: String = "",
        newKeyVersion: Int,
        extraEndpoints: List<String> = emptyList(),
        requireVpn: Boolean = false,
    ): Result<P2pRotateKeyResponse> =
        postSignedJson(
            peer = peer,
            path = P2pConstants.PATH_ROTATE_KEY,
            senderPeerId = localIdentity.peerId,
            keyVersion = peer.keyVersion,
            extraEndpoints = extraEndpoints,
            requireVpn = requireVpn,
            payloadBuilder = { timestamp, nonce ->
                val rotateReq =
                    P2pRotateKeyRequest(
                        senderPeerId = localIdentity.peerId,
                        newSharedSecret = newSharedSecret,
                        newPinSha256 = newPinSha256,
                        newKeyVersion = newKeyVersion,
                        timestamp = timestamp,
                        nonce = nonce,
                    )
                AppJson.encodeToString(rotateReq).toByteArray(StandardCharsets.UTF_8)
            },
            parser = { respBody -> AppJson.decodeFromString<P2pRotateKeyResponse>(respBody) },
        )

    @Suppress("LongParameterList")
    fun sendReadReceipt(
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        messageIds: List<String>,
        status: String = "READ",
        extraEndpoints: List<String> = emptyList(),
        requireVpn: Boolean = false,
    ): Result<P2pReceiptResponse> {
        if (messageIds.isEmpty()) return Result.success(P2pReceiptResponse(updatedCount = 0))
        return postSignedJson(
            peer = peer,
            path = P2pConstants.PATH_RECEIPT,
            senderPeerId = localIdentity.peerId,
            keyVersion = peer.keyVersion,
            extraEndpoints = extraEndpoints,
            requireVpn = requireVpn,
            payloadBuilder = { timestamp, nonce ->
                val receiptReq =
                    P2pReceiptRequest(
                        senderPeerId = localIdentity.peerId,
                        messageIds = messageIds,
                        status = status,
                        timestamp = timestamp,
                        nonce = nonce,
                        keyVersion = peer.keyVersion,
                    )
                AppJson.encodeToString(receiptReq).toByteArray(StandardCharsets.UTF_8)
            },
            parser = { respBody -> AppJson.decodeFromString<P2pReceiptResponse>(respBody) },
        )
    }

    fun pullPendingMessages(
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        limit: Int = 50,
        extraEndpoints: List<String> = emptyList(),
        requireVpn: Boolean = false,
        includeProfile: Boolean = false,
    ): Result<P2pPullResponse> =
        postSignedJson(
            peer = peer,
            path = P2pConstants.PATH_PULL,
            senderPeerId = localIdentity.peerId,
            keyVersion = peer.keyVersion,
            extraEndpoints = extraEndpoints,
            requireVpn = requireVpn,
            payloadBuilder = { timestamp, nonce ->
                val pullReq =
                    P2pPullRequest(
                        senderPeerId = localIdentity.peerId,
                        limit = limit.coerceIn(1, 100),
                        timestamp = timestamp,
                        nonce = nonce,
                        keyVersion = peer.keyVersion,
                        includeProfile = includeProfile,
                    )
                AppJson.encodeToString(pullReq).toByteArray(StandardCharsets.UTF_8)
            },
            parser = { respBody -> AppJson.decodeFromString<P2pPullResponse>(respBody) },
        )

    fun ackPulledMessages(
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        messageIds: List<String>,
        extraEndpoints: List<String> = emptyList(),
        requireVpn: Boolean = false,
    ): Result<P2pReceiptResponse> {
        if (messageIds.isEmpty()) return Result.success(P2pReceiptResponse(updatedCount = 0))
        return postSignedJson(
            peer = peer,
            path = P2pConstants.PATH_PULL_ACK,
            senderPeerId = localIdentity.peerId,
            keyVersion = peer.keyVersion,
            extraEndpoints = extraEndpoints,
            requireVpn = requireVpn,
            payloadBuilder = { timestamp, nonce ->
                val ackReq =
                    P2pReceiptRequest(
                        senderPeerId = localIdentity.peerId,
                        messageIds = messageIds,
                        status = "DELIVERED",
                        timestamp = timestamp,
                        nonce = nonce,
                        keyVersion = peer.keyVersion,
                    )
                AppJson.encodeToString(ackReq).toByteArray(StandardCharsets.UTF_8)
            },
            parser = { respBody -> AppJson.decodeFromString<P2pReceiptResponse>(respBody) },
        )
    }

    fun createPingClient(
        peer: P2pPeerConfig,
        timeoutSeconds: Long = 5L,
    ): OkHttpClient = P2pOkHttpClientFactory.createPinnedClient(peer.pinSha256, peer.previousPinSha256, timeoutSeconds)

    fun pingPeer(
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        extraEndpoints: List<String> = emptyList(),
        requireVpn: Boolean = false,
    ): Result<Pair<P2pHealthResponse, Long>> {
        val sample =
            pingSinglePacket(
                peer = peer,
                localIdentity = localIdentity,
                sequence = 1,
                extraEndpoints = extraEndpoints,
                requireVpn = requireVpn,
            )
        return if (sample.isSuccess && sample.health != null) {
            Result.success(sample.health to sample.latencyMs)
        } else {
            Result.failure(IOException(sample.errorReason.ifBlank { "Ping failed" }))
        }
    }

    @Suppress("LongParameterList")
    fun pingSinglePacket(
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        sequence: Int,
        existingClient: OkHttpClient? = null,
        extraEndpoints: List<String> = emptyList(),
        requireVpn: Boolean = false,
    ): P2pPingPacketResult {
        val endpoints = resolveCandidateEndpoints(peer, requireVpn = requireVpn, extraEndpoints = extraEndpoints)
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
                        requireVpn -> "No valid VPN HTTPS endpoint configured for peer"
                        else -> "No valid HTTPS endpoint configured for peer"
                    },
            )

        if (endpoints.isNotEmpty() && hasPins && hasSecret) {
            val client = existingClient ?: createPingClient(peer)
            val raceResult =
                executeStaggered(endpoints) { endpoint, registerCancel ->
                    val attempt =
                        pingSingleEndpoint(
                            client = client,
                            endpoint = endpoint,
                            peer = peer,
                            localIdentity = localIdentity,
                            closeConnection = existingClient == null,
                            registerCancel = registerCancel,
                        ).copy(sequence = sequence)
                    if (attempt.isSuccess) {
                        AttemptResult.Success(endpoint, attempt)
                    } else {
                        AttemptResult.Failure(endpoint, "[$endpoint] ${attempt.errorReason}")
                    }
                }
            finalSample =
                when (raceResult) {
                    is AttemptResult.Success -> {
                        if (peer.peerId.isNotBlank()) {
                            lastWorkingEndpointByPeer[peer.peerId] = raceResult.endpoint
                        }
                        raceResult.value
                    }
                    is AttemptResult.Failure ->
                        P2pPingPacketResult(
                            sequence = sequence,
                            isSuccess = false,
                            endpointUsed = endpoints.first(),
                            errorReason = raceResult.errorReason,
                        )
                }
        }
        return finalSample
    }

    @Suppress("LongParameterList")
    private fun pingSingleEndpoint(
        client: OkHttpClient,
        endpoint: String,
        peer: P2pPeerConfig,
        localIdentity: P2pIdentity,
        closeConnection: Boolean,
        registerCancel: (() -> Unit) -> Unit,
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
            val call = client.newCall(req)
            registerCancel { call.cancel() }
            call.execute().use { resp ->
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

    @Suppress("LongParameterList")
    private fun <T> postSignedJson(
        peer: P2pPeerConfig,
        path: String,
        senderPeerId: String,
        keyVersion: Int,
        extraEndpoints: List<String> = emptyList(),
        requireVpn: Boolean = false,
        payloadBuilder: (timestamp: Long, nonce: String) -> ByteArray,
        parser: (String) -> T,
    ): Result<T> {
        val endpoints = resolveCandidateEndpoints(peer, requireVpn = requireVpn, extraEndpoints = extraEndpoints)
        if (endpoints.isEmpty()) {
            val msg = if (requireVpn) "No valid VPN endpoint for peer" else "No valid endpoint for peer"
            return Result.failure(IllegalArgumentException(msg))
        }

        val client = P2pOkHttpClientFactory.createPinnedClient(peer.pinSha256, peer.previousPinSha256)
        val raceResult =
            executeStaggered(endpoints) { endpoint, registerCancel ->
                executeSingleSignedJson(
                    client = client,
                    endpoint = endpoint,
                    path = path,
                    peer = peer,
                    senderPeerId = senderPeerId,
                    keyVersion = keyVersion,
                    payloadBuilder = payloadBuilder,
                    parser = parser,
                    registerCancel = registerCancel,
                )
            }

        return when (raceResult) {
            is AttemptResult.Success -> {
                if (peer.peerId.isNotBlank()) {
                    lastWorkingEndpointByPeer[peer.peerId] = raceResult.endpoint
                }
                Result.success(raceResult.value)
            }
            is AttemptResult.Failure -> Result.failure(IOException(raceResult.errorReason))
        }
    }

    @Suppress("LongParameterList")
    private fun <T> executeSingleSignedJson(
        client: OkHttpClient,
        endpoint: String,
        path: String,
        peer: P2pPeerConfig,
        senderPeerId: String,
        keyVersion: Int,
        payloadBuilder: (Long, String) -> ByteArray,
        parser: (String) -> T,
        registerCancel: (() -> Unit) -> Unit,
    ): AttemptResult<T> {
        val timestamp = System.currentTimeMillis()
        val nonce = P2pCrypto.generateNonce()
        val bodyBytes = payloadBuilder(timestamp, nonce)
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

        return try {
            val call = client.newCall(req)
            registerCancel { call.cancel() }
            call.execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    AttemptResult.Failure(endpoint, "HTTP ${resp.code}: $body")
                } else {
                    AttemptResult.Success(endpoint, parser(body))
                }
            }
        } catch (e: IOException) {
            AttemptResult.Failure(endpoint, e.message ?: "Network error ($endpoint)")
        } catch (e: IllegalArgumentException) {
            AttemptResult.Failure(endpoint, e.message ?: "Invalid response ($endpoint)")
        }
    }

    private fun <T> executeStaggered(
        endpoints: List<String>,
        attempt: (endpoint: String, registerCancel: (() -> Unit) -> Unit) -> AttemptResult<T>,
    ): AttemptResult<T> {
        if (endpoints.size == 1) {
            return attempt(endpoints.first()) {}
        }

        val state = RaceCoordinatorState<T>(endpoints)
        try {
            runStaggeredRaceLoop(state, attempt)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            state.cancelAll()
            state.errors[0] = "Interrupted"
        }

        val combinedError =
            endpoints.indices
                .mapNotNull { idx -> state.errors[idx]?.takeIf { it.isNotBlank() } }
                .joinToString(" | ")
                .ifBlank { "Failed to connect to peer" }
        return state.winner ?: AttemptResult.Failure(endpoints.last(), combinedError)
    }

    private fun <T> runStaggeredRaceLoop(
        state: RaceCoordinatorState<T>,
        attempt: (endpoint: String, registerCancel: (() -> Unit) -> Unit) -> AttemptResult<T>,
    ) {
        launchNextRaceAttempt(state, attempt)
        while (state.finishedCount < state.endpoints.size && state.winner == null) {
            val item = state.pollNextCompletion()
            if (item == null) {
                launchNextRaceAttempt(state, attempt)
                continue
            }
            state.finishedCount++
            when (val r = item.result) {
                is AttemptResult.Success -> {
                    state.cancelAll()
                    state.winner = r
                }
                is AttemptResult.Failure -> {
                    state.errors[item.index] = r.errorReason
                    if (state.finishedCount >= state.launchedCount) {
                        launchNextRaceAttempt(state, attempt)
                    }
                }
            }
        }
    }

    private fun <T> launchNextRaceAttempt(
        state: RaceCoordinatorState<T>,
        attempt: (endpoint: String, registerCancel: (() -> Unit) -> Unit) -> AttemptResult<T>,
    ) {
        if (state.launchedCount >= state.endpoints.size) return
        val index = state.launchedCount++
        val endpoint = state.endpoints[index]
        RACE_EXECUTOR.execute {
            var result: AttemptResult<T>? = null
            try {
                if (!state.cancelled.get()) {
                    result =
                        attempt(endpoint) { cancelFn ->
                            state.activeCancellers.add(cancelFn)
                            if (state.cancelled.get()) {
                                runCatching { cancelFn() }
                            }
                        }
                }
            } finally {
                state.queue.offer(
                    AttemptCompletion(
                        index = index,
                        result = result ?: AttemptResult.Failure(endpoint, "Cancelled"),
                    ),
                )
            }
        }
    }

    private class RaceCoordinatorState<T>(
        val endpoints: List<String>,
    ) {
        val queue = LinkedBlockingQueue<AttemptCompletion<T>>()
        val activeCancellers = CopyOnWriteArrayList<() -> Unit>()
        val cancelled = AtomicBoolean(false)
        val errors = arrayOfNulls<String>(endpoints.size)
        var launchedCount = 0
        var finishedCount = 0
        var winner: AttemptResult.Success<T>? = null

        fun pollNextCompletion(): AttemptCompletion<T>? =
            if (launchedCount < endpoints.size) {
                queue.poll(STAGGER_DELAY_MS, TimeUnit.MILLISECONDS)
            } else {
                queue.take()
            }

        fun cancelAll() {
            cancelled.set(true)
            activeCancellers.forEach { runCatching { it() } }
        }
    }

    private sealed interface AttemptResult<out T> {
        data class Success<T>(
            val endpoint: String,
            val value: T,
        ) : AttemptResult<T>

        data class Failure(
            val endpoint: String,
            val errorReason: String,
        ) : AttemptResult<Nothing>
    }

    private data class AttemptCompletion<T>(
        val index: Int,
        val result: AttemptResult<T>,
    )

    companion object {
        private const val STAGGER_DELAY_MS = 300L
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val THREAD_COUNTER = AtomicInteger(1)
        private val RACE_EXECUTOR: ExecutorService =
            Executors.newCachedThreadPool { runnable ->
                Thread(runnable, "P2pRace-${THREAD_COUNTER.getAndIncrement()}").apply {
                    isDaemon = true
                }
            }

        @Suppress("LongParameterList")
        fun createSignedEncryptedEnvelope(
            peer: P2pPeerConfig,
            localIdentity: P2pIdentity,
            messageId: String,
            topic: String,
            body: String,
            messageTimestampMs: Long = System.currentTimeMillis(),
            localVpnEndpoint: String = "",
            localLanEndpoint: String = "",
            canonicalPath: String = P2pConstants.PATH_PULL,
        ): P2pEnvelope {
            val nonce = P2pCrypto.generateNonce()
            val encBody = P2pCrypto.encryptE2eePayload(body, peer.sharedSecret)
            val unsigned =
                P2pEnvelope(
                    messageId = messageId,
                    senderPeerId = localIdentity.peerId,
                    targetPeerId = peer.peerId,
                    topic = topic.ifBlank { P2pConstants.DIRECT_CHAT_TOPIC },
                    body = "",
                    encryptedBody = encBody,
                    isEncrypted = true,
                    timestamp = messageTimestampMs,
                    nonce = nonce,
                    keyVersion = peer.keyVersion,
                    signature = "",
                    senderVpnEndpoint = localVpnEndpoint,
                    senderLanEndpoint = localLanEndpoint,
                    senderDeviceName = localIdentity.deviceName,
                )
            val unsignedBytes = AppJson.encodeToString(unsigned).toByteArray(StandardCharsets.UTF_8)
            val canonical =
                P2pCrypto.buildCanonicalSignaturePayload(
                    method = "POST",
                    path = canonicalPath,
                    peerId = localIdentity.peerId,
                    timestamp = messageTimestampMs,
                    nonce = nonce,
                    keyVersion = peer.keyVersion,
                    bodyBytes = unsignedBytes,
                )
            val signature = P2pCrypto.signHmacSha256(peer.sharedSecret, canonical)
            return unsigned.copy(signature = signature)
        }
    }
}
