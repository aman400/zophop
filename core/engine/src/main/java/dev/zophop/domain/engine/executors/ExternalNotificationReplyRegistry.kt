package dev.zophop.domain.engine.executors

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.notification.StatusBarNotification
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ExternalReplyTarget(
    val key: String,
    val notificationKey: String,
    val packageName: String,
    val conversationTitle: String,
    val sender: String,
    val actionTitle: String,
    val replyIntent: PendingIntent,
    val remoteInputs: List<RemoteInput>,
    val updatedAtMs: Long,
)

/**
 * In-memory registry of active inline-reply [Notification.Action]s captured from external
 * messaging app notifications via `ZopHopNotificationListenerService`.
 */
object ExternalNotificationReplyRegistry {
    private const val MAX_TARGETS = 100
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val lock = Any()
    private val targetsByKey = LinkedHashMap<String, ExternalReplyTarget>()
    private val keyByNotificationKey = HashMap<String, String>()
    private val _changes = MutableStateFlow(0L)
    val changes: StateFlow<Long> = _changes.asStateFlow()

    fun buildTargetKey(
        packageName: String,
        conversationOrTitle: String,
    ): String = "${packageName.trim().lowercase()}|${normalizeKey(conversationOrTitle)}"

    fun registerFromNotification(sbn: StatusBarNotification?): ExternalReplyTarget? {
        val notification = sbn?.notification ?: return null
        val replyAction = findReplyAction(notification) ?: return null
        val pendingIntent = replyAction.actionIntent ?: return null
        val remoteInputs = replyAction.remoteInputs?.toList().orEmpty()
        val pkg = sbn.packageName.orEmpty().trim()
        val extras = notification.extras
        val conversationTitle =
            extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty().trim()
        val title =
            (
                extras?.getCharSequence(Notification.EXTRA_TITLE)
                    ?: extras?.getCharSequence(Notification.EXTRA_TITLE_BIG)
            )?.toString().orEmpty().trim()
        val displayKeySource = conversationTitle.ifBlank { title }.ifBlank { pkg }
        val result =
            if (pkg.isBlank() || displayKeySource.isBlank() || remoteInputs.isEmpty()) {
                null
            } else {
                val targetKey = buildTargetKey(pkg, displayKeySource)
                val notifKey = sbn.key.orEmpty().ifBlank { targetKey }
                val target =
                    ExternalReplyTarget(
                        key = targetKey,
                        notificationKey = notifKey,
                        packageName = pkg,
                        conversationTitle = conversationTitle.ifBlank { title },
                        sender = title.ifBlank { displayKeySource },
                        actionTitle = replyAction.title?.toString().orEmpty().ifBlank { "Reply" },
                        replyIntent = pendingIntent,
                        remoteInputs = remoteInputs,
                        updatedAtMs = System.currentTimeMillis(),
                    )
                synchronized(lock) {
                    targetsByKey.remove(targetKey)
                    targetsByKey[targetKey] = target
                    keyByNotificationKey[notifKey] = targetKey
                    trimOldestLocked()
                    _changes.value = _changes.value + 1L
                }
                target
            }
        return result
    }

    fun unregisterByNotificationKey(notificationKey: String?) {
        val trimmedKey = notificationKey?.trim().orEmpty()
        if (trimmedKey.isBlank()) return
        synchronized(lock) {
            val targetKey = keyByNotificationKey.remove(trimmedKey)
            if (targetKey != null && targetsByKey[targetKey]?.notificationKey == trimmedKey) {
                targetsByKey.remove(targetKey)
                _changes.value = _changes.value + 1L
            }
        }
    }

    fun removeByTargetKey(targetKey: String) {
        if (targetKey.isBlank()) return
        synchronized(lock) {
            val removed = targetsByKey.remove(targetKey)
            if (removed != null) {
                keyByNotificationKey.remove(removed.notificationKey)
                _changes.value = _changes.value + 1L
            }
        }
    }

    fun getByKey(targetKey: String): ExternalReplyTarget? =
        if (targetKey.isBlank()) {
            null
        } else {
            synchronized(lock) { targetsByKey[targetKey] }
        }

