package dev.zophop.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

interface ChatRepository {
    suspend fun saveMessage(message: ChatMessageEntity)

    suspend fun saveMessageIfAbsent(message: ChatMessageEntity): Boolean {
        if (getMessageById(message.id) != null) return false
        saveMessage(message)
        return true
    }

    fun getChatThreadsFlow(): Flow<List<ChatThreadSummary>>

    fun getMessagesForChatFlow(chatId: String): Flow<List<ChatMessageEntity>>

    fun getMessagesForChatFlow(chatId: String, limit: Int): Flow<List<ChatMessageEntity>> =
        getMessagesForChatFlow(chatId)

    fun getMessageCountForChatFlow(chatId: String): Flow<Int> = kotlinx.coroutines.flow.flowOf(0)

    fun getPinnedMessageForChatFlow(chatId: String): Flow<ChatMessageEntity?> = kotlinx.coroutines.flow.flowOf(null)

    fun getStarredMessagesForChatFlow(chatId: String): Flow<List<ChatMessageEntity>> = kotlinx.coroutines.flow.flowOf(emptyList())

    fun getAllStarredMessagesFlow(): Flow<List<ChatMessageEntity>> = kotlinx.coroutines.flow.flowOf(emptyList())

    suspend fun togglePinnedStatus(messageId: String) {}

    suspend fun toggleStarredStatus(messageId: String) {}

    fun searchMessages(
        query: String,
        limit: Int = 100,
    ): Flow<List<ChatMessageEntity>> = kotlinx.coroutines.flow.flowOf(emptyList())

    suspend fun getMessageById(messageId: String): ChatMessageEntity? = null

    suspend fun getMessagesByIds(messageIds: List<String>): List<ChatMessageEntity> = emptyList()

    suspend fun getPendingOutgoingMessages(): List<ChatMessageEntity> = emptyList()

    suspend fun getRetryableOutgoingMessages(): List<ChatMessageEntity> = getPendingOutgoingMessages()

    suspend fun getQueuedOutgoingMessagesForPeer(peerId: String): List<ChatMessageEntity> = emptyList()

    suspend fun countQueuedOutgoingMessagesForPeer(peerId: String): Int = 0

    fun getQueuedCountForChatFlow(chatId: String): Flow<Int> = kotlinx.coroutines.flow.flowOf(0)

    fun getQueuedOutgoingCountFlow(): Flow<Int> = kotlinx.coroutines.flow.flowOf(0)

    suspend fun getUnreadIncomingP2pMessagesForChat(chatId: String): List<ChatMessageEntity> = emptyList()

    suspend fun updateDeliveryStatus(
        messageId: String,
        status: String,
        errorMessage: String = "",
    ) {}

    suspend fun updateDeliveryStatusForIds(
        ids: List<String>,
        status: String,
    ) {}

    suspend fun saveMessages(messages: List<ChatMessageEntity>) {}

    suspend fun saveMessagesIfAbsent(messages: List<ChatMessageEntity>): List<ChatMessageEntity> =
        messages.filter { saveMessageIfAbsent(it) }

    suspend fun updateMessagePayloadJson(
        messageId: String,
        payloadJson: String,
    ) {}

    suspend fun getLocationMessagesForChat(chatId: String): List<ChatMessageEntity> = emptyList()

    suspend fun getRecentLocationMessages(): List<ChatMessageEntity> = emptyList()

    suspend fun updateMessageQueueMetadata(
        messageId: String,
        queueDeadlineMs: Long,
        preconditionIdsJson: String,
    ) {}

    @Suppress("LongParameterList")
    suspend fun updateQueueState(
        messageId: String,
        status: String,
        errorMessage: String = "",
        retryAttemptCount: Int = 0,
        nextRetryAtMs: Long = 0L,
        queueDeadlineMs: Long = 0L,
    ) {
        updateDeliveryStatus(messageId, status, errorMessage)
    }

    suspend fun markPeerMessagesDelivered(
        peerId: String,
        messageIds: List<String>,
    ): Int = 0

    suspend fun markMessagesAsReadReceipt(messageIds: List<String>): Int = 0

    suspend fun markReadReceiptPending(messageIds: List<String>): Int = 0

