package dev.zophop.domain.engine

import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.EncryptedSettingsRepository
import dev.zophop.data.JvmSettingsStorage
import dev.zophop.domain.engine.executors.ChatNotificationDispatchOutcome
import dev.zophop.domain.engine.executors.ChatNotifyMode
import dev.zophop.domain.model.Precondition
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.NodeExecutor
import dev.zophop.plugin.api.PlatformContext
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

internal actual fun createDefaultExternalPluginLookup(context: PlatformContext?): ExternalNodePluginLookup? = null

internal actual fun engineLogI(
    tag: String,
    msg: String,
    throwable: Throwable?,
) {
    println("I/$tag: $msg")
    throwable?.let { println(it.stackTraceToString()) }
}

internal actual fun engineLogW(
    tag: String,
    msg: String,
    throwable: Throwable?,
) {
    System.err.println("W/$tag: $msg")
    throwable?.let { System.err.println(it.stackTraceToString()) }
}

internal actual fun engineLogD(
    tag: String,
    msg: String,
) {
    // No-op debug log on JVM
}

internal actual fun engineLogE(
    tag: String,
    msg: String,
    throwable: Throwable?,
) {
    System.err.println("E/$tag: $msg")
    throwable?.let { System.err.println(it.stackTraceToString()) }
}

internal actual fun isEngineWorkflowNotificationsAllowed(context: PlatformContext?): Boolean {
    val file = File(System.getProperty("user.home"), ".zophop/settings.properties")
    if (!file.exists()) return false
    return runCatching {
        EncryptedSettingsRepository(JvmSettingsStorage(file)).getSettings().showWorkflowNotifications
    }.getOrDefault(false)
}

internal actual fun isEngineInsecureHttpAllowed(context: PlatformContext?): Boolean {
    val file = File(System.getProperty("user.home"), ".zophop/settings.properties")
    if (!file.exists()) return false
    return runCatching {
        EncryptedSettingsRepository(JvmSettingsStorage(file)).getSettings().allowInsecureHttp
    }.getOrDefault(false)
}

@Suppress("LongParameterList")
internal actual fun postWorkflowProgressNotification(
    context: PlatformContext?,
    execContext: ExecutionContext?,
    notificationId: Int,
    workflowName: String,
    statusText: String,
    isFinished: Boolean,
    isSuccess: Boolean,
    isQueued: Boolean,
    isWorkflowComplete: Boolean,
    nextRetryAtMs: Long?,
    subText: String?,
) {
    // Desktop notification hook can be wired by Desktop UI shell
}

internal actual fun cancelWorkflowNotification(
    context: PlatformContext?,
    notificationId: Int,
) {
    // No-op on JVM
}

internal actual fun checkPlatformInternetConnected(context: PlatformContext?): Boolean =
    runCatching {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("1.1.1.1", 53), 1500)
            true
        }
    }.getOrDefault(false)

internal actual fun checkPlatformVpnActive(context: PlatformContext?): Boolean = false

internal actual fun checkPlatformSimState(
    context: PlatformContext?,
    check: Precondition.SimCheck,
): PreconditionResult? = PreconditionResult.Passed()

internal actual fun checkPlatformGpsState(
    context: PlatformContext?,
    check: Precondition.GpsCheck,
): PreconditionResult? = PreconditionResult.Passed()

internal actual fun checkPlatformBatteryState(
    context: PlatformContext?,
    check: Precondition.BatteryCheck,
): PreconditionResult? = PreconditionResult.Passed()

internal actual fun tryCreateAndroidCoreExecutor(typeId: String): NodeExecutor? = null

internal actual fun createChatRepositoryFromContext(context: PlatformContext?): ChatRepository? = null

internal actual fun platformPostNotificationsPermissions(): List<String> = emptyList()

@Suppress("LongParameterList")
internal actual fun dispatchPlatformChatNotification(
    context: PlatformContext,
    mode: ChatNotifyMode,
    chatId: String,
    displayTitle: String,
    latestMessage: ChatMessageEntity,
    unreadMessages: List<ChatMessageEntity>,
    externalReplyKey: String,
): ChatNotificationDispatchOutcome = ChatNotificationDispatchOutcome.Headless
