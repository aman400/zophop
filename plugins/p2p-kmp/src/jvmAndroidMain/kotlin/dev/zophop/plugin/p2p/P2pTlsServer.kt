package dev.zophop.plugin.p2p

import dev.zophop.data.CredentialRepository
import dev.zophop.domain.model.AppJson
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respondOutputStream
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.webSocket
import io.ktor.utils.io.jvm.javaio.toInputStream
import io.ktor.utils.io.readAvailable
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import io.ktor.websocket.send
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

data class ActivePairingValidationResult(
    val isValid: Boolean,
    val sharedSecret: String = "",
    val errorReason: String = "",
)

class P2pTlsServer(
    private val credentialRepository: CredentialRepository,
    private val onMessageReceived: suspend (P2pInboundMessage) -> Int,
    private val pairingValidator: (String) -> ActivePairingValidationResult = {
        ActivePairingValidationResult(false, errorReason = "No active pairing session on this device")
    },
    private val onPeerPaired: suspend (P2pPeerConfig) -> Unit = {},
    private val allowLoopback: Boolean = false,
    private val onReceiptReceived: suspend (senderPeerId: String, messageIds: List<String>, status: String) -> Int = { _, _, _ -> 0 },
    private val onCountPendingForPeer: suspend (peerId: String, isVpnTransport: Boolean) -> Int = { _, _ -> 0 },
    private val onPullPendingForPeer: suspend (peerId: String, limit: Int, isVpnTransport: Boolean) -> List<P2pEnvelope> =
        { _, _, _ -> emptyList() },
    private val onPullAckFromPeer: suspend (peerId: String, messageIds: List<String>) -> Int = { _, _ -> 0 },
    private val onPeerAuthenticatedRequest: (peerId: String) -> Unit = {},
    private val onPairProfileImageSave: suspend (peerId: String, avatarBase64: String, coverBase64: String) -> Pair<String, String> =
        { _, _, _ -> "" to "" },
    private val onBuildLocalPairProfile: suspend (P2pIdentity) -> P2pProfileSyncPayload? = { null },
    private val onPullProfileForPeer: suspend (peerId: String, isVpnTransport: Boolean) -> P2pEnvelope? = { _, _ -> null },
    private val onHasActiveLiveLocationForPeer: suspend (peerId: String) -> Boolean = { false },
    private val onCompanionPairRequest: (
        suspend (
            req: P2pPairRequest,
            finalSharedSecret: String,
            normalizedPin: String,
            primaryEndpoint: String,
            fallbackEndpoint: String,
            pairingToken: String,
        ) -> P2pPairResponse?
    )? = null,
    private val onCompanionMediaUpload: (
        suspend (peerId: String, mediaId: String, fileName: String, input: InputStream) -> Boolean
    )? = null,
    private val onCompanionMediaDownload: (
        suspend (peerId: String, mediaId: String, output: OutputStream) -> Boolean
    )? = null,
    private val onCompanionMediaDownloadCheck: (
        suspend (peerId: String, mediaId: String) -> Int
    )? = null,
) {
    private val nonceCache = NonceReplayCache()
    private val messageIdCache = NonceReplayCache(ttlMs = MESSAGE_DEDUP_TTL_MS, maxEntries = MAX_DEDUP_MESSAGE_IDS)
    private val isRunning = AtomicBoolean(false)
    private val connectionSemaphore = Semaphore(MAX_CONCURRENT_CONNECTIONS)
    private val backendPortToMeta = ConcurrentHashMap<Int, InboundConnectionMeta>()
    private val activeClientSockets = ConcurrentHashMap.newKeySet<Socket>()

    private var serverScope: CoroutineScope? = null
    private var sslServerSocket: SSLServerSocket? = null
    private var ktorEngine: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private var activePort: Int = 0
    private var loopbackBackendPort: Int = 0

    @Volatile
    private var currentIdentity: P2pIdentity? = null

    fun boundPort(): Int = activePort

    fun isServerRunning(): Boolean = isRunning.get()

    @Suppress("TooGenericExceptionCaught")
    suspend fun start(
        identity: P2pIdentity,
        requestedPort: Int = identity.listenPort,
    ): Int {
        stop()
        currentIdentity = identity
        val scopeExceptionHandler =
            CoroutineExceptionHandler { _, throwable ->
                p2pLogWarn(TAG, "Unhandled error in P2pTlsServer scope: ${throwable.message}", throwable)
            }
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob() + scopeExceptionHandler)
        serverScope = scope
        var createdServerSocket: SSLServerSocket? = null

        try {
            val ktor =
                embeddedServer(CIO, port = 0, host = "127.0.0.1") {
                    install(WebSockets) {
                        maxFrameSize = MAX_MESSAGE_BODY_BYTES.toLong()
                    }
                    routing {
                        get(P2pConstants.PATH_HEALTH) {
                            handleHealthRoute(call)
                        }
                        post(P2pConstants.PATH_MESSAGE) {
                            handleMessagePostRoute(call)
                        }
                        post(P2pConstants.PATH_PAIR) {
                            handlePairRoute(call)
                        }
                        post(P2pConstants.PATH_HELLO) {
                            handleHelloRoute(call)
                        }
                        post(P2pConstants.PATH_ROTATE_KEY) {
                            handleRotateKeyRoute(call)
                        }
                        post(P2pConstants.PATH_RECEIPT) {
                            handleReceiptRoute(call)
                        }
                        post(P2pConstants.PATH_PULL) {
                            handlePullRoute(call)
                        }
                        post(P2pConstants.PATH_PULL_ACK) {
                            handlePullAckRoute(call)
                        }
                        post(P2pConstants.PATH_COMPANION_MEDIA_UPLOAD) {
                            handleCompanionMediaUploadRoute(call)
                        }
                        get(P2pConstants.PATH_COMPANION_MEDIA_DOWNLOAD) {
                            handleCompanionMediaDownloadRoute(call)
                        }
                        webSocket(P2pConstants.PATH_WS) {
                            handleWebSocketSession(this)
                        }
                    }
                }
            ktorEngine = ktor
            ktor.start(wait = false)
            loopbackBackendPort = ktor.engine.resolvedConnectors().first().port

            val sslContext = P2pCrypto.createServerSslContext(identity)
            val serverSocket = sslContext.serverSocketFactory.createServerSocket() as SSLServerSocket
            createdServerSocket = serverSocket
            serverSocket.reuseAddress = true
            val supported = serverSocket.supportedProtocols.toSet()
            val desired = listOf("TLSv1.3", "TLSv1.2").filter { it in supported }.toTypedArray()
            if (desired.isNotEmpty()) {
                serverSocket.enabledProtocols = desired
            }
            val bindPort =
                if (requestedPort == 0) 0 else requestedPort.coerceIn(P2pConstants.MIN_PORT, P2pConstants.MAX_PORT)
            serverSocket.bind(InetSocketAddress(bindPort))
            sslServerSocket = serverSocket
            activePort = serverSocket.localPort
            isRunning.set(true)

            val acceptLoopReady = CompletableDeferred<Unit>()
            scope.launch {
                acceptLoopReady.complete(Unit)
                runAcceptLoop(serverSocket, scope)
            }
            acceptLoopReady.await()
            return activePort
        } catch (t: Throwable) {
            runCatching { createdServerSocket?.close() }
            stop()
            throw t
        }
    }

    fun stop() {
        isRunning.set(false)
        activePort = 0
        loopbackBackendPort = 0
        backendPortToMeta.clear()
        runCatching { sslServerSocket?.close() }
        sslServerSocket = null
        activeClientSockets.forEach { socket ->
            runCatching { socket.close() }
        }
        activeClientSockets.clear()
        runCatching { ktorEngine?.stop(150L, 400L) }
        ktorEngine = null
        serverScope?.cancel()
        serverScope = null
    }

    private fun runAcceptLoop(
        serverSocket: SSLServerSocket,
        scope: CoroutineScope,
    ) {
        while (isRunning.get() && !serverSocket.isClosed) {
            try {
                val clientSocket = serverSocket.accept() as SSLSocket
                if (!connectionSemaphore.tryAcquire()) {
                    runCatching { clientSocket.close() }
                    continue
                }
                scope.launch {
                    try {
                        handleTlsConnection(clientSocket)
                    } finally {
                        connectionSemaphore.release()
                    }
                }
            } catch (_: SocketException) {
                break
            } catch (e: IOException) {
                if (isRunning.get()) {
                    p2pLogWarn(TAG, "TLS accept loop IO error: ${e.message}")
                }
            }
        }
    }

    private suspend fun handleTlsConnection(tlsSocket: SSLSocket) {
        val networkMode = currentIdentity?.networkMode ?: P2pConstants.MODE_VPN_AND_LAN
        val classification =
            P2pNetworkUtils.classifyInboundSocket(
                localAddress = tlsSocket.localAddress,
                remoteAddress = tlsSocket.inetAddress,
                networkMode = networkMode,
                allowLoopback = allowLoopback,
            )
        if (!classification.allowed) {
            p2pLogWarn(
                TAG,
                "Rejected P2P socket from ${tlsSocket.inetAddress?.hostAddress} under mode $networkMode (${classification.interfaceName})",
            )
            runCatching { tlsSocket.close() }
            return
        }

        var backendSocket: Socket? = null
        activeClientSockets.add(tlsSocket)
        try {
            tlsSocket.soTimeout = SOCKET_SO_TIMEOUT_MS
            tlsSocket.tcpNoDelay = true
            tlsSocket.startHandshake()

            val remoteIp = tlsSocket.inetAddress?.let { P2pNetworkUtils.cleanHostAddressPublic(it) }.orEmpty()
            val backend = Socket("127.0.0.1", loopbackBackendPort)
            backendSocket = backend
            activeClientSockets.add(backend)
            backendPortToMeta[backend.localPort] = InboundConnectionMeta(isVpn = classification.isVpn, remoteIp = remoteIp)
            backend.soTimeout = SOCKET_SO_TIMEOUT_MS
            backend.tcpNoDelay = true
            withContext(Dispatchers.IO) {
                val upstreamJob =
                    launch {
                        pumpStream(
                            input = tlsSocket.inputStream,
                            output = backend.outputStream,
                            onEof = { runCatching { backend.shutdownOutput() } },
                        )
                    }
                val downstreamJob =
                    launch {
                        pumpStream(
                            input = backend.inputStream,
                            output = tlsSocket.outputStream,
                            onEof = { runCatching { tlsSocket.shutdownOutput() } },
                        )
                    }
                upstreamJob.join()
                downstreamJob.join()
            }
            if (remoteIp.isNotBlank()) {
                p2pLogDebug(TAG, "Completed P2P TLS session with $remoteIp via ${classification.interfaceName}")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            // Expected on normal socket close / abrupt peer disconnect
        } finally {
            backendSocket?.let { backend ->
                backendPortToMeta.remove(backend.localPort)
                activeClientSockets.remove(backend)
                runCatching { backend.close() }
            }
            activeClientSockets.remove(tlsSocket)
            runCatching { tlsSocket.close() }
        }
    }

    private fun pumpStream(
        input: InputStream,
        output: OutputStream,
        onEof: () -> Unit,
    ) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        try {
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                output.flush()
            }
            onEof()
        } catch (_: IOException) {
            // Socket closed
        }
    }

    private suspend fun handleHealthRoute(call: io.ktor.server.routing.RoutingCall) {
        val identity = currentIdentity ?: P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        val auth = verifyAuthenticatedRequest(call, P2pConstants.PATH_HEALTH, "GET", ByteArray(0))
        val peer = auth.peer
        if (peer == null) {
            call.respondJsonError(HttpStatusCode.Unauthorized, auth.errorReason)
            return
        }
        onPeerAuthenticatedRequest(peer.peerId)
        val isVpn = isCallOverVpn(call)
        val pendingCount = runCatching { onCountPendingForPeer(peer.peerId, isVpn) }.getOrDefault(0).coerceAtLeast(0)
        val hasActiveLiveLocation = runCatching { onHasActiveLiveLocationForPeer(peer.peerId) }.getOrDefault(false)
        val resp =
            P2pHealthResponse(
                peerId = identity.peerId,
                deviceName = identity.deviceName,
                keyVersion = identity.keyVersion,
                networkMode = identity.networkMode,
                pendingMessageCount = pendingCount,
                profileUpdatedAt = identity.profileUpdatedAt,
                username = identity.username,
                hasActiveLiveLocation = hasActiveLiveLocation,
            )
        call.respondText(AppJson.encodeToString(resp), ContentType.Application.Json, HttpStatusCode.OK)
    }

    private suspend fun handleMessagePostRoute(call: io.ktor.server.routing.RoutingCall) {
        val identity = currentIdentity ?: P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        val rawBody = receiveBoundedText(call, MAX_MESSAGE_BODY_BYTES)
        if (rawBody == null) {
            call.respondJsonError(HttpStatusCode.PayloadTooLarge, "Request body exceeds maximum allowed size")
            return
        }
        val bodyBytes = rawBody.toByteArray(StandardCharsets.UTF_8)
        val auth = verifyAuthenticatedRequest(call, P2pConstants.PATH_MESSAGE, "POST", bodyBytes)
        val peer = auth.peer
        val envelope = if (peer != null) runCatching { AppJson.decodeFromString<P2pEnvelope>(rawBody) }.getOrNull() else null

        when {
            peer == null -> call.respondJsonError(HttpStatusCode.Unauthorized, auth.errorReason)
            envelope == null -> call.respondJsonError(HttpStatusCode.BadRequest, "Malformed P2P envelope")
            !envelope.senderPeerId.equals(peer.peerId, ignoreCase = true) ->
                call.respondJsonError(HttpStatusCode.Forbidden, "Sender peerId mismatch")
            else -> {
                onPeerAuthenticatedRequest(peer.peerId)
                val processResult = processVerifiedEnvelope(envelope, peer, identity, viaWebSocket = false)
                if (processResult.error != null) {
                    call.respondJsonError(HttpStatusCode.BadRequest, processResult.error)
                } else {
                    val ack =
                        P2pMessageAck(
                            messageId = envelope.messageId,
                            receiverPeerId = identity.peerId,
                            triggeredWorkflows = processResult.triggeredCount,
                            serverKeyVersion = identity.keyVersion,
                        )
                    call.respondText(AppJson.encodeToString(ack), ContentType.Application.Json, HttpStatusCode.OK)
                }
            }
        }
    }

    private suspend fun handlePairRoute(call: io.ktor.server.routing.RoutingCall) {
        val identity = currentIdentity ?: P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        val rawBody = receiveBoundedText(call, MAX_PAIR_BODY_BYTES)
        if (rawBody == null) {
            call.respondJsonError(HttpStatusCode.PayloadTooLarge, "Request body exceeds maximum allowed size")
            return
        }
        val req = runCatching { AppJson.decodeFromString<P2pPairRequest>(rawBody) }.getOrNull()
        val headerSig = call.request.headers[P2pConstants.HEADER_SIGNATURE].orEmpty()
        val verified = verifyPairRequest(req, headerSig)
        if (verified.errorStatus != null || req == null) {
            val reason = verified.errorReason.ifBlank { "Invalid pairing request payload" }
            p2pLogWarn(TAG, "Rejected P2P pair request from ${req?.senderPeerId ?: "unknown"}: $reason")
            call.respondJsonError(
                verified.errorStatus ?: HttpStatusCode.BadRequest,
                reason,
            )
            return
        }

        val proposedSecret = req.proposedSharedSecret.trim()
        val rotatedSecret = proposedSecret.isNotBlank() && proposedSecret != verified.sharedSecret
        val finalSharedSecret = if (rotatedSecret) proposedSecret else verified.sharedSecret
        val existingPeer = P2pIdentityStore.findPeerByPeerId(credentialRepository, req.senderPeerId)
        val validLan = sanitizePeerEndpoint(req.senderLanEndpoint)
        val validVpn =
            resolveObservedVpnEndpoint(
                declaredVpn = req.senderVpnEndpoint,
                declaredLan = validLan,
                senderListenPort = req.senderListenPort,
                meta = callMeta(call),
                existingPeer = existingPeer,
            )
        val (primaryEndpoint, fallbackEndpoint) =
            P2pIdentityStore.mergeEndpoints(
                existingPrimary = existingPeer?.primaryEndpoint.orEmpty(),
                existingFallback = existingPeer?.fallbackEndpoint.orEmpty(),
                incomingVpn = validVpn,
                incomingLan = validLan,
            )
        val incomingUsername =
            req.senderUsername
                .takeIf { it.isNotBlank() && P2pIdentityStore.isValidUsername(it) }
                ?.let(P2pIdentityStore::normalizeUsername)
                ?: existingPeer?.username.orEmpty()
        val (savedAvatarUri, savedCoverUri) =
            if (req.senderAvatarBase64.isNotBlank() || req.senderCoverBase64.isNotBlank()) {
                runCatching {
                    onPairProfileImageSave(req.senderPeerId, req.senderAvatarBase64, req.senderCoverBase64)
                }.getOrDefault("" to "")
            } else {
                "" to ""
            }
        val resolvedAvatarUri = savedAvatarUri.ifBlank { existingPeer?.avatarUri.orEmpty() }
        val resolvedCoverUri = savedCoverUri.ifBlank { existingPeer?.coverUri.orEmpty() }
        val localPairProfile = runCatching { onBuildLocalPairProfile(identity) }.getOrNull()
        val peerConfig =
            P2pPeerConfig(
                credentialId = existingPeer?.credentialId.orEmpty(),
                name =
                    P2pIdentityStore
                        .resolveUpdatedPeerDisplayName(existingPeer, req.senderDeviceName)
                        .ifBlank { "Peer ${req.senderPeerId.take(6)}" },
                peerId = req.senderPeerId,
                deviceName = req.senderDeviceName,
                username = incomingUsername,
                primaryEndpoint = primaryEndpoint,
                fallbackEndpoint = fallbackEndpoint,
                pinSha256 = P2pCrypto.normalizePin(req.senderPinSha256),
                previousPinSha256 = existingPeer?.pinSha256?.takeIf { it != P2pCrypto.normalizePin(req.senderPinSha256) }.orEmpty(),
                sharedSecret = finalSharedSecret,
                previousSharedSecret = existingPeer?.sharedSecret?.takeIf { it != finalSharedSecret }.orEmpty(),
                keyVersion = maxOf(existingPeer?.keyVersion ?: 1, req.keyVersion),
                lastSeenAt = System.currentTimeMillis(),
                requireVpnOverride = existingPeer?.requireVpnOverride,
                requireHealthCheckOverride = existingPeer?.requireHealthCheckOverride,
                preconditionIds = existingPeer?.preconditionIds.orEmpty(),
                maxAutoRetriesOverride = existingPeer?.maxAutoRetriesOverride,
                avatarUri = resolvedAvatarUri,
                coverUri = resolvedCoverUri,
                remoteProfileUpdatedAt = maxOf(existingPeer?.remoteProfileUpdatedAt ?: 0L, req.senderProfileUpdatedAt),
                syncedLocalProfileUpdatedAt =
                    maxOf(
                        existingPeer?.syncedLocalProfileUpdatedAt ?: 0L,
                        localPairProfile?.profileUpdatedAt ?: 0L,
                    ),
            )
        val isCompanionRequest = req.role.equals(P2pConstants.PAIRING_ROLE_COMPANION, ignoreCase = true)
        val companionResponse =
            if (isCompanionRequest && onCompanionPairRequest != null) {
                onCompanionPairRequest.invoke(
                    req,
                    finalSharedSecret,
                    P2pCrypto.normalizePin(req.senderPinSha256),
                    primaryEndpoint,
                    fallbackEndpoint,
                    req.pairingToken,
                )
            } else {
                null
            }
        if (companionResponse != null && companionResponse.status.equals("LIMIT_REACHED", ignoreCase = true)) {
            call.respondText(AppJson.encodeToString(companionResponse), ContentType.Application.Json, HttpStatusCode.TooManyRequests)
            return
        }
        val saved = P2pIdentityStore.upsertPeer(credentialRepository, peerConfig, existingPeer?.credentialId)
        onPeerPaired(P2pIdentityStore.credentialToPeer(saved))

        val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(identity.listenPort)
        val response =
            companionResponse
                ?: P2pPairResponse(
                    peerId = identity.peerId,
                    deviceName = identity.deviceName,
                    pinSha256 = identity.pinSha256,
                    vpnEndpoint = localEndpoints.vpnEndpoint,
                    lanEndpoint = localEndpoints.lanEndpoint,
                    keyVersion = identity.keyVersion,
                    sharedSecretRotated = rotatedSecret,
                    username = identity.username,
                    profileUpdatedAt = localPairProfile?.profileUpdatedAt ?: identity.profileUpdatedAt,
                    avatarBase64 = localPairProfile?.avatarBase64.orEmpty(),
                    coverBase64 = localPairProfile?.coverBase64.orEmpty(),
                    role = req.role.ifBlank { P2pConstants.PAIRING_ROLE_PEER },
                )
        call.respondText(AppJson.encodeToString(response), ContentType.Application.Json, HttpStatusCode.OK)
    }

    private fun verifyPairRequest(
        req: P2pPairRequest?,
        headerSig: String,
    ): PairRequestVerification {
        if (req == null || req.senderPeerId.isBlank() || req.senderPinSha256.isBlank()) {
            return PairRequestVerification(HttpStatusCode.BadRequest, "Invalid pairing request payload")
        }
        val validation = pairingValidator(req.pairingToken)
        val error =
            when {
                !validation.isValid || validation.sharedSecret.isBlank() ->
                    validation.errorReason.ifBlank { "Invalid pairing session" }
                !P2pCrypto.isTimestampFresh(req.timestamp) -> {
                    val skew = System.currentTimeMillis() - req.timestamp
                    "Pairing timestamp expired (skew: ${skew}ms)"
                }
                !nonceCache.recordIfFresh(req.senderPeerId, req.nonce) ->
                    "Duplicate pairing nonce"
                else -> {
                    val unsignedBytes = AppJson.encodeToString(req.copy(signature = "")).toByteArray(StandardCharsets.UTF_8)
                    val canonicalUnsigned =
                        P2pCrypto.buildCanonicalSignaturePayload(
                            method = "POST",
                            path = P2pConstants.PATH_PAIR,
                            peerId = req.senderPeerId,
                            timestamp = req.timestamp,
                            nonce = req.nonce,
                            keyVersion = req.keyVersion,
                            bodyBytes = unsignedBytes,
                        )
                    val candidateSig = req.signature.ifBlank { headerSig }
                    if (!P2pCrypto.verifyHmacWithRotation(candidateSig, canonicalUnsigned, validation.sharedSecret)) {
                        "Invalid pairing HMAC signature"
                    } else {
                        null
                    }
                }
            }
        return if (error != null) {
            PairRequestVerification(HttpStatusCode.Unauthorized, error)
        } else {
            PairRequestVerification(sharedSecret = validation.sharedSecret)
        }
    }

    private suspend fun handleHelloRoute(call: io.ktor.server.routing.RoutingCall) {
        val identity = currentIdentity ?: P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        val rawBody = receiveBoundedText(call, MAX_CONTROL_BODY_BYTES)
        val bodyBytes = rawBody?.toByteArray(StandardCharsets.UTF_8) ?: ByteArray(0)
        val auth = if (rawBody != null) verifyAuthenticatedRequest(call, P2pConstants.PATH_HELLO, "POST", bodyBytes) else AuthCheckResult()
        val peer = auth.peer
        val req = if (rawBody != null && peer != null) runCatching { AppJson.decodeFromString<P2pHelloRequest>(rawBody) }.getOrNull() else null

        when {
            rawBody == null ->
                call.respondJsonError(HttpStatusCode.PayloadTooLarge, "Request body exceeds maximum allowed size")
            peer == null ->
                call.respondJsonError(HttpStatusCode.Unauthorized, auth.errorReason)
            req == null || !req.senderPeerId.equals(peer.peerId, ignoreCase = true) ->
                call.respondJsonError(HttpStatusCode.BadRequest, "Invalid hello payload")
            else -> {
                val validLan = sanitizePeerEndpoint(req.senderLanEndpoint)
                val validVpn =
                    resolveObservedVpnEndpoint(
                        declaredVpn = req.senderVpnEndpoint,
                        declaredLan = validLan,
                        senderListenPort = req.senderListenPort,
                        meta = callMeta(call),
                        existingPeer = peer,
                    )
                if (validVpn.isNotBlank() || validLan.isNotBlank() || req.senderDeviceName.isNotBlank()) {
                    P2pIdentityStore.mergePeerEndpoints(
                        credentialRepository = credentialRepository,
                        peerId = peer.peerId,
                        incomingVpnEndpoint = validVpn,
                        incomingLanEndpoint = validLan,
                        deviceName = req.senderDeviceName,
                    )
                }
                val normalizedSenderUsername =
                    req.senderUsername
                        .takeIf { it.isNotBlank() && P2pIdentityStore.isValidUsername(it) }
                        ?.let(P2pIdentityStore::normalizeUsername)
                        .orEmpty()
                if (normalizedSenderUsername.isNotBlank() && normalizedSenderUsername != peer.username) {
                    val currentPeer = P2pIdentityStore.findPeerByPeerId(credentialRepository, peer.peerId) ?: peer
                    P2pIdentityStore.upsertPeer(
                        credentialRepository = credentialRepository,
                        peer = currentPeer.copy(username = normalizedSenderUsername),
                        targetCredentialId = currentPeer.credentialId,
                    )
                }
                onPeerAuthenticatedRequest(peer.peerId)
                val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(identity.listenPort)
                val isVpn = isCallOverVpn(call)
                val pendingCount = runCatching { onCountPendingForPeer(peer.peerId, isVpn) }.getOrDefault(0).coerceAtLeast(0)
                val resp =
                    P2pHelloResponse(
                        receiverPeerId = identity.peerId,
                        receiverDeviceName = identity.deviceName,
                        receiverVpnEndpoint = localEndpoints.vpnEndpoint,
                        receiverLanEndpoint = localEndpoints.lanEndpoint,
                        keyVersion = identity.keyVersion,
                        pendingMessageCount = pendingCount,
                        receiverProfileUpdatedAt = identity.profileUpdatedAt,
                        receiverUsername = identity.username,
                    )
                call.respondText(AppJson.encodeToString(resp), ContentType.Application.Json, HttpStatusCode.OK)
            }
        }
    }

    private suspend fun handleRotateKeyRoute(call: io.ktor.server.routing.RoutingCall) {
        val rawBody = receiveBoundedText(call, MAX_CONTROL_BODY_BYTES)
        if (rawBody == null) {
            call.respondJsonError(HttpStatusCode.PayloadTooLarge, "Request body exceeds maximum allowed size")
            return
        }
        val bodyBytes = rawBody.toByteArray(StandardCharsets.UTF_8)
        val auth = verifyAuthenticatedRequest(call, P2pConstants.PATH_ROTATE_KEY, "POST", bodyBytes)
        val peer = auth.peer
        val req = if (peer != null) runCatching { AppJson.decodeFromString<P2pRotateKeyRequest>(rawBody) }.getOrNull() else null

        when {
            peer == null -> call.respondJsonError(HttpStatusCode.Unauthorized, auth.errorReason)
            req == null || !req.senderPeerId.equals(peer.peerId, ignoreCase = true) ->
                call.respondJsonError(HttpStatusCode.BadRequest, "Invalid key rotation payload")
            else -> {
                val updated =
                    P2pIdentityStore.applyPeerKeyRotation(
                        credentialRepository = credentialRepository,
                        peerId = peer.peerId,
                        newSharedSecret = req.newSharedSecret,
                        newPinSha256 = req.newPinSha256,
                        newKeyVersion = req.newKeyVersion,
                    )
                if (updated == null) {
                    call.respondJsonError(HttpStatusCode.NotFound, "Peer not found")
                } else {
                    val resp =
                        P2pRotateKeyResponse(
                            peerId = updated.peerId,
                            activeKeyVersion = updated.keyVersion,
                        )
                    call.respondText(AppJson.encodeToString(resp), ContentType.Application.Json, HttpStatusCode.OK)
                }
            }
        }
    }

    private suspend fun handleReceiptRoute(call: io.ktor.server.routing.RoutingCall) {
        val rawBody = receiveBoundedText(call, MAX_CONTROL_BODY_BYTES)
        if (rawBody == null) {
            call.respondJsonError(HttpStatusCode.PayloadTooLarge, "Request body exceeds maximum allowed size")
            return
        }
        val bodyBytes = rawBody.toByteArray(StandardCharsets.UTF_8)
        val auth = verifyAuthenticatedRequest(call, P2pConstants.PATH_RECEIPT, "POST", bodyBytes)
        val peer = auth.peer
        val req = if (peer != null) runCatching { AppJson.decodeFromString<P2pReceiptRequest>(rawBody) }.getOrNull() else null

        when {
            peer == null -> call.respondJsonError(HttpStatusCode.Unauthorized, auth.errorReason)
            req == null || !req.senderPeerId.equals(peer.peerId, ignoreCase = true) ->
                call.respondJsonError(HttpStatusCode.BadRequest, "Invalid receipt payload")
            else -> {
                onPeerAuthenticatedRequest(peer.peerId)
                val sanitizedIds = sanitizeMessageIds(req.messageIds)
                val updated = onReceiptReceived(peer.peerId, sanitizedIds, req.status)
                val resp = P2pReceiptResponse(updatedCount = updated)
                call.respondText(AppJson.encodeToString(resp), ContentType.Application.Json, HttpStatusCode.OK)
            }
        }
    }

    private suspend fun handlePullRoute(call: io.ktor.server.routing.RoutingCall) {
        val rawBody = receiveBoundedText(call, MAX_CONTROL_BODY_BYTES)
        if (rawBody == null) {
            call.respondJsonError(HttpStatusCode.PayloadTooLarge, "Request body exceeds maximum allowed size")
            return
        }
        val bodyBytes = rawBody.toByteArray(StandardCharsets.UTF_8)
        val auth = verifyAuthenticatedRequest(call, P2pConstants.PATH_PULL, "POST", bodyBytes)
        val peer = auth.peer
        val req = if (peer != null) runCatching { AppJson.decodeFromString<P2pPullRequest>(rawBody) }.getOrNull() else null

        when {
            peer == null -> call.respondJsonError(HttpStatusCode.Unauthorized, auth.errorReason)
            req == null || !req.senderPeerId.equals(peer.peerId, ignoreCase = true) ->
                call.respondJsonError(HttpStatusCode.BadRequest, "Invalid pull payload")
            else -> {
                onPeerAuthenticatedRequest(peer.peerId)
                val safeLimit = req.limit.coerceIn(1, MAX_PULL_PAGE_SIZE)
                val isVpn = isCallOverVpn(call)
                val baseFetched = runCatching { onPullPendingForPeer(peer.peerId, safeLimit + 1, isVpn) }.getOrDefault(emptyList())
                val fetched =
                    if (req.includeProfile &&
                        baseFetched.none { it.topic.equals(P2pConstants.PROFILE_SYNC_TOPIC, ignoreCase = true) }
                    ) {
                        val profileEnv = runCatching { onPullProfileForPeer(peer.peerId, isVpn) }.getOrNull()
                        if (profileEnv != null) baseFetched + profileEnv else baseFetched
                    } else {
                        baseFetched
                    }
                val page = mutableListOf<P2pEnvelope>()
                var pageBytes = 0
                for (env in fetched) {
                    if (page.size >= safeLimit) break
                    val envBytes = env.encryptedBody.length + env.body.length + PULL_ENVELOPE_OVERHEAD_BYTES
                    if (page.isNotEmpty() && pageBytes + envBytes > MAX_PULL_PAGE_BYTES) break
                    page += env
                    pageBytes += envBytes
                }
                val hasMore = fetched.size > page.size
                val resp = P2pPullResponse(status = "ok", envelopes = page, hasMore = hasMore)
                call.respondText(AppJson.encodeToString(resp), ContentType.Application.Json, HttpStatusCode.OK)
            }
        }
    }

    private suspend fun handlePullAckRoute(call: io.ktor.server.routing.RoutingCall) {
        val rawBody = receiveBoundedText(call, MAX_CONTROL_BODY_BYTES)
        if (rawBody == null) {
            call.respondJsonError(HttpStatusCode.PayloadTooLarge, "Request body exceeds maximum allowed size")
            return
        }
        val bodyBytes = rawBody.toByteArray(StandardCharsets.UTF_8)
        val auth = verifyAuthenticatedRequest(call, P2pConstants.PATH_PULL_ACK, "POST", bodyBytes)
        val peer = auth.peer
        val req = if (peer != null) runCatching { AppJson.decodeFromString<P2pReceiptRequest>(rawBody) }.getOrNull() else null

        when {
            peer == null -> call.respondJsonError(HttpStatusCode.Unauthorized, auth.errorReason)
            req == null || !req.senderPeerId.equals(peer.peerId, ignoreCase = true) ->
                call.respondJsonError(HttpStatusCode.BadRequest, "Invalid pull-ack payload")
            else -> {
                onPeerAuthenticatedRequest(peer.peerId)
                val sanitizedIds = sanitizeMessageIds(req.messageIds)
                val updated = runCatching { onPullAckFromPeer(peer.peerId, sanitizedIds) }.getOrDefault(0)
                val resp = P2pReceiptResponse(status = "ok", updatedCount = updated)
                call.respondText(AppJson.encodeToString(resp), ContentType.Application.Json, HttpStatusCode.OK)
            }
        }
    }

    private suspend fun handleCompanionMediaUploadRoute(call: io.ktor.server.routing.RoutingCall) {
        val mediaId = call.request.headers[P2pConstants.HEADER_MEDIA_ID].orEmpty().trim()
        val fileName = call.request.headers[P2pConstants.HEADER_FILE_NAME].orEmpty().trim()
        val handler = onCompanionMediaUpload
        when {
            handler == null ->
                call.respondJsonError(HttpStatusCode.NotFound, "Companion upload disabled")
            mediaId.isBlank() ->
                call.respondJsonError(HttpStatusCode.BadRequest, "Missing mediaId header")
            else -> {
                val auth =
                    verifyAuthenticatedRequest(
                        call = call,
                        path = P2pConstants.PATH_COMPANION_MEDIA_UPLOAD,
                        method = "POST",
                        bodyBytes = mediaId.toByteArray(StandardCharsets.UTF_8),
                    )
                val peer = auth.peer
                if (peer == null) {
                    call.respondJsonError(HttpStatusCode.Unauthorized, auth.errorReason)
                } else {
                    val saved =
                        withContext(Dispatchers.IO) {
                            call.receiveChannel().toInputStream().use { input ->
                                handler(peer.peerId, mediaId, fileName, input)
                            }
                        }
                    if (saved) {
                        onPeerAuthenticatedRequest(peer.peerId)
                        call.respondText("""{"ok":true}""", ContentType.Application.Json, HttpStatusCode.OK)
                    } else {
                        call.respondJsonError(HttpStatusCode.Forbidden, "Forbidden or failed to store media")
                    }
                }
            }
        }
    }

    private suspend fun handleCompanionMediaDownloadRoute(call: io.ktor.server.routing.RoutingCall) {
        val mediaId = call.request.headers[P2pConstants.HEADER_MEDIA_ID].orEmpty().trim()
        val handler = onCompanionMediaDownload
        when {
            handler == null ->
                call.respondJsonError(HttpStatusCode.NotFound, "Companion download disabled")
            mediaId.isBlank() ->
                call.respondJsonError(HttpStatusCode.BadRequest, "Missing mediaId header")
            else -> {
                val auth =
                    verifyAuthenticatedRequest(
                        call = call,
                        path = P2pConstants.PATH_COMPANION_MEDIA_DOWNLOAD,
                        method = "GET",
                        bodyBytes = mediaId.toByteArray(StandardCharsets.UTF_8),
                    )
                val peer = auth.peer
                if (peer == null) {
                    call.respondJsonError(HttpStatusCode.Unauthorized, auth.errorReason)
                } else {
                    val statusCode = onCompanionMediaDownloadCheck?.invoke(peer.peerId, mediaId) ?: HttpStatusCode.OK.value
                    when (statusCode) {
                        HttpStatusCode.OK.value -> {
                            onPeerAuthenticatedRequest(peer.peerId)
                            var found = false
                            call.respondOutputStream(ContentType.Application.OctetStream) {
                                found = handler(peer.peerId, mediaId, this)
                            }
                            if (!found) {
                                p2pLogWarn(TAG, "Companion media download '$mediaId' returned empty for ${peer.peerId}")
                            }
                        }
                        HttpStatusCode.Forbidden.value ->
                            call.respondJsonError(HttpStatusCode.Forbidden, "Forbidden")
                        HttpStatusCode.NotFound.value ->
                            call.respondJsonError(HttpStatusCode.NotFound, "Media not found")
                        else ->
                            call.respondJsonError(HttpStatusCode.fromValue(statusCode), "Media unavailable")
                    }
                }
            }
        }
    }

    private suspend fun handleWebSocketSession(session: io.ktor.server.websocket.DefaultWebSocketServerSession) {
        val identity = currentIdentity ?: P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        for (frame in session.incoming) {
            if (frame is Frame.Text) {
                val ack = processWebSocketTextFrame(frame.readText(), identity)
                session.send(AppJson.encodeToString(ack))
            }
        }
    }

    suspend fun processExternalEnvelope(
        envelope: P2pEnvelope,
        expectedCanonicalPaths: List<String> = listOf(P2pConstants.PATH_RELAY_WS, P2pConstants.PATH_WS),
    ): P2pMessageAck {
        val identity = currentIdentity ?: P2pIdentityStore.ensureLocalIdentity(credentialRepository)
        return processWebSocketEnvelope(envelope, identity, expectedCanonicalPaths)
    }

    private suspend fun processWebSocketTextFrame(
        text: String,
        identity: P2pIdentity,
    ): P2pMessageAck {
        val envelope =
            runCatching { AppJson.decodeFromString<P2pEnvelope>(text) }.getOrNull()
                ?: return P2pMessageAck(status = "error", messageId = "", receiverPeerId = identity.peerId)
        return processWebSocketEnvelope(envelope, identity, listOf(P2pConstants.PATH_WS))
    }

    private suspend fun processWebSocketEnvelope(
        envelope: P2pEnvelope,
        identity: P2pIdentity,
        expectedCanonicalPaths: List<String>,
    ): P2pMessageAck {
        val peer = P2pIdentityStore.findPeerByPeerId(credentialRepository, envelope.senderPeerId)
        val isAuthorized =
            peer != null &&
                P2pCrypto.isTimestampFresh(envelope.timestamp) &&
                nonceCache.recordIfFresh(envelope.senderPeerId, envelope.nonce) &&
                expectedCanonicalPaths.any { path ->
                    verifyWebSocketEnvelopeSignature(envelope, peer, path)
                }

        return if (!isAuthorized) {
            P2pMessageAck(status = "unauthorized", messageId = envelope.messageId, receiverPeerId = identity.peerId)
        } else {
            val result = processVerifiedEnvelope(envelope, checkNotNull(peer), identity, viaWebSocket = true)
            if (result.error != null) {
                P2pMessageAck(status = "error", messageId = envelope.messageId, receiverPeerId = identity.peerId)
            } else {
                P2pMessageAck(
                    status = "ok",
                    messageId = envelope.messageId,
                    receiverPeerId = identity.peerId,
                    triggeredWorkflows = result.triggeredCount,
                    serverKeyVersion = identity.keyVersion,
                )
            }
        }
    }

    private fun verifyWebSocketEnvelopeSignature(
        envelope: P2pEnvelope,
        peer: P2pPeerConfig,
        canonicalPath: String = P2pConstants.PATH_WS,
    ): Boolean {
        val unsignedBytes = AppJson.encodeToString(envelope.copy(signature = "")).toByteArray(StandardCharsets.UTF_8)
        val canonical =
            P2pCrypto.buildCanonicalSignaturePayload(
                method = "POST",
                path = canonicalPath,
                peerId = envelope.senderPeerId,
                timestamp = envelope.timestamp,
                nonce = envelope.nonce,
                keyVersion = envelope.keyVersion,
                bodyBytes = unsignedBytes,
            )
        return P2pCrypto.verifyHmacWithRotation(envelope.signature, canonical, peer.sharedSecret, peer.previousSharedSecret)
    }

    private suspend fun processVerifiedEnvelope(
        envelope: P2pEnvelope,
        peer: P2pPeerConfig,
        identity: P2pIdentity,
        viaWebSocket: Boolean,
    ): EnvelopeProcessResult {
        val targetMismatch =
            envelope.targetPeerId.isNotBlank() &&
                !envelope.targetPeerId.equals(identity.peerId, ignoreCase = true)
        val requiresEncryption =
            envelope.topic.equals(P2pConstants.DIRECT_CHAT_TOPIC, ignoreCase = true) ||
                envelope.topic.equals(P2pConstants.CALL_SIGNAL_TOPIC, ignoreCase = true) ||
                envelope.topic.equals(P2pConstants.FILE_TRANSFER_SIGNAL_TOPIC, ignoreCase = true) ||
                envelope.topic.startsWith("zophop.chat.", ignoreCase = true)
        val plaintextRejected = requiresEncryption && !envelope.isEncrypted
        val plaintextBody =
            if (!targetMismatch && !plaintextRejected) {
                if (envelope.isEncrypted) {
                    P2pCrypto.decryptE2eePayload(
                        encrypted = envelope.encryptedBody,
                        primarySecret = peer.sharedSecret,
                        previousSecret = peer.previousSharedSecret,
                    )
                } else {
                    envelope.body
                }
            } else {
                null
            }

        return when {
            targetMismatch -> EnvelopeProcessResult(error = "Target peerId mismatch")
            plaintextRejected -> EnvelopeProcessResult(error = "Encrypted payload required for chat topic")
            envelope.messageId.isBlank() -> EnvelopeProcessResult(error = "Missing messageId")
            plaintextBody == null -> EnvelopeProcessResult(error = "Failed to decrypt E2EE payload")
            !messageIdCache.recordIfFresh(peer.peerId, envelope.messageId) -> {
                maybeUpdateSenderEndpoints(envelope, peer)
                EnvelopeProcessResult(triggeredCount = 0)
            }
            else -> {
                maybeUpdateSenderEndpoints(envelope, peer)
                val validVpn = sanitizePeerEndpoint(envelope.senderVpnEndpoint)
                val validLan = sanitizePeerEndpoint(envelope.senderLanEndpoint)
                val senderPrimary = validVpn.ifBlank { validLan }
                val peerIp =
                    senderPrimary
                        .substringAfter("://", "")
                        .substringBefore(':')
                        .ifBlank { peer.primaryEndpoint.substringAfter("://", "").substringBefore(':') }
                val vpnIface =
                    when {
                        validVpn.isNotBlank() -> "vpn"
                        validLan.isNotBlank() -> "lan"
                        else -> ""
                    }
                val inbound =
                    P2pInboundMessage(
                        messageId = envelope.messageId,
                        peerId = peer.peerId,
                        peerName = envelope.senderDeviceName.ifBlank { peer.deviceName.ifBlank { peer.name } },
                        peerIp = peerIp,
                        vpnInterface = vpnIface,
                        topic = envelope.topic.ifBlank { "message" },
                        body = plaintextBody,
                        timestamp = envelope.timestamp,
                        keyVersion = envelope.keyVersion,
                        credentialId = peer.credentialId,
                        viaWebSocket = viaWebSocket,
                    )
                EnvelopeProcessResult(triggeredCount = onMessageReceived(inbound))
            }
        }
    }

    private suspend fun maybeUpdateSenderEndpoints(
        envelope: P2pEnvelope,
        peer: P2pPeerConfig,
    ) {
        val incomingVpn = sanitizePeerEndpoint(envelope.senderVpnEndpoint)
        val incomingLan = sanitizePeerEndpoint(envelope.senderLanEndpoint)
        if (incomingVpn.isBlank() && incomingLan.isBlank() && envelope.senderDeviceName.isBlank()) return

        val (nextPrimary, nextFallback) =
            P2pIdentityStore.mergeEndpoints(
                existingPrimary = peer.primaryEndpoint,
                existingFallback = peer.fallbackEndpoint,
                incomingVpn = incomingVpn,
                incomingLan = incomingLan,
            )
        val currentPrimary = peer.primaryEndpoint.trim().trimEnd('/')
        val currentFallback = peer.fallbackEndpoint.trim().trimEnd('/')
        val nameChanged = envelope.senderDeviceName.isNotBlank() && envelope.senderDeviceName != peer.deviceName
        if (nextPrimary != currentPrimary || nextFallback != currentFallback || nameChanged) {
            P2pIdentityStore.updatePeerEndpoints(
                credentialRepository = credentialRepository,
                peerId = peer.peerId,
                primaryEndpoint = nextPrimary,
                fallbackEndpoint = nextFallback,
                deviceName = envelope.senderDeviceName,
            )
        }
    }

    private suspend fun verifyAuthenticatedRequest(
        call: io.ktor.server.routing.RoutingCall,
        path: String,
        method: String,
        bodyBytes: ByteArray,
    ): AuthCheckResult {
        val headers = call.request.headers
        val peerId = headers[P2pConstants.HEADER_PEER_ID].orEmpty().trim()
        val timestamp = headers[P2pConstants.HEADER_TIMESTAMP]?.toLongOrNull() ?: 0L
        val nonce = headers[P2pConstants.HEADER_NONCE].orEmpty().trim()
        val keyVersion = headers[P2pConstants.HEADER_KEY_VERSION]?.toIntOrNull() ?: 1
        val signature = headers[P2pConstants.HEADER_SIGNATURE].orEmpty().trim()

        val hasRequiredHeaders = peerId.isNotBlank() && nonce.isNotBlank() && signature.isNotBlank()
        val isFreshTimestamp = P2pCrypto.isTimestampFresh(timestamp)
        val peer =
            if (hasRequiredHeaders && isFreshTimestamp) {
                P2pIdentityStore.findPeerByPeerId(credentialRepository, peerId)
            } else {
                null
            }
        val canonical =
            P2pCrypto.buildCanonicalSignaturePayload(
                method = method,
                path = path,
                peerId = peerId,
                timestamp = timestamp,
                nonce = nonce,
                keyVersion = keyVersion,
                bodyBytes = bodyBytes,
            )

        val errorReason =
            when {
                !hasRequiredHeaders ->
                    "Missing P2P authentication headers"
                !isFreshTimestamp ->
                    "P2P request timestamp outside allowed skew window"
                peer == null ->
                    "Unknown P2P peer '$peerId'"
                !nonceCache.recordIfFresh(peerId, nonce) ->
                    "Duplicate P2P nonce replay detected"
                !P2pCrypto.verifyHmacWithRotation(signature, canonical, peer.sharedSecret, peer.previousSharedSecret) ->
                    "Invalid P2P HMAC signature"
                else -> ""
            }
        return if (errorReason.isBlank()) AuthCheckResult(peer = peer) else AuthCheckResult(errorReason = errorReason)
    }

    private fun callMeta(call: io.ktor.server.routing.RoutingCall): InboundConnectionMeta? =
        backendPortToMeta[call.request.local.remotePort]

    private fun isCallOverVpn(call: io.ktor.server.routing.RoutingCall): Boolean =
        callMeta(call)?.isVpn == true

    private fun resolveObservedVpnEndpoint(
        declaredVpn: String,
        declaredLan: String,
        senderListenPort: Int,
        meta: InboundConnectionMeta?,
        existingPeer: P2pPeerConfig?,
    ): String {
        val sanitizedDeclared = sanitizePeerEndpoint(declaredVpn)
        return if (sanitizedDeclared.isNotBlank()) {
            sanitizedDeclared
        } else if (meta != null && meta.isVpn && meta.remoteIp.isNotBlank()) {
            val port =
                senderListenPort.takeIf { it in P2pConstants.MIN_PORT..P2pConstants.MAX_PORT }
                    ?: extractPortFromUrl(declaredLan)
                    ?: extractPortFromUrl(existingPeer?.primaryEndpoint.orEmpty())
                    ?: P2pConstants.DEFAULT_PORT
            sanitizePeerEndpoint(P2pNetworkUtils.formatHttpsEndpoint(meta.remoteIp, port))
        } else {
            ""
        }
    }

    private fun extractPortFromUrl(endpoint: String): Int? =
        runCatching {
            val port = java.net.URI.create(endpoint.trim()).port
            port.takeIf { it in P2pConstants.MIN_PORT..P2pConstants.MAX_PORT }
        }.getOrNull()

    private fun sanitizePeerEndpoint(rawEndpoint: String): String {
        val cleaned = rawEndpoint.trim().trimEnd('/')
        return cleaned.takeIf { P2pNetworkUtils.isValidPeerEndpointUrl(it, allowLoopback = allowLoopback) }.orEmpty()
    }

    private fun sanitizeMessageIds(rawIds: List<String>): List<String> =
        rawIds
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(MAX_PULL_PAGE_SIZE)
            .toList()

    private suspend fun receiveBoundedText(
        call: io.ktor.server.routing.RoutingCall,
        maxBytes: Int,
    ): String? {
        val contentLength = call.request.headers[HttpHeaders.ContentLength]?.toLongOrNull()
        if (contentLength != null && contentLength > maxBytes) {
            return null
        }
        val out = ByteArrayOutputStream(minOf(contentLength?.toInt()?.coerceAtLeast(0) ?: 1024, maxBytes))
        val withinLimit = readChannelWithinLimit(call.receiveChannel(), out, maxBytes)
        return if (withinLimit) String(out.toByteArray(), StandardCharsets.UTF_8) else null
    }

    private suspend fun readChannelWithinLimit(
        channel: io.ktor.utils.io.ByteReadChannel,
        out: ByteArrayOutputStream,
        maxBytes: Int,
    ): Boolean {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var totalBytes = 0
        var exceeded = false
        while (!exceeded && !channel.isClosedForRead) {
            val read = channel.readAvailable(buffer, 0, buffer.size)
            if (read < 0) {
                break
            }
            totalBytes += read
            if (totalBytes > maxBytes) {
                exceeded = true
            } else if (read > 0) {
                out.write(buffer, 0, read)
            }
        }
        return !exceeded
    }

    private suspend fun io.ktor.server.routing.RoutingCall.respondJsonError(
        status: HttpStatusCode,
        message: String,
    ) {
        val body = """{"status":"error","error":${AppJson.encodeToString(message)}}"""
        respondText(body, ContentType.Application.Json, status)
    }

    private data class InboundConnectionMeta(
        val isVpn: Boolean,
        val remoteIp: String,
    )

    private data class PairRequestVerification(
        val errorStatus: HttpStatusCode? = null,
        val errorReason: String = "",
        val sharedSecret: String = "",
    )

    private data class AuthCheckResult(
        val peer: P2pPeerConfig? = null,
        val errorReason: String = "",
    )

    private data class EnvelopeProcessResult(
        val triggeredCount: Int = 0,
        val error: String? = null,
    )

    companion object {
        private const val TAG = "P2pTlsServer"
        private const val MAX_CONCURRENT_CONNECTIONS = 32
        private const val SOCKET_SO_TIMEOUT_MS = 90_000
        private const val MESSAGE_DEDUP_TTL_MS = 24L * 60L * 60L * 1000L
        private const val MAX_DEDUP_MESSAGE_IDS = 8192
        private const val MAX_PULL_PAGE_SIZE = 100
        private const val MAX_CONTROL_BODY_BYTES = 256 * 1024
        private const val MAX_PAIR_BODY_BYTES = 1024 * 1024
        private const val MAX_MESSAGE_BODY_BYTES = 4 * 1024 * 1024
        private const val MAX_PULL_PAGE_BYTES = 3 * 1024 * 1024
        private const val PULL_ENVELOPE_OVERHEAD_BYTES = 512
    }
}
