package dev.zophop.plugin.p2p

import dev.zophop.domain.model.AppJson
import kotlinx.serialization.Serializable

object P2pConstants {
    const val PROTOCOL_VERSION = 1
    const val DEFAULT_PORT = 8443
    const val MIN_PORT = 1024
    const val MAX_PORT = 65535
    const val MDNS_SERVICE_TYPE = "_zophop-p2p._tcp."
    const val LOCAL_IDENTITY_CREDENTIAL_ID = "p2p-local-identity"
    const val MODE_VPN_ONLY = "VPN_ONLY"
    const val MODE_VPN_AND_LAN = "VPN_AND_LAN"
    const val HEADER_PEER_ID = "X-ZopHop-Peer-Id"
    const val HEADER_TIMESTAMP = "X-ZopHop-Timestamp"
    const val HEADER_NONCE = "X-ZopHop-Nonce"
    const val HEADER_KEY_VERSION = "X-ZopHop-Key-Version"
    const val HEADER_SIGNATURE = "X-ZopHop-Signature"
    const val HEADER_RELAY_TOKEN = "X-ZopHop-Relay-Token"
    const val HEADER_MEDIA_ID = "X-ZopHop-Media-Id"
    const val HEADER_FILE_NAME = "X-ZopHop-File-Name"
    const val PATH_HEALTH = "/p2p/v1/health"
    const val PATH_MESSAGE = "/p2p/v1/message"
    const val PATH_WS = "/p2p/v1/ws"
    const val PATH_RELAY_WS = "/p2p/v1/relay"
    const val PATH_PAIR = "/p2p/v1/pair"
    const val PATH_HELLO = "/p2p/v1/hello"
    const val PATH_ROTATE_KEY = "/p2p/v1/rotate-key"
    const val PATH_RECEIPT = "/p2p/v1/receipt"
    const val PATH_PULL = "/p2p/v1/pull"
    const val PATH_PULL_ACK = "/p2p/v1/pull-ack"
    const val PATH_COMPANION_MEDIA_UPLOAD = "/p2p/v1/companion/media/upload"
    const val PATH_COMPANION_MEDIA_DOWNLOAD = "/p2p/v1/companion/media/download"
    const val PAIRING_URI_SCHEME = "zophop"
    const val PAIRING_URI_HOST = "p2p"
    const val PAIRING_URI_PATH = "/pair"
    const val DIRECT_CHAT_TOPIC = "chat"
    const val DIRECT_CHAT_BATCH_TOPIC = "chat.batch"
    const val CALL_SIGNAL_TOPIC = "zophop.chat.call"
    const val FILE_TRANSFER_SIGNAL_TOPIC = "zophop.chat.transfer"
    const val TYPING_SIGNAL_TOPIC = "chat.typing"
    const val CHUNK_SIGNAL_TOPIC = "chat.chunk"
    const val CHUNK_RESUME_TOPIC = "chat.chunk_request"
    const val LIVE_LOCATION_UPDATE_TOPIC = "chat.live_location"
    const val LIVE_LOCATION_REQUEST_TOPIC = "chat.live_location.req"
    const val LIVE_LOCATION_WATCH_TOPIC = "chat.live_location.watch"
    const val LIVE_LOCATION_STOP_TOPIC = "chat.live_location.stop"
    const val PROFILE_SYNC_TOPIC = "chat.profile"
    const val PROFILE_EVENT_ID_PREFIX = "prof_"
    const val PAIRING_ROLE_PEER = "peer"
    const val PAIRING_ROLE_COMPANION = "companion"
    const val MAX_ACTIVE_COMPANION_DEVICES = 5
    const val COMPANION_INITIAL_MESSAGES_PER_CHAT = 50
    const val COMPANION_PAIR_CONFIRM_TOPIC = "companion.pair.confirm"
    const val COMPANION_SYNC_REQ_TOPIC = "companion.sync.req"
    const val COMPANION_SYNC_BATCH_TOPIC = "companion.sync.batch"
    const val COMPANION_EVENT_TOPIC = "companion.event"
    const val COMPANION_CMD_TOPIC = "companion.cmd"
    const val COMPANION_CMD_ACK_TOPIC = "companion.cmd.ack"
    const val COMPANION_MEDIA_REQ_TOPIC = "companion.media.req"
    const val COMPANION_MEDIA_RESP_TOPIC = "companion.media.resp"
    const val COMPANION_CALL_EVENT_TOPIC = "companion.call.event"
    const val COMPANION_CALL_SIGNAL_TOPIC = "companion.call.signal"
    const val COMPANION_PRESENCE_TOPIC = "companion.presence"
}

