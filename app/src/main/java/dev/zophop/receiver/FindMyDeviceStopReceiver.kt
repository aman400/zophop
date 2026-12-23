package dev.zophop.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.zophop.p2p.FindMyDeviceAlarmHelper

class FindMyDeviceStopReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context?,
        intent: Intent?,
    ) {
        if (context == null) return
        if (intent?.action == FindMyDeviceAlarmHelper.ACTION_STOP_FIND_MY_DEVICE) {
            FindMyDeviceAlarmHelper.stopRinging(context)
        }
    }
}
