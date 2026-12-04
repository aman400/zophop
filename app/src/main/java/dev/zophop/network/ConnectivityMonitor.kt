package dev.zophop.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.zophop.worker.ForwardingManager
import dev.zophop.worker.WorkflowQueueManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.milliseconds

private const val TAG = "ConnectivityMonitor"
private const val CONNECTIVITY_DEBOUNCE_MS = 1_000L

@Suppress("ktlint:standard:annotation")
@Singleton
class ConnectivityMonitor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val forwardingManager: ForwardingManager,
    private val workflowQueueManager: WorkflowQueueManager,
) {
    private var scope: CoroutineScope? = null
    private var debounceJob: Job? = null
    private val isRegistered = AtomicBoolean(false)
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    private val networkCallback =
        object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                triggerFlush()
            }

            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                triggerFlush()
            }
        }

    private fun triggerFlush() {
        val activeScope = scope ?: return
        debounceJob?.cancel()
        debounceJob =
            activeScope.launch {
                delay(CONNECTIVITY_DEBOUNCE_MS.milliseconds)
                try {
                    forwardingManager.processPendingQueue()
                    workflowQueueManager.processQueuedWorkflows(ignoreBackoff = true)
                } catch (e: IllegalStateException) {
                    Log.w(TAG, "Error processing queue on connectivity change: ${e.message}", e)
                } catch (e: SecurityException) {
                    Log.w(TAG, "Security exception processing queue: ${e.message}", e)
                }
            }
    }

    fun register() {
        if (!isRegistered.compareAndSet(false, true)) return
        scope?.cancel()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            connectivityManager?.registerDefaultNetworkCallback(networkCallback)
        } catch (e: SecurityException) {
            isRegistered.set(false)
            Log.w(TAG, "Permission denied registering network callback: ${e.message}", e)
        } catch (e: IllegalStateException) {
            isRegistered.set(false)
            Log.w(TAG, "State error registering network callback: ${e.message}", e)
        } catch (e: UnsupportedOperationException) {
            isRegistered.set(false)
            Log.w(TAG, "Unsupported registering network callback: ${e.message}", e)
        }
    }
}
