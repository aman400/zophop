package dev.zophop.domain.engine

import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatRepository
import dev.zophop.data.CredentialRepository
import dev.zophop.domain.engine.executors.ChatNotificationDispatchOutcome
import dev.zophop.domain.engine.executors.ChatNotifyMode
import dev.zophop.domain.model.Precondition
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.NodeExecutor
import dev.zophop.plugin.api.PlatformContext

interface ExternalNodePluginLookup {
    fun createExternalExecutor(
        typeId: String,
        credentialRepository: CredentialRepository?,
    ): NodeExecutor?
}

internal expect fun createDefaultExternalPluginLookup(context: PlatformContext?): ExternalNodePluginLookup?

internal expect fun engineLogI(
    tag: String,
    msg: String,
    throwable: Throwable? = null,
)

internal expect fun engineLogW(
    tag: String,
    msg: String,
    throwable: Throwable? = null,
)

internal expect fun engineLogD(
    tag: String,
    msg: String,
)

internal expect fun engineLogE(
    tag: String,
    msg: String,
    throwable: Throwable? = null,
)

internal expect fun isEngineWorkflowNotificationsAllowed(context: PlatformContext?): Boolean

internal expect fun isEngineInsecureHttpAllowed(context: PlatformContext?): Boolean

@Suppress("LongParameterList")
internal expect fun postWorkflowProgressNotification(
    context: PlatformContext?,
    execContext: ExecutionContext?,
    notificationId: Int,
    workflowName: String,
    statusText: String,
    isFinished: Boolean = false,
    isSuccess: Boolean = true,
    isQueued: Boolean = false,
    isWorkflowComplete: Boolean = true,
    nextRetryAtMs: Long? = null,
    subText: String? = null,
)

internal expect fun cancelWorkflowNotification(
    context: PlatformContext?,
    notificationId: Int,
)

internal expect fun checkPlatformInternetConnected(context: PlatformContext?): Boolean

internal expect fun checkPlatformVpnActive(context: PlatformContext?): Boolean

internal expect fun checkPlatformSimState(
    context: PlatformContext?,
    check: Precondition.SimCheck,
): PreconditionResult?

internal expect fun checkPlatformGpsState(
    context: PlatformContext?,
    check: Precondition.GpsCheck,
): PreconditionResult?

internal expect fun checkPlatformBatteryState(
    context: PlatformContext?,
    check: Precondition.BatteryCheck,
): PreconditionResult?

internal expect fun tryCreateAndroidCoreExecutor(typeId: String): NodeExecutor?

internal expect fun createChatRepositoryFromContext(context: PlatformContext?): ChatRepository?

internal expect fun platformPostNotificationsPermissions(): List<String>

@Suppress("LongParameterList")
internal expect fun dispatchPlatformChatNotification(
    context: PlatformContext,
    mode: ChatNotifyMode,
    chatId: String,
    displayTitle: String,
    latestMessage: ChatMessageEntity,
    unreadMessages: List<ChatMessageEntity>,
    externalReplyKey: String,
): ChatNotificationDispatchOutcome
