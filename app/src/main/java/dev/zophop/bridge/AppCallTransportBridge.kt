package dev.zophop.bridge

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRepository
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.CredentialRepository
import dev.zophop.data.SettingsRepository
import dev.zophop.domain.engine.executors.ChatNotificationHelper
import dev.zophop.feature.calls.domain.CallCoordinator
import dev.zophop.feature.calls.domain.CallEndReason
import dev.zophop.feature.calls.domain.CallIceConfig
import dev.zophop.feature.calls.domain.CallSignalCodec
import dev.zophop.feature.calls.domain.CallTransportBridge
import dev.zophop.feature.calls.domain.IceServerConfigParser
import dev.zophop.feature.calls.domain.P2pCallMediaType
import dev.zophop.feature.calls.domain.P2pCallSignalPacket
import dev.zophop.network.NtfyClient
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.plugin.p2p.P2pConstants
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

@Singleton
@Suppress("LongParameterList")
class AppCallTransportBridge
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val p2pServiceManager: P2pServiceManager,
        private val chatRepository: ChatRepository,
        private val credentialRepository: CredentialRepository,
        private val settingsRepository: SettingsRepository,
        private val ntfyClient: NtfyClient,
        private val callCoordinatorProvider: Provider<CallCoordinator>,
    ) : CallTransportBridge {
        private val appContext = context.applicationContext ?: context

        init {
            p2pServiceManager.setInboundCallSignalListener { inbound ->
                val consumedByCompanion = p2pServiceManager.maybeProxyInboundCallSignalToCompanions(inbound)
                if (consumedByCompanion) return@setInboundCallSignalListener
                val packet = CallSignalCodec.decode(inbound.body) ?: return@setInboundCallSignalListener
                callCoordinatorProvider.get().onInboundSignal(
                    senderPeerId = inbound.peerId,
                    senderName = inbound.peerName,
                    envelopeTimestamp = inbound.timestamp,
                    packet = packet,
                )
            }
        }

        override suspend fun sendCallSignal(
            peerId: String,
            packet: P2pCallSignalPacket,
        ): Result<String> =
            p2pServiceManager.sendCallSignalToPeer(
                peerId = peerId,
                body = CallSignalCodec.encode(packet),
            )

        override suspend fun getLocalPeerId(): String = p2pServiceManager.getLocalPeerId()

        override suspend fun resolvePeerDisplayName(
            peerId: String,
            fallbackName: String,
        ): String = p2pServiceManager.resolvePeerDisplayName(peerId, fallbackName)

        override suspend fun resolveChatIdForPeer(
            peerId: String,
            fallbackName: String,
        ): String {
            val existing = chatRepository.getChatIdForPeer(peerId)
            if (!existing.isNullOrBlank()) return existing
            return "p2p:${peerId.trim()}"
        }

        override suspend fun resolvePeerProfileImages(peerId: String): Pair<String, String> {
            val peer = p2pServiceManager.getPeerConfig(peerId)
                ?: p2pServiceManager.getAllPeers().firstOrNull {
                    it.peerId.equals(peerId, ignoreCase = true) ||
                        it.name.equals(peerId, ignoreCase = true) ||
                        it.deviceName.equals(peerId, ignoreCase = true) ||
                        ChatNotificationHelper.normalizeChatKey(it.name) == ChatNotificationHelper.normalizeChatKey(peerId)
                }
            return (peer?.avatarUri.orEmpty()) to (peer?.coverUri.orEmpty())
        }

        @Suppress("LongParameterList")
        override suspend fun logCallHistoryEvent(
            peerId: String,
            peerName: String,
            chatId: String,
            callId: String,
            isOutgoing: Boolean,
            mediaType: P2pCallMediaType,
            outcome: CallEndReason,
            durationSeconds: Long,
        ) {
            val resolvedName = resolvePeerDisplayName(peerId, peerName)
            val resolvedChatId =
                chatId.ifBlank { resolveChatIdForPeer(peerId, resolvedName) }
            val payload =
                ChatRichPayload(
                    callId = callId,
                    callMediaType = mediaType.name,
                    callOutcome = outcome.name,
                    callDurationSeconds = durationSeconds,
                )
            val summaryText = ChatRichContentFormatter.formatCallPreview(payload)
            val entity =
                ChatMessageEntity(
                    id = "call_$callId",
                    chatId = resolvedChatId,
                    chatTitle = resolvedName,
                    sender = if (isOutgoing) "You" else resolvedName,
                    body = summaryText,
                    topic = P2pConstants.DIRECT_CHAT_TOPIC,
                    sourceType = "P2P",
                    direction = if (isOutgoing) ChatDirection.OUTGOING else ChatDirection.INCOMING,
                    isRead = isOutgoing || outcome != CallEndReason.MISSED,
                    timestamp = System.currentTimeMillis(),
                    targetPeerId = peerId,
                    deliveryStatus = ChatDeliveryStatus.DELIVERED,
                    messageType = ChatMessageType.CALL,
                    payloadJson = ChatRichContentCodec.encodePayload(payload),
                )
            chatRepository.saveMessageIfAbsent(entity)
        }

        override fun isRecordAudioPermissionGranted(): Boolean =
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED

        override fun isCameraPermissionGranted(): Boolean =
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED

        override suspend fun getIceConfig(): CallIceConfig {
            val settings = settingsRepository.getSettings()
            var stunUrls = settings.p2pCallStunUrls
            var turnUrl = settings.p2pCallTurnUrl
            var turnUser = settings.p2pCallTurnUsername
            var turnPass = settings.p2pCallTurnPassword
            val credId = settings.p2pCallTurnCredentialId.trim()
            if (credId.isNotBlank()) {
                val cred = credentialRepository.getCredentialById(credId)
                if (cred != null) {
                    stunUrls =
                        cred.dataMap["stunUrls"]?.trim()?.takeIf { it.isNotBlank() }
                            ?: stunUrls
                    turnUrl =
                        cred.dataMap["relayUrl"]?.trim()?.takeIf { it.isNotBlank() }
                            ?: cred.dataMap["serverUrl"]?.trim()?.takeIf { it.isNotBlank() }
                            ?: cred.dataMap["url"]?.trim()?.takeIf { it.isNotBlank() }
                            ?: turnUrl
                    turnUser =
                        cred.dataMap["username"]?.trim()?.takeIf { it.isNotBlank() }
                            ?: turnUser
                    turnPass =
                        cred.dataMap["token"]?.takeIf { it.isNotBlank() }
                            ?: cred.dataMap["password"]?.takeIf { it.isNotBlank() }
                            ?: turnPass
                }
            }
            return IceServerConfigParser.buildIceConfig(
                enabled = settings.p2pCallIceEnabled,
                stunUrlsRaw = stunUrls,
                turnUrlRaw = turnUrl,
                turnUsername = turnUser,
                turnPassword = turnPass,
                forceRelay = settings.p2pCallForceRelay,
            ).copy(
                videoQuality =
                    dev.zophop.feature.calls.domain.CallVideoQualityPreset
                        .fromKey(settings.p2pCallVideoQuality),
                audioQuality =
                    dev.zophop.feature.calls.domain.CallAudioQualityPreset
                        .fromKey(settings.p2pCallAudioQuality),
            )
        }

        override suspend fun sendWakePingIfConfigured(
            peerId: String,
            callId: String,
            mediaType: P2pCallMediaType,
        ): Boolean {
            val settings = settingsRepository.getSettings()
            val wakeNodeId = settings.p2pCallWakeNodeId.trim()
            val wakeNode =
                wakeNodeId.takeIf { it.isNotBlank() }?.let { id ->
                    settings.nodes.firstOrNull { node ->
                        node.id == id && node.isEnabled && node.serverUrl.isNotBlank()
                    }
                }
            var delivered = false
            if (wakeNode != null) {
                val result =
                    ntfyClient.postMessage(
                        serverUrl = wakeNode.serverUrl,
                        topic = wakeNode.topic,
                        token = wakeNode.token,
                        sender = "ZopHop Call Wake",
                        body = "Encrypted wake ping (ref ${callId.take(8)})",
                        allowInsecurePrivateHttp = settings.allowInsecureHttp,
                        serverType = wakeNode.serverType,
                    )
                if (result.isSuccess) {
                    runCatching { p2pServiceManager.refreshLocalEndpoints() }
                    delivered = true
                }
            }
            return delivered
        }

        override fun isNativeCallActive(): Boolean {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
            return audioManager.mode == AudioManager.MODE_IN_CALL ||
                audioManager.mode == AudioManager.MODE_IN_COMMUNICATION
        }

        override suspend fun onNetworkChangedRefresh() {
            runCatching { p2pServiceManager.refreshLocalEndpoints() }
        }
    }
