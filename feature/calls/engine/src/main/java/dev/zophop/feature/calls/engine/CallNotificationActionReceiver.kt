package dev.zophop.feature.calls.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import dev.zophop.feature.calls.domain.CallCoordinator
import javax.inject.Inject

@AndroidEntryPoint
class CallNotificationActionReceiver : BroadcastReceiver() {
    @Inject
    lateinit var callCoordinator: CallCoordinator

    override fun onReceive(
        context: Context,
        intent: Intent?,
    ) {
        when (intent?.action) {
            CallNotificationHelper.ACTION_CALL_ANSWER -> {
                callCoordinator.acceptIncomingCall()
                callCoordinator.openCallUiIfActive()
            }
            CallNotificationHelper.ACTION_CALL_DECLINE -> {
                callCoordinator.rejectIncomingCall()
            }
            CallNotificationHelper.ACTION_CALL_HANGUP -> {
                callCoordinator.endCall()
            }
            CallNotificationHelper.ACTION_CALL_TOGGLE_MUTE -> {
                callCoordinator.toggleMute()
            }
        }
    }
}