    suspend fun getPendingReadReceiptMessages(): List<ChatMessageEntity> = emptyList()

    suspend fun getPendingReadReceiptMessagesForPeer(peerId: String): List<ChatMessageEntity> = emptyList()

    suspend fun markReadReceiptsSynced(messageIds: List<String>): Int = 0

    suspend fun getUnreadMessagesForChat(
        chatId: String,
        limit: Int = 10,
    ): List<ChatMessageEntity>

    fun getUnreadCountFlow(): Flow<Int>

    suspend fun markChatAsRead(chatId: String)

    suspend fun markAllChatsAsRead()

    suspend fun getChatIdForPeer(peerId: String): String? = null

    suspend fun getDistinctChatIdsForPeer(peerId: String): List<String> = emptyList()

    suspend fun findExistingChatIds(candidateChatIds: List<String>): List<String> = emptyList()

    suspend fun getPeerIdForChat(chatId: String): String? = null

    suspend fun getDistinctPeerIdsInChats(chatIds: List<String>): List<String> = emptyList()

    suspend fun renamePeerChatThread(
        peerId: String,
        oldChatIds: List<String>,
        newChatId: String,
        newChatTitle: String,
        activePeerIds: Collection<String> = emptyList(),
    ) {}

    suspend fun deleteMessagesForPeer(peerId: String) {}

    suspend fun deleteMessage(messageId: String)

    suspend fun markMessageDeleted(
        messageId: String,
        deletedAt: Long,
        deletedBy: String,
        pendingDeleteSync: Boolean,
    ): Int = 0

    suspend fun getPendingDeleteMessagesForPeer(peerId: String): List<ChatMessageEntity> = emptyList()

    suspend fun getAllPendingDeleteMessages(): List<ChatMessageEntity> = emptyList()

    suspend fun markDeletesSynced(messageIds: List<String>): Int = 0

    suspend fun markMessageEdited(
        messageId: String,
        newBody: String,
        editedAt: Long,
        pendingEditSync: Boolean,
    ): Int = 0

    suspend fun getPendingEditMessagesForPeer(peerId: String): List<ChatMessageEntity> = emptyList()

    suspend fun getAllPendingEditMessages(): List<ChatMessageEntity> = emptyList()

    suspend fun markEditsSynced(messageIds: List<String>): Int = 0

    suspend fun deleteChatThread(chatId: String)

    suspend fun clearAllChats()

    fun getReactionsForChatFlow(chatId: String): Flow<List<ChatReactionEntity>> =
        kotlinx.coroutines.flow.flowOf(emptyList())

    suspend fun getReaction(
        messageId: String,
        reactorPeerId: String,
    ): ChatReactionEntity? = null

    suspend fun upsertReactionIfNewer(reaction: ChatReactionEntity): Boolean = false

    suspend fun getPendingOutgoingReactionsForPeer(peerId: String): List<ChatReactionEntity> = emptyList()

    suspend fun getAllPendingOutgoingReactions(): List<ChatReactionEntity> = emptyList()

    suspend fun markReactionsSyncedByEventIds(
        peerId: String,
        eventIds: List<String>,
    ): Int = 0

    suspend fun getMessagesCount(): Int = 0

    suspend fun getMessagesPageAfter(
        afterTimestamp: Long = Long.MIN_VALUE,
        afterId: String = "",
        limit: Int = 500,
    ): List<ChatMessageEntity> = emptyList()

    suspend fun getReactionsCount(): Int = 0

    suspend fun getReactionsPageAfter(
        afterMessageId: String = "",
        afterReactorPeerId: String = "",
        limit: Int = 500,
    ): List<ChatReactionEntity> = emptyList()

    suspend fun getModifiedMessagesSince(sinceMs: Long): List<ChatMessageEntity> = emptyList()

    suspend fun getReactionsUpdatedSince(sinceMs: Long): List<ChatReactionEntity> = emptyList()

    suspend fun upsertReactionsIfNewer(reactions: List<ChatReactionEntity>): Int = 0

    companion object
}

