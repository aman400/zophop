package dev.zophop.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.zophop.p2p.P2pServiceManager
import dev.zophop.worker.ForwardingManager
import dev.zophop.worker.WorkflowQueueManager
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.IOException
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
    private val p2pServiceManager: P2pServiceManager,
) {
    private val lock = Any()
    private val scopeExceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            Log.e(TAG, "Unhandled error in ConnectivityMonitor scope: ${throwable.message}", throwable)
        }
    private var scope: CoroutineScope? = null
    private var debounceJob: Job? = null
    private var defaultCallbackRegistered = false
    private var vpnCallbackRegistered = false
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

            override fun onLinkPropertiesChanged(
                network: Network,
                linkProperties: LinkProperties,
            ) {
                triggerFlush()
            }

            override fun onLost(network: Network) {
                triggerFlush()
            }
        }

    private val vpnNetworkCallback =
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

            override fun onLinkPropertiesChanged(
                network: Network,
                linkProperties: LinkProperties,
            ) {
                triggerFlush()
            }

            override fun onLost(network: Network) {
                triggerFlush()
            }
        }

    private fun triggerFlush() {
        synchronized(lock) {
            val activeScope = scope ?: return
            debounceJob?.cancel()
            debounceJob =
                activeScope.launch {
                    delay(CONNECTIVITY_DEBOUNCE_MS.milliseconds)
                    try {
                        p2pServiceManager.onNetworkChanged()
                        forwardingManager.processPendingQueue()
                        workflowQueueManager.processQueuedWorkflows(ignoreBackoff = true)
                        p2pServiceManager.syncPendingChatMessages(ignoreBackoff = true)
                    } catch (e: IOException) {
                        Log.w(TAG, "I/O error processing queue on connectivity change: ${e.message}", e)
                    } catch (e: IllegalStateException) {
                        Log.w(TAG, "Error processing queue on connectivity change: ${e.message}", e)
                    } catch (e: SecurityException) {
                        Log.w(TAG, "Security exception processing queue: ${e.message}", e)
                    }
                }
        }
    }

    @Suppress("TooGenericExceptionCaught")
    fun register() {
        synchronized(lock) {
            if (!isRegistered.compareAndSet(false, true)) return
            scope?.cancel()
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + scopeExceptionHandler)
            try {
                connectivityManager?.registerDefaultNetworkCallback(networkCallback)
                defaultCallbackRegistered = connectivityManager != null
                val vpnRequest =
                    NetworkRequest
                        .Builder()
                        .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                        .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                        .build()
                connectivityManager?.registerNetworkCallback(vpnRequest, vpnNetworkCallback)
                vpnCallbackRegistered = connectivityManager != null
            } catch (e: SecurityException) {
                Log.w(TAG, "Permission denied registering network callback: ${e.message}", e)
                unregisterLocked()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "State error registering network callback: ${e.message}", e)
                unregisterLocked()
            } catch (e: UnsupportedOperationException) {
                Log.w(TAG, "Unsupported registering network callback: ${e.message}", e)
                unregisterLocked()
            } catch (e: RuntimeException) {
                Log.w(TAG, "Failed registering network callback: ${e.message}", e)
                unregisterLocked()
            }
        }
    }

    fun unregister() {
        synchronized(lock) {
            unregisterLocked()
        }
    }

    private fun unregisterLocked() {
        if (defaultCallbackRegistered) {
            runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
            defaultCallbackRegistered = false
        }
        if (vpnCallbackRegistered) {
            runCatching { connectivityManager?.unregisterNetworkCallback(vpnNetworkCallback) }
            vpnCallbackRegistered = false
        }
        debounceJob?.cancel()
        debounceJob = null
        scope?.cancel()
        scope = null
        isRegistered.set(false)
    }
}
