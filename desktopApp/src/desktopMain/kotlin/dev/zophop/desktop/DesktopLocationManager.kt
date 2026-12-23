package dev.zophop.desktop

import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.LiveLocationMode
import dev.zophop.plugin.p2p.CompanionCommandPacket
import dev.zophop.plugin.p2p.CompanionCommandType
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pLiveLocationControlPayload
import dev.zophop.plugin.p2p.P2pLiveLocationUpdatePayload
import dev.zophop.plugin.p2p.P2pMessageSendRequest
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.ui.chats.peerChatId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds

private val LocationJson = Json { ignoreUnknownKeys = true }

data class DesktopLiveLocationSession(
    val sessionId: String,
    val chatId: String,
    val peerId: String,
    val isOutgoing: Boolean,
    val mode: String = LiveLocationMode.TIMED,
    val isActive: Boolean = true,
    val isApproximate: Boolean = false,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val bearingDegrees: Float = -1f,
    val speedMps: Float = -1f,
    val updatedAtMs: Long = System.currentTimeMillis(),
    val expiresAtMs: Long = 0L,
    val stoppedAtMs: Long = 0L,
) {
    fun isEffectivelyActive(nowMs: Long = System.currentTimeMillis()): Boolean =
        isActive && (mode != LiveLocationMode.TIMED || expiresAtMs == 0L || nowMs < expiresAtMs)
}

data class DetectedLocation(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val label: String,
    val address: String,
    val isApproximate: Boolean = true,
)

@Serializable
private data class IpApiGeoResponse(
    val latitude: Double? = null,
    val longitude: Double? = null,
    val city: String? = null,
    val region: String? = null,
    val country_name: String? = null,
)

