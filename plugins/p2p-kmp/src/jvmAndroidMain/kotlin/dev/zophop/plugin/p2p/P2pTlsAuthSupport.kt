package dev.zophop.plugin.p2p

import dev.zophop.data.CredentialRepository
import dev.zophop.domain.model.AppJson
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respondText
import io.ktor.server.routing.RoutingCall
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.charset.StandardCharsets

internal data class InboundConnectionMeta(
    val isVpn: Boolean,
    val remoteIp: String,
)

internal data class PairRequestVerification(
    val errorStatus: HttpStatusCode? = null,
    val errorReason: String = "",
    val sharedSecret: String = "",
)

internal data class AuthCheckResult(
    val peer: P2pPeerConfig? = null,
    val errorReason: String = "",
)

internal class P2pTlsAuthVerifier(
    private val credentialRepository: CredentialRepository,
    private val nonceCache: NonceReplayCache,
    private val pairingHandler: P2pServerPairingHandler,
    private val allowLoopback: Boolean,
) {
    fun verifyPairRequest(
        req: P2pPairRequest?,
        headerSig: String,
    ): PairRequestVerification {
        if (req == null || req.senderPeerId.isBlank() || req.senderPinSha256.isBlank()) {
            return PairRequestVerification(HttpStatusCode.BadRequest, "Invalid pairing request payload")
        }
        val validation = pairingHandler.validatePairingToken(req.pairingToken)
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

    suspend fun verifyAuthenticatedRequest(
        call: RoutingCall,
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

    fun resolveObservedVpnEndpoint(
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

    fun sanitizePeerEndpoint(rawEndpoint: String): String {
        val cleaned = rawEndpoint.trim().trimEnd('/')
        return cleaned.takeIf { P2pNetworkUtils.isValidPeerEndpointUrl(it, allowLoopback = allowLoopback) }.orEmpty()
    }

    private fun extractPortFromUrl(endpoint: String): Int? =
        runCatching {
            val port = URI.create(endpoint.trim()).port
            port.takeIf { it in P2pConstants.MIN_PORT..P2pConstants.MAX_PORT }
        }.getOrNull()
}

internal fun sanitizeMessageIds(
    rawIds: List<String>,
    maxCount: Int,
): List<String> =
    rawIds
        .asSequence()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinct()
        .take(maxCount)
        .toList()

internal suspend fun receiveBoundedText(
    call: RoutingCall,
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
    channel: ByteReadChannel,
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

internal suspend fun RoutingCall.respondJsonError(
    status: HttpStatusCode,
    message: String,
) {
    val body = """{"status":"error","error":${AppJson.encodeToString(message)}}"""
    respondText(body, ContentType.Application.Json, status)
}
