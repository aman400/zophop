package dev.zophop.plugin.api.miniapp

import dev.zophop.plugin.api.miniAppCurrentEpochMillis
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Non-blocking fan-out events published by ZopHop building blocks for mini apps
 * that react to lifecycle transitions without sitting on a request-response chain.
 */
sealed interface MiniAppEvent {
    val timestampMs: Long

    data class CallLifecycle(
        val callId: String,
        val peerId: String,
        val phase: String,
        val mediaType: String,
        val durationSeconds: Long = 0L,
        val isOutgoing: Boolean = false,
        val endReason: String? = null,
        override val timestampMs: Long = miniAppCurrentEpochMillis(),
    ) : MiniAppEvent

    data class WorkflowCompleted(
        val workflowId: String,
        val workflowName: String,
        val succeeded: Boolean,
        val summary: String = "",
        override val timestampMs: Long = miniAppCurrentEpochMillis(),
    ) : MiniAppEvent

    data class LocationChanged(
        val latitude: Double,
        val longitude: Double,
        val accuracyMeters: Float = 0f,
        override val timestampMs: Long = miniAppCurrentEpochMillis(),
    ) : MiniAppEvent

    data class Custom(
        val sourceAppId: String,
        val eventType: String,
        val payloadJson: String = "{}",
        override val timestampMs: Long = miniAppCurrentEpochMillis(),
    ) : MiniAppEvent
}

/**
 * Shared KMP event bus with bounded buffering so slow subscribers never stall emitters.
 */
class MiniAppEventBus(
    extraBufferCapacity: Int = 64,
) {
    private val mutableEvents =
        MutableSharedFlow<MiniAppEvent>(
            replay = 0,
            extraBufferCapacity = extraBufferCapacity,
        )

    val events: SharedFlow<MiniAppEvent> = mutableEvents.asSharedFlow()

    /**
     * Non-blocking emit; returns false if the buffer is full rather than suspending the caller.
     */
    fun tryPublish(event: MiniAppEvent): Boolean = mutableEvents.tryEmit(event)

    suspend fun publish(event: MiniAppEvent) {
        mutableEvents.emit(event)
    }

    companion object {
        val global: MiniAppEventBus = MiniAppEventBus()
    }
}