class DesktopLocationManager(
    private val container: DesktopAppContainer,
    private val scope: CoroutineScope,
) {
    private val _liveSessions = MutableStateFlow<Map<String, DesktopLiveLocationSession>>(emptyMap())
    val liveSessions: StateFlow<Map<String, DesktopLiveLocationSession>> = _liveSessions.asStateFlow()

    private val outgoingJobs = ConcurrentHashMap<String, Job>()
    private val watchJobs = ConcurrentHashMap<String, Job>()

    val liveLocationTopics: Set<String> =
        setOf(
            P2pConstants.LIVE_LOCATION_UPDATE_TOPIC,
            P2pConstants.LIVE_LOCATION_REQUEST_TOPIC,
            P2pConstants.LIVE_LOCATION_WATCH_TOPIC,
            P2pConstants.LIVE_LOCATION_STOP_TOPIC,
        )

    fun isLiveLocationTopic(topic: String): Boolean =
        liveLocationTopics.any { topic.equals(it, ignoreCase = true) }

    fun hasActiveOutgoingForPeer(peerId: String): Boolean =
        _liveSessions.value.values.any {
            it.isOutgoing && it.peerId.equals(peerId, ignoreCase = true) && it.isEffectivelyActive()
        }

    suspend fun detectApproximateLocation(): Result<DetectedLocation> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = URI("https://ipapi.co/json/").toURL()
                val conn =
                    url.openConnection().apply {
                        connectTimeout = GEO_TIMEOUT_MS
                        readTimeout = GEO_TIMEOUT_MS
                        setRequestProperty("User-Agent", "ZopHopDesktop/1.0")
                    }
                val text = conn.getInputStream().bufferedReader().use { it.readText() }
                val parsed = LocationJson.decodeFromString<IpApiGeoResponse>(text)
                val lat = parsed.latitude ?: throw IllegalStateException("No latitude returned")
                val lng = parsed.longitude ?: throw IllegalStateException("No longitude returned")
                val placeLabel = parsed.city?.takeIf { it.isNotBlank() } ?: "Approximate Location"
                val address =
                    listOfNotNull(parsed.city, parsed.region, parsed.country_name)
                        .filter { it.isNotBlank() }
                        .joinToString(", ")
                DetectedLocation(
                    latitude = lat,
                    longitude = lng,
                    accuracyMeters = APPROXIMATE_ACCURACY_METERS,
                    label = placeLabel,
                    address = address,
                    isApproximate = true,
                )
            }
        }

    suspend fun sendStaticLocation(
        peer: P2pPeerConfig,
        latitude: Double,
        longitude: Double,
        label: String,
        address: String,
        accuracyMeters: Float,
        isApproximate: Boolean,
        caption: String,
        replyTo: dev.zophop.data.ChatMessageEntity? = null,
    ): Result<Unit> {
        val payload =
            ChatRichPayload(
                latitude = latitude,
                longitude = longitude,
                accuracyMeters = accuracyMeters,
                label = label.trim(),
                address = address.trim(),
                isApproximate = isApproximate,
                locationUpdatedAtMs = System.currentTimeMillis(),
            )
        return container.sendChatMessage(
            peer = peer,
            body = caption.trim(),
            replyTo = replyTo,
            messageType = ChatMessageType.LOCATION,
            payloadJson = ChatRichContentCodec.encodePayload(payload),
        )
    }

    suspend fun startLiveLocationShare(
        peer: P2pPeerConfig,
        latitude: Double,
        longitude: Double,
        label: String,
        address: String,
        accuracyMeters: Float,
        isApproximate: Boolean,
        durationMs: Long?,
        caption: String,
        replyTo: dev.zophop.data.ChatMessageEntity? = null,
    ): Result<String> {
        val now = System.currentTimeMillis()
        val sessionId = UUID.randomUUID().toString()
        val chatId = peerChatId(peer.peerId)
        val mode = if (durationMs == null) LiveLocationMode.ALWAYS else LiveLocationMode.TIMED
        val expiresAtMs = if (durationMs != null) now + durationMs else 0L

        val payload =
            ChatRichPayload(
                latitude = latitude,
                longitude = longitude,
                accuracyMeters = accuracyMeters,
                label = label.trim().ifBlank { "Live Location" },
                address = address.trim(),
                liveSessionId = sessionId,
                liveMode = mode,
                liveExpiresAtMs = expiresAtMs,
                isLiveActive = true,
                isApproximate = isApproximate,
                locationUpdatedAtMs = now,
            )
        val sendRes =
            container.sendChatMessage(
                peer = peer,
                body = caption.trim(),
                replyTo = replyTo,
                messageType = ChatMessageType.LOCATION,
                payloadJson = ChatRichContentCodec.encodePayload(payload),
            )
        if (sendRes.isFailure) {
            return Result.failure(sendRes.exceptionOrNull() ?: IllegalStateException("Failed to start live location"))
        }

        val session =
            DesktopLiveLocationSession(
                sessionId = sessionId,
                chatId = chatId,
                peerId = peer.peerId,
                isOutgoing = true,
                mode = mode,
                isActive = true,
                isApproximate = isApproximate,
                latitude = latitude,
                longitude = longitude,
                accuracyMeters = accuracyMeters,
                updatedAtMs = now,
                expiresAtMs = expiresAtMs,
            )
        upsertSession(session)

        outgoingJobs.remove(sessionId)?.cancel()
        outgoingJobs[sessionId] =
            scope.launch(Dispatchers.IO) {
                while (isActive) {
                    val current = _liveSessions.value[sessionId] ?: break
                    val currentNow = System.currentTimeMillis()
                    if (!current.isEffectivelyActive(currentNow)) {
                        stopLiveLocationShare(sessionId)
                        break
                    }
                    sendLiveLocationUpdate(peer, current)
                    delay(OUTGOING_UPDATE_INTERVAL_MS.milliseconds)
                }
            }
        return Result.success(sessionId)
    }

    suspend fun stopLiveLocationShare(sessionId: String) {
        outgoingJobs.remove(sessionId)?.cancel()
        val current = _liveSessions.value[sessionId] ?: return
        val now = System.currentTimeMillis()
        upsertSession(current.copy(isActive = false, stoppedAtMs = now))
        val peer = P2pIdentityStore.findPeerByPeerId(container.credentialRepository, current.peerId) ?: return
        sendControlSignal(
            peer = peer,
            topic = P2pConstants.LIVE_LOCATION_STOP_TOPIC,
            payload =
                P2pLiveLocationControlPayload(
                    sessionId = sessionId,
                    chatId = current.chatId,
                    action = "STOP",
                    timestampMs = now,
                ),
        )
    }

    fun startWatchingSession(
        peer: P2pPeerConfig,
        chatId: String,
        sessionId: String,
    ) {
        watchJobs.remove(sessionId)?.cancel()
        watchJobs[sessionId] =
            scope.launch(Dispatchers.IO) {
                var isStart = true
                while (isActive) {
                    sendControlSignal(
                        peer = peer,
                        topic = P2pConstants.LIVE_LOCATION_WATCH_TOPIC,
                        payload =
                            P2pLiveLocationControlPayload(
                                sessionId = sessionId,
                                chatId = chatId,
                                action = if (isStart) "WATCH_START" else "WATCH_HEARTBEAT",
                                leaseDurationMs = WATCH_LEASE_DURATION_MS,
                            ),
                    )
                    isStart = false
                    delay(WATCH_HEARTBEAT_INTERVAL_MS.milliseconds)
                }
            }
    }

    fun stopWatchingSession(
        peer: P2pPeerConfig,
        chatId: String,
        sessionId: String,
    ) {
        watchJobs.remove(sessionId)?.cancel()
        scope.launch(Dispatchers.IO) {
            sendControlSignal(
                peer = peer,
                topic = P2pConstants.LIVE_LOCATION_WATCH_TOPIC,
                payload =
                    P2pLiveLocationControlPayload(
                        sessionId = sessionId,
                        chatId = chatId,
                        action = "WATCH_STOP",
                        leaseDurationMs = 0L,
                    ),
            )
        }
    }

    suspend fun requestPeerLocation(
        peer: P2pPeerConfig,
        chatId: String,
        sessionId: String = "",
    ): Result<Unit> =
        sendControlSignal(
            peer = peer,
            topic = P2pConstants.LIVE_LOCATION_REQUEST_TOPIC,
            payload =
                P2pLiveLocationControlPayload(
                    sessionId = sessionId,
                    chatId = chatId,
                    action = "REQUEST",
                ),
        )

    fun handleInboundLocationSignal(
        peerId: String,
        topic: String,
        body: String,
    ) {
        scope.launch(Dispatchers.IO) {
            when {
                topic.equals(P2pConstants.LIVE_LOCATION_UPDATE_TOPIC, ignoreCase = true) -> {
                    val payload = runCatching { LocationJson.decodeFromString<P2pLiveLocationUpdatePayload>(body) }.getOrNull() ?: return@launch
                    val chatId = payload.chatId.ifBlank { peerChatId(peerId) }
                    val updatedSession =
                        DesktopLiveLocationSession(
                            sessionId = payload.sessionId,
                            chatId = chatId,
                            peerId = peerId,
                            isOutgoing = false,
                            mode = payload.mode.ifBlank { LiveLocationMode.TIMED },
                            isActive = true,
                            isApproximate = payload.isApproximate,
                            latitude = payload.latitude,
                            longitude = payload.longitude,
                            accuracyMeters = payload.accuracyMeters,
                            bearingDegrees = payload.bearingDegrees,
                            speedMps = payload.speedMps,
                            updatedAtMs = payload.timestampMs,
                            expiresAtMs = payload.expiresAtMs,
                        )
                    _liveSessions.update { current ->
                        val next = current.toMutableMap()
                        // Deactivate any older session from the same peer so a restart never leaves stale pins active.
                        current.values
                            .filter {
                                !it.isOutgoing &&
                                    it.isActive &&
                                    it.peerId.equals(peerId, ignoreCase = true) &&
                                    it.sessionId != payload.sessionId
                            }.forEach { stale ->
                                next[stale.sessionId] = stale.copy(isActive = false, stoppedAtMs = payload.timestampMs)
                            }
                        next[updatedSession.sessionId] = updatedSession
                        next
                    }
                }

                topic.equals(P2pConstants.LIVE_LOCATION_STOP_TOPIC, ignoreCase = true) -> {
                    val payload = runCatching { LocationJson.decodeFromString<P2pLiveLocationControlPayload>(body) }.getOrNull() ?: return@launch
                    val stoppedAt = payload.timestampMs.takeIf { it > 0L } ?: System.currentTimeMillis()
                    _liveSessions.update { current ->
                        val next = current.toMutableMap()
                        if (payload.sessionId.isNotBlank()) {
                            val existing = next[payload.sessionId]
                            next[payload.sessionId] =
                                (
                                    existing ?: DesktopLiveLocationSession(
                                        sessionId = payload.sessionId,
                                        chatId = payload.chatId.ifBlank { peerChatId(peerId) },
                                        peerId = peerId,
                                        isOutgoing = false,
                                    )
                                ).copy(
                                    isActive = false,
                                    stoppedAtMs = stoppedAt,
                                )
                        }
                        // Also clear any other active incoming sessions for this peer so disabling reflects immediately.
                        current.values
                            .filter { !it.isOutgoing && it.isActive && it.peerId.equals(peerId, ignoreCase = true) }
                            .forEach { active ->
                                next[active.sessionId] = active.copy(isActive = false, stoppedAtMs = stoppedAt)
                            }
                        next
                    }
                }

                topic.equals(P2pConstants.LIVE_LOCATION_REQUEST_TOPIC, ignoreCase = true) ||
                    topic.equals(P2pConstants.LIVE_LOCATION_WATCH_TOPIC, ignoreCase = true) -> {
                    val peer = P2pIdentityStore.findPeerByPeerId(container.credentialRepository, peerId) ?: return@launch
                    _liveSessions.value.values
                        .filter { it.isOutgoing && it.peerId.equals(peerId, ignoreCase = true) && it.isEffectivelyActive() }
                        .forEach { session -> sendLiveLocationUpdate(peer, session) }
                }
            }
        }
    }

    private suspend fun sendLiveLocationUpdate(
        peer: P2pPeerConfig,
        session: DesktopLiveLocationSession,
    ) {
        val identity = P2pIdentityStore.ensureLocalIdentity(container.credentialRepository)
        val now = System.currentTimeMillis()
        val payload =
            P2pLiveLocationUpdatePayload(
                sessionId = session.sessionId,
                chatId = session.chatId,
                latitude = session.latitude,
                longitude = session.longitude,
                accuracyMeters = session.accuracyMeters,
                bearingDegrees = session.bearingDegrees,
                speedMps = session.speedMps,
                timestampMs = now,
                expiresAtMs = session.expiresAtMs,
                mode = session.mode,
                isApproximate = session.isApproximate,
            )
        runCatching {
            container.p2pClient.sendMessage(
                P2pMessageSendRequest(
                    peer = peer,
                    localIdentity = identity,
                    topic = P2pConstants.LIVE_LOCATION_UPDATE_TOPIC,
                    body = LocationJson.encodeToString(payload),
                    messageId = UUID.randomUUID().toString(),
                    timeoutSeconds = SIGNAL_TIMEOUT_SECONDS,
                ),
            )
        }
        upsertSession(session.copy(updatedAtMs = now))
    }

    private suspend fun sendControlSignal(
        peer: P2pPeerConfig,
        topic: String,
        payload: P2pLiveLocationControlPayload,
    ): Result<Unit> {
        if (container.companionClient.isCompanionMode()) {
            val cmdType =
                when {
                    topic.equals(P2pConstants.LIVE_LOCATION_REQUEST_TOPIC, ignoreCase = true) ->
                        CompanionCommandType.REQUEST_LIVE_LOCATION
                    topic.equals(P2pConstants.LIVE_LOCATION_WATCH_TOPIC, ignoreCase = true) ->
                        CompanionCommandType.WATCH_LIVE_LOCATION
                    topic.equals(P2pConstants.LIVE_LOCATION_STOP_TOPIC, ignoreCase = true) ->
                        CompanionCommandType.STOP_WATCH_LIVE_LOCATION
                    else -> return Result.failure(IllegalArgumentException("Unsupported location signal: $topic"))
                }
            return container.companionClient.sendCommand(
                CompanionCommandPacket(
                    commandType = cmdType,
                    chatId = payload.chatId,
                    targetPeerId = peer.peerId,
                    liveSessionId = payload.sessionId,
                    leaseDurationMs = payload.leaseDurationMs,
                ),
            )
        }
        val identity = P2pIdentityStore.ensureLocalIdentity(container.credentialRepository)
        val outcome =
            container.p2pClient.sendMessage(
                P2pMessageSendRequest(
                    peer = peer,
                    localIdentity = identity,
                    topic = topic,
                    body = LocationJson.encodeToString(payload),
                    messageId = UUID.randomUUID().toString(),
                    timeoutSeconds = SIGNAL_TIMEOUT_SECONDS,
                ),
            )
        return if (outcome.isSuccess) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException(outcome.errorReason.ifBlank { "Location signal failed" }))
        }
    }

    private fun upsertSession(session: DesktopLiveLocationSession) {
        _liveSessions.update { current ->
            current + (session.sessionId to session)
        }
    }

    fun clearAllSessions() {
        outgoingJobs.values.forEach { it.cancel() }
        outgoingJobs.clear()
        watchJobs.values.forEach { it.cancel() }
        watchJobs.clear()
        _liveSessions.value = emptyMap()
    }

    fun shutdown() {
        clearAllSessions()
    }

    private companion object {
        const val GEO_TIMEOUT_MS = 4500
        const val APPROXIMATE_ACCURACY_METERS = 1500f
        const val OUTGOING_UPDATE_INTERVAL_MS = 15_000L
        const val WATCH_LEASE_DURATION_MS = 60_000L
        const val WATCH_HEARTBEAT_INTERVAL_MS = 30_000L
        const val SIGNAL_TIMEOUT_SECONDS = 6L
    }
}
