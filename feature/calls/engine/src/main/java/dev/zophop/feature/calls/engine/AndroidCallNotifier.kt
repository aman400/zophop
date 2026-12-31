package dev.zophop.feature.calls.engine

import android.content.Context
import android.content.Intent
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.zophop.feature.calls.domain.CallEndReason
import dev.zophop.feature.calls.domain.CallPhase
import dev.zophop.feature.calls.domain.CallSessionState
import dev.zophop.feature.calls.domain.CallUiNotifier
import javax.inject.Inject
import javax.inject.Singleton

interface CallScreenLauncher {
    fun createLaunchIntent(context: Context): Intent

    fun launchCallScreen(context: Context)
}

@Singleton
class AndroidCallNotifier
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val callScreenLauncher: CallScreenLauncher,
    ) : CallUiNotifier {
        private val appContext = context.applicationContext ?: context

        override fun onIncomingCallRinging(state: CallSessionState) {
            CallNotificationHelper.acquireIncomingWakeLocks(appContext)
            val launchIntent = callScreenLauncher.createLaunchIntent(appContext)
            CallNotificationHelper.postIncomingNotification(appContext, state, launchIntent)
            CallNotificationHelper.startRinging(appContext)
            runCatching {
                callScreenLauncher.launchCallScreen(appContext)
            }
        }

        override fun onOutgoingOrActiveCallUpdated(state: CallSessionState) {
            CallNotificationHelper.stopRinging(appContext)
            CallNotificationHelper.cancelIncomingNotification(appContext)
            if (state.phase == CallPhase.OUTGOING_RINGING) {
                CallNotificationHelper.startOutgoingRingback(state.callId)
            } else {
                CallNotificationHelper.stopOutgoingRingback()
            }
            val baseStatus = CallNotificationHelper.statusLabelForState(state)
            val statusText =
                if (state.isLocalScreenSharing && state.phase == CallPhase.ACTIVE) {
                    "Sharing screen • $baseStatus"
                } else {
                    baseStatus
                }
            CallForegroundService.startOrUpdate(
                context = appContext,
                peerName = state.peerName,
                statusText = statusText,
                isMuted = state.isMuted,
                isVideo = state.isVideoCall,
                isScreenSharing = state.isLocalScreenSharing,
                peerId = state.peerId,
                avatarUri = state.avatarUri,
            )
        }

        override fun onCallEnded(state: CallSessionState) {
            CallNotificationHelper.stopOutgoingRingback()
            CallNotificationHelper.stopRinging(appContext)
            CallNotificationHelper.cancelIncomingNotification(appContext)
            CallForegroundService.stop(appContext)
            if (state.endReason == CallEndReason.MISSED && !state.isOutgoing) {
                CallNotificationHelper.postMissedCallNotification(appContext, state)
            }
        }

        override fun openCallScreen() {
            runCatching {
                callScreenLauncher.launchCallScreen(appContext)
            }
        }
    }