@Serializable
data class P2pProfileSyncPayload(
    val profileUpdatedAt: Long = 0L,
    val deviceName: String = "",
    val username: String = "",
    val avatarBase64: String = "",
    val coverBase64: String = "",
)

@Serializable
data class P2pEnvelope(
    val messageId: String,
    val senderPeerId: String,
    val targetPeerId: String = "",
    val topic: String = "message",
    val body: String = "",
    val encryptedBody: String = "",
    val isEncrypted: Boolean = false,
    val timestamp: Long,
    val nonce: String,
    val keyVersion: Int = 1,
    val signature: String = "",
    val senderVpnEndpoint: String = "",
    val senderLanEndpoint: String = "",
    val senderDeviceName: String = "",
)

@Serializable
data class P2pRelayFrame(
    val type: String,
    val envelope: P2pEnvelope? = null,
    val ackMessageId: String = "",
    val status: String = "",
    val error: String = "",
    val timestamp: Long = p2pCurrentEpochMillis(),
)

@Serializable
data class P2pLiveLocationUpdatePayload(
    val sessionId: String,
    val chatId: String = "",
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float = 0f,
    val bearingDegrees: Float = -1f,
    val speedMps: Float = -1f,
    val timestampMs: Long = p2pCurrentEpochMillis(),
    val expiresAtMs: Long = 0L,
    val mode: String = "",
    val isApproximate: Boolean = false,
)

@Serializable
data class P2pLiveLocationControlPayload(
    val sessionId: String = "",
    val chatId: String = "",
    val action: String,
    val leaseDurationMs: Long = 60_000L,
    val reason: String = "",
    val timestampMs: Long = p2pCurrentEpochMillis(),
)

@Serializable
data class P2pMessageAck(
    val status: String = "ok",
    val messageId: String,
    val receiverPeerId: String,
    val triggeredWorkflows: Int = 0,
    val timestamp: Long = p2pCurrentEpochMillis(),
    val serverKeyVersion: Int = 1,
)

@Serializable
data class P2pHealthResponse(
    val status: String = "ok",
    val peerId: String,
    val deviceName: String,
    val keyVersion: Int,
    val networkMode: String,
    val timestamp: Long = p2pCurrentEpochMillis(),
    val pendingMessageCount: Int = 0,
    val profileUpdatedAt: Long = 0L,
    val username: String = "",
    val hasActiveLiveLocation: Boolean = false,
)

@Serializable
data class P2pPairRequest(
    val senderPeerId: String,
    val senderDeviceName: String,
    val senderPinSha256: String,
    val senderVpnEndpoint: String = "",
    val senderLanEndpoint: String = "",
    val senderListenPort: Int = 0,
    val senderBlobServerUrl: String = "",
    val pairingToken: String = "",
    val proposedSharedSecret: String = "",
    val timestamp: Long,
    val nonce: String,
    val keyVersion: Int = 1,
    val signature: String = "",
    val senderUsername: String = "",
    val senderProfileUpdatedAt: Long = 0L,
    val senderAvatarBase64: String = "",
    val senderCoverBase64: String = "",
    val role: String = P2pConstants.PAIRING_ROLE_PEER,
    val platform: String = "",
)

@Serializable
data class P2pPairResponse(
    val status: String = "paired",
    val peerId: String,
    val deviceName: String,
    val pinSha256: String,
    val vpnEndpoint: String = "",
    val lanEndpoint: String = "",
    val blobServerUrl: String = "",
    val keyVersion: Int = 1,
    val sharedSecretRotated: Boolean = false,
    val username: String = "",
    val profileUpdatedAt: Long = 0L,
    val avatarBase64: String = "",
    val coverBase64: String = "",
    val role: String = P2pConstants.PAIRING_ROLE_PEER,
    val platform: String = "",
    val approvalRequired: Boolean = false,
    val sasCode: String = "",
    val capabilities: List<String> = emptyList(),
)

