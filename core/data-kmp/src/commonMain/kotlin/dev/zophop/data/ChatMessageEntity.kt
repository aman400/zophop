package dev.zophop.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import dev.zophop.domain.model.generateShortWorkflowId

object ChatDirection {
    const val INCOMING = "INCOMING"
    const val OUTGOING = "OUTGOING"
}

object ChatDeliveryStatus {
    const val PENDING = "PENDING"
    const val QUEUED = "QUEUED"
    const val SENT = "SENT"
    const val DELIVERED = "DELIVERED"
    const val READ = "READ"
    const val FAILED = "FAILED"
}

@Entity(
    tableName = "chat_messages",
    indices = [
        Index(value = ["chatId", "timestamp"]),
        Index(value = ["timestamp"]),
    ],
)
data class ChatMessageEntity(
    @PrimaryKey val id: String = generateShortWorkflowId(12),
    val chatId: String,
    val chatTitle: String,
    val sender: String,
    val body: String,
    val topic: String = "",
    val workflowId: String = "",
    val workflowName: String = "",
    val executionId: String = "",
    val nodeId: String = "",
    val sourceType: String = "WORKFLOW",
    val direction: String = ChatDirection.INCOMING,
    val isRead: Boolean = false,
    val timestamp: Long = currentEpochMillis(),
    val targetPeerId: String = "",
    val deliveryStatus: String = ChatDeliveryStatus.DELIVERED,
    val errorMessage: String = "",
    val retryAttemptCount: Int = 0,
    val nextRetryAtMs: Long = 0L,
    val queueDeadlineMs: Long = 0L,
    val preconditionIdsJson: String = "",
    val messageType: String = ChatMessageType.TEXT,
    val payloadJson: String = "",
    val replyToMessageId: String = "",
    val replyToSender: String = "",
    val replyToPreview: String = "",
    val replyToType: String = "",
    val isDeleted: Boolean = false,
    val deletedAt: Long = 0L,
    val deletedBy: String = "",
    val pendingDeleteSync: Boolean = false,
    val isPinned: Boolean = false,
    val pinnedAt: Long = 0L,
    val isStarred: Boolean = false,
    val isEdited: Boolean = false,
    val editedAt: Long = 0L,
    val pendingEditSync: Boolean = false,
    val pendingReadReceiptSync: Boolean = false,
)

@Entity(
    tableName = "chat_message_reactions",
    primaryKeys = ["messageId", "reactorPeerId"],
    foreignKeys = [
        ForeignKey(
            entity = ChatMessageEntity::class,
            parentColumns = ["id"],
            childColumns = ["messageId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["chatId"]),
    ],
)
data class ChatReactionEntity(
    val messageId: String,
    val chatId: String,
    val reactorPeerId: String,
    val reactorName: String,
    val emoji: String,
    val isRemoved: Boolean = false,
    val updatedAt: Long = currentEpochMillis(),
    val pendingSync: Boolean = false,
    val lastEventId: String = "",
    val targetPeerId: String = "",
)

data class ChatThreadSummary(
    val chatId: String,
    val chatTitle: String,
    val lastSender: String,
    val lastBody: String,
    val lastTopic: String,
    val lastSourceType: String,
    val lastWorkflowName: String,
    val lastTimestamp: Long,
    val messageCount: Int,
    val unreadCount: Int,
    val lastDirection: String = ChatDirection.INCOMING,
    val lastDeliveryStatus: String = ChatDeliveryStatus.DELIVERED,
    val lastExecutionId: String = "",
    val lastMessageType: String = ChatMessageType.TEXT,
    val lastPayloadJson: String = "",
    val lastIsDeleted: Boolean = false,
)
