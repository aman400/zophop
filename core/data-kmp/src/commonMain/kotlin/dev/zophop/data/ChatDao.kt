package dev.zophop.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ChatMessageEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessageIfAbsent(message: ChatMessageEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMessagesIfAbsent(messages: List<ChatMessageEntity>): List<Long>

    @Query(
        """
        SELECT m.chatId AS chatId,
               m.chatTitle AS chatTitle,
               m.sender AS lastSender,
               m.body AS lastBody,
               m.topic AS lastTopic,
               m.sourceType AS lastSourceType,
               m.workflowName AS lastWorkflowName,
               m.timestamp AS lastTimestamp,
               agg.messageCount AS messageCount,
               agg.unreadCount AS unreadCount,
               m.direction AS lastDirection,
               m.deliveryStatus AS lastDeliveryStatus,
               m.executionId AS lastExecutionId,
               m.messageType AS lastMessageType,
               m.payloadJson AS lastPayloadJson,
               m.isDeleted AS lastIsDeleted
        FROM chat_messages m
        INNER JOIN (
            SELECT chatId,
                   MAX(timestamp) AS maxTs,
                   COUNT(*) AS messageCount,
                   SUM(CASE WHEN isRead = 0 THEN 1 ELSE 0 END) AS unreadCount
            FROM chat_messages
            GROUP BY chatId
        ) agg ON m.chatId = agg.chatId AND m.timestamp = agg.maxTs
        WHERE m.id = (
            SELECT m2.id FROM chat_messages m2
            WHERE m2.chatId = m.chatId AND m2.timestamp = agg.maxTs
            ORDER BY m2.rowid DESC
            LIMIT 1
        )
        ORDER BY m.timestamp DESC
        """,
    )
    fun getChatThreadsFlow(): Flow<List<ChatThreadSummary>>

    @Query("SELECT * FROM chat_messages WHERE chatId = :chatId ORDER BY timestamp ASC, rowid ASC")
    fun getMessagesForChatFlow(chatId: String): Flow<List<ChatMessageEntity>>

    @Query(
        """
        SELECT * FROM (
            SELECT * FROM chat_messages
            WHERE chatId = :chatId
            ORDER BY timestamp DESC
            LIMIT :limit
        ) ORDER BY timestamp ASC
        """,
    )
    fun getRecentMessagesForChatFlow(chatId: String, limit: Int): Flow<List<ChatMessageEntity>>

    @Query("SELECT COUNT(*) FROM chat_messages WHERE chatId = :chatId")
    fun getMessageCountForChatFlow(chatId: String): Flow<Int>

    @Query(
        """
        SELECT * FROM chat_messages
        WHERE isDeleted = 0
          AND (body LIKE :likePattern ESCAPE '\'
           OR sender LIKE :likePattern ESCAPE '\'
           OR chatTitle LIKE :likePattern ESCAPE '\'
           OR topic LIKE :likePattern ESCAPE '\')
        ORDER BY timestamp DESC, rowid DESC
        LIMIT :limit
        """,
    )
    fun searchMessagesFlow(
        likePattern: String,
        limit: Int = 100,
    ): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages ORDER BY timestamp DESC, rowid DESC LIMIT :scanLimit")
    fun getRecentMessagesForSearchFlow(scanLimit: Int = 500): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE id = :messageId LIMIT 1")
    suspend fun getMessageById(messageId: String): ChatMessageEntity?

    @Query("SELECT * FROM chat_messages WHERE id IN (:messageIds)")
    suspend fun getMessagesByIds(messageIds: List<String>): List<ChatMessageEntity>

    @Query("SELECT * FROM chat_messages WHERE direction = 'OUTGOING' AND deliveryStatus = 'PENDING' ORDER BY timestamp ASC, rowid ASC")
    suspend fun getPendingOutgoingMessages(): List<ChatMessageEntity>

    @Query(
        """
        SELECT * FROM chat_messages
        WHERE direction = 'OUTGOING' AND deliveryStatus IN ('PENDING', 'QUEUED')
        ORDER BY timestamp ASC, rowid ASC
        """,
    )
    suspend fun getRetryableOutgoingMessages(): List<ChatMessageEntity>

    @Query(
        """
        SELECT * FROM chat_messages
        WHERE direction = 'OUTGOING' AND targetPeerId = :peerId AND deliveryStatus IN ('PENDING', 'QUEUED')
        ORDER BY timestamp ASC, rowid ASC
        """,
    )
    suspend fun getQueuedOutgoingMessagesForPeer(peerId: String): List<ChatMessageEntity>

    @Query(
        """
        SELECT COUNT(*) FROM chat_messages
        WHERE direction = 'OUTGOING' AND targetPeerId = :peerId AND deliveryStatus IN ('PENDING', 'QUEUED')
        """,
    )
    suspend fun countQueuedOutgoingMessagesForPeer(peerId: String): Int

    @Query(
        """
        SELECT COUNT(*) FROM chat_messages
        WHERE chatId = :chatId AND direction = 'OUTGOING' AND deliveryStatus = 'QUEUED'
        """,
    )
    fun getQueuedCountForChatFlow(chatId: String): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM chat_messages
        WHERE direction = 'OUTGOING' AND deliveryStatus = 'QUEUED'
        """,
    )
    fun getQueuedOutgoingCountFlow(): Flow<Int>

    @Query(
        """
        SELECT * FROM chat_messages
        WHERE chatId = :chatId AND isRead = 0 AND direction = 'INCOMING' AND targetPeerId != ''
        ORDER BY timestamp ASC
        """,
    )
    suspend fun getUnreadIncomingP2pMessagesForChat(chatId: String): List<ChatMessageEntity>

    @Query(
        """
        SELECT * FROM chat_messages
        WHERE chatId = :chatId AND isRead = 0
        ORDER BY timestamp DESC, rowid DESC
        LIMIT :limit
        """,
    )
    suspend fun getRecentUnreadMessagesDesc(
        chatId: String,
        limit: Int = 10,
    ): List<ChatMessageEntity>

    @Query("SELECT COUNT(*) FROM chat_messages WHERE isRead = 0")
    fun getUnreadCountFlow(): Flow<Int>

    @Query("SELECT * FROM chat_messages WHERE chatId = :chatId AND isPinned = 1 AND isDeleted = 0 ORDER BY pinnedAt DESC LIMIT 1")
    fun getPinnedMessageForChatFlow(chatId: String): Flow<ChatMessageEntity?>

    @Query("SELECT * FROM chat_messages WHERE chatId = :chatId AND isStarred = 1 AND isDeleted = 0 ORDER BY timestamp DESC")
    fun getStarredMessagesForChatFlow(chatId: String): Flow<List<ChatMessageEntity>>

    @Query("SELECT * FROM chat_messages WHERE isStarred = 1 AND isDeleted = 0 ORDER BY timestamp DESC")
    fun getAllStarredMessagesFlow(): Flow<List<ChatMessageEntity>>

    @Query("UPDATE chat_messages SET isPinned = CASE WHEN isPinned = 1 THEN 0 ELSE 1 END, pinnedAt = :now WHERE id = :messageId")
    suspend fun togglePinnedStatus(
        messageId: String,
        now: Long = currentEpochMillis(),
    )

    @Query("UPDATE chat_messages SET isStarred = CASE WHEN isStarred = 1 THEN 0 ELSE 1 END WHERE id = :messageId")
    suspend fun toggleStarredStatus(
        messageId: String,
    )

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessages(messages: List<ChatMessageEntity>)

    @Query("UPDATE chat_messages SET deliveryStatus = :status WHERE id IN (:ids)")
    suspend fun updateDeliveryStatusForIds(
        ids: List<String>,
        status: String,
    )

    @Query("UPDATE chat_messages SET deliveryStatus = :status, errorMessage = :errorMessage WHERE id = :messageId")
    suspend fun updateDeliveryStatus(
        messageId: String,
        status: String,
        errorMessage: String = "",
    )

    @Query("UPDATE chat_messages SET payloadJson = :payloadJson WHERE id = :messageId")
    suspend fun updatePayloadJson(
        messageId: String,
        payloadJson: String,
    )

    @Query(
        "SELECT * FROM chat_messages WHERE chatId = :chatId AND messageType = 'LOCATION' ORDER BY timestamp DESC LIMIT 50",
    )
    suspend fun getLocationMessagesForChat(chatId: String): List<ChatMessageEntity>

    @Query(
        "SELECT * FROM chat_messages WHERE messageType = 'LOCATION' AND isDeleted = 0 ORDER BY timestamp DESC LIMIT 100",
    )
    suspend fun getRecentLocationMessages(): List<ChatMessageEntity>

    @Query("UPDATE chat_messages SET queueDeadlineMs = :queueDeadlineMs, preconditionIdsJson = :preconditionIdsJson WHERE id = :messageId")
    suspend fun updateQueueMetadata(
        messageId: String,
        queueDeadlineMs: Long,
        preconditionIdsJson: String,
    )

    @Query(
        """
        UPDATE chat_messages
        SET deliveryStatus = :status,
            errorMessage = :errorMessage,
            retryAttemptCount = :retryAttemptCount,
            nextRetryAtMs = :nextRetryAtMs,
            queueDeadlineMs = :queueDeadlineMs
        WHERE id = :messageId
        """,
    )
    suspend fun updateQueueState(
        messageId: String,
        status: String,
        errorMessage: String,
        retryAttemptCount: Int,
        nextRetryAtMs: Long,
        queueDeadlineMs: Long,
    )

    @Query(
        """
        UPDATE chat_messages
        SET deliveryStatus = 'DELIVERED', errorMessage = '', nextRetryAtMs = 0
        WHERE targetPeerId = :peerId AND id IN (:messageIds) AND direction = 'OUTGOING' AND deliveryStatus != 'READ'
        """,
    )
    suspend fun markPeerMessagesDelivered(
        peerId: String,
        messageIds: List<String>,
    ): Int

    @Query("UPDATE chat_messages SET deliveryStatus = 'READ' WHERE id IN (:messageIds) AND direction = 'OUTGOING'")
    suspend fun markMessagesAsReadReceipt(messageIds: List<String>): Int

    @Query(
        """
        UPDATE chat_messages
        SET pendingReadReceiptSync = 1
        WHERE id IN (:messageIds) AND direction = 'INCOMING' AND targetPeerId != ''
        """,
    )
    suspend fun markReadReceiptPending(messageIds: List<String>): Int

    @Query(
        """
        SELECT * FROM chat_messages
        WHERE direction = 'INCOMING' AND targetPeerId != '' AND isRead = 1 AND pendingReadReceiptSync = 1
        ORDER BY timestamp ASC
        """,
    )
    suspend fun getPendingReadReceiptMessages(): List<ChatMessageEntity>

    @Query(
        """
        SELECT * FROM chat_messages
        WHERE direction = 'INCOMING' AND targetPeerId = :peerId AND isRead = 1 AND pendingReadReceiptSync = 1
        ORDER BY timestamp ASC
        """,
    )
    suspend fun getPendingReadReceiptMessagesForPeer(peerId: String): List<ChatMessageEntity>

    @Query(
        """
        UPDATE chat_messages
        SET pendingReadReceiptSync = 0
        WHERE id IN (:messageIds)
        """,
    )
    suspend fun markReadReceiptsSynced(messageIds: List<String>): Int

    @Query("UPDATE chat_messages SET isRead = 1 WHERE chatId = :chatId AND isRead = 0")
    suspend fun markChatAsRead(chatId: String)

    @Query("UPDATE chat_messages SET isRead = 1 WHERE isRead = 0")
    suspend fun markAllChatsAsRead()

    @Query("SELECT chatId FROM chat_messages WHERE targetPeerId = :peerId ORDER BY timestamp DESC, rowid DESC LIMIT 1")
    suspend fun getChatIdForPeer(peerId: String): String?

    @Query("SELECT DISTINCT chatId FROM chat_messages WHERE targetPeerId = :peerId")
    suspend fun getDistinctChatIdsForPeer(peerId: String): List<String>

    @Query("SELECT DISTINCT chatId FROM chat_messages WHERE chatId IN (:candidateChatIds)")
    suspend fun findExistingChatIds(candidateChatIds: List<String>): List<String>

    @Query("SELECT targetPeerId FROM chat_messages WHERE chatId = :chatId AND targetPeerId != '' ORDER BY timestamp DESC, rowid DESC LIMIT 1")
    suspend fun getPeerIdForChat(chatId: String): String?

    @Query("SELECT DISTINCT targetPeerId FROM chat_messages WHERE chatId IN (:chatIds) AND targetPeerId != ''")
    suspend fun getDistinctPeerIdsInChats(chatIds: List<String>): List<String>

    @Query("UPDATE chat_messages SET chatId = :newChatId, chatTitle = :newChatTitle WHERE targetPeerId = :peerId")
    suspend fun updateChatMetadataByPeerId(
        peerId: String,
        newChatId: String,
        newChatTitle: String,
    )

    @Query(
        """
        UPDATE chat_messages
        SET chatId = :newChatId, chatTitle = :newChatTitle, targetPeerId = :newPeerId
        WHERE chatId = :oldChatId AND targetPeerId = :oldPeerId
        """,
    )
    suspend fun migratePeerChatMetadataByOldPeerId(
        oldChatId: String,
        oldPeerId: String,
        newPeerId: String,
        newChatId: String,
        newChatTitle: String,
    )

    @Query("UPDATE chat_messages SET chatId = :newChatId, chatTitle = :newChatTitle WHERE chatId = :oldChatId AND targetPeerId = ''")
    suspend fun updateUntargetedChatMetadataByChatId(
        oldChatId: String,
        newChatId: String,
        newChatTitle: String,
    )

    @Query(
        """
        UPDATE chat_messages SET sender = :newSender
        WHERE targetPeerId = :peerId AND direction = 'INCOMING' AND sourceType = 'P2P'
        """,
    )
    suspend fun updateIncomingP2pSenderByPeerId(
        peerId: String,
        newSender: String,
    )

    @Query(
        """
        UPDATE chat_messages SET sender = :newSender
        WHERE chatId = :chatId AND targetPeerId = :peerId AND direction = 'INCOMING' AND sourceType = 'P2P'
        """,
    )
    suspend fun updateIncomingP2pSenderInChat(
        chatId: String,
        peerId: String,
        newSender: String,
    )

    @Transaction
    suspend fun renamePeerChatThread(
        peerId: String,
        oldChatIds: List<String>,
        newChatId: String,
        newChatTitle: String,
        activePeerIds: Collection<String> = emptyList(),
    ) {
        if (peerId.isNotBlank()) {
            updateChatMetadataByPeerId(
                peerId = peerId,
                newChatId = newChatId,
                newChatTitle = newChatTitle,
            )
            updateIncomingP2pSenderByPeerId(
                peerId = peerId,
                newSender = newChatTitle,
            )
            updateReactionChatIdByPeerId(
                peerId = peerId,
                newChatId = newChatId,
            )
        }
        val distinctOldChatIds = oldChatIds.filter { it.isNotBlank() }.distinct()
        distinctOldChatIds.forEach { oldId ->
            updateUntargetedChatMetadataByChatId(
                oldChatId = oldId,
                newChatId = newChatId,
                newChatTitle = newChatTitle,
            )
        }
        val scopeChatIds = (distinctOldChatIds + newChatId).filter { it.isNotBlank() }.distinct()
        if (peerId.isNotBlank() && scopeChatIds.isNotEmpty()) {
            migrateOrphanedPeersInChats(
                scopeChatIds = scopeChatIds,
                newPeerId = peerId,
                newChatId = newChatId,
                newChatTitle = newChatTitle,
                activePeerIds = activePeerIds,
            )
        }
    }

    private suspend fun migrateOrphanedPeersInChats(
        scopeChatIds: List<String>,
        newPeerId: String,
        newChatId: String,
        newChatTitle: String,
        activePeerIds: Collection<String>,
    ) {
        val activePeerSet =
            activePeerIds
                .asSequence()
                .map { it.trim().lowercase() }
                .filter { it.isNotBlank() }
                .toSet()
        val normalizedNewPeerId = newPeerId.trim().lowercase()
        val orphanedPeerIds =
            getDistinctPeerIdsInChats(scopeChatIds)
                .filter { candidatePeerId ->
                    val normalized = candidatePeerId.trim().lowercase()
                    normalized.isNotBlank() &&
                        normalized != normalizedNewPeerId &&
                        normalized !in activePeerSet
                }
        if (orphanedPeerIds.isEmpty()) return
        for (oldId in scopeChatIds) {
            for (orphanPeerId in orphanedPeerIds) {
                migratePeerChatMetadataByOldPeerId(
                    oldChatId = oldId,
                    oldPeerId = orphanPeerId,
                    newPeerId = newPeerId,
                    newChatId = newChatId,
                    newChatTitle = newChatTitle,
                )
            }
        }
        updateIncomingP2pSenderInChat(
            chatId = newChatId,
            peerId = newPeerId,
            newSender = newChatTitle,
        )
    }

    @Query("DELETE FROM chat_messages WHERE targetPeerId = :peerId")
    suspend fun deleteMessagesForPeer(peerId: String)

    @Query("DELETE FROM chat_messages WHERE id = :messageId")
    suspend fun deleteMessage(messageId: String)

    @Query("DELETE FROM chat_message_reactions WHERE messageId = :messageId")
    suspend fun deleteReactionsForMessage(messageId: String)

    @Query(
        """
        UPDATE chat_messages
        SET isDeleted = 1,
            deletedAt = :deletedAt,
            deletedBy = :deletedBy,
            pendingDeleteSync = :pendingDeleteSync,
            isEdited = 0,
            editedAt = 0,
            pendingEditSync = 0,
            body = '',
            payloadJson = '',
            messageType = 'TEXT',
            replyToMessageId = '',
            replyToSender = '',
            replyToPreview = '',
            replyToType = '',
            isRead = 1,
            deliveryStatus = CASE
                WHEN direction = 'OUTGOING' AND deliveryStatus IN ('PENDING', 'QUEUED') THEN 'SENT'
                ELSE deliveryStatus
            END,
            nextRetryAtMs = 0,
            errorMessage = ''
        WHERE id = :messageId
        """,
    )
    suspend fun markMessageDeletedRow(
        messageId: String,
        deletedAt: Long,
        deletedBy: String,
        pendingDeleteSync: Boolean,
    ): Int

    @Transaction
    suspend fun markMessageDeleted(
        messageId: String,
        deletedAt: Long,
        deletedBy: String,
        pendingDeleteSync: Boolean,
    ): Int {
        deleteReactionsForMessage(messageId)
        return markMessageDeletedRow(
            messageId = messageId,
            deletedAt = deletedAt,
            deletedBy = deletedBy,
            pendingDeleteSync = pendingDeleteSync,
        )
    }

    @Query(
        """
        SELECT * FROM chat_messages
        WHERE isDeleted = 1 AND pendingDeleteSync = 1 AND targetPeerId = :peerId
        ORDER BY deletedAt ASC
        """,
    )
    suspend fun getPendingDeleteMessagesForPeer(peerId: String): List<ChatMessageEntity>

    @Query(
        """
        SELECT * FROM chat_messages
        WHERE isDeleted = 1 AND pendingDeleteSync = 1
        ORDER BY deletedAt ASC
        """,
    )
    suspend fun getAllPendingDeleteMessages(): List<ChatMessageEntity>

    @Query(
        """
        UPDATE chat_messages
        SET pendingDeleteSync = 0
        WHERE id IN (:messageIds)
        """,
    )
    suspend fun markDeletesSynced(messageIds: List<String>): Int

    @Query(
        """
        UPDATE chat_messages
        SET body = :newBody,
            isEdited = 1,
            editedAt = :editedAt,
            pendingEditSync = :pendingEditSync
        WHERE id = :messageId
          AND isDeleted = 0
          AND messageType = 'TEXT'
        """,
    )
    suspend fun markMessageEdited(
        messageId: String,
        newBody: String,
        editedAt: Long,
        pendingEditSync: Boolean,
    ): Int

    @Query(
        """
        SELECT * FROM chat_messages
        WHERE isEdited = 1 AND isDeleted = 0 AND pendingEditSync = 1 AND targetPeerId = :peerId
        ORDER BY editedAt ASC
        """,
    )
    suspend fun getPendingEditMessagesForPeer(peerId: String): List<ChatMessageEntity>

    @Query(
        """
        SELECT * FROM chat_messages
        WHERE isEdited = 1 AND isDeleted = 0 AND pendingEditSync = 1
        ORDER BY editedAt ASC
        """,
    )
    suspend fun getAllPendingEditMessages(): List<ChatMessageEntity>

    @Query(
        """
        UPDATE chat_messages
        SET pendingEditSync = 0
        WHERE id IN (:messageIds)
        """,
    )
    suspend fun markEditsSynced(messageIds: List<String>): Int

    @Query("DELETE FROM chat_messages WHERE chatId = :chatId")
    suspend fun deleteChatThread(chatId: String)

    @Query("DELETE FROM chat_messages")
    suspend fun clearAllChats()

    @Query("SELECT COUNT(*) FROM chat_messages")
    suspend fun getMessagesCount(): Int

    @Query(
        """
        SELECT * FROM chat_messages
        WHERE timestamp > :afterTimestamp
           OR (timestamp = :afterTimestamp AND id > :afterId)
        ORDER BY timestamp ASC, id ASC
        LIMIT :limit
        """,
    )
    suspend fun getMessagesPageAfter(
        afterTimestamp: Long,
        afterId: String,
        limit: Int,
    ): List<ChatMessageEntity>

    @Query("SELECT COUNT(*) FROM chat_message_reactions")
    suspend fun getReactionsCount(): Int

    @Query(
        """
        SELECT * FROM chat_message_reactions
        WHERE messageId > :afterMessageId
           OR (messageId = :afterMessageId AND reactorPeerId > :afterReactorPeerId)
        ORDER BY messageId ASC, reactorPeerId ASC
        LIMIT :limit
        """,
    )
    suspend fun getReactionsPageAfter(
        afterMessageId: String,
        afterReactorPeerId: String,
        limit: Int,
    ): List<ChatReactionEntity>

    @Query(
        """
        SELECT * FROM chat_messages
        WHERE editedAt > :sinceMs OR deletedAt > :sinceMs
        ORDER BY timestamp ASC, id ASC
        """,
    )
    suspend fun getModifiedMessagesSince(sinceMs: Long): List<ChatMessageEntity>

    @Query(
        """
        SELECT * FROM chat_message_reactions
        WHERE updatedAt > :sinceMs
        ORDER BY updatedAt ASC, messageId ASC, reactorPeerId ASC
        """,
    )
    suspend fun getReactionsUpdatedSince(sinceMs: Long): List<ChatReactionEntity>

    @Transaction
    suspend fun upsertReactionsIfNewer(reactions: List<ChatReactionEntity>): Int {
        var applied = 0
        for (reaction in reactions) {
            if (upsertReactionIfNewer(reaction)) {
                applied++
            }
        }
        return applied
    }

    @Query(
        """
        SELECT * FROM chat_message_reactions
        WHERE chatId = :chatId AND isRemoved = 0
        ORDER BY updatedAt ASC
        """,
    )
    fun getReactionsForChatFlow(chatId: String): Flow<List<ChatReactionEntity>>

    @Query("SELECT * FROM chat_message_reactions WHERE messageId = :messageId AND reactorPeerId = :reactorPeerId LIMIT 1")
    suspend fun getReaction(
        messageId: String,
        reactorPeerId: String,
    ): ChatReactionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReaction(reaction: ChatReactionEntity)

    @Transaction
    suspend fun upsertReactionIfNewer(reaction: ChatReactionEntity): Boolean {
        val existing = getReaction(reaction.messageId, reaction.reactorPeerId)
        if (existing != null && reaction.updatedAt < existing.updatedAt) {
            return false
        }
        upsertReaction(reaction)
        return true
    }

    @Query(
        """
        SELECT * FROM chat_message_reactions
        WHERE pendingSync = 1 AND targetPeerId = :peerId
        ORDER BY updatedAt ASC
        """,
    )
    suspend fun getPendingOutgoingReactionsForPeer(peerId: String): List<ChatReactionEntity>

    @Query("SELECT * FROM chat_message_reactions WHERE pendingSync = 1 ORDER BY updatedAt ASC")
    suspend fun getAllPendingOutgoingReactions(): List<ChatReactionEntity>

    @Query(
        """
        UPDATE chat_message_reactions
        SET pendingSync = 0
        WHERE targetPeerId = :peerId AND lastEventId IN (:eventIds)
        """,
    )
    suspend fun markReactionsSyncedByEventIds(
        peerId: String,
        eventIds: List<String>,
    ): Int

    @Query("UPDATE chat_message_reactions SET chatId = :newChatId WHERE targetPeerId = :peerId")
    suspend fun updateReactionChatIdByPeerId(
        peerId: String,
        newChatId: String,
    )
}