@Serializable
data class P2pHelloRequest(
    val senderPeerId: String,
    val senderDeviceName: String,
    val senderVpnEndpoint: String = "",
    val senderLanEndpoint: String = "",
    val senderListenPort: Int = 0,
    val senderPinSha256: String = "",
    val timestamp: Long,
    val nonce: String,
    val keyVersion: Int = 1,
    val senderProfileUpdatedAt: Long = 0L,
    val senderUsername: String = "",
)

@Serializable
data class P2pHelloResponse(
    val status: String = "updated",
    val receiverPeerId: String,
    val receiverDeviceName: String,
    val receiverVpnEndpoint: String = "",
    val receiverLanEndpoint: String = "",
    val keyVersion: Int = 1,
    val pendingMessageCount: Int = 0,
    val receiverProfileUpdatedAt: Long = 0L,
    val receiverUsername: String = "",
)

@Serializable
data class P2pRotateKeyRequest(
    val senderPeerId: String,
    val newSharedSecret: String = "",
    val newPinSha256: String = "",
    val newKeyVersion: Int,
    val timestamp: Long,
    val nonce: String,
)

@Serializable
data class P2pRotateKeyResponse(
    val status: String = "rotated",
    val peerId: String,
    val activeKeyVersion: Int,
)

@Serializable
data class P2pReceiptRequest(
    val senderPeerId: String,
    val messageIds: List<String>,
    val status: String = "READ",
    val timestamp: Long,
    val nonce: String,
    val keyVersion: Int = 1,
)

@Serializable
data class P2pReceiptResponse(
    val status: String = "ok",
    val updatedCount: Int = 0,
)

@Serializable
data class P2pPullRequest(
    val senderPeerId: String,
    val limit: Int = 50,
    val timestamp: Long,
    val nonce: String,
    val keyVersion: Int = 1,
    val includeProfile: Boolean = false,
)

@Serializable
data class P2pPullResponse(
    val status: String = "ok",
    val envelopes: List<P2pEnvelope> = emptyList(),
    val hasMore: Boolean = false,
)

@Serializable
data class P2pFileTransferSignalPacket(
    val type: String, // "OFFER", "ANSWER", "ICE_CANDIDATE"
    val mediaId: String,
    val sizeBytes: Long = 0L,
    val sdp: String = "",
    val sdpMid: String = "",
    val sdpMLineIndex: Int = -1,
    val candidate: String = "",
)

@Serializable
data class P2pInboundMessage(
    val messageId: String,
    val peerId: String,
    val peerName: String,
    val peerIp: String,
    val vpnInterface: String,
    val topic: String,
    val body: String,
    val timestamp: Long,
    val keyVersion: Int,
    val credentialId: String,
    val viaWebSocket: Boolean = false,
)

@Serializable
data class P2pBatchWirePayload(
    val items: List<String> = emptyList(),
)

@Serializable
data class P2pTypingSignalPayload(
    val chatId: String = "",
    val isTyping: Boolean = true,
)

@Serializable
data class P2pChunkPayload(
    val mediaId: String,
    val chunkIndex: Int,
    val totalChunks: Int,
    val chunkSha256: String = "",
    val chunkDataBase64: String = "",
)

@Serializable
data class P2pChunkResumeRequest(
    val mediaId: String,
    val missingChunkIndexes: List<Int> = emptyList(),
)

