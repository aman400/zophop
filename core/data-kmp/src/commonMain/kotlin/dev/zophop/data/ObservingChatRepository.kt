package dev.zophop.data

import kotlin.concurrent.Volatile

interface ChatMutationListener {
    suspend fun onMessagesSaved(messages: List<ChatMessageEntity>) {}

    suspend fun onMessageStatusChanged(messageIds: List<String>) {}

    suspend fun onMessageUpdated(messageId: String) {}

    suspend fun onMessageDeleted(messageId: String) {}

    suspend fun onMessagePinChanged(messageId: String) {}

    suspend fun onMessageStarChanged(messageId: String) {}

    suspend fun onChatMarkedRead(chatId: String) {}

    suspend fun onReactionUpserted(reaction: ChatReactionEntity) {}
}

object ChatMutationNotifier {
    @Volatile
    var listener: ChatMutationListener? = null
}

/**
 * Delegating [ChatRepository] that forwards committed writes to [ChatMutationNotifier.listener].
 * When no listener is registered (standalone builds, tests, or zero linked companion devices),
 * overhead is a single volatile null-check.
 */
@Suppress("TooManyFunctions")
class ObservingChatRepository(
    private val delegate: ChatRepository,
    private val listenerProvider: () -> ChatMutationListener? = { ChatMutationNotifier.listener },
) : ChatRepository by delegate {
    override suspend fun saveMessage(message: ChatMessageEntity) {
        delegate.saveMessage(message)
        listenerProvider()?.onMessagesSaved(listOf(message))
    }

    override suspend fun saveMessageIfAbsent(message: ChatMessageEntity): Boolean {
        val inserted = delegate.saveMessageIfAbsent(message)
        if (inserted) {
            listenerProvider()?.onMessagesSaved(listOf(message))
        }
        return inserted
    }

    override suspend fun saveMessages(messages: List<ChatMessageEntity>) {
        delegate.saveMessages(messages)
        if (messages.isNotEmpty()) {
            listenerProvider()?.onMessagesSaved(messages)
        }
    }

    override suspend fun saveMessagesIfAbsent(messages: List<ChatMessageEntity>): List<ChatMessageEntity> {
        val inserted = delegate.saveMessagesIfAbsent(messages)
        if (inserted.isNotEmpty()) {
            listenerProvider()?.onMessagesSaved(inserted)
        }
        return inserted
    }

    override suspend fun updateDeliveryStatus(
        messageId: String,
        status: String,
        errorMessage: String,
    ) {
        delegate.updateDeliveryStatus(messageId, status, errorMessage)
        listenerProvider()?.onMessageStatusChanged(listOf(messageId))
    }

    override suspend fun updateDeliveryStatusForIds(
        ids: List<String>,
        status: String,
    ) {
        delegate.updateDeliveryStatusForIds(ids, status)
        if (ids.isNotEmpty()) {
            listenerProvider()?.onMessageStatusChanged(ids)
        }
    }

    override suspend fun updateQueueState(
        messageId: String,
        status: String,
        errorMessage: String,
        retryAttemptCount: Int,
        nextRetryAtMs: Long,
        queueDeadlineMs: Long,
    ) {
        delegate.updateQueueState(messageId, status, errorMessage, retryAttemptCount, nextRetryAtMs, queueDeadlineMs)
        listenerProvider()?.onMessageStatusChanged(listOf(messageId))
    }

    override suspend fun updateMessagePayloadJson(
        messageId: String,
        payloadJson: String,
    ) {
        delegate.updateMessagePayloadJson(messageId, payloadJson)
        listenerProvider()?.onMessageUpdated(messageId)
    }

    override suspend fun markPeerMessagesDelivered(
        peerId: String,
        messageIds: List<String>,
    ): Int {
        val count = delegate.markPeerMessagesDelivered(peerId, messageIds)
        if (count > 0 && messageIds.isNotEmpty()) {
            listenerProvider()?.onMessageStatusChanged(messageIds)
        }
        return count
    }

    override suspend fun markMessagesAsReadReceipt(messageIds: List<String>): Int {
        val count = delegate.markMessagesAsReadReceipt(messageIds)
        if (count > 0 && messageIds.isNotEmpty()) {
            listenerProvider()?.onMessageStatusChanged(messageIds)
        }
        return count
    }

    override suspend fun markReadReceiptPending(messageIds: List<String>): Int =
        delegate.markReadReceiptPending(messageIds)

    override suspend fun getPendingReadReceiptMessages(): List<ChatMessageEntity> =
        delegate.getPendingReadReceiptMessages()

    override suspend fun getPendingReadReceiptMessagesForPeer(peerId: String): List<ChatMessageEntity> =
        delegate.getPendingReadReceiptMessagesForPeer(peerId)

    override suspend fun markReadReceiptsSynced(messageIds: List<String>): Int =
        delegate.markReadReceiptsSynced(messageIds)

    override suspend fun togglePinnedStatus(messageId: String) {
        delegate.togglePinnedStatus(messageId)
        listenerProvider()?.onMessagePinChanged(messageId)
    }

    override suspend fun toggleStarredStatus(messageId: String) {
        delegate.toggleStarredStatus(messageId)
        listenerProvider()?.onMessageStarChanged(messageId)
    }

    override suspend fun markChatAsRead(chatId: String) {
        delegate.markChatAsRead(chatId)
        listenerProvider()?.onChatMarkedRead(chatId)
    }

    override suspend fun markMessageDeleted(
        messageId: String,
        deletedAt: Long,
        deletedBy: String,
        pendingDeleteSync: Boolean,
    ): Int {
        val count = delegate.markMessageDeleted(messageId, deletedAt, deletedBy, pendingDeleteSync)
        if (count > 0) {
            listenerProvider()?.onMessageDeleted(messageId)
        }
        return count
    }

    override suspend fun markMessageEdited(
        messageId: String,
        newBody: String,
        editedAt: Long,
        pendingEditSync: Boolean,
    ): Int {
        val count = delegate.markMessageEdited(messageId, newBody, editedAt, pendingEditSync)
        if (count > 0) {
            listenerProvider()?.onMessageUpdated(messageId)
        }
        return count
    }

    override suspend fun upsertReactionIfNewer(reaction: ChatReactionEntity): Boolean {
        val updated = delegate.upsertReactionIfNewer(reaction)
        if (updated) {
            listenerProvider()?.onReactionUpserted(reaction)
        }
        return updated
    }
}
