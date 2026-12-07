package dev.zophop.data

import androidx.room.Entity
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
    val timestamp: Long = System.currentTimeMillis(),
    val targetPeerId: String = "",
    val deliveryStatus: String = ChatDeliveryStatus.DELIVERED,
    val errorMessage: String = "",
    val retryAttemptCount: Int = 0,
    val nextRetryAtMs: Long = 0L,
    val queueDeadlineMs: Long = 0L,
    val preconditionIdsJson: String = "",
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
)
