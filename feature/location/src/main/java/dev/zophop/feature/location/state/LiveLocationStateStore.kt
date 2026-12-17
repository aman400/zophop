package dev.zophop.feature.location.state

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.DatabaseEncryption
import dev.zophop.data.LiveLocationMode
import dev.zophop.data.LiveLocationPolicyStatus
import dev.zophop.domain.model.AppJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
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
        @ApplicationContext private val context: Context? = null,
    ) {
        private val prefs: SharedPreferences? =
            context?.applicationContext?.getSharedPreferences(PREFS_FILE_NAME, Context.MODE_PRIVATE)
        private val prefsLock = Any()

        private val _sessions = MutableStateFlow(loadPersistedSessions())
        val sessions: StateFlow<Map<String, LiveLocationState>> = _sessions.asStateFlow()

        private val roomMutex = Mutex()
        private val lastRoomPersistAtMs = ConcurrentHashMap<String, Long>()
        private val lastPrefsPersistAtMs = ConcurrentHashMap<String, Long>()

        suspend fun upsertAndPersist(
            state: LiveLocationState,
            forcePersist: Boolean = false,
        ) {
            val previous = _sessions.value[state.sessionId]
            val superseded =
                if (state.isActive && state.peerId.isNotBlank()) {
                    _sessions.value.mapValues { (key, existing) ->
                        val isSamePeerDirection =
                            existing.peerId == state.peerId &&
                                existing.isOutgoing == state.isOutgoing &&
                                existing.isActive
                        if (key != state.sessionId && isSamePeerDirection) {
                            existing.copy(isActive = false, stoppedAtMs = state.updatedAtMs)
                        } else {
                            existing
                        }
                    }
                } else {
                    _sessions.value
                }
            val nextMap = superseded + (state.sessionId to state)
            _sessions.value = nextMap

            val nowMs = System.currentTimeMillis()
            val metadataChanged =
                previous == null ||
                    previous.isActive != state.isActive ||
                    previous.status != state.status ||
                    previous.mode != state.mode ||
                    previous.expiresAtMs != state.expiresAtMs
            val lastPrefsPersist = lastPrefsPersistAtMs[state.sessionId] ?: 0L
            if (forcePersist || metadataChanged || nowMs - lastPrefsPersist >= PREFS_PERSIST_INTERVAL_MS) {
                savePersistedSessions(nextMap, nowMs)
                lastPrefsPersistAtMs[state.sessionId] = nowMs
            }

            val lastPersist = lastRoomPersistAtMs[state.sessionId] ?: 0L
            if (!forcePersist && !metadataChanged && nowMs - lastPersist < ROOM_PERSIST_INTERVAL_MS) {
                return
            }
            persistStateToAnchorMessage(state, nowMs)
        }

        fun seedIfMissing(state: LiveLocationState) {
            val current = _sessions.value
            val alreadyHasActive =
                current.values.any {
                    (it.sessionId == state.sessionId ||
                        (it.isOutgoing == state.isOutgoing && it.peerId == state.peerId)) &&
                        it.isEffectivelyActive()
                }
            if (alreadyHasActive) return
            val nextMap = current + (state.sessionId to state)
            _sessions.value = nextMap
            savePersistedSessions(nextMap, System.currentTimeMillis())
        }

        suspend fun hydrateFromAnchorMessages() {
            val nowMs = System.currentTimeMillis()
            val messages = runCatching { chatRepository.getRecentLocationMessages() }.getOrDefault(emptyList())
            messages.mapNotNull { parseActiveAnchorState(it, nowMs) }.forEach(::seedIfMissing)
        }

        private fun parseActiveAnchorState(
            msg: dev.zophop.data.ChatMessageEntity,
            nowMs: Long,
        ): LiveLocationState? {
            val payload = runCatching { AppJson.decodeFromString<ChatRichPayload>(msg.payloadJson) }.getOrNull()
            val sessionId = payload?.liveSessionId?.trim().orEmpty()
            val mode = payload?.liveMode?.ifBlank { LiveLocationMode.TIMED } ?: LiveLocationMode.TIMED
            val isExpired =
                payload != null &&
                    mode == LiveLocationMode.TIMED &&
                    payload.liveExpiresAtMs > 0L &&
                    nowMs >= payload.liveExpiresAtMs
            val peerId = if (msg.chatId.startsWith("p2p:")) msg.chatId.removePrefix("p2p:") else ""
            val isValidAnchor =
                payload != null && sessionId.isNotBlank() && payload.isLiveActive && !isExpired
            return if (isValidAnchor && peerId.isNotBlank()) {
                LiveLocationState(
                    sessionId = sessionId,
                    chatId = msg.chatId,
                    peerId = peerId,
                    isOutgoing = msg.direction == ChatDirection.OUTGOING,
                    mode = mode,
                    isActive = true,
                    isApproximate = payload.isApproximate,
                    latitude = payload.latitude,
                    longitude = payload.longitude,
                    accuracyMeters = payload.accuracyMeters,
                    bearingDegrees = payload.bearingDegrees,
                    speedMps = payload.speedMps,
                    updatedAtMs = payload.locationUpdatedAtMs.takeIf { it > 0L } ?: msg.timestamp,
                    expiresAtMs = payload.liveExpiresAtMs,
                )
            } else {
                null
            }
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
            val nextMap = _sessions.value + (sessionId to updated)
            _sessions.value = nextMap
            savePersistedSessions(nextMap, stoppedAtMs)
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
            if (updated != current) {
                _sessions.value = updated
                savePersistedSessions(updated, System.currentTimeMillis())
            }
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

        private fun loadPersistedSessions(): Map<String, LiveLocationState> {
            val store = prefs ?: return emptyMap()
            return synchronized(prefsLock) {
                val stored = store.getString(KEY_SESSIONS, "").orEmpty()
                val decrypted =
                    when {
                        stored.isBlank() -> ""
                        DatabaseEncryption.isEncrypted(stored) -> runCatching { DatabaseEncryption.decrypt(stored) }.getOrDefault("")
                        else -> stored
                    }
                if (decrypted.isBlank()) {
                    emptyMap()
                } else {
                    val nowMs = System.currentTimeMillis()
                    runCatching {
                        AppJson
                            .decodeFromString<List<LiveLocationState>>(decrypted)
                            .filter { it.sessionId.isNotBlank() && it.isEffectivelyActive(nowMs) }
                            .associateBy { it.sessionId }
                    }.getOrDefault(emptyMap())
                }
            }
        }

        private fun savePersistedSessions(
            map: Map<String, LiveLocationState>,
            nowMs: Long,
        ) {
            val store = prefs ?: return
            synchronized(prefsLock) {
                val active = map.values.filter { it.sessionId.isNotBlank() && it.isEffectivelyActive(nowMs) }
                val serialized =
                    if (active.isEmpty()) {
                        ""
                    } else {
                        DatabaseEncryption.encrypt(AppJson.encodeToString(active))
                    }
                store.edit { putString(KEY_SESSIONS, serialized) }
            }
        }

        companion object {
            const val ROOM_PERSIST_INTERVAL_MS = 20_000L
            const val PREFS_PERSIST_INTERVAL_MS = 5_000L
            const val STATUS_STOPPED = "STOPPED"
            private const val PREFS_FILE_NAME = "zophop_live_location_sessions"
            private const val KEY_SESSIONS = "sessions_json"
        }
    }
