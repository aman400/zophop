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

    @Inject
    lateinit var appDatabase: dev.zophop.data.AppDatabase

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
        initializeAppointmentsMiniApp()
        initializePeriodsMiniApp()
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

    private fun initializeAppointmentsMiniApp() {
        val storageRepo = dev.zophop.data.MiniAppStorageRepository(appDatabase.miniAppStorageDao())
        val storage =
            dev.zophop.ui.appointments.RoomMiniAppStorageAdapter(
                appId = dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin.APP_ID,
                repository = storageRepo,
            )
        val appointmentRepo = dev.zophop.plugin.appointments.AppointmentRepository(storage = storage)
        appointmentRepo.reminderHook =
            object : dev.zophop.plugin.appointments.AppointmentReminderHook {
                override fun onSchedule(record: dev.zophop.plugin.appointments.AppointmentRecord) {
                    dev.zophop.worker.AppointmentReminderScheduler.schedule(this@ZopHopApplication, record)
                }

                override fun onCancel(appointmentId: String) {
                    dev.zophop.worker.AppointmentReminderScheduler.cancel(this@ZopHopApplication, appointmentId)
                }
            }
        appointmentRepo.syncHook =
            object : dev.zophop.plugin.appointments.AppointmentSyncHook {
                override suspend fun onSendEnvelope(
                    peerId: String,
                    envelopeJson: String,
                ): Boolean =
                    p2pServiceManager.sendMiniAppEnvelope(
                        peerId = peerId,
                        appId = dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin.APP_ID,
                        payloadJson = envelopeJson,
                    )

                override suspend fun onUpdateCardMessage(
                    messageId: String,
                    cardPayload: dev.zophop.plugin.appointments.AppointmentCardPayload,
                ) {
                    val chatDao = appDatabase.chatDao()
                    val existing = chatDao.getMessageById(messageId) ?: return
                    val parsed = dev.zophop.data.ChatRichContentCodec.parsePayload(existing.payloadJson) ?: return
                    val updatedPayloadJson =
                        dev.zophop.data.ChatRichContentCodec.encodePayload(
                            parsed.copy(
                                miniAppPayloadJson = dev.zophop.domain.model.AppJson.encodeToString(cardPayload),
                            ),
                        )
                    chatDao.updatePayloadJson(messageId, updatedPayloadJson)
                }
            }
        dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin.activeRepository = appointmentRepo
        dev.zophop.plugin.api.miniapp.MiniAppRegistry.register(
            dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin,
        )
        // Restore persisted disabled mini-app preferences
        getSharedPreferences(MINI_APP_PREFS_NAME, MODE_PRIVATE)
            .getStringSet(KEY_DISABLED_MINI_APPS, emptySet())
            .orEmpty()
            .forEach { disabledId ->
                dev.zophop.plugin.api.miniapp.MiniAppRegistry.setEnabled(disabledId, false)
            }
        dev.zophop.core.ui.miniapp.MiniAppUiRegistry.registerStandaloneScreen(
            dev.zophop.ui.appointments.AppointmentsScreenContribution(appointmentRepo),
        )
        dev.zophop.core.ui.miniapp.MiniAppUiRegistry.registerAttachmentSource(
            dev.zophop.ui.appointments.AppointmentAttachmentSourcePlugin(appointmentRepo),
        )
        dev.zophop.core.ui.miniapp.MiniAppUiRegistry.registerCardRenderer(
            dev.zophop.ui.appointments.AppointmentCardRenderer(appointmentRepo),
        )
        appScope.launch {
            runCatching {
                dev.zophop.worker.AppointmentReminderScheduler.rescheduleAllPending(
                    this@ZopHopApplication,
                    appointmentRepo,
                )
            }
            runCatching {
                appointmentRepo.flushPendingSync()
            }
        }
    }

    private fun initializePeriodsMiniApp() {
        val storageRepo = dev.zophop.data.MiniAppStorageRepository(appDatabase.miniAppStorageDao())
        val storage =
            dev.zophop.ui.appointments.RoomMiniAppStorageAdapter(
                appId = dev.zophop.plugin.periods.PeriodsMiniAppPlugin.APP_ID,
                repository = storageRepo,
            )
        val periodRepo = dev.zophop.plugin.periods.PeriodRepository(storage = storage)
        periodRepo.isEnabledProvider = {
            dev.zophop.plugin.api.miniapp.MiniAppRegistry.isEnabled(
                dev.zophop.plugin.periods.PeriodsMiniAppPlugin.APP_ID,
            )
        }
        periodRepo.reminderHook =
            object : dev.zophop.plugin.periods.PeriodReminderHook {
                override fun onScheduleNextPeriod(
                    triggerAtMs: Long,
                    daysBefore: Int,
                    discreet: Boolean,
                ) {
                    dev.zophop.worker.PeriodReminderScheduler.schedulePeriodReminder(
                        this@ZopHopApplication,
                        triggerAtMs,
                        daysBefore,
                        discreet,
                    )
                }

                override fun onScheduleLateCheckIn(
                    triggerAtMs: Long,
                    discreet: Boolean,
                ) {
                    dev.zophop.worker.PeriodReminderScheduler.scheduleLateCheckIn(
                        this@ZopHopApplication,
                        triggerAtMs,
                        discreet,
                    )
                }

                override fun onScheduleOvulation(
                    triggerAtMs: Long,
                    discreet: Boolean,
                ) {
                    dev.zophop.worker.PeriodReminderScheduler.scheduleOvulationReminder(
                        this@ZopHopApplication,
                        triggerAtMs,
                        discreet,
                    )
                }

                override fun onScheduleDailyLog(
                    hour: Int,
                    minute: Int,
                    discreet: Boolean,
                ) {
                    dev.zophop.worker.PeriodReminderScheduler.scheduleDailyLogReminder(
                        this@ZopHopApplication,
                        hour,
                        minute,
                        discreet,
                    )
                }

                override fun onCancelAll() {
                    dev.zophop.worker.PeriodReminderScheduler.cancelAll(this@ZopHopApplication)
                }
            }
        periodRepo.syncHook =
            object : dev.zophop.plugin.periods.PeriodSyncHook {
                override suspend fun onSendEnvelope(
                    peerId: String,
                    envelopeJson: String,
                ): Boolean =
                    p2pServiceManager.sendMiniAppEnvelope(
                        peerId = peerId,
                        appId = dev.zophop.plugin.periods.PeriodsMiniAppPlugin.APP_ID,
                        payloadJson = envelopeJson,
                    )
            }
        dev.zophop.plugin.periods.PeriodsMiniAppPlugin.activeRepository = periodRepo
        dev.zophop.plugin.api.miniapp.MiniAppRegistry.register(
            dev.zophop.plugin.periods.PeriodsMiniAppPlugin,
        )
        // Disabled by default: only enable when explicitly opted in via KEY_ENABLED_MINI_APPS
        val prefs = getSharedPreferences(MINI_APP_PREFS_NAME, MODE_PRIVATE)
        val explicitlyEnabled = prefs.getStringSet(KEY_ENABLED_MINI_APPS, emptySet()).orEmpty()
        val explicitlyDisabled = prefs.getStringSet(KEY_DISABLED_MINI_APPS, emptySet()).orEmpty()
        val periodsEnabled =
            dev.zophop.plugin.periods.PeriodsMiniAppPlugin.APP_ID in explicitlyEnabled &&
                dev.zophop.plugin.periods.PeriodsMiniAppPlugin.APP_ID !in explicitlyDisabled
        dev.zophop.plugin.api.miniapp.MiniAppRegistry.setEnabled(
            dev.zophop.plugin.periods.PeriodsMiniAppPlugin.APP_ID,
            periodsEnabled,
        )
        dev.zophop.core.ui.miniapp.MiniAppUiRegistry.registerStandaloneScreen(
            dev.zophop.ui.periods.PeriodsScreenContribution(periodRepo),
        )
        dev.zophop.core.ui.miniapp.MiniAppUiRegistry.registerAttachmentSource(
            dev.zophop.ui.periods.PeriodAttachmentSourcePlugin(periodRepo),
        )
        dev.zophop.core.ui.miniapp.MiniAppUiRegistry.registerCardRenderer(
            dev.zophop.ui.periods.PeriodCardRenderer(),
        )
        if (periodsEnabled) {
            appScope.launch {
                runCatching {
                    dev.zophop.worker.PeriodReminderScheduler.rescheduleIfEnabled(
                        this@ZopHopApplication,
                        periodRepo,
                    )
                }
                runCatching {
                    periodRepo.syncEnabledPartners()
                }
            }
        }
    }

    fun notifyCompanionConfigChanged() {
        if (::companionHubManager.isInitialized) {
            companionHubManager.scheduleConfigSyncBroadcast()
        }
    }

    companion object {
        private const val BACKUP_TEMP_MAX_AGE_MS = 10L * 60 * 1000
        const val MINI_APP_PREFS_NAME = "zophop_mini_apps"
        const val KEY_DISABLED_MINI_APPS = "disabled_mini_apps"
        const val KEY_ENABLED_MINI_APPS = "enabled_mini_apps"
    }
}
