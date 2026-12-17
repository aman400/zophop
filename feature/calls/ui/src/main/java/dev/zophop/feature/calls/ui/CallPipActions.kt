package dev.zophop.feature.calls.ui

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import dev.zophop.feature.calls.domain.CallSessionState

internal object CallPipActions {
    const val ACTION_PIP_TOGGLE_MUTE = "dev.zophop.feature.calls.action.PIP_TOGGLE_MUTE"
    const val ACTION_PIP_TOGGLE_VIDEO = "dev.zophop.feature.calls.action.PIP_TOGGLE_VIDEO"
    const val ACTION_PIP_END_CALL = "dev.zophop.feature.calls.action.PIP_END_CALL"

    private const val REQUEST_CODE_MUTE = 4101
    private const val REQUEST_CODE_VIDEO = 4102
    private const val REQUEST_CODE_END_CALL = 4103

    fun buildPictureInPictureParams(
        context: Context,
        state: CallSessionState,
        autoEnterEnabled: Boolean,
    ): PictureInPictureParams {
        val builder =
            PictureInPictureParams
                .Builder()
                .setAspectRatio(Rational(9, 16))
                .setActions(buildRemoteActions(context, state))

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnterEnabled)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    fun buildRemoteActions(
        context: Context,
        state: CallSessionState,
    ): List<RemoteAction> {
        val muteTitle = if (state.isMuted) "Unmute" else "Mute"
        val muteDesc = if (state.isMuted) "Unmute microphone" else "Mute microphone"
        val muteIconRes = if (state.isMuted) R.drawable.ic_pip_mic_off else R.drawable.ic_pip_mic

        val videoTitle = if (state.isLocalVideoEnabled) "Camera off" else "Camera on"
        val videoDesc = if (state.isLocalVideoEnabled) "Turn off camera" else "Turn on camera"
        val videoIconRes =
            if (state.isLocalVideoEnabled) R.drawable.ic_pip_videocam else R.drawable.ic_pip_videocam_off

        return listOf(
            RemoteAction(
                Icon.createWithResource(context, muteIconRes),
                muteTitle,
                muteDesc,
                createActionPendingIntent(context, ACTION_PIP_TOGGLE_MUTE, REQUEST_CODE_MUTE),
            ),
            RemoteAction(
                Icon.createWithResource(context, videoIconRes),
                videoTitle,
                videoDesc,
                createActionPendingIntent(context, ACTION_PIP_TOGGLE_VIDEO, REQUEST_CODE_VIDEO),
            ),
            RemoteAction(
                Icon.createWithResource(context, R.drawable.ic_pip_call_end),
                "End call",
                "End call",
                createActionPendingIntent(context, ACTION_PIP_END_CALL, REQUEST_CODE_END_CALL),
            ),
        )
    }

    private fun createActionPendingIntent(
        context: Context,
        action: String,
        requestCode: Int,
    ): PendingIntent {
        val intent =
            Intent(action).apply {
                setPackage(context.packageName)
            }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
