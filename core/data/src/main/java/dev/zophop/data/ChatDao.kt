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
               m.executionId AS lastExecutionId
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
        SELECT * FROM chat_messages
        WHERE body LIKE :likePattern ESCAPE '\'
           OR sender LIKE :likePattern ESCAPE '\'
           OR chatTitle LIKE :likePattern ESCAPE '\'
           OR topic LIKE :likePattern ESCAPE '\'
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

    @Query("UPDATE chat_messages SET deliveryStatus = :status, errorMessage = :errorMessage WHERE id = :messageId")
    suspend fun updateDeliveryStatus(
        messageId: String,
        status: String,
        errorMessage: String = "",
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

    @Query("DELETE FROM chat_messages WHERE chatId = :chatId")
    suspend fun deleteChatThread(chatId: String)

    @Query("DELETE FROM chat_messages")
    suspend fun clearAllChats()
}
