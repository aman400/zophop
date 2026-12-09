package dev.zophop.feature.calls.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.android.AndroidEntryPoint
import dev.zophop.feature.calls.domain.CallCoordinator
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

@AndroidEntryPoint
class CallNotificationActionReceiver : BroadcastReceiver() {
    @Inject
    lateinit var callCoordinator: CallCoordinator

    private val scopeExceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            Log.w(TAG, "Unhandled error in CallNotificationActionReceiver: ${throwable.message}", throwable)
        }
    private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + scopeExceptionHandler)

    override fun onReceive(
        context: Context,
        intent: Intent?,
    ) {
        val action = intent?.action ?: return
        val pendingResult = goAsync()
        receiverScope.launch {
            try {
                when (action) {
                    CallNotificationHelper.ACTION_CALL_ANSWER -> {
                        callCoordinator.acceptIncomingCall()
                        callCoordinator.openCallUiIfActive()
                    }
                    CallNotificationHelper.ACTION_CALL_DECLINE -> {
                        callCoordinator.rejectIncomingCall()
                        withTimeoutOrNull(ACTION_SETTLE_TIMEOUT_MS) {
                            callCoordinator.sessionState.first { !it.isCallInProgress }
                        }
                    }
                    CallNotificationHelper.ACTION_CALL_HANGUP -> {
                        callCoordinator.endCall()
                        withTimeoutOrNull(ACTION_SETTLE_TIMEOUT_MS) {
                            callCoordinator.sessionState.first { !it.isCallInProgress }
                        }
                    }
                    CallNotificationHelper.ACTION_CALL_TOGGLE_MUTE -> {
                        callCoordinator.toggleMute()
                        delay(MUTE_SETTLE_DELAY_MS)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        private const val TAG = "CallNotifActionReceiver"
        private const val ACTION_SETTLE_TIMEOUT_MS = 2_500L
        private const val MUTE_SETTLE_DELAY_MS = 250L
    }
}
