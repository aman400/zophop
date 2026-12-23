package dev.zophop.plugin.p2p

import android.os.Build
import android.util.Log
import java.util.UUID

internal actual fun p2pRandomUuid(): String = UUID.randomUUID().toString()

internal actual fun p2pCurrentEpochMillis(): Long = System.currentTimeMillis()

internal actual fun p2pDefaultLocalDeviceName(): String {
    val manufacturer = Build.MANUFACTURER.orEmpty().trim()
    val model = Build.MODEL.orEmpty().trim()
    val combined =
        when {
            model.isBlank() -> "Android Device"
            manufacturer.isBlank() || model.startsWith(manufacturer, ignoreCase = true) -> model
            else -> "$manufacturer $model"
        }
    return combined.take(40)
}

internal actual fun p2pLogDebug(
    tag: String,
    message: String,
) {
    Log.d(tag, message)
}

internal actual fun p2pLogInfo(
    tag: String,
    message: String,
) {
    Log.i(tag, message)
}

internal actual fun p2pLogWarn(
    tag: String,
    message: String,
    error: Throwable?,
) {
    if (error != null) {
        Log.w(tag, message, error)
    } else {
        Log.w(tag, message)
    }
}
