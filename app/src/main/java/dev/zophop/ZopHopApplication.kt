package dev.zophop

import android.app.Application
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import dev.zophop.data.ChatMediaStore
import dev.zophop.domain.engine.plugin.BuiltInPluginRegistry
import dev.zophop.feature.calls.domain.CallCoordinator
import dev.zophop.feature.chat.transfer.FileTransferCoordinator
import dev.zophop.feature.location.engine.LiveLocationCoordinator
import dev.zophop.network.ConnectivityMonitor
import dev.zophop.p2p.P2pServiceManager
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
        connectivityMonitor.register()
        p2pServiceManager.setInboundLiveLocationListener { peerId, topic, body ->
            liveLocationCoordinator.handleInboundLocationSignal(peerId, topic, body)
        }
        p2pServiceManager.setLiveLocationSyncHooks(
            hasActiveForPeer = { peerId ->
                liveLocationCoordinator.hasActiveOutgoingShareForPeer(peerId)
            },
            onPeerHasActiveLiveLocation = { peerId ->
                liveLocationCoordinator.requestPeerLocationIfMissing(peerId)
            },
        )

        // Warm bundled plugin registry and resume any pending workflow queue off the main thread.
        // Foreground service startup is handled when entering foreground (MainActivity / toggle).
        appScope.launch {
            cleanupStaleBackupTempFiles()
            ChatMediaStore.cleanupStaleShareCache(this@ZopHopApplication)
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

    private companion object {
        private const val BACKUP_TEMP_MAX_AGE_MS = 10L * 60 * 1000
    }
}
