package dev.zophop.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.android.AndroidEntryPoint
import dev.zophop.worker.WorkflowQueueManager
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
class QueueRetryReceiver : BroadcastReceiver() {
    @Inject
    lateinit var workflowQueueManager: WorkflowQueueManager

    @Suppress("TooGenericExceptionCaught")
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != ACTION_RETRY_QUEUED_WORKFLOWS) return
        val pendingResult = goAsync()
        val exceptionHandler =
            CoroutineExceptionHandler { _, throwable ->
                Log.w(TAG, "Unhandled error in QueueRetryReceiver: ${throwable.message}", throwable)
            }
        CoroutineScope(Dispatchers.IO + SupervisorJob() + exceptionHandler).launch {
            try {
                withTimeoutOrNull(8_500.milliseconds) {
                    workflowQueueManager.processQueuedWorkflowsForReceiver()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Error running queued retry alarm: ${e.message}", e)
            } finally {
                pendingResult?.finish()
            }
        }
    }

    companion object {
        private const val TAG = "QueueRetryReceiver"
        const val ACTION_RETRY_QUEUED_WORKFLOWS = "dev.zophop.ACTION_RETRY_QUEUED_WORKFLOWS"
    }
}
