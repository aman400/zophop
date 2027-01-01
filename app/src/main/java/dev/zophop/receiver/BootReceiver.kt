package dev.zophop.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.UserManager
import android.util.Log
import dagger.hilt.android.AndroidEntryPoint
import dev.zophop.data.SettingsRepository
import dev.zophop.feature.location.engine.LiveLocationCoordinator
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.service.SmsForwarderService
import dev.zophop.worker.ForwardingManager
import dev.zophop.worker.WorkflowQueueManager
import dev.zophop.worker.backup.CloudBackupScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds

@AndroidEntryPoint
class BootReceiver : BroadcastReceiver() {
    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var forwardingManager: ForwardingManager

    @Inject
    lateinit var workflowQueueManager: WorkflowQueueManager

    @Inject
    lateinit var p2pServiceManager: P2pServiceManager

    @Inject
    lateinit var liveLocationCoordinator: LiveLocationCoordinator

    companion object {
        private val SUPPORTED_ACTIONS =
            setOf(
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_LOCKED_BOOT_COMPLETED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                "android.intent.action.QUICKBOOT_POWERON",
                "com.htc.intent.action.QUICKBOOT_POWERON",
            )
    }

    @Suppress("TooGenericExceptionCaught")
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action !in SUPPORTED_ACTIONS) return

        val appContext = context.applicationContext ?: context
        val userManager = appContext.getSystemService(UserManager::class.java)
        if (userManager != null && !userManager.isUserUnlocked) {
            return
        }

        val pendingResult = goAsync()
        val exceptionHandler =
            CoroutineExceptionHandler { _, throwable ->
                Log.e("BootReceiver", "Unhandled error in BootReceiver: ${throwable.message}", throwable)
            }
        CoroutineScope(Dispatchers.IO + SupervisorJob() + exceptionHandler).launch {
            try {
                val settings = settingsRepository.getSettings()
                val needsService = p2pServiceManager.shouldRunForegroundService()
                if (needsService) {
                    SmsForwarderService.startService(appContext)
                }

                if (settings.isEnabled) {
                    forwardingManager.scheduleWorkManagerRetry()
                }
                WorkflowQueueManager.scheduleWorkManagerRetry(appContext)
                withTimeoutOrNull(8_000.milliseconds) {
                    if (needsService) {
                        runCatching { p2pServiceManager.syncListenerState() }
                        runCatching { p2pServiceManager.syncPendingChatMessages() }
                    }
                    if (settings.isEnabled) {
                        forwardingManager.processPendingQueue()
                    }
                    workflowQueueManager.processQueuedWorkflows(ignoreBackoff = true)
                }
                runCatching { liveLocationCoordinator.restoreOnBoot() }
                runCatching { CloudBackupScheduler.ensurePeriodicFromPrefs(appContext) }
                runCatching {
                    dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin.activeRepository?.let { repo ->
                        dev.zophop.worker.AppointmentReminderScheduler.rescheduleAllPending(appContext, repo)
                    }
                }
                runCatching {
                    if (
                        dev.zophop.plugin.api.miniapp.MiniAppRegistry.isEnabled(
                            dev.zophop.plugin.periods.PeriodsMiniAppPlugin.APP_ID,
                        )
                    ) {
                        dev.zophop.plugin.periods.PeriodsMiniAppPlugin.activeRepository?.let { repo ->
                            dev.zophop.worker.PeriodReminderScheduler.rescheduleIfEnabled(appContext, repo)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("BootReceiver", "Error handling BOOT_COMPLETED: ${e.message}", e)
            } finally {
                pendingResult?.finish()
            }
        }
    }
}