class RoomChatRepository(
    private val chatDao: ChatDao,
) : ChatRepository {
    override suspend fun saveMessage(message: ChatMessageEntity) {
        chatDao.insertMessage(message.encryptedForStorage())
    }

    override suspend fun saveMessageIfAbsent(message: ChatMessageEntity): Boolean =
        chatDao.insertMessageIfAbsent(message.encryptedForStorage()) != -1L

    override fun getChatThreadsFlow(): Flow<List<ChatThreadSummary>> =
        chatDao
            .getChatThreadsFlow()
            .map { list ->
                decryptBatch(
                    items = list,
                    needsDecrypt = { isCacheMiss(it.lastBody) || isCacheMiss(it.lastPayloadJson) },
                    decrypt = { it.decryptedForDomain() },
                )
            }.flowOn(ioDispatcher)

    override fun getMessagesForChatFlow(chatId: String): Flow<List<ChatMessageEntity>> =
        chatDao
            .getMessagesForChatFlow(chatId)
            .map { list ->
                decryptBatch(
                    items = list,
                    needsDecrypt = {
                        isCacheMiss(it.body) ||
                            isCacheMiss(it.payloadJson) ||
                            isCacheMiss(it.replyToPreview)
                    },
                    decrypt = { it.decryptedForDomain() },
                )
            }.flowOn(ioDispatcher)

    override fun getMessagesForChatFlow(chatId: String, limit: Int): Flow<List<ChatMessageEntity>> =
        if (limit > 0) {
            chatDao
                .getRecentMessagesForChatFlow(chatId, limit)
                .map { list ->
                    decryptBatch(
                        items = list,
                        needsDecrypt = {
                            isCacheMiss(it.body) ||
                                isCacheMiss(it.payloadJson) ||
                                isCacheMiss(it.replyToPreview)
                        },
                        decrypt = { it.decryptedForDomain() },
                    )
                }.flowOn(ioDispatcher)
        } else {
            getMessagesForChatFlow(chatId)
        }

    override fun getMessageCountForChatFlow(chatId: String): Flow<Int> =
        chatDao.getMessageCountForChatFlow(chatId)

    override fun getPinnedMessageForChatFlow(chatId: String): Flow<ChatMessageEntity?> =
        chatDao.getPinnedMessageForChatFlow(chatId).map { it?.decryptedForDomain() }.flowOn(ioDispatcher)

    override fun getStarredMessagesForChatFlow(chatId: String): Flow<List<ChatMessageEntity>> =
        chatDao.getStarredMessagesForChatFlow(chatId).map { list -> list.map { it.decryptedForDomain() } }.flowOn(ioDispatcher)

    override fun getAllStarredMessagesFlow(): Flow<List<ChatMessageEntity>> =
        chatDao.getAllStarredMessagesFlow().map { list -> list.map { it.decryptedForDomain() } }.flowOn(ioDispatcher)

    override suspend fun togglePinnedStatus(messageId: String) {
        chatDao.togglePinnedStatus(messageId)
    }

    override suspend fun toggleStarredStatus(messageId: String) {
        chatDao.toggleStarredStatus(messageId)
    }

    override fun searchMessages(
        query: String,
        limit: Int,
    ): Flow<List<ChatMessageEntity>> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return kotlinx.coroutines.flow.flowOf(emptyList())
        val scanLimit = maxOf(limit * 5, SEARCH_SCAN_LIMIT)
        return chatDao.getRecentMessagesForSearchFlow(scanLimit).map { rows ->
            rows
                .asSequence()
                .map { it.decryptedForDomain() }
                .filter { msg ->
                    if (msg.isDeleted) return@filter false
                    val richPreview =
                        if (msg.messageType != ChatMessageType.TEXT) {
                            ChatRichContentFormatter.formatPreview(msg.messageType, msg.body, msg.payloadJson)
                        } else {
                            ""
                        }
                    val visibleTopic =
                        if (msg.topic.equals("chat", ignoreCase = true) ||
                            msg.topic.equals(ChatRichLimits.REACTION_TOPIC, ignoreCase = true) ||
                            msg.topic.equals(ChatRichLimits.DELETE_TOPIC, ignoreCase = true)
                        ) {
                            ""
                        } else {
                            msg.topic
                        }
                    val visibleSender =
                        if (msg.direction == ChatDirection.OUTGOING && msg.sender.equals("You", ignoreCase = true)) {
                            ""
                        } else {
                            msg.sender
                        }
                    val searchableTerms =
                        buildList {
                            add(msg.body)
                            add(visibleSender)
                            add(msg.chatTitle)
                            add(visibleTopic)
                            add(msg.workflowName)
                            add(richPreview)
                            addAll(ChatRichContentFormatter.extractSearchableFields(msg.payloadJson))
                        }
                    searchableTerms.any { it.contains(trimmed, ignoreCase = true) }
                }.take(limit)
                .toList()
        }.flowOn(ioDispatcher)
    }

    override suspend fun getMessageById(messageId: String): ChatMessageEntity? =
        chatDao.getMessageById(messageId)?.decryptedForDomain()

    override suspend fun getMessagesByIds(messageIds: List<String>): List<ChatMessageEntity> =
        chatDao.getMessagesByIds(messageIds).map { it.decryptedForDomain() }

    override suspend fun getPendingOutgoingMessages(): List<ChatMessageEntity> =
        chatDao.getPendingOutgoingMessages().map { it.decryptedForDomain() }

    override suspend fun getRetryableOutgoingMessages(): List<ChatMessageEntity> =
        chatDao.getRetryableOutgoingMessages().map { it.decryptedForDomain() }

    override suspend fun getQueuedOutgoingMessagesForPeer(peerId: String): List<ChatMessageEntity> =
        if (peerId.isBlank()) {
            emptyList()
        } else {
            chatDao.getQueuedOutgoingMessagesForPeer(peerId).map { it.decryptedForDomain() }
        }

    override suspend fun countQueuedOutgoingMessagesForPeer(peerId: String): Int =
        if (peerId.isBlank()) 0 else chatDao.countQueuedOutgoingMessagesForPeer(peerId)

    override fun getQueuedCountForChatFlow(chatId: String): Flow<Int> =
        chatDao.getQueuedCountForChatFlow(chatId)

    override fun getQueuedOutgoingCountFlow(): Flow<Int> =
        chatDao.getQueuedOutgoingCountFlow()

    override suspend fun getUnreadIncomingP2pMessagesForChat(chatId: String): List<ChatMessageEntity> =
        chatDao.getUnreadIncomingP2pMessagesForChat(chatId).map { it.decryptedForDomain() }

    override suspend fun updateDeliveryStatus(
        messageId: String,
        status: String,
        errorMessage: String,
    ) {
        chatDao.updateDeliveryStatus(messageId, status, errorMessage)
    }

    override suspend fun updateDeliveryStatusForIds(
        ids: List<String>,
        status: String,
    ) {
        if (ids.isEmpty()) return
        chatDao.updateDeliveryStatusForIds(ids, status)
    }

    override suspend fun saveMessages(messages: List<ChatMessageEntity>) {
        if (messages.isEmpty()) return
        val encryptedList = messages.map { it.encryptedForStorage() }
        chatDao.insertMessages(encryptedList)
    }

    override suspend fun saveMessagesIfAbsent(messages: List<ChatMessageEntity>): List<ChatMessageEntity> {
        if (messages.isEmpty()) return emptyList()
        val encryptedList = messages.map { it.encryptedForStorage() }
        val rowIds = chatDao.insertMessagesIfAbsent(encryptedList)
        return messages.filterIndexed { index, _ -> rowIds.getOrNull(index) != -1L }
    }

    override suspend fun updateMessagePayloadJson(
        messageId: String,
        payloadJson: String,
    ) {
        if (messageId.isBlank()) return
        chatDao.updatePayloadJson(messageId, encryptField(payloadJson))
    }

    override suspend fun getLocationMessagesForChat(chatId: String): List<ChatMessageEntity> {
        if (chatId.isBlank()) return emptyList()
        return chatDao.getLocationMessagesForChat(chatId).map { it.decryptedForDomain() }
    }

    override suspend fun getRecentLocationMessages(): List<ChatMessageEntity> =
        chatDao.getRecentLocationMessages().map { it.decryptedForDomain() }

    override suspend fun updateMessageQueueMetadata(
        messageId: String,
        queueDeadlineMs: Long,
        preconditionIdsJson: String,
    ) {
        if (messageId.isBlank()) return
        chatDao.updateQueueMetadata(messageId, queueDeadlineMs, preconditionIdsJson)
    }

    override suspend fun updateQueueState(
        messageId: String,
        status: String,
        errorMessage: String,
        retryAttemptCount: Int,
        nextRetryAtMs: Long,
        queueDeadlineMs: Long,
    ) {
        chatDao.updateQueueState(
            messageId = messageId,
            status = status,
            errorMessage = errorMessage,
            retryAttemptCount = retryAttemptCount,
            nextRetryAtMs = nextRetryAtMs,
            queueDeadlineMs = queueDeadlineMs,
        )
    }

    override suspend fun markPeerMessagesDelivered(
        peerId: String,
        messageIds: List<String>,
    ): Int {
        val cleanIds =
            messageIds
                .asSequence()
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .toList()
        if (peerId.isBlank() || cleanIds.isEmpty()) return 0
        return cleanIds.chunked(SQLITE_IN_CHUNK_SIZE).sumOf { chunk ->
            chatDao.markPeerMessagesDelivered(peerId, chunk)
        }
    }

    override suspend fun markMessagesAsReadReceipt(messageIds: List<String>): Int {
        val cleanIds =
            messageIds
                .asSequence()
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .toList()
        if (cleanIds.isEmpty()) return 0
        return cleanIds.chunked(SQLITE_IN_CHUNK_SIZE).sumOf { chunk ->
            chatDao.markMessagesAsReadReceipt(chunk)
        }
    }

    override suspend fun markReadReceiptPending(messageIds: List<String>): Int {
        val cleanIds = messageIds.asSequence().map { it.trim() }.filter { it.isNotBlank() }.distinct().toList()
        if (cleanIds.isEmpty()) return 0
        return cleanIds.chunked(SQLITE_IN_CHUNK_SIZE).sumOf { chunk ->
            chatDao.markReadReceiptPending(chunk)
        }
    }

    override suspend fun getPendingReadReceiptMessages(): List<ChatMessageEntity> =
        chatDao.getPendingReadReceiptMessages().map { it.decryptedForDomain() }

    override suspend fun getPendingReadReceiptMessagesForPeer(peerId: String): List<ChatMessageEntity> =
        if (peerId.isBlank()) {
            emptyList()
        } else {
            chatDao.getPendingReadReceiptMessagesForPeer(peerId).map { it.decryptedForDomain() }
        }

    override suspend fun markReadReceiptsSynced(messageIds: List<String>): Int {
        val cleanIds = messageIds.asSequence().map { it.trim() }.filter { it.isNotBlank() }.distinct().toList()
        if (cleanIds.isEmpty()) return 0
        return cleanIds.chunked(SQLITE_IN_CHUNK_SIZE).sumOf { chunk ->
            chatDao.markReadReceiptsSynced(chunk)
        }
    }

    override suspend fun getUnreadMessagesForChat(
        chatId: String,
        limit: Int,
    ): List<ChatMessageEntity> =
        chatDao.getRecentUnreadMessagesDesc(chatId, limit).asReversed().map { it.decryptedForDomain() }

    override fun getUnreadCountFlow(): Flow<Int> = chatDao.getUnreadCountFlow()

    override suspend fun markChatAsRead(chatId: String) {
        chatDao.markChatAsRead(chatId)
    }

    override suspend fun markAllChatsAsRead() {
        chatDao.markAllChatsAsRead()
    }

    override suspend fun getChatIdForPeer(peerId: String): String? =
        chatDao.getChatIdForPeer(peerId)

    override suspend fun getDistinctChatIdsForPeer(peerId: String): List<String> =
        chatDao.getDistinctChatIdsForPeer(peerId)

    override suspend fun findExistingChatIds(candidateChatIds: List<String>): List<String> =
        if (candidateChatIds.isEmpty()) emptyList() else chatDao.findExistingChatIds(candidateChatIds)

    override suspend fun getPeerIdForChat(chatId: String): String? =
        chatDao.getPeerIdForChat(chatId)

    override suspend fun getDistinctPeerIdsInChats(chatIds: List<String>): List<String> =
        if (chatIds.isEmpty()) emptyList() else chatDao.getDistinctPeerIdsInChats(chatIds)

    override suspend fun renamePeerChatThread(
        peerId: String,
        oldChatIds: List<String>,
        newChatId: String,
        newChatTitle: String,
        activePeerIds: Collection<String>,
    ) {
        chatDao.renamePeerChatThread(
            peerId = peerId,
            oldChatIds = oldChatIds,
            newChatId = newChatId,
            newChatTitle = newChatTitle,
            activePeerIds = activePeerIds,
        )
    }

    override suspend fun deleteMessagesForPeer(peerId: String) {
        if (peerId.isNotBlank()) {
            chatDao.deleteMessagesForPeer(peerId)
        }
    }

    override suspend fun deleteMessage(messageId: String) {
        chatDao.deleteMessage(messageId)
    }

    override suspend fun markMessageDeleted(
        messageId: String,
        deletedAt: Long,
        deletedBy: String,
        pendingDeleteSync: Boolean,
    ): Int =
        chatDao.markMessageDeleted(
            messageId = messageId,
            deletedAt = deletedAt,
            deletedBy = deletedBy,
            pendingDeleteSync = pendingDeleteSync,
        )

    override suspend fun getPendingDeleteMessagesForPeer(peerId: String): List<ChatMessageEntity> =
        if (peerId.isBlank()) {
            emptyList()
        } else {
            chatDao.getPendingDeleteMessagesForPeer(peerId).map { it.decryptedForDomain() }
        }

    override suspend fun getAllPendingDeleteMessages(): List<ChatMessageEntity> =
        chatDao.getAllPendingDeleteMessages().map { it.decryptedForDomain() }

    override suspend fun markDeletesSynced(messageIds: List<String>): Int {
        val cleanIds = messageIds.asSequence().map { it.trim() }.filter { it.isNotBlank() }.distinct().toList()
        if (cleanIds.isEmpty()) return 0
        return cleanIds.chunked(SQLITE_IN_CHUNK_SIZE).sumOf { chunk ->
            chatDao.markDeletesSynced(chunk)
        }
    }

    override suspend fun markMessageEdited(
        messageId: String,
        newBody: String,
        editedAt: Long,
        pendingEditSync: Boolean,
    ): Int =
        chatDao.markMessageEdited(
            messageId = messageId,
            newBody = encryptField(newBody),
            editedAt = editedAt,
            pendingEditSync = pendingEditSync,
        )

    override suspend fun getPendingEditMessagesForPeer(peerId: String): List<ChatMessageEntity> =
        if (peerId.isBlank()) {
            emptyList()
        } else {
            chatDao.getPendingEditMessagesForPeer(peerId).map { it.decryptedForDomain() }
        }

    override suspend fun getAllPendingEditMessages(): List<ChatMessageEntity> =
        chatDao.getAllPendingEditMessages().map { it.decryptedForDomain() }

    override suspend fun markEditsSynced(messageIds: List<String>): Int {
        val cleanIds = messageIds.asSequence().map { it.trim() }.filter { it.isNotBlank() }.distinct().toList()
        if (cleanIds.isEmpty()) return 0
        return cleanIds.chunked(SQLITE_IN_CHUNK_SIZE).sumOf { chunk ->
            chatDao.markEditsSynced(chunk)
        }
    }

    override suspend fun deleteChatThread(chatId: String) {
        chatDao.deleteChatThread(chatId)
    }

    override suspend fun clearAllChats() {
        chatDao.clearAllChats()
        platformSynchronized(decryptCacheLock) {
            decryptedFieldCache.clear()
            largeDecryptFieldCache.clear()
        }
    }

    override fun getReactionsForChatFlow(chatId: String): Flow<List<ChatReactionEntity>> =
        chatDao.getReactionsForChatFlow(chatId).map { list -> list.map { it.decryptedForDomain() } }.flowOn(ioDispatcher)

    override suspend fun getReaction(
        messageId: String,
        reactorPeerId: String,
    ): ChatReactionEntity? =
        chatDao.getReaction(messageId, reactorPeerId)?.decryptedForDomain()

    override suspend fun upsertReactionIfNewer(reaction: ChatReactionEntity): Boolean =
        chatDao.upsertReactionIfNewer(reaction.encryptedForStorage())

    override suspend fun getPendingOutgoingReactionsForPeer(peerId: String): List<ChatReactionEntity> =
        if (peerId.isBlank()) {
            emptyList()
        } else {
            chatDao.getPendingOutgoingReactionsForPeer(peerId).map { it.decryptedForDomain() }
        }

    override suspend fun getAllPendingOutgoingReactions(): List<ChatReactionEntity> =
        chatDao.getAllPendingOutgoingReactions().map { it.decryptedForDomain() }

    override suspend fun markReactionsSyncedByEventIds(
        peerId: String,
        eventIds: List<String>,
    ): Int {
        val cleanIds = eventIds.asSequence().map { it.trim() }.filter { it.isNotBlank() }.distinct().toList()
        if (peerId.isBlank() || cleanIds.isEmpty()) return 0
        return cleanIds.chunked(SQLITE_IN_CHUNK_SIZE).sumOf { chunk ->
            chatDao.markReactionsSyncedByEventIds(peerId, chunk)
        }
    }

    override suspend fun getMessagesCount(): Int = chatDao.getMessagesCount()

    override suspend fun getMessagesPageAfter(
        afterTimestamp: Long,
        afterId: String,
        limit: Int,
    ): List<ChatMessageEntity> =
        if (limit <= 0) {
            emptyList()
        } else {
            chatDao.getMessagesPageAfter(afterTimestamp, afterId, limit).map { it.decryptedForDomain() }
        }

    override suspend fun getReactionsCount(): Int = chatDao.getReactionsCount()

    override suspend fun getReactionsPageAfter(
        afterMessageId: String,
        afterReactorPeerId: String,
        limit: Int,
    ): List<ChatReactionEntity> =
        if (limit <= 0) {
            emptyList()
        } else {
            chatDao.getReactionsPageAfter(afterMessageId, afterReactorPeerId, limit).map { it.decryptedForDomain() }
        }

    override suspend fun getModifiedMessagesSince(sinceMs: Long): List<ChatMessageEntity> =
        chatDao.getModifiedMessagesSince(sinceMs).map { it.decryptedForDomain() }

    override suspend fun getReactionsUpdatedSince(sinceMs: Long): List<ChatReactionEntity> =
        chatDao.getReactionsUpdatedSince(sinceMs).map { it.decryptedForDomain() }

    override suspend fun upsertReactionsIfNewer(reactions: List<ChatReactionEntity>): Int {
        if (reactions.isEmpty()) return 0
        return chatDao.upsertReactionsIfNewer(reactions.map { it.encryptedForStorage() })
    }

    private fun ChatMessageEntity.encryptedForStorage(): ChatMessageEntity =
        copy(
            body = encryptField(body),
            payloadJson = encryptField(payloadJson),
            replyToPreview = encryptField(replyToPreview),
        )

    private fun ChatMessageEntity.decryptedForDomain(): ChatMessageEntity =
        copy(
            body = decryptField(body),
            payloadJson = decryptField(payloadJson),
            replyToPreview = decryptField(replyToPreview),
        )

    private fun ChatThreadSummary.decryptedForDomain(): ChatThreadSummary =
        copy(
            lastBody = decryptField(lastBody),
            lastPayloadJson = decryptField(lastPayloadJson),
        )

    private fun ChatReactionEntity.encryptedForStorage(): ChatReactionEntity =
        copy(emoji = encryptField(emoji))

    private fun ChatReactionEntity.decryptedForDomain(): ChatReactionEntity =
        copy(emoji = decryptField(emoji))

    private fun encryptField(value: String): String =
        if (value.isBlank() || DatabaseEncryption.isEncrypted(value)) {
            value
        } else {
            DatabaseEncryption.encrypt(value)
        }

    private fun decryptField(value: String): String =
        if (!DatabaseEncryption.isEncrypted(value)) {
            value
        } else if (value.length <= MAX_CACHED_CIPHERTEXT_CHARS) {
            val cached =
                platformSynchronized(decryptCacheLock) {
                    decryptedFieldCache.remove(value)?.also {
                        decryptedFieldCache[value] = it
                    }
                }
            cached ?: DatabaseEncryption.decrypt(value).also { decrypted ->
                if (decrypted != value) {
                    platformSynchronized(decryptCacheLock) {
                        decryptedFieldCache.remove(value)
                        decryptedFieldCache[value] = decrypted
                        if (decryptedFieldCache.size > DECRYPT_CACHE_CAPACITY) {
                            val oldestKey = decryptedFieldCache.keys.firstOrNull()
                            if (oldestKey != null) decryptedFieldCache.remove(oldestKey)
                        }
                    }
                }
            }
        } else if (value.length <= MAX_LARGE_CACHED_CIPHERTEXT_CHARS) {
            val cached =
                platformSynchronized(decryptCacheLock) {
                    largeDecryptFieldCache.remove(value)?.also {
                        largeDecryptFieldCache[value] = it
                    }
                }
            cached ?: DatabaseEncryption.decrypt(value).also { decrypted ->
                if (decrypted != value) {
                    platformSynchronized(decryptCacheLock) {
                        largeDecryptFieldCache.remove(value)
                        largeDecryptFieldCache[value] = decrypted
                        if (largeDecryptFieldCache.size > LARGE_DECRYPT_CACHE_CAPACITY) {
                            val oldestKey = largeDecryptFieldCache.keys.firstOrNull()
                            if (oldestKey != null) largeDecryptFieldCache.remove(oldestKey)
                        }
                    }
                }
            }
        } else {
            DatabaseEncryption.decrypt(value)
        }

    private fun isCacheMiss(value: String): Boolean {
        if (!DatabaseEncryption.isEncrypted(value)) return false
        return platformSynchronized(decryptCacheLock) {
            when {
                value.length <= MAX_CACHED_CIPHERTEXT_CHARS -> !decryptedFieldCache.containsKey(value)
                value.length <= MAX_LARGE_CACHED_CIPHERTEXT_CHARS -> !largeDecryptFieldCache.containsKey(value)
                else -> true
            }
        }
    }

    private suspend fun <T> decryptBatch(
        items: List<T>,
        needsDecrypt: (T) -> Boolean,
        decrypt: (T) -> T,
    ): List<T> {
        val missIndices =
            if (items.size <= 4) {
                null
            } else {
                buildList {
                    items.forEachIndexed { idx, item ->
                        if (needsDecrypt(item)) add(idx)
                    }
                }.takeIf { it.size >= 4 }
            }
        if (missIndices == null) {
            return items.map(decrypt)
        }
        val missSet = missIndices.toHashSet()
        val out = ArrayList<T>(items.size)
        items.forEachIndexed { idx, item ->
            out.add(if (idx in missSet) item else decrypt(item))
        }
        coroutineScope {
            val semaphore = Semaphore(DECRYPT_CONCURRENCY)
            missIndices
                .map { idx ->
                    async(ioDispatcher) {
                        semaphore.withPermit {
                            idx to decrypt(items[idx])
                        }
                    }
                }.awaitAll()
                .forEach { (idx, decrypted) ->
                    out[idx] = decrypted
                }
        }
        return out
    }

    private val decryptCacheLock = platformCreateSynchronizedLock()
    private val decryptedFieldCache = LinkedHashMap<String, String>(DECRYPT_CACHE_CAPACITY)
    private val largeDecryptFieldCache = LinkedHashMap<String, String>(LARGE_DECRYPT_CACHE_CAPACITY)

    private companion object {
        private const val SQLITE_IN_CHUNK_SIZE = 500
        private const val SEARCH_SCAN_LIMIT = 500
        private const val DECRYPT_CONCURRENCY = 4
        private const val DECRYPT_CACHE_CAPACITY = 2_048
        private const val MAX_CACHED_CIPHERTEXT_CHARS = 8_192
        private const val LARGE_DECRYPT_CACHE_CAPACITY = 64
        private const val MAX_LARGE_CACHED_CIPHERTEXT_CHARS = 65_536
    }
}
