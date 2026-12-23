package dev.zophop.plugin.p2p

import java.net.InetAddress
import java.util.UUID

internal actual fun p2pRandomUuid(): String = UUID.randomUUID().toString()

internal actual fun p2pCurrentEpochMillis(): Long = System.currentTimeMillis()

internal actual fun p2pDefaultLocalDeviceName(): String {
    val host = runCatching { InetAddress.getLocalHost().hostName }.getOrNull().orEmpty().trim()
    return host.ifBlank { "Desktop Device" }.take(40)
}

internal actual fun p2pLogDebug(
    tag: String,
    message: String,
) {
    println("D/$tag: $message")
}

internal actual fun p2pLogInfo(
    tag: String,
    message: String,
) {
    println("I/$tag: $message")
}

internal actual fun p2pLogWarn(
    tag: String,
    message: String,
    error: Throwable?,
) {
    System.err.println("W/$tag: $message${error?.let { " (${it.message})" }.orEmpty()}")
}
