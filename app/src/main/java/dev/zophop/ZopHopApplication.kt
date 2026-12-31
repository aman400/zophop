package dev.zophop

import android.app.Application
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatMutationNotifier
import dev.zophop.domain.engine.plugin.BuiltInPluginRegistry
import dev.zophop.feature.calls.domain.CallCoordinator
import dev.zophop.feature.chat.transfer.FileTransferCoordinator
import dev.zophop.feature.location.engine.LiveLocationCoordinator
import dev.zophop.network.ConnectivityMonitor
import dev.zophop.p2p.CompanionHubManager
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.plugin.p2p.CompanionCallEventPacket
import dev.zophop.plugin.p2p.CompanionCallEventType
import dev.zophop.worker.WorkflowQueueManager
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class ZopHopApplication :
    Application(),
    Configuration.Provider {
    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var connectivityMonitor: ConnectivityMonitor

    @Inject
    lateinit var workflowQueueManager: WorkflowQueueManager

    @Inject
    lateinit var callCoordinator: CallCoordinator

    @Inject
    lateinit var fileTransferCoordinator: FileTransferCoordinator

    @Inject
    lateinit var p2pServiceManager: P2pServiceManager

    @Inject
    lateinit var liveLocationCoordinator: LiveLocationCoordinator

    @Inject
    lateinit var companionHubManager: CompanionHubManager

    private val appExceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            Log.e("ZopHopApplication", "Unhandled background initialization error: ${throwable.message}", throwable)
        }
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + appExceptionHandler)

    override val workManagerConfiguration: Configuration
        get() =
            Configuration
                .Builder()
                .setWorkerFactory(workerFactory)
                .build()

    override fun onCreate() {
        super.onCreate()
        dev.zophop.plugin.api.miniapp.MiniAppRegistry.register(dev.zophop.plugin.immich.ImmichMiniAppPlugin)
        connectivityMonitor.register()
        companionHubManager.setActiveLiveLocationsProvider {
            liveLocationCoordinator.liveSessions.value.values
                .filter { !it.isOutgoing && it.isEffectivelyActive() }
                .map { s ->
                    val payload =
                        dev.zophop.plugin.p2p.P2pLiveLocationUpdatePayload(
                            sessionId = s.sessionId,
                            chatId = s.chatId,
                            mode = s.mode,
                            latitude = s.latitude,
                            longitude = s.longitude,
                            accuracyMeters = s.accuracyMeters,
                            bearingDegrees = s.bearingDegrees,
                            speedMps = s.speedMps,
                            isApproximate = s.isApproximate,
                            timestampMs = s.updatedAtMs,
                            expiresAtMs = s.expiresAtMs,
                        )
                    Triple(
                        s.peerId,
                        dev.zophop.plugin.p2p.P2pConstants.LIVE_LOCATION_UPDATE_TOPIC,
                        dev.zophop.domain.model.AppJson.encodeToString(payload),
                    )
                }
        }
        p2pServiceManager.setInboundLiveLocationListener { peerId, topic, body ->
            liveLocationCoordinator.handleInboundLocationSignal(peerId, topic, body)
            companionHubManager.broadcastLiveLocationSignal(peerId, topic, body)
        }
        p2pServiceManager.setLiveLocationSyncHooks(
            hasActiveForPeer = { peerId ->
                liveLocationCoordinator.hasActiveOutgoingShareForPeer(peerId)
            },
            onPeerHasActiveLiveLocation = { peerId ->
                liveLocationCoordinator.requestPeerLocationIfMissing(peerId)
            },
        )
        companionHubManager.setCallHooks(
            onDecline = { callId ->
                if (callId.isBlank() || callCoordinator.sessionState.value.callId == callId) {
                    callCoordinator.endCall()
                }
            },
            onDismissRinging = { callId -> callCoordinator.dismissIncomingCallSilently(callId) },
        )
        ChatMutationNotifier.listener = companionHubManager.chatMutationListener
        dev.zophop.domain.engine.executors.CompanionNotificationDispatcher.handler = { request ->
            companionHubManager.sendCompanionNotification(request)
        }
        p2pServiceManager.setCompanionProfileSyncHooks(
            onPeerProfileUpdated = { peerId ->
                companionHubManager.broadcastPeerProfile(peerId)
            },
            onLocalProfileUpdated = {
                companionHubManager.broadcastLocalProfile()
            },
            onPeerRemoved = { peerId ->
                companionHubManager.broadcastPeerRemoved(peerId)
            },
        )
        p2pServiceManager.setCompanionMediaStreamHooks(
            onUpload = { peerId, mediaId, fileName, input ->
                companionHubManager.handleCompanionMediaUpload(peerId, mediaId, fileName, input)
            },
            onDownload = { peerId, mediaId, output ->
                companionHubManager.handleCompanionMediaDownload(peerId, mediaId, output)
            },
            onDownloadCheck = { peerId, mediaId ->
                companionHubManager.checkCompanionMediaDownloadStatus(peerId, mediaId)
            },
        )
        p2pServiceManager.setCompanionHooks(
            onPairRequest = { req, finalSharedSecret, normalizedPin, pairingToken ->
                companionHubManager.handleCompanionPairRequest(req, finalSharedSecret, normalizedPin, pairingToken)
            },
            onInboundCompanionMessage = { inbound ->
                companionHubManager.handleInboundCompanionMessage(inbound)
            },
            onMessagesStored = { /* Handled centrally by ObservingChatRepository via ChatMutationNotifier */ },
            onMaybeProxyInboundCallSignal = { inbound ->
                val callId =
                    runCatching {
                        dev.zophop.feature.calls.domain.CallSignalCodec.decode(inbound.body)?.callId.orEmpty()
                    }.getOrDefault("")
                if (callId.isBlank()) {
                    false
                } else {
                    companionHubManager.maybeProxyInboundCallSignal(
                        remotePeerId = inbound.peerId,
                        remotePeerName = inbound.peerName,
                        callId = callId,
                        callSignalJson = inbound.body,
                    )
                }
            },
        )
        appScope.launch {
            var lastCallPhase = dev.zophop.feature.calls.domain.CallPhase.IDLE
            callCoordinator.sessionState.collect { callState ->
                if (callState.phase != lastCallPhase && callState.callId.isNotBlank()) {
                    val eventType =
                        when (callState.phase) {
                            dev.zophop.feature.calls.domain.CallPhase.INCOMING_RINGING ->
                                CompanionCallEventType.INCOMING_RINGING
                            dev.zophop.feature.calls.domain.CallPhase.OUTGOING_RINGING ->
                                CompanionCallEventType.OUTGOING_RINGING
                            dev.zophop.feature.calls.domain.CallPhase.CONNECTING,
                            dev.zophop.feature.calls.domain.CallPhase.ACTIVE,
                            ->
                                if (lastCallPhase == dev.zophop.feature.calls.domain.CallPhase.INCOMING_RINGING) {
                                    CompanionCallEventType.ANSWERED_ELSEWHERE
                                } else {
                                    null
                                }
                            dev.zophop.feature.calls.domain.CallPhase.ENDED ->
                                if (companionHubManager.isCallProxiedToCompanion(callState.callId)) {
                                    null
                                } else {
                                    CompanionCallEventType.CALL_ENDED
                                }
                            else -> null
                        }
                    if (eventType != null) {
                        companionHubManager.broadcastCallEvent(
                            CompanionCallEventPacket(
                                eventType = eventType,
                                callId = callState.callId,
                                remotePeerId = callState.peerId,
                                remotePeerName = callState.peerName,
                                mediaType = callState.mediaType.name,
                                outcome = callState.endReason?.name.orEmpty(),
                                durationSeconds =
                                    if (callState.connectedAtMillis > 0L) {
                                        ((System.currentTimeMillis() - callState.connectedAtMillis) / 1000L).coerceAtLeast(0L)
                                    } else {
                                        0L
                                    },
                            ),
                        )
                    }
                }
                lastCallPhase = callState.phase
            }
        }

        // Warm bundled plugin registry and resume any pending workflow queue off the main thread.
        // Foreground service startup is handled when entering foreground (MainActivity / toggle).
        appScope.launch {
            cleanupStaleBackupTempFiles()
            ChatMediaStore.cleanupStaleShareCache(this@ZopHopApplication)
            dev.zophop.worker.storage.StorageCleanupScheduler.ensureScheduledFromPrefs(this@ZopHopApplication)
            BuiltInPluginRegistry.discoverBundledModules()
            workflowQueueManager.processQueuedWorkflows()
            liveLocationCoordinator.syncBackgroundEngines()
        }
    }

    private fun cleanupStaleBackupTempFiles() {
        runCatching {
            val backupsDir = java.io.File(cacheDir, "backups")
            if (!backupsDir.exists()) return
            val cutoff = System.currentTimeMillis() - BACKUP_TEMP_MAX_AGE_MS
            backupsDir.listFiles()?.forEach { file ->
                if (file.lastModified() < cutoff) {
                    file.delete()
                }
            }
        }
    }

    fun notifyCompanionConfigChanged() {
        if (::companionHubManager.isInitialized) {
            companionHubManager.scheduleConfigSyncBroadcast()
        }
    }

    private companion object {
        private const val BACKUP_TEMP_MAX_AGE_MS = 10L * 60 * 1000
    }
}