@Serializable
data class P2pPairingPayload(
    val version: Int = P2pConstants.PROTOCOL_VERSION,
    val peerId: String,
    val deviceName: String,
    val pinSha256: String,
    val vpnEndpoint: String = "",
    val lanEndpoint: String = "",
    val blobServerUrl: String = "",
    val port: Int = P2pConstants.DEFAULT_PORT,
    val sharedSecret: String = "",
    val pairingToken: String = "",
    val keyVersion: Int = 1,
    val generatedAtMs: Long = p2pCurrentEpochMillis(),
    val username: String = "",
    val role: String = P2pConstants.PAIRING_ROLE_PEER,
    val expiresAtMs: Long = 0L,
) {
    val isCompanionPairing: Boolean
        get() = role.equals(P2pConstants.PAIRING_ROLE_COMPANION, ignoreCase = true)

    fun toQrUri(): String {
        val includePort =
            port != P2pConstants.DEFAULT_PORT ||
                (vpnEndpoint.isBlank() && lanEndpoint.isBlank())
        val params =
            listOfNotNull(
                ("v" to version.toString()).takeIf { version != P2pConstants.PROTOCOL_VERSION },
                "peerId" to peerId,
                "name" to deviceName,
                "u" to username,
                "pin" to pinSha256,
                "vpn" to vpnEndpoint,
                "lan" to lanEndpoint,
                "blob" to blobServerUrl,
                ("port" to port.toString()).takeIf { includePort },
                "secret" to sharedSecret,
                "token" to pairingToken,
                ("kv" to keyVersion.toString()).takeIf { keyVersion != 1 },
                ("role" to role.lowercase()).takeIf { isCompanionPairing },
                ("exp" to expiresAtMs.toString()).takeIf { expiresAtMs > 0L },
            ).filter { it.second.isNotBlank() }
                .joinToString("&") { (k, v) -> "${urlEncode(k)}=${urlEncode(v)}" }
        return "${P2pConstants.PAIRING_URI_SCHEME}://${P2pConstants.PAIRING_URI_HOST}${P2pConstants.PAIRING_URI_PATH}?$params"
    }

    companion object {
        fun parse(rawInput: String): P2pPairingPayload? {
            val trimmed = rawInput.trim()
            if (trimmed.isBlank()) return null
            return if (trimmed.startsWith("{")) {
                runCatching { AppJson.decodeFromString<P2pPairingPayload>(trimmed) }.getOrNull()
                    ?.takeIf { it.peerId.isNotBlank() && it.pinSha256.isNotBlank() }
            } else {
                parseUri(trimmed)
            }
        }

        private fun parseUri(uriString: String): P2pPairingPayload? {
            val schemeEnd = uriString.indexOf("://")
            if (schemeEnd <= 0) return null
            val scheme = uriString.substring(0, schemeEnd)
            if (!scheme.equals(P2pConstants.PAIRING_URI_SCHEME, ignoreCase = true)) return null
            val rest = uriString.substring(schemeEnd + 3)
            val queryIdx = rest.indexOf('?')
            val authorityAndPath = if (queryIdx >= 0) rest.substring(0, queryIdx) else rest
            val rawQuery = if (queryIdx >= 0) rest.substring(queryIdx + 1).substringBefore('#') else ""
            val host = authorityAndPath.substringBefore('/')
            if (!host.equals(P2pConstants.PAIRING_URI_HOST, ignoreCase = true)) return null
            val query = parseQueryParams(rawQuery)
            val peerId = query["peerId"].orEmpty().trim()
            val pin = query["pin"].orEmpty().trim()
            return if (peerId.isNotBlank() && pin.isNotBlank()) {
                P2pPairingPayload(
                    version = query["v"]?.toIntOrNull() ?: P2pConstants.PROTOCOL_VERSION,
                    peerId = peerId,
                    deviceName = query["name"].orEmpty().ifBlank { "ZopHop Peer" },
                    pinSha256 = pin,
                    vpnEndpoint = query["vpn"].orEmpty().trim(),
                    lanEndpoint = query["lan"].orEmpty().trim(),
                    blobServerUrl = query["blob"].orEmpty().trim(),
                    port =
                        query["port"]?.toIntOrNull()?.coerceIn(P2pConstants.MIN_PORT, P2pConstants.MAX_PORT)
                            ?: P2pConstants.DEFAULT_PORT,
                    sharedSecret = query["secret"].orEmpty().trim(),
                    pairingToken = query["token"].orEmpty().trim(),
                    keyVersion = query["kv"]?.toIntOrNull() ?: 1,
                    generatedAtMs = query["ts"]?.toLongOrNull() ?: 0L,
                    username = query["u"].orEmpty().trim(),
                    role = query["role"].orEmpty().trim().lowercase().ifBlank { P2pConstants.PAIRING_ROLE_PEER },
                    expiresAtMs = query["exp"]?.toLongOrNull() ?: 0L,
                )
            } else {
                null
            }
        }

        private fun parseQueryParams(rawQuery: String): Map<String, String> {
            if (rawQuery.isBlank()) return emptyMap()
            return rawQuery
                .split("&")
                .mapNotNull { pair ->
                    val idx = pair.indexOf('=')
                    if (idx <= 0) {
                        null
                    } else {
                        urlDecode(pair.substring(0, idx)) to urlDecode(pair.substring(idx + 1))
                    }
                }.toMap()
        }

        private fun isUrlSafeChar(ch: Char): Boolean =
            ch in 'a'..'z' ||
                ch in 'A'..'Z' ||
                ch in '0'..'9' ||
                ch == '-' ||
                ch == '_' ||
                ch == '.' ||
                ch == '*'

        private fun urlEncode(value: String): String {
            val hex = "0123456789ABCDEF"
            val bytes = value.encodeToByteArray()
            return buildString(bytes.size) {
                for (byte in bytes) {
                    val code = byte.toInt() and 0xFF
                    val ch = code.toChar()
                    when {
                        ch == ' ' -> append('+')
                        isUrlSafeChar(ch) -> append(ch)
                        else -> {
                            append('%')
                            append(hex[code ushr 4])
                            append(hex[code and 0x0F])
                        }
                    }
                }
            }
        }

        private fun urlDecode(value: String): String {
            val out = ArrayList<Byte>(value.length)
            var i = 0
            while (i < value.length) {
                val c = value[i]
                when {
                    c == '+' -> {
                        out.add(' '.code.toByte())
                        i++
                    }
                    c == '%' && i + 2 < value.length -> {
                        val hi = value[i + 1].digitToIntOrNull(16)
                        val lo = value[i + 2].digitToIntOrNull(16)
                        if (hi != null && lo != null) {
                            out.add(((hi shl 4) or lo).toByte())
                            i += 3
                        } else {
                            out.add(c.code.toByte())
                            i++
                        }
                    }
                    else -> {
                        val bytes = c.toString().encodeToByteArray()
                        for (b in bytes) out.add(b)
                        i++
                    }
                }
            }
            return out.toByteArray().decodeToString()
        }
    }
}

