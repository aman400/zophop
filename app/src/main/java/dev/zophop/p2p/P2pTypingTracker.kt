package dev.zophop.p2p

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

internal class P2pTypingTracker(
    private val scope: CoroutineScope,
    private val ttlMs: Long,
) {
    private val remoteTypingMap = ConcurrentHashMap<String, Long>()
    private val typingExpiryJobs = ConcurrentHashMap<String, Job>()
    private val _remoteTypingState = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val remoteTypingState: StateFlow<Map<String, Boolean>> = _remoteTypingState.asStateFlow()

    fun isPeerTyping(peerId: String): Boolean {
        val expireMs = remoteTypingMap[peerId] ?: return false
        return System.currentTimeMillis() < expireMs
    }

    fun updateTypingState(
        peerId: String,
        isTyping: Boolean,
    ) {
        val now = System.currentTimeMillis()
        typingExpiryJobs.remove(peerId)?.cancel()
        if (isTyping) {
            remoteTypingMap[peerId] = now + ttlMs
            typingExpiryJobs[peerId] =
                scope.launch {
                    delay(ttlMs)
                    val expireAt = remoteTypingMap[peerId]
                    if (expireAt != null && System.currentTimeMillis() >= expireAt) {
                        remoteTypingMap.remove(peerId)
                        publishActiveTypingMap(System.currentTimeMillis())
                    }
                    typingExpiryJobs.remove(peerId)
                }
        } else {
            remoteTypingMap.remove(peerId)
        }
        publishActiveTypingMap(now)
    }

    private fun publishActiveTypingMap(now: Long) {
        val activeMap =
            remoteTypingMap.entries
                .filter { it.value > now }
                .associate { it.key to true }
        _remoteTypingState.value = activeMap
    }
}
