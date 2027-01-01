package dev.zophop.ui.chats

import android.os.SystemClock
import dev.zophop.data.ChatMessageEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class PendingAttachmentProcessing(
    val fileName: String,
    val processedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val isVideo: Boolean = false,
    val job: Job? = null,
)

/**
 * Retains per-chat composer input (draft text, reply/edit targets) and active attachment
 * preparation jobs across back-navigation, similar to WhatsApp's per-chat draft & media prep.
 */
internal object ChatComposerSessionStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val draftsByChat = MutableStateFlow<Map<String, String>>(emptyMap())
    private val replyByChat = MutableStateFlow<Map<String, ChatMessageEntity>>(emptyMap())
    private val editingByChat = MutableStateFlow<Map<String, ChatMessageEntity>>(emptyMap())
    private val processingByChat = MutableStateFlow<Map<String, PendingAttachmentProcessing>>(emptyMap())
    private val pendingMediaByChat = MutableStateFlow<Map<String, Pair<String, PreparedMediaAttachment>>>(emptyMap())

    fun getDraftText(chatId: String): String = draftsByChat.value[chatId].orEmpty()

    fun setDraftText(
        chatId: String,
        text: String,
    ) {
        if (chatId.isBlank()) return
        draftsByChat.update { cur ->
            if (text.isEmpty()) cur - chatId else cur + (chatId to text)
        }
    }

    fun replyTargetFlow(chatId: String): Flow<ChatMessageEntity?> =
        replyByChat.map { it[chatId] }.distinctUntilChanged()

    fun setReplyTarget(
        chatId: String,
        message: ChatMessageEntity?,
    ) {
        if (chatId.isBlank()) return
        replyByChat.update { cur ->
            if (message == null) cur - chatId else cur + (chatId to message)
        }
    }

    fun editingTargetFlow(chatId: String): Flow<ChatMessageEntity?> =
        editingByChat.map { it[chatId] }.distinctUntilChanged()

    fun setEditingTarget(
        chatId: String,
        message: ChatMessageEntity?,
    ) {
        if (chatId.isBlank()) return
        editingByChat.update { cur ->
            if (message == null) cur - chatId else cur + (chatId to message)
        }
    }

    fun processingFlow(chatId: String): Flow<PendingAttachmentProcessing?> =
        processingByChat.map { it[chatId] }.distinctUntilChanged()

    fun pendingMediaFlow(chatId: String): Flow<Pair<String, PreparedMediaAttachment>?> =
        pendingMediaByChat.map { it[chatId] }.distinctUntilChanged()

    fun setPendingMedia(
        chatId: String,
        media: Pair<String, PreparedMediaAttachment>?,
    ) {
        if (chatId.isBlank()) return
        pendingMediaByChat.update { cur ->
            if (media == null) cur - chatId else cur + (chatId to media)
        }
    }

    fun cancelAttachmentPrep(chatId: String) {
        val current = processingByChat.value[chatId]
        current?.job?.cancel()
        processingByChat.update { it - chatId }
    }

    fun startAttachmentPrep(
        chatId: String,
        initialName: String,
        isVideo: Boolean,
        block: suspend (
            onMetadataReady: (String, Long) -> Unit,
            onProgress: (Long, Long) -> Unit,
        ) -> Unit,
    ) {
        processingByChat.value[chatId]?.job?.cancel()
        lateinit var activeJob: Job
        activeJob =
            scope.launch(start = CoroutineStart.LAZY) {
                var lastProgressMs = 0L
                val onMeta: (String, Long) -> Unit = { name, total ->
                    processingByChat.update { cur ->
                        val existing = cur[chatId]
                        if (existing?.job === activeJob) {
                            cur +
                                (
                                    chatId to
                                        existing.copy(
                                            fileName = name.ifBlank { existing.fileName },
                                            totalBytes = total,
                                        )
                                )
                        } else {
                            cur
                        }
                    }
                }
                val onProg: (Long, Long) -> Unit = { copied, total ->
                    val now = SystemClock.uptimeMillis()
                    val isComplete = total > 0L && copied >= total
                    if (isComplete || now - lastProgressMs >= 80L) {
                        lastProgressMs = now
                        processingByChat.update { cur ->
                            val existing = cur[chatId]
                            if (existing?.job === activeJob) {
                                cur +
                                    (
                                        chatId to
                                            existing.copy(
                                                processedBytes = copied,
                                                totalBytes = if (total > 0L) total else existing.totalBytes,
                                            )
                                    )
                            } else {
                                cur
                            }
                        }
                    }
                }
                try {
                    block(onMeta, onProg)
                } finally {
                    processingByChat.update { cur ->
                        if (cur[chatId]?.job === activeJob) cur - chatId else cur
                    }
                }
            }
        processingByChat.update { cur ->
            cur +
                (
                    chatId to
                        PendingAttachmentProcessing(
                            fileName = initialName,
                            processedBytes = 0L,
                            totalBytes = -1L,
                            isVideo = isVideo,
                            job = activeJob,
                        )
                )
        }
        activeJob.start()
    }

    fun clearAll() {
        processingByChat.value.values.forEach { it.job?.cancel() }
        draftsByChat.value = emptyMap()
        replyByChat.value = emptyMap()
        editingByChat.value = emptyMap()
        processingByChat.value = emptyMap()
        pendingMediaByChat.value = emptyMap()
    }
}

@androidx.annotation.VisibleForTesting
fun resetChatComposerSessionsForTesting() {
    ChatComposerSessionStore.clearAll()
}
