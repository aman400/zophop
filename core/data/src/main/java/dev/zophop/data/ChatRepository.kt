package dev.zophop.data

import android.content.Context
import kotlinx.coroutines.flow.Flow

interface ChatRepository {
    suspend fun saveMessage(message: ChatMessageEntity)

    suspend fun saveMessageIfAbsent(message: ChatMessageEntity): Boolean {
        if (getMessageById(message.id) != null) return false
        saveMessage(message)
        return true
    }

    fun getChatThreadsFlow(): Flow<List<ChatThreadSummary>>

    fun getMessagesForChatFlow(chatId: String): Flow<List<ChatMessageEntity>>

    fun searchMessages(
        query: String,
        limit: Int = 100,
    ): Flow<List<ChatMessageEntity>> = kotlinx.coroutines.flow.flowOf(emptyList())

    suspend fun getMessageById(messageId: String): ChatMessageEntity? = null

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

    suspend fun deleteChatThread(chatId: String)

    suspend fun clearAllChats()

    companion object {
        fun fromContext(context: Context): ChatRepository =
            RoomChatRepository(AppDatabase.getInstance(context).chatDao())
    }
}

class RoomChatRepository(
    private val chatDao: ChatDao,
) : ChatRepository {
    override suspend fun saveMessage(message: ChatMessageEntity) {
        chatDao.insertMessage(message)
    }

    override suspend fun saveMessageIfAbsent(message: ChatMessageEntity): Boolean =
        chatDao.insertMessageIfAbsent(message) != -1L

    override fun getChatThreadsFlow(): Flow<List<ChatThreadSummary>> = chatDao.getChatThreadsFlow()

    override fun getMessagesForChatFlow(chatId: String): Flow<List<ChatMessageEntity>> =
        chatDao.getMessagesForChatFlow(chatId)

    override fun searchMessages(
        query: String,
        limit: Int,
    ): Flow<List<ChatMessageEntity>> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return kotlinx.coroutines.flow.flowOf(emptyList())
        val escaped =
            trimmed
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_")
        return chatDao.searchMessagesFlow(likePattern = "%$escaped%", limit = limit)
    }

    override suspend fun getMessageById(messageId: String): ChatMessageEntity? =
        chatDao.getMessageById(messageId)

    override suspend fun getPendingOutgoingMessages(): List<ChatMessageEntity> =
        chatDao.getPendingOutgoingMessages()

    override suspend fun getRetryableOutgoingMessages(): List<ChatMessageEntity> =
        chatDao.getRetryableOutgoingMessages()

    override suspend fun getQueuedOutgoingMessagesForPeer(peerId: String): List<ChatMessageEntity> =
        if (peerId.isBlank()) emptyList() else chatDao.getQueuedOutgoingMessagesForPeer(peerId)

    override suspend fun countQueuedOutgoingMessagesForPeer(peerId: String): Int =
        if (peerId.isBlank()) 0 else chatDao.countQueuedOutgoingMessagesForPeer(peerId)

    override fun getQueuedCountForChatFlow(chatId: String): Flow<Int> =
        chatDao.getQueuedCountForChatFlow(chatId)

    override fun getQueuedOutgoingCountFlow(): Flow<Int> =
        chatDao.getQueuedOutgoingCountFlow()

    override suspend fun getUnreadIncomingP2pMessagesForChat(chatId: String): List<ChatMessageEntity> =
        chatDao.getUnreadIncomingP2pMessagesForChat(chatId)

    override suspend fun updateDeliveryStatus(
        messageId: String,
        status: String,
        errorMessage: String,
    ) {
        chatDao.updateDeliveryStatus(messageId, status, errorMessage)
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

    override suspend fun getUnreadMessagesForChat(
        chatId: String,
        limit: Int,
    ): List<ChatMessageEntity> = chatDao.getRecentUnreadMessagesDesc(chatId, limit).asReversed()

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

    override suspend fun deleteChatThread(chatId: String) {
        chatDao.deleteChatThread(chatId)
    }

    override suspend fun clearAllChats() {
        chatDao.clearAllChats()
    }

    private companion object {
        private const val SQLITE_IN_CHUNK_SIZE = 500
    }
}
