package dev.zophop.worker

import android.annotation.SuppressLint
import android.content.Context
import android.database.SQLException
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import dev.zophop.data.AppDatabase
import dev.zophop.data.AppSettings
import dev.zophop.data.DeliveryNode
import dev.zophop.data.EncryptedSettingsRepository
import dev.zophop.data.MessageDao
import dev.zophop.data.MessageEntity
import dev.zophop.data.MessageStatus
import dev.zophop.data.SettingsRepository
import dev.zophop.data.getInstance
import dev.zophop.filter.MessageTemplateParser
import dev.zophop.network.NtfyClient
import dev.zophop.network.OkHttpNtfyClient
import dev.zophop.network.PreCheckManager
import dev.zophop.network.PreCheckResult
import dev.zophop.service.SmsForwarderService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds

class ForwardingManager(
    private val messageDao: MessageDao,
    private val settingsRepository: SettingsRepository,
    private val ntfyClient: NtfyClient = OkHttpNtfyClient(),
    private val workManager: WorkManager? = null,
    private val preCheckManager: PreCheckManager? = null,
    private val delayProvider: suspend (Long) -> Unit = { delay(it.milliseconds) },
    private val context: Context? = null,
) {
    private val mutex = Mutex()
    private val scopeExceptionHandler =
        CoroutineExceptionHandler { _, throwable ->
            if (throwable !is CancellationException) {
                Log.e(TAG, "Unhandled forwarding background exception", throwable)
            }
        }
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob() + scopeExceptionHandler)
    private val deliveredNodeIdsByMessageId = ConcurrentHashMap<String, MutableSet<String>>()
    private val inFlightMessageIds = ConcurrentHashMap.newKeySet<String>()

    @Volatile private var isPollingActive = false
    private var pollingJob: Job? = null

    suspend fun enqueueIncomingSms(
        sender: String,
        body: String,
    ): MessageEntity =
        withContext(Dispatchers.IO) {
            val entity =
                MessageEntity(
                    id = UUID.randomUUID().toString(),
                    sender = sender,
                    body = body,
                    receivedAt = System.currentTimeMillis(),
                    status = MessageStatus.QUEUED,
                    retryCount = 0,
                )
            messageDao.insertMessage(entity.withEncryptedBody())
            messageDao.purgeOldEvents(50)

            // Trigger queue processing immediately
            processPendingQueue()
            entity
        }

    suspend fun processPendingQueue(fromWorker: Boolean = false): Unit =
        withContext(Dispatchers.IO) {
            val snapshot =
                mutex.withLock {
                    try {
                        val settings = settingsRepository.getSettings()

                        // Run auto-clear if enabled
                        if (settings.autoClearEnabled && settings.autoClearMinutes > 0) {
                            val cutoff = System.currentTimeMillis() - (settings.autoClearMinutes * 60 * 1000L)
                            messageDao.deleteMessagesOlderThan(cutoff)
                        }

                        if (!settings.isEnabled) {
                            return@withLock null
                        }

                        val pending = messageDao.getPendingMessages()
                        if (pending.isEmpty()) {
                            return@withLock null
                        }

                        val activeNodes = settings.activeNodes.filter { it.isEnabled && it.serverUrl.isNotBlank() }
                        if (activeNodes.isEmpty()) {
                            return@withLock null
                        }

                        val claimed =
                            pending.filter { msg ->
                                inFlightMessageIds.add(msg.id)
                            }
                        if (claimed.isEmpty()) {
                            return@withLock null
                        }
                        Triple(settings, activeNodes, claimed)
                    } catch (e: SQLException) {
                        Log.e(TAG, "Database error in processPendingQueue", e)
                        null
                    } catch (e: IllegalStateException) {
                        Log.e(TAG, "State error in processPendingQueue", e)
                        null
                    } catch (e: IOException) {
                        Log.e(TAG, "IO error in processPendingQueue", e)
                        null
                    }
                } ?: return@withContext

            val (settings, activeNodes, claimedMessages) = snapshot
            try {
                val now = System.currentTimeMillis()
                val expiryMillis = settings.expiryMinutes * 60 * 1000L
                var hasUnsentFailures = false

                for (msg in claimedMessages) {
                    if (processSinglePendingMessage(msg, settings, now, expiryMillis, activeNodes, fromWorker)) {
                        hasUnsentFailures = true
                    }
                }

                if (hasUnsentFailures) {
                    startActiveQueuePolling()
                    if (!fromWorker && workManager != null) {
                        scheduleWorkManagerRetry()
                    }
                }
            } catch (e: SQLException) {
                Log.e(TAG, "Database error in processPendingQueue", e)
            } catch (e: IllegalStateException) {
                Log.e(TAG, "State error in processPendingQueue", e)
            } catch (e: IOException) {
                Log.e(TAG, "IO error in processPendingQueue", e)
            } finally {
                claimedMessages.forEach { inFlightMessageIds.remove(it.id) }
            }
        }

    @Suppress("LongParameterList")
    private suspend fun processSinglePendingMessage(
        msg: MessageEntity,
        settings: AppSettings,
        now: Long,
        expiryMillis: Long,
        activeNodes: List<DeliveryNode>,
        fromWorker: Boolean,
    ): Boolean {
        val current = isMessageValidForDelivery(
            messageDao.getMessageById(msg.id)?.withDecryptedBody(),
            now,
            expiryMillis,
            settings.expiryMinutes,
        ) ?: return false

        val formattedPayload = MessageTemplateParser.formatPayload(
            sender = current.sender,
            body = current.body.orEmpty(),
            senderRegex = settings.senderRegex,
            bodyParseRegex = settings.bodyParseRegex,
            template = settings.customMessageTemplate,
        )

        val deliveryResult =
            deliverToNodes(
                current = current,
                formattedPayload = formattedPayload,
                activeNodes = activeNodes,
                allowInsecureHttp = settings.allowInsecureHttp,
                fromWorker = fromWorker,
            )
        return if (deliveryResult.allDelivered) {
            handleDeliverySuccess(deliveryResult.updatedEntity)
            false
        } else {
            handleDeliveryFailure(deliveryResult.updatedEntity, settings.maxRetries, deliveryResult)
            true
        }
    }

    private suspend fun isMessageValidForDelivery(
        current: MessageEntity?,
        now: Long,
        expiryMillis: Long,
        expiryMinutes: Int,
    ): MessageEntity? {
        if (current == null || current.status == MessageStatus.DELIVERED || current.status == MessageStatus.EXPIRED) {
            return null
        }
        if (now - current.receivedAt > expiryMillis || current.body == null) {
            val note =
                if (current.body == null) {
                    current.errorMessage ?: "Message payload missing or expired"
                } else {
                    "Expired after $expiryMinutes minutes (Queue timeout reached)"
                }
            messageDao.updateMessage(
                current.copy(
                    status = MessageStatus.EXPIRED,
                    body = null,
                    errorMessage = note,
                    deliveredNodeIds = "",
                ),
            )
            deliveredNodeIdsByMessageId.remove(current.id)
            context?.let { ctx ->
                SmsForwarderService.updateNotificationStatus(
                    ctx,
                    "Couldn't deliver message",
                    "Message from ${current.sender} timed out after waiting $expiryMinutes min",
                )
            }
            return null
        }
        return current
    }

    private suspend fun deliverToNodes(
        current: MessageEntity,
        formattedPayload: String,
        activeNodes: List<DeliveryNode>,
        allowInsecureHttp: Boolean,
        fromWorker: Boolean,
    ): DeliveryResult {
        var allNodesDelivered = true
        val nodeNotes = mutableListOf<String>()
        val preCheckFailures = mutableListOf<String>()
        val persistedIds =
            current.deliveredNodeIds
                .split(",")
                .asSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toList()
        val deliveredNodes =
            deliveredNodeIdsByMessageId
                .computeIfAbsent(current.id) { ConcurrentHashMap.newKeySet() }
                .apply { addAll(persistedIds) }
        var latestEntity = current

        for (node in activeNodes) {
            if (deliveredNodes.contains(node.id)) {
                continue
            }
            if (preCheckManager != null) {
                val nodeCheck = preCheckManager.verifyNodePreChecks(node)
                if (nodeCheck is PreCheckResult.Failed) {
                    allNodesDelivered = false
                    val failureDesc = "${node.name} (${nodeCheck.reason})"
                    nodeNotes.add("${node.name} throttled: ${nodeCheck.reason}")
                    preCheckFailures.add(failureDesc)
                    continue
                }
            }

            context?.let { ctx ->
                SmsForwarderService.updateNotificationStatus(
                    ctx,
                    "Sending message",
                    "Forwarding message from ${current.sender} to ${node.name}...",
                )
            }

            val maxAttempts = if (fromWorker) 1 else 4
            val nodeDelivered =
                attemptNodeDelivery(
                    node = node,
                    sender = current.sender,
                    payload = formattedPayload,
                    allowInsecureHttp = allowInsecureHttp,
                    nodeNotes = nodeNotes,
                    maxImmediateAttempts = maxAttempts,
                )
            if (nodeDelivered) {
                deliveredNodes.add(node.id)
                latestEntity = latestEntity.copy(deliveredNodeIds = deliveredNodes.joinToString(","))
                messageDao.updateMessage(latestEntity.withEncryptedBody())
            } else {
                allNodesDelivered = false
            }
        }

        return DeliveryResult(allNodesDelivered, nodeNotes, preCheckFailures, latestEntity)
    }

    @Suppress("LongParameterList")
    private suspend fun attemptNodeDelivery(
        node: DeliveryNode,
        sender: String,
        payload: String,
        allowInsecureHttp: Boolean,
        nodeNotes: MutableList<String>,
        maxImmediateAttempts: Int,
    ): Boolean {
        for (attempt in 1..maxImmediateAttempts) {
            val result = ntfyClient.postMessage(
                serverUrl = node.serverUrl,
                topic = node.topic,
                token = node.token,
                sender = sender,
                body = payload,
                allowInsecurePrivateHttp = allowInsecureHttp,
                serverType = node.serverType,
            )

            if (result.isSuccess) {
                return true
            }
            val errMsg = result.exceptionOrNull()?.message ?: "Delivery failure"
            nodeNotes.add("${node.name}: $errMsg")
            if (attempt < maxImmediateAttempts) {
                delayProvider(15_000L)
            }
        }
        return false
    }

    private suspend fun handleDeliverySuccess(current: MessageEntity) {
        deliveredNodeIdsByMessageId.remove(current.id)
        val deliveredEntity = current.copy(
            status = MessageStatus.DELIVERED,
            body = null, // Delete body immediately on delivery
            retryCount = current.retryCount + 1,
            errorMessage = null,
            deliveredNodeIds = "",
        )
        messageDao.updateMessage(deliveredEntity)

        context?.let { ctx ->
            SmsForwarderService.updateNotificationStatus(
                ctx,
                "Message delivered",
                "Forwarded message from ${current.sender}",
            )
            scope.launch {
                delayProvider(4000L)
                SmsForwarderService.resetToDefaultStatus(ctx)
            }
        }
    }

    private suspend fun handleDeliveryFailure(
        current: MessageEntity,
        maxRetries: Int,
        result: DeliveryResult,
    ) {
        val isThrottled = result.preCheckFailures.isNotEmpty()
        val newRetryCount = if (isThrottled) current.retryCount else current.retryCount + 1

        val (updatedStatus, noteText) = if (isThrottled) {
            MessageStatus.QUEUED to "⏳ Waiting for Pre-Conditions: " + result.preCheckFailures.joinToString("; ")
        } else if (newRetryCount >= maxRetries) {
            MessageStatus.FAILED to "Failed after $maxRetries retries: " + result.nodeNotes.joinToString("; ")
        } else {
            MessageStatus.QUEUED to "Retry attempt $newRetryCount of $maxRetries: " + result.nodeNotes.joinToString("; ")
        }

        val updatedEntity = current.copy(
            status = updatedStatus,
            retryCount = newRetryCount,
            errorMessage = noteText,
        )
        messageDao.updateMessage(updatedEntity.withEncryptedBody())

        notifyDeliveryFailureStatus(current.sender, isThrottled, updatedStatus, newRetryCount, maxRetries, result)
    }

    private fun notifyDeliveryFailureStatus(
        sender: String,
        isThrottled: Boolean,
        status: String,
        retryCount: Int,
        maxRetries: Int,
        result: DeliveryResult,
    ) {
        context?.let { ctx ->
            if (isThrottled) {
                SmsForwarderService.updateNotificationStatus(
                    ctx,
                    "Waiting to send",
                    "Message from $sender is waiting for: ${result.preCheckFailures.joinToString(", ")}",
                )
            } else if (status == MessageStatus.QUEUED) {
                SmsForwarderService.updateNotificationStatus(
                    ctx,
                    "Trying again",
                    "Resending message from $sender (attempt $retryCount of $maxRetries)",
                )
            } else {
                SmsForwarderService.updateNotificationStatus(
                    ctx,
                    "Delivery failed",
                    "Couldn't send message from $sender: ${result.nodeNotes.joinToString("; ")}",
                )
                scope.launch {
                    delayProvider(5000L)
                    SmsForwarderService.resetToDefaultStatus(ctx)
                }
            }
        }
    }

    private fun startActiveQueuePolling() {
        synchronized(this) {
            if (isPollingActive) return
            isPollingActive = true
        }

        pollingJob?.cancel()
        pollingJob =
            scope.launch {
                try {
                    while (isPollingActive) {
                        delay(10_000L.milliseconds) // Poll pre-conditions every 10s while messages are queued
                        val pending = messageDao.getPendingMessages()
                        if (pending.isEmpty()) {
                            synchronized(this@ForwardingManager) { isPollingActive = false }
                            context?.let { SmsForwarderService.resetToDefaultStatus(it) }
                            break
                        }
                        val settings = settingsRepository.getSettings()
                        val queuedCount = pending.count { it.status == MessageStatus.QUEUED }
                        context?.let { ctx ->
                            if (queuedCount > 0) {
                                SmsForwarderService.updateNotificationStatus(
                                    ctx,
                                    "$queuedCount ${if (queuedCount == 1) "message" else "messages"} waiting",
                                    "Waiting to retry (expires after ${settings.expiryMinutes}m)",
                                )
                            }
                        }
                        processPendingQueue()
                    }
                } catch (e: SQLException) {
                    Log.e(TAG, "Database error in active queue polling", e)
                } catch (e: IllegalStateException) {
                    Log.e(TAG, "State error in active queue polling", e)
                } catch (e: IOException) {
                    Log.e(TAG, "IO error in active queue polling", e)
                } finally {
                    synchronized(this@ForwardingManager) { isPollingActive = false }
                }
            }
    }

    suspend fun retryMessage(messageId: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val current =
                messageDao.getMessageById(messageId)?.withDecryptedBody()
                    ?: return@withContext Result.failure(IllegalArgumentException("Message log not found"))

            val rawBody =
                current.body
                    ?: return@withContext Result.failure(
                        IllegalStateException("Message body is no longer available for retry"),
                    )

            deliveredNodeIdsByMessageId.remove(messageId)
            // Reset status to QUEUED, retryCount to 0, and timestamp to now so expiry timer and retry budget reset
            val resetEntity =
                current.copy(
                    receivedAt = System.currentTimeMillis(),
                    body = rawBody,
                    status = MessageStatus.QUEUED,
                    retryCount = 0,
                    errorMessage = "Retrying message delivery...",
                    deliveredNodeIds = "",
                )
            messageDao.updateMessage(resetEntity.withEncryptedBody())

            // Process queue immediately
            processPendingQueue()
            Result.success(Unit)
        }

    fun scheduleWorkManagerRetry() {
        workManager?.let { wm ->
            val constraints = Constraints.Builder().build()

            val workRequest =
                OneTimeWorkRequestBuilder<DeliveryWorker>()
                    .setConstraints(constraints)
                    .setInputData(workDataOf(DeliveryWorker.KEY_QUEUE_MODE to DeliveryWorker.MODE_LEGACY_SMS))
                    .setBackoffCriteria(
                        BackoffPolicy.EXPONENTIAL,
                        10_000L,
                        TimeUnit.MILLISECONDS,
                    ).build()

            wm.enqueueUniqueWork(
                WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                workRequest,
            )
        }
    }

    suspend fun clearAllEvents() =
        withContext(Dispatchers.IO) {
            deliveredNodeIdsByMessageId.clear()
            messageDao.clearAllEvents()
        }

    private data class DeliveryResult(
        val allDelivered: Boolean,
        val nodeNotes: List<String>,
        val preCheckFailures: List<String>,
        val updatedEntity: MessageEntity,
    )

    companion object {
        private const val TAG = "ForwardingManager"
        const val WORK_NAME = "zophop_retry_worker"

        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var INSTANCE: ForwardingManager? = null

        fun getInstance(context: Context): ForwardingManager =
            INSTANCE ?: synchronized(this) {
                val db = AppDatabase.getInstance(context)
                val repo = EncryptedSettingsRepository(context)
                val wm = WorkManager.getInstance(context.applicationContext)
                val pcm = PreCheckManager(context.applicationContext)
                val instance =
                    ForwardingManager(
                        messageDao = db.messageDao(),
                        settingsRepository = repo,
                        ntfyClient = OkHttpNtfyClient(),
                        workManager = wm,
                        preCheckManager = pcm,
                        context = context.applicationContext,
                    )
                INSTANCE = instance
                instance
            }
    }
}
