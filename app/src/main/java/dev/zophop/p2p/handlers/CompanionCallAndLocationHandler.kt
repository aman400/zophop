package dev.zophop.p2p.handlers

import dev.zophop.data.CompanionDeviceEntity
import dev.zophop.data.CompanionRepository
import dev.zophop.domain.model.AppJson
import dev.zophop.feature.calls.domain.CallSignalCodec
import dev.zophop.feature.calls.domain.P2pCallSignalType
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.plugin.p2p.CompanionCallEventPacket
import dev.zophop.plugin.p2p.CompanionCallEventType
import dev.zophop.plugin.p2p.CompanionCapability
import dev.zophop.plugin.p2p.CompanionEventPacket
import dev.zophop.plugin.p2p.CompanionEventType
import dev.zophop.plugin.p2p.CompanionProxiedCallSignal
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.ui.chats.peerChatId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

@Suppress("LongParameterList")
internal class CompanionCallAndLocationHandler(
    private val companionRepository: CompanionRepository,
    private val p2pServiceManager: P2pServiceManager,
    private val scope: CoroutineScope,
    private val epochId: String,
    private val activeProxiedCalls: ConcurrentHashMap<String, String>,
    private val hasActiveCompanions: () -> Boolean,
    private val sendToCompanion: suspend (desktopPeerId: String, topic: String, body: String) -> Unit,
) {
    var onDeclineCallOnPhone: (suspend (callId: String) -> Unit)? = null
    var onDismissRingingCallOnPhone: (suspend (callId: String) -> Unit)? = null

    suspend fun handleCallEventFromCompanion(
        device: CompanionDeviceEntity,
        caps: Set<String>,
        ev: CompanionCallEventPacket,
    ) {
        if (CompanionCapability.CALL_CONTROL !in caps) return
        when (ev.eventType) {
            CompanionCallEventType.DECLINED_ON_COMPANION -> {
                activeProxiedCalls.remove(ev.callId)
                onDeclineCallOnPhone?.invoke(ev.callId)
            }
            CompanionCallEventType.TAKEN_ON_COMPANION -> {
                if (CompanionCapability.CALL_MEDIA in caps) {
                    activeProxiedCalls[ev.callId] = device.desktopPeerId
                    onDismissRingingCallOnPhone?.invoke(ev.callId)
                    broadcastCallEvent(
                        ev.copy(
                            eventType = CompanionCallEventType.ANSWERED_ELSEWHERE,
                            sourceDevicePeerId = device.desktopPeerId,
                        ),
                        excludePeerId = device.desktopPeerId,
                    )
                }
            }
            CompanionCallEventType.CALL_ENDED -> {
                activeProxiedCalls.remove(ev.callId)
                broadcastCallEvent(ev, excludePeerId = device.desktopPeerId)
            }
        }
    }

    fun isCallProxiedToCompanion(callId: String): Boolean =
        callId.isNotBlank() && activeProxiedCalls.containsKey(callId)

    suspend fun handleProxiedCallSignalFromCompanion(
        device: CompanionDeviceEntity,
        caps: Set<String>,
        sig: CompanionProxiedCallSignal,
    ) {
        if (CompanionCapability.CALL_MEDIA !in caps) return
        if (sig.direction != "TO_REMOTE") return
        val signalType = runCatching { CallSignalCodec.decode(sig.callSignalJson)?.type }.getOrNull()
        val shouldClaimOwnership =
            signalType == P2pCallSignalType.INVITE ||
                signalType == P2pCallSignalType.ANSWER ||
                signalType == P2pCallSignalType.RECONNECT_OFFER
        if (shouldClaimOwnership) {
            activeProxiedCalls[sig.callId] = device.desktopPeerId
            if (signalType == P2pCallSignalType.ANSWER) {
                onDismissRingingCallOnPhone?.invoke(sig.callId)
            }
        }
        p2pServiceManager.sendCallSignalToPeer(sig.remotePeerId, sig.callSignalJson)
    }

    suspend fun maybeProxyInboundCallSignal(
        remotePeerId: String,
        remotePeerName: String,
        callId: String,
        callSignalJson: String,
    ): Boolean {
        val ownerDesktop = activeProxiedCalls[callId]
        val packet =
            CompanionProxiedCallSignal(
                callId = callId,
                remotePeerId = remotePeerId,
                remotePeerName = remotePeerName,
                chatId = peerChatId(remotePeerId),
                direction = "FROM_REMOTE",
                callSignalJson = callSignalJson,
            )
        val encoded = AppJson.encodeToString(packet)
        if (ownerDesktop != null) {
            sendToCompanion(ownerDesktop, P2pConstants.COMPANION_CALL_SIGNAL_TOPIC, encoded)
            return true
        }
        val eligible =
            companionRepository.getActiveDevices().filter { dev ->
                CompanionCapability.CALL_MEDIA in CompanionSyncHandler.parseCapabilities(dev.capabilitiesJson)
            }
        eligible.forEach { dev ->
            sendToCompanion(dev.desktopPeerId, P2pConstants.COMPANION_CALL_SIGNAL_TOPIC, encoded)
        }
        return false
    }

    suspend fun broadcastCallEvent(
        event: CompanionCallEventPacket,
        excludePeerId: String = "",
    ) {
        if (event.eventType == CompanionCallEventType.CALL_ENDED) {
            activeProxiedCalls.remove(event.callId)
        }
        val encoded = AppJson.encodeToString(event)
        val activeDevices = companionRepository.getActiveDevices()
        for (dev in activeDevices) {
            if (excludePeerId.isNotBlank() && dev.desktopPeerId.equals(excludePeerId, ignoreCase = true)) continue
            if (CompanionCapability.CALL_CONTROL !in CompanionSyncHandler.parseCapabilities(dev.capabilitiesJson)) continue
            sendToCompanion(dev.desktopPeerId, P2pConstants.COMPANION_CALL_EVENT_TOPIC, encoded)
        }
    }

    fun broadcastLiveLocationSignal(
        peerId: String,
        topic: String,
        body: String,
    ) {
        if (!hasActiveCompanions() || peerId.isBlank() || body.isBlank()) return
        val eventType =
            when {
                topic.equals(P2pConstants.LIVE_LOCATION_UPDATE_TOPIC, ignoreCase = true) ->
                    CompanionEventType.LIVE_LOCATION_UPDATE
                topic.equals(P2pConstants.LIVE_LOCATION_STOP_TOPIC, ignoreCase = true) ->
                    CompanionEventType.LIVE_LOCATION_STOP
                else -> return
            }
        val event =
            CompanionEventPacket(
                seq = 0L,
                epochId = epochId,
                eventType = eventType,
                targetPeerId = peerId,
                payloadJson = body,
            )
        val encoded = AppJson.encodeToString(event)
        scope.launch {
            companionRepository.getActiveDevices().forEach { dev ->
                val caps = CompanionSyncHandler.parseCapabilities(dev.capabilitiesJson)
                if (CompanionCapability.LOCATION_VIEW !in caps) return@forEach
                scope.launch {
                    sendToCompanion(dev.desktopPeerId, P2pConstants.COMPANION_EVENT_TOPIC, encoded)
                }
            }
        }
    }
}
