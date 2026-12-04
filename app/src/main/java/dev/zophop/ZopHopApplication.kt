package dev.zophop

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import dev.zophop.domain.engine.plugin.BuiltInPluginRegistry
import dev.zophop.network.ConnectivityMonitor
import dev.zophop.worker.WorkflowQueueManager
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

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override val workManagerConfiguration: Configuration
        get() =
            Configuration
                .Builder()
                .setWorkerFactory(workerFactory)
                .build()

    override fun onCreate() {
        super.onCreate()
        connectivityMonitor.register()

        // Warm bundled plugin registry and resume any pending workflow queue off the main thread.
        // Foreground service startup is handled when entering foreground (MainActivity / toggle).
        appScope.launch {
            BuiltInPluginRegistry.discoverBundledModules()
            workflowQueueManager.processQueuedWorkflows()
        }
    }
}