data class DiscoveredMdnsPeer(
    val serviceName: String,
    val peerId: String,
    val deviceName: String,
    val host: String,
    val port: Int,
    val pinSha256: String,
    val vpnEndpoint: String,
    val lanEndpoint: String,
    val keyVersion: Int = 1,
    val username: String = "",
)

data class P2pIdentity(
    val credentialId: String = P2pConstants.LOCAL_IDENTITY_CREDENTIAL_ID,
    val peerId: String,
    val deviceName: String,
    val listenPort: Int,
    val networkMode: String,
    val certPem: String,
    val privateKey: String,
    val pinSha256: String,
    val previousCertPem: String = "",
    val previousPrivateKey: String = "",
    val previousPinSha256: String = "",
    val keyVersion: Int = 1,
    val username: String = "",
    val avatarUri: String = "",
    val coverUri: String = "",
    val profileUpdatedAt: Long = 0L,
)

data class P2pPeerConfig(
    val credentialId: String = "",
    val name: String = "",
    val peerId: String = "",
    val deviceName: String = "",
    val username: String = "",
    val primaryEndpoint: String = "",
    val fallbackEndpoint: String = "",
    val blobServerUrl: String = "",
    val pinSha256: String = "",
    val previousPinSha256: String = "",
    val sharedSecret: String = "",
    val previousSharedSecret: String = "",
    val keyVersion: Int = 1,
    val lastSeenAt: Long = 0L,
    val requireVpnOverride: Boolean? = null,
    val requireHealthCheckOverride: Boolean? = null,
    val preconditionIds: List<String> = emptyList(),
    val maxAutoRetriesOverride: Int? = null,
    val avatarUri: String = "",
    val coverUri: String = "",
    val remoteProfileUpdatedAt: Long = 0L,
    val syncedLocalProfileUpdatedAt: Long = 0L,
)
