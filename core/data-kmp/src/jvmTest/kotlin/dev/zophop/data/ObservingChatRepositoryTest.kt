package dev.zophop.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ObservingChatRepositoryTest {
    private class FakeChatRepository : ChatRepository {
        val savedIds = mutableSetOf<String>()
        val deletedIds = mutableSetOf<String>()

        override suspend fun saveMessage(message: ChatMessageEntity) {
            savedIds.add(message.id)
        }

        override suspend fun saveMessageIfAbsent(message: ChatMessageEntity): Boolean =
            savedIds.add(message.id)

        override suspend fun saveMessagesIfAbsent(messages: List<ChatMessageEntity>): List<ChatMessageEntity> =
            messages.filter { savedIds.add(it.id) }

        override fun getChatThreadsFlow(): Flow<List<ChatThreadSummary>> = flowOf(emptyList())

        override fun getMessagesForChatFlow(chatId: String): Flow<List<ChatMessageEntity>> = flowOf(emptyList())

        override fun getUnreadCountFlow(): Flow<Int> = flowOf(0)

        override suspend fun getUnreadMessagesForChat(
            chatId: String,
            limit: Int,
        ): List<ChatMessageEntity> = emptyList()

        override suspend fun markChatAsRead(chatId: String) {}

        override suspend fun markAllChatsAsRead() {}

        override suspend fun deleteMessage(messageId: String) {
            deletedIds.add(messageId)
        }

        override suspend fun markMessageDeleted(
            messageId: String,
            deletedAt: Long,
            deletedBy: String,
            pendingDeleteSync: Boolean,
        ): Int = if (deletedIds.add(messageId)) 1 else 0

        override suspend fun markPeerMessagesDelivered(
            peerId: String,
            messageIds: List<String>,
        ): Int = messageIds.size

        override suspend fun markMessagesAsReadReceipt(messageIds: List<String>): Int = messageIds.size

        override suspend fun upsertReactionIfNewer(reaction: ChatReactionEntity): Boolean = !reaction.emoji.isBlank()

        override suspend fun deleteChatThread(chatId: String) {}

        override suspend fun clearAllChats() {}
    }

    @Test
    fun emitsEveryCommittedMutationOnceAndSkipsDuplicates() =
        runTest {
            val events = mutableListOf<String>()
            val listener =
                object : ChatMutationListener {
                    override suspend fun onMessagesSaved(messages: List<ChatMessageEntity>) {
                        events.add("saved:${messages.joinToString(",") { it.id }}")
                    }

                    override suspend fun onMessageStatusChanged(messageIds: List<String>) {
                        events.add("status:${messageIds.joinToString(",")}")
                    }

                    override suspend fun onMessageUpdated(messageId: String) {
                        events.add("updated:$messageId")
                    }

                    override suspend fun onMessageDeleted(messageId: String) {
                        events.add("deleted:$messageId")
                    }

                    override suspend fun onMessagePinChanged(messageId: String) {
                        events.add("pin:$messageId")
                    }

                    override suspend fun onMessageStarChanged(messageId: String) {
                        events.add("star:$messageId")
                    }

                    override suspend fun onChatMarkedRead(chatId: String) {
                        events.add("read:$chatId")
                    }

                    override suspend fun onReactionUpserted(reaction: ChatReactionEntity) {
                        events.add("react:${reaction.messageId}:${reaction.emoji}")
                    }
                }

            val repo = ObservingChatRepository(FakeChatRepository(), listenerProvider = { listener })
            val msg1 = ChatMessageEntity(id = "m1", chatId = "p2p:p1", chatTitle = "Peer", sender = "You", body = "Hi")
            val msg2 = ChatMessageEntity(id = "m2", chatId = "p2p:p1", chatTitle = "Peer", sender = "Peer", body = "Yo")

            repo.saveMessage(msg1)
            assertTrue(!repo.saveMessageIfAbsent(msg1)) // duplicate skipped!
            assertTrue(repo.saveMessageIfAbsent(msg2))
            repo.updateDeliveryStatus("m1", ChatDeliveryStatus.SENT)
            repo.markPeerMessagesDelivered("p1", listOf("m1"))
            repo.markMessagesAsReadReceipt(listOf("m1"))
            repo.updateMessagePayloadJson("m2", """{"a":1}""")
            repo.togglePinnedStatus("m1")
            repo.toggleStarredStatus("m2")
            repo.markChatAsRead("p2p:p1")
            repo.markMessageDeleted("m1", 100L, "p1", pendingDeleteSync = false)
            repo.markMessageDeleted("m1", 100L, "p1", pendingDeleteSync = false) // already deleted, 0 rows
            repo.upsertReactionIfNewer(
                ChatReactionEntity("m2", "p2p:p1", "p1", "Peer", "👍"),
            )

            assertEquals(
                listOf(
                    "saved:m1",
                    "saved:m2",
                    "status:m1",
                    "status:m1",
                    "status:m1",
                    "updated:m2",
                    "pin:m1",
                    "star:m2",
                    "read:p2p:p1",
                    "deleted:m1",
                    "react:m2:👍",
                ),
                events,
            )
        }

    @Test
    fun nullListenerRunsWithoutError() =
        runTest {
            val repo = ObservingChatRepository(FakeChatRepository(), listenerProvider = { null })
            val msg = ChatMessageEntity(id = "m9", chatId = "p2p:p1", chatTitle = "Peer", sender = "You", body = "Safe")
            repo.saveMessage(msg)
            repo.updateDeliveryStatus("m9", ChatDeliveryStatus.DELIVERED)
            repo.togglePinnedStatus("m9")
            repo.markChatAsRead("p2p:p1")
        }
}