    fun findTarget(
        explicitKey: String = "",
        chatId: String = "",
        chatTitle: String = "",
        messages: List<ChatMessageEntity> = emptyList(),
    ): ExternalReplyTarget? {
        val direct = getByKey(explicitKey.trim())
        if (direct != null) return direct
        val notificationMessages =
            messages
                .asReversed()
                .filter {
                    it.sourceType.equals("NOTIFICATION", ignoreCase = true) &&
                        it.direction == ChatDirection.INCOMING
                }
        val candidatePackages =
            notificationMessages
                .map { it.topic.trim().lowercase() }
                .filter { it.isNotBlank() && it.contains('.') }
                .distinct()
        val candidateNames =
            buildSet {
                if (chatId.isNotBlank()) add(normalizeKey(chatId))
                if (chatTitle.isNotBlank()) add(normalizeKey(chatTitle))
                notificationMessages.forEach { msg ->
                    if (msg.sender.isNotBlank()) add(normalizeKey(msg.sender))
                    if (msg.chatTitle.isNotBlank()) add(normalizeKey(msg.chatTitle))
                    if (msg.chatId.isNotBlank()) add(normalizeKey(msg.chatId))
                }
            }
        return synchronized(lock) {
            findMatchingTargetLocked(
                candidatePackages = candidatePackages,
                candidateNames = candidateNames,
                hasNotificationHistory = notificationMessages.isNotEmpty(),
            )
        }
    }

    fun sendReply(
        context: Context,
        targetKey: String,
        replyText: String,
    ): Result<ExternalReplyTarget> {
        val trimmed = replyText.trim()
        val target = getByKey(targetKey)
        return when {
            trimmed.isBlank() -> Result.failure(IllegalArgumentException("Reply text cannot be blank"))
            target == null -> Result.failure(IllegalStateException("Reply notification is no longer active"))
            else -> {
                val fillInIntent = Intent()
                val bundle = Bundle()
                target.remoteInputs.forEach { remoteInput ->
                    bundle.putCharSequence(remoteInput.resultKey, trimmed)
                }
                RemoteInput.addResultsToIntent(target.remoteInputs.toTypedArray(), fillInIntent, bundle)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    RemoteInput.setResultsSource(fillInIntent, RemoteInput.SOURCE_FREE_FORM_INPUT)
                }
                try {
                    target.replyIntent.send(context, 0, fillInIntent)
                    Result.success(target)
                } catch (e: PendingIntent.CanceledException) {
                    removeByTargetKey(target.key)
                    Result.failure(e)
                }
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            targetsByKey.clear()
            keyByNotificationKey.clear()
            _changes.value = _changes.value + 1L
        }
    }

    private fun findMatchingTargetLocked(
        candidatePackages: List<String>,
        candidateNames: Set<String>,
        hasNotificationHistory: Boolean,
    ): ExternalReplyTarget? {
        val snapshot = targetsByKey.values.toList().asReversed()
        val exactPkgMatch =
            if (candidatePackages.isEmpty()) {
                null
            } else {
                snapshot.firstOrNull { target ->
                    val pkgMatch = target.packageName.lowercase() in candidatePackages
                    val nameMatch =
                        normalizeKey(target.conversationTitle) in candidateNames ||
                            normalizeKey(target.sender) in candidateNames
                    pkgMatch && nameMatch
                }
            }
        return exactPkgMatch
            ?: if (hasNotificationHistory && candidateNames.isNotEmpty()) {
                snapshot.firstOrNull { target ->
                    normalizeKey(target.conversationTitle) in candidateNames ||
                        normalizeKey(target.sender) in candidateNames
                }
            } else {
                null
            }
    }

    private fun findReplyAction(notification: Notification): Notification.Action? {
        val actions = notification.actions?.filter { !it.remoteInputs.isNullOrEmpty() }.orEmpty()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            actions.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY }
                ?: actions.firstOrNull()
        } else {
            actions.firstOrNull()
        }
    }

    private fun trimOldestLocked() {
        while (targetsByKey.size > MAX_TARGETS) {
            val eldestKey = targetsByKey.keys.firstOrNull() ?: break
            val removed = targetsByKey.remove(eldestKey)
            if (removed != null) {
                keyByNotificationKey.remove(removed.notificationKey)
            }
        }
    }

    private fun normalizeKey(raw: String): String =
        raw.trim().lowercase().replace(WHITESPACE_REGEX, " ")
}
