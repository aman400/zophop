package dev.zophop.feature.location.state

import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.LiveLocationMode
import dev.zophop.data.LiveLocationPolicyStatus
import dev.zophop.domain.model.AppJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

data class LiveLocationState(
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
    val status: String = LiveLocationPolicyStatus.ACTIVE,
) {
    fun isEffectivelyActive(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!isActive) return false
        if (mode == LiveLocationMode.TIMED && expiresAtMs > 0L && nowMs >= expiresAtMs) return false
        return true
    }
}

@Singleton
class LiveLocationStateStore
    @Inject
    constructor(
        private val chatRepository: ChatRepository,
    ) {
        private val _sessions = MutableStateFlow<Map<String, LiveLocationState>>(emptyMap())
        val sessions: StateFlow<Map<String, LiveLocationState>> = _sessions.asStateFlow()

        private val roomMutex = Mutex()
        private val lastRoomPersistAtMs = ConcurrentHashMap<String, Long>()

        suspend fun upsertAndPersist(
            state: LiveLocationState,
            forcePersist: Boolean = false,
        ) {
            _sessions.value = _sessions.value + (state.sessionId to state)
            val nowMs = System.currentTimeMillis()
            val lastPersist = lastRoomPersistAtMs[state.sessionId] ?: 0L
            if (!forcePersist && nowMs - lastPersist < ROOM_PERSIST_INTERVAL_MS) {
                return
            }
            persistStateToAnchorMessage(state, nowMs)
        }

        suspend fun markStopped(
            sessionId: String,
            stoppedAtMs: Long = System.currentTimeMillis(),
            status: String = STATUS_STOPPED,
            chatId: String = "",
            peerId: String = "",
        ) {
            val existing = _sessions.value[sessionId]
            val updated =
                existing?.copy(
                    isActive = false,
                    stoppedAtMs = stoppedAtMs,
                    status = status,
                    updatedAtMs = stoppedAtMs,
                )
                    ?: LiveLocationState(
                        sessionId = sessionId,
                        chatId = chatId,
                        peerId = peerId,
                        isOutgoing = false,
                        isActive = false,
                        stoppedAtMs = stoppedAtMs,
                        status = status,
                        updatedAtMs = stoppedAtMs,
                    )
            _sessions.value = _sessions.value + (sessionId to updated)
            if (updated.chatId.isNotBlank()) {
                persistStateToAnchorMessage(updated, stoppedAtMs)
            }
        }

        fun updateOutgoingStatus(
            status: String,
        ) {
            val current = _sessions.value
            if (current.isEmpty()) return
            val updated =
                current.mapValues { (_, state) ->
                    if (state.isOutgoing && state.isActive) {
                        state.copy(status = status)
                    } else {
                        state
                    }
                }
            _sessions.value = updated
        }

        fun getActiveForChat(
            chatId: String,
            nowMs: Long = System.currentTimeMillis(),
        ): List<LiveLocationState> =
            _sessions.value.values.filter {
                it.chatId == chatId && it.isEffectivelyActive(nowMs)
            }

        fun getSession(sessionId: String): LiveLocationState? = _sessions.value[sessionId]

        private suspend fun persistStateToAnchorMessage(
            state: LiveLocationState,
            nowMs: Long,
        ) {
            if (state.chatId.isBlank() || state.sessionId.isBlank()) return
            roomMutex.withLock {
                val messages = chatRepository.getLocationMessagesForChat(state.chatId)
                val anchor =
                    messages.firstOrNull { msg ->
                        val payload = runCatching { AppJson.decodeFromString<ChatRichPayload>(msg.payloadJson) }.getOrNull()
                        payload?.liveSessionId == state.sessionId
                    } ?: return@withLock

                val existingPayload =
                    runCatching { AppJson.decodeFromString<ChatRichPayload>(anchor.payloadJson) }.getOrNull()
                        ?: ChatRichPayload()
                val hasCoords = state.latitude != 0.0 || state.longitude != 0.0
                val updatedPayload =
                    existingPayload.copy(
                        latitude = if (hasCoords) state.latitude else existingPayload.latitude,
                        longitude = if (hasCoords) state.longitude else existingPayload.longitude,
                        accuracyMeters = if (hasCoords) state.accuracyMeters else existingPayload.accuracyMeters,
                        bearingDegrees = if (hasCoords) state.bearingDegrees else existingPayload.bearingDegrees,
                        speedMps = if (hasCoords) state.speedMps else existingPayload.speedMps,
                        liveSessionId = state.sessionId,
                        liveMode = state.mode.ifBlank { existingPayload.liveMode },
                        liveExpiresAtMs = if (state.expiresAtMs > 0L) state.expiresAtMs else existingPayload.liveExpiresAtMs,
                        liveStoppedAtMs = state.stoppedAtMs,
                        isLiveActive = state.isActive,
                        isApproximate = existingPayload.isApproximate || state.isApproximate,
                        locationUpdatedAtMs = state.updatedAtMs,
                    )
                chatRepository.updateMessagePayloadJson(
                    messageId = anchor.id,
                    payloadJson = AppJson.encodeToString(updatedPayload),
                )
                lastRoomPersistAtMs[state.sessionId] = nowMs
            }
        }

        companion object {
            const val ROOM_PERSIST_INTERVAL_MS = 20_000L
            const val STATUS_STOPPED = "STOPPED"
        }
    }
