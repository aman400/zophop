package dev.zophop.domain.engine.executors

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.content.LocusIdCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import androidx.core.net.toUri
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatRichContentFormatter
import dev.zophop.data.PeerProfileImageStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

enum class ChatNotifyMode(
    val configValue: String,
) {
    NONE("NONE"),
    HIGH("HIGH"),
    SILENT("SILENT"),
    ;

    companion object {
        fun fromConfig(raw: String?): ChatNotifyMode =
            when (raw?.trim()?.uppercase()) {
                "HIGH", "ALERT", "TRUE" -> HIGH
                "SILENT", "LOW" -> SILENT
                else -> NONE
            }
    }
}

sealed interface ChatNotificationDispatchOutcome {
    data object Disabled : ChatNotificationDispatchOutcome

    data object Headless : ChatNotificationDispatchOutcome

    data object MissingPermission : ChatNotificationDispatchOutcome

    data class Posted(
        val notificationId: Int,
        val channelId: String,
    ) : ChatNotificationDispatchOutcome

    data class Failed(
        val reason: String,
    ) : ChatNotificationDispatchOutcome
}

@Suppress("TooManyFunctions")
object ChatNotificationHelper {
    const val CHANNEL_ID_HIGH = "zophop_chat_messages_high"
    const val CHANNEL_ID_SILENT = "zophop_chat_messages_silent"
    const val ACTION_SHOW_CHAT_NOTIFICATION = "dev.zophop.ACTION_SHOW_CHAT_NOTIFICATION"
    const val ACTION_MARK_CHAT_READ = "dev.zophop.ACTION_MARK_CHAT_READ"
    const val ACTION_REPLY_CHAT = "dev.zophop.ACTION_REPLY_CHAT"
    const val ACTION_COPY_OTP = "dev.zophop.ACTION_COPY_OTP"
    const val FOREGROUND_RECEIVER_PRIORITY = 1000
    const val GROUP_SUMMARY_NOTIFICATION_ID = 9_999

    const val EXTRA_OPEN_CHAT_ID = "open_chat_id"
    const val EXTRA_OPEN_CHAT_TITLE = "open_chat_title"
    const val EXTRA_OPEN_PEER_ID = "open_peer_id"
    const val EXTRA_CHAT_ID = "chat_id"
    const val EXTRA_CHAT_TITLE = "chat_title"
    const val EXTRA_PEER_ID = "peer_id"
    const val EXTRA_NOTIFY_MODE = "notify_mode"
    const val EXTRA_DISPLAY_TITLE = "display_title"
    const val EXTRA_MESSAGE_ID = "message_id"
    const val EXTRA_SENDER = "sender"
    const val EXTRA_BODY = "body"
    const val EXTRA_TIMESTAMP = "timestamp"
    const val EXTRA_CHAT_NOTIFICATION_ID = "chat_notification_id"
    const val EXTRA_REPLY_TEXT_KEY = "key_text_reply"
    const val EXTRA_OTP_CODE = "otp_code"
    const val EXTRA_EXTERNAL_REPLY_KEY = "external_reply_key"

    private const val NOTIFICATION_GROUP_KEY = "zophop_chat_messages_group"
    private const val NOTIFICATION_ID_MASK = 0x7FFFFFFF
    private const val MIN_CHAT_NOTIFICATION_ID = 10_000
    private const val MAX_STACKED_MESSAGES = 10
    private const val AVATAR_SIZE_PX = 96
    private const val ADAPTIVE_AVATAR_SIZE_PX = 108
    private const val ADAPTIVE_CUSTOM_AVATAR_SIZE_PX = 192
    private const val AVATAR_TEXT_SIZE_RATIO = 0.42f
    private const val ADAPTIVE_AVATAR_TEXT_RATIO = 0.30f
    private const val BUBBLE_DESIRED_HEIGHT_DP = 600
    private const val ACTION_REQUEST_CODE_CONTEXTUAL_OFFSET = 3
    private const val ACTION_REQUEST_CODE_BUBBLE_OFFSET = 4
    private const val MAX_SHORTCUT_SLUG_LENGTH = 24
    private const val SHORTCUT_PREFIX = "zophop_chat_"
    private const val DEFAULT_CALENDAR_EVENT_DURATION_MS = 3_600_000L
    private const val PREFS_FILE_NAME = "zophop_encrypted_prefs"
    private const val KEY_ENABLE_SMART_CHAT_ACTIONS = "enable_smart_chat_actions"
    private const val WHATSAPP_ACCENT_COLOR = 0xFF00A884.toInt()
    private val VIBRATION_PATTERN = longArrayOf(0L, 180L, 80L, 180L)
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val SHORTCUT_SANITIZE_REGEX = Regex("[^a-z0-9_-]")
    private val activeChatLock = Any()
    private var activeChatAliases: Set<String> = emptySet()
    private var activeChatPeerId: String = ""
    private val notificationIoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isRobolectricRuntime: Boolean by lazy {
        Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
    }
    private val AVATAR_COLORS =
        intArrayOf(
            0xFF00A884.toInt(),
            0xFF027EB5.toInt(),
            0xFF6B5CE7.toInt(),
            0xFFD96B27.toInt(),
            0xFF0F7B6C.toInt(),
            0xFFB83B5E.toInt(),
        )

    fun normalizeChatKey(raw: String): String =
        raw.trim().lowercase().replace(WHITESPACE_REGEX, " ")

    fun notificationIdForChat(chatId: String): Int {
        val rawHash = "zophop_chat:${normalizeChatKey(chatId)}".hashCode()
        return (rawHash and NOTIFICATION_ID_MASK).coerceAtLeast(MIN_CHAT_NOTIFICATION_ID)
    }

    fun shortcutIdForChat(chatId: String): String {
        val normalized = normalizeChatKey(chatId).ifBlank { "default" }
        val hash = (normalized.hashCode() and NOTIFICATION_ID_MASK).toString(16)
        val slug =
            normalized
                .replace(SHORTCUT_SANITIZE_REGEX, "_")
                .take(MAX_SHORTCUT_SLUG_LENGTH)
                .trim('_')
                .ifBlank { "chat" }
        return "$SHORTCUT_PREFIX${slug}_$hash"
    }

    fun publishConversationShortcut(
        context: Context,
        chatId: String,
        displayTitle: String,
        peerId: String = "",
    ): ShortcutInfoCompat {
        val safeTitle = displayTitle.ifBlank { chatId }.ifBlank { "Chat" }
        val effectiveChatId = chatId.ifBlank { safeTitle }
        val effectiveShortcutKey = peerId.ifBlank { effectiveChatId }
        val shortcutId = shortcutIdForChat(effectiveShortcutKey)

        val normalizedChatId = normalizeChatKey(effectiveChatId)
        val normalizedTitle = normalizeChatKey(safeTitle)
        val normalizedPeerId = normalizeChatKey(peerId)
        val duplicateIds =
            runCatching { ShortcutManagerCompat.getDynamicShortcuts(context) }
                .getOrDefault(emptyList())
                .asSequence()
                .filter { existing ->
                    existing.id != shortcutId &&
                        run {
                            val existingChatId = normalizeChatKey(existing.intent?.getStringExtra(EXTRA_OPEN_CHAT_ID).orEmpty())
                            val existingPeerId = normalizeChatKey(existing.intent?.getStringExtra(EXTRA_OPEN_PEER_ID).orEmpty())
                            val existingTitle = normalizeChatKey(existing.shortLabel?.toString().orEmpty())
                            (normalizedChatId.isNotBlank() && existingChatId == normalizedChatId) ||
                                (normalizedPeerId.isNotBlank() && existingPeerId == normalizedPeerId) ||
                                (normalizedPeerId.isNotBlank() && existingChatId == normalizedPeerId) ||
                                (existingPeerId.isBlank() && normalizedTitle.isNotBlank() && existingTitle == normalizedTitle)
                        }
                }.map { it.id }
                .toMutableSet()
        if (effectiveShortcutKey != effectiveChatId) {
            duplicateIds.add(shortcutIdForChat(effectiveChatId))
        }
        if (duplicateIds.isNotEmpty()) {
            val idList = duplicateIds.toList()
            runCatching { ShortcutManagerCompat.removeDynamicShortcuts(context, idList) }
            runCatching { ShortcutManagerCompat.removeLongLivedShortcuts(context, idList) }
        }

        val avatarPath = PeerProfileImageStore.resolvePeerImagePath(context, peerId = peerId, name = safeTitle)
        val customAvatar = if (avatarPath.isNotBlank()) PeerProfileImageStore.loadBitmap(context, avatarPath, maxDimPx = 192) else null
        val adaptiveIcon =
            customAvatar?.let {
                IconCompat.createWithAdaptiveBitmap(createAdaptiveSquareAvatarBitmap(it, ADAPTIVE_CUSTOM_AVATAR_SIZE_PX))
            } ?: IconCompat.createWithAdaptiveBitmap(createAdaptiveAvatarBitmap(safeTitle))
        val chatPartner = buildChatPartnerPerson(safeTitle, shortcutId, adaptiveIcon)
        val shortcutIntent =
            Intent(Intent.ACTION_VIEW).apply {
                setClassName(context, "dev.zophop.ui.MainActivity")
                data = "zophop://chat/${Uri.encode(normalizedChatId)}".toUri()
                putExtra(EXTRA_OPEN_CHAT_ID, effectiveChatId)
                putExtra(EXTRA_OPEN_CHAT_TITLE, safeTitle)
                if (peerId.isNotBlank()) {
                    putExtra(EXTRA_OPEN_PEER_ID, peerId)
                }
            }
        val shortcut =
            ShortcutInfoCompat.Builder(context, shortcutId)
                .setShortLabel(safeTitle)
                .setLongLabel(safeTitle)
                .setIntent(shortcutIntent)
                .setLongLived(true)
                .setPerson(chatPartner)
                .setIcon(adaptiveIcon)
                .setLocusId(LocusIdCompat(shortcutId))
                .setIsConversation()
                .setCategories(setOf("dev.zophop.category.SHARE_TARGET", "androidx.core.content.pm.shortcut_share_target"))
                .build()
        runCatching { ShortcutManagerCompat.pushDynamicShortcut(context, shortcut) }
        return shortcut
    }

    fun removeConversationShortcut(
        context: Context?,
        chatId: String,
    ) {
        if (context == null || chatId.isBlank()) return
        val normalizedTarget = normalizeChatKey(chatId)
        val matchingIds =
            runCatching { ShortcutManagerCompat.getDynamicShortcuts(context) }
                .getOrDefault(emptyList())
                .asSequence()
                .filter { existing ->
                    val existingChatId = normalizeChatKey(existing.intent?.getStringExtra(EXTRA_OPEN_CHAT_ID).orEmpty())
                    val existingPeerId = normalizeChatKey(existing.intent?.getStringExtra(EXTRA_OPEN_PEER_ID).orEmpty())
                    existingChatId == normalizedTarget || existingPeerId == normalizedTarget
                }.map { it.id }
                .toMutableSet()
        matchingIds.add(shortcutIdForChat(chatId))
        val idList = matchingIds.toList()
        runCatching { ShortcutManagerCompat.removeDynamicShortcuts(context, idList) }
        runCatching { ShortcutManagerCompat.removeLongLivedShortcuts(context, idList) }
    }

    fun hasPostNotificationPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    fun setActiveOpenChat(
        identifiers: Collection<String>,
        peerId: String = "",
    ) {
        synchronized(activeChatLock) {
            activeChatAliases =
                identifiers
                    .asSequence()
                    .filter { it.isNotBlank() }
                    .map(::normalizeChatKey)
                    .toSet()
            activeChatPeerId = peerId.trim()
        }
    }

    fun clearActiveOpenChat() {
        synchronized(activeChatLock) {
            activeChatAliases = emptySet()
            activeChatPeerId = ""
        }
    }

    fun isChatWindowCurrentlyOpen(
        chatId: String,
        displayTitle: String = "",
        peerId: String = "",
    ): Boolean {
        synchronized(activeChatLock) {
            val normalizedChat = normalizeChatKey(chatId)
            val normalizedTitle = normalizeChatKey(displayTitle)
            val matchesAlias =
                (normalizedChat.isNotBlank() && normalizedChat in activeChatAliases) ||
                    (normalizedTitle.isNotBlank() && normalizedTitle in activeChatAliases) ||
                    (peerId.isNotBlank() && normalizeChatKey(peerId) in activeChatAliases)
            val matchesPeer =
                peerId.isNotBlank() &&
                    activeChatPeerId.isNotBlank() &&
                    peerId.equals(activeChatPeerId, ignoreCase = true)
            return matchesAlias || matchesPeer
        }
    }

    fun cancelChatNotification(
        context: Context?,
        chatId: String,
    ) {
        if (chatId.isBlank()) return
        cancelChatNotifications(context, listOf(chatId))
    }

    fun cancelChatNotificationsAsync(
        context: Context?,
        identifiers: Collection<String>,
        explicitNotificationId: Int = -1,
        preserveActiveBubbles: Boolean = false,
    ) {
        if (context == null) return
        val appContext = context.applicationContext ?: context
        if (isRobolectricRuntime) {
            cancelChatNotifications(
                context = appContext,
                identifiers = identifiers,
                explicitNotificationId = explicitNotificationId,
                preserveActiveBubbles = preserveActiveBubbles,
            )
            return
        }
        val identifierSnapshot = identifiers.toList()
        notificationIoScope.launch {
            cancelChatNotifications(
                context = appContext,
                identifiers = identifierSnapshot,
                explicitNotificationId = explicitNotificationId,
                preserveActiveBubbles = preserveActiveBubbles,
            )
        }
    }

    fun cancelChatNotifications(
        context: Context?,
        identifiers: Collection<String>,
        explicitNotificationId: Int = -1,
        preserveActiveBubbles: Boolean = false,
    ) {
        if (context == null) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val normalizedTargets =
            identifiers
                .asSequence()
                .filter { it.isNotBlank() }
                .map(::normalizeChatKey)
                .toSet()
        val targetIds =
            identifiers
                .asSequence()
                .filter { it.isNotBlank() }
                .map { notificationIdForChat(it) }
                .toMutableSet()
        if (explicitNotificationId != -1) {
            targetIds.add(explicitNotificationId)
        }
        val cancelledIds = mutableSetOf<Int>()
        val activeSnapshot = runCatching { nm.activeNotifications }.getOrNull()
        if (activeSnapshot != null) {
            cancelMatchingActiveNotifications(
                context = context,
                nm = nm,
                activeSnapshot = activeSnapshot,
                targetIds = targetIds,
                normalizedTargets = normalizedTargets,
                preserveActiveBubbles = preserveActiveBubbles,
                cancelledIds = cancelledIds,
            )
        } else {
            targetIds.forEach { id ->
                nm.cancel(id)
                cancelledIds.add(id)
            }
        }
        reconcileGroupSummary(
            context = context,
            nm = nm,
            channelId = CHANNEL_ID_HIGH,
            postIfMultiple = false,
            excludedIds = cancelledIds,
            cachedActiveNotifications = activeSnapshot,
        )
    }

    @Suppress("LongParameterList")
    private fun cancelMatchingActiveNotifications(
        context: Context,
        nm: NotificationManager,
        activeSnapshot: Array<StatusBarNotification>,
        targetIds: Set<Int>,
        normalizedTargets: Set<String>,
        preserveActiveBubbles: Boolean,
        cancelledIds: MutableSet<Int>,
    ) {
        if (normalizedTargets.isEmpty() && targetIds.isEmpty()) return
        val matchingActive =
            activeSnapshot.filter { sbn ->
                sbn.id != GROUP_SUMMARY_NOTIFICATION_ID &&
                    isMatchingChatNotification(sbn, targetIds, normalizedTargets)
            }
        matchingActive.forEach { sbn ->
            if (preserveActiveBubbles && isBubbleActive(sbn)) {
                suppressBubbleNotificationBadge(context, nm, sbn)
            } else {
                nm.cancel(sbn.tag, sbn.id)
                cancelledIds.add(sbn.id)
            }
        }
    }

    fun hasActiveBubbleNotification(
        context: Context?,
        identifiers: Collection<String>,
        explicitNotificationId: Int = -1,
    ): Boolean {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false
        val normalizedTargets =
            identifiers
                .asSequence()
                .filter { it.isNotBlank() }
                .map(::normalizeChatKey)
                .toSet()
        val targetIds =
            identifiers
                .asSequence()
                .filter { it.isNotBlank() }
                .map { notificationIdForChat(it) }
                .toMutableSet()
        if (explicitNotificationId != -1) {
            targetIds.add(explicitNotificationId)
        }
        return runCatching { nm.activeNotifications }
            .getOrNull()
            .orEmpty()
            .any { sbn ->
                sbn.id != GROUP_SUMMARY_NOTIFICATION_ID &&
                    isBubbleActive(sbn) &&
                    isMatchingChatNotification(sbn, targetIds, normalizedTargets)
            }
    }

    private fun isMatchingChatNotification(
        sbn: StatusBarNotification,
        targetIds: Set<Int>,
        normalizedTargets: Set<String>,
    ): Boolean {
        if (sbn.id in targetIds) return true
        if (sbn.notification.group != NOTIFICATION_GROUP_KEY || normalizedTargets.isEmpty()) return false
        val extras = sbn.notification.extras
        val metaValues =
            listOfNotNull(
                extras?.getString(EXTRA_CHAT_ID),
                extras?.getString(EXTRA_DISPLAY_TITLE),
                extras?.getString(EXTRA_PEER_ID),
                extras?.getString(EXTRA_SENDER),
                extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
                extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString(),
            ).filter { it.isNotBlank() }.map(::normalizeChatKey)
        return metaValues.any { it in normalizedTargets }
    }

    private fun isBubbleActive(sbn: StatusBarNotification): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            (sbn.notification.flags and Notification.FLAG_BUBBLE) != 0

    private fun suppressBubbleNotificationBadge(
        context: Context,
        nm: NotificationManager,
        sbn: StatusBarNotification,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val existingBubble = sbn.notification.bubbleMetadata ?: return
        if (existingBubble.isNotificationSuppressed) return
        val pendingIntent = existingBubble.intent ?: return
        val icon = existingBubble.icon ?: return
        runCatching {
            val updatedBubble =
                Notification.BubbleMetadata.Builder(pendingIntent, icon).apply {
                    if (existingBubble.desiredHeight > 0) {
                        setDesiredHeight(existingBubble.desiredHeight)
                    } else if (existingBubble.desiredHeightResId != 0) {
                        setDesiredHeightResId(existingBubble.desiredHeightResId)
                    }
                    setAutoExpandBubble(existingBubble.autoExpandBubble)
                    setSuppressNotification(true)
                }.build()
            val recovered = Notification.Builder.recoverBuilder(context, sbn.notification)
            recovered.setBubbleMetadata(updatedBubble)
            recovered.setOnlyAlertOnce(true)
            nm.notify(sbn.tag, sbn.id, recovered.build())
        }
    }

    fun cancelAllChatNotificationsAsync(context: Context?) {
        if (context == null) return
        val appContext = context.applicationContext ?: context
        if (isRobolectricRuntime) {
            cancelAllChatNotifications(appContext)
            return
        }
        notificationIoScope.launch {
            cancelAllChatNotifications(appContext)
        }
    }

    fun cancelAllChatNotifications(context: Context?) {
        if (context == null) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching { nm.activeNotifications }
            .getOrNull()
            .orEmpty()
            .filter { it.notification.group == NOTIFICATION_GROUP_KEY || it.id == GROUP_SUMMARY_NOTIFICATION_ID }
            .forEach { nm.cancel(it.tag, it.id) }
    }

    @Suppress("LongParameterList")
    fun dispatchChatNotification(
        context: Context,
        mode: ChatNotifyMode,
        chatId: String,
        displayTitle: String,
        latestMessage: ChatMessageEntity,
        unreadMessages: List<ChatMessageEntity>,
        externalReplyKey: String = "",
    ): ChatNotificationDispatchOutcome {
        if (mode == ChatNotifyMode.NONE) return ChatNotificationDispatchOutcome.Disabled
        if (!hasPostNotificationPermission(context)) {
            return ChatNotificationDispatchOutcome.MissingPermission
        }
        val broadcastIntent =
            Intent(ACTION_SHOW_CHAT_NOTIFICATION).apply {
                setPackage(context.packageName)
                putExtra(EXTRA_CHAT_ID, chatId)
                putExtra(EXTRA_DISPLAY_TITLE, displayTitle)
                putExtra(EXTRA_NOTIFY_MODE, mode.configValue)
                putExtra(EXTRA_MESSAGE_ID, latestMessage.id)
                putExtra(EXTRA_SENDER, latestMessage.sender)
                putExtra(EXTRA_BODY, latestMessage.body)
                putExtra(EXTRA_TIMESTAMP, latestMessage.timestamp)
                putExtra(EXTRA_PEER_ID, latestMessage.targetPeerId)
                if (externalReplyKey.isNotBlank()) {
                    putExtra(EXTRA_EXTERNAL_REPLY_KEY, externalReplyKey)
                }
            }
        val resultReceiver =
            object : BroadcastReceiver() {
                override fun onReceive(
                    ctx: Context?,
                    intent: Intent?,
                ) {
                    val activeContext = ctx ?: context
                    if (resultCode != Activity.RESULT_OK) return
                    if (isChatWindowCurrentlyOpen(chatId, displayTitle, latestMessage.targetPeerId)) {
                        cancelChatNotifications(
                            context = activeContext,
                            identifiers =
                                listOfNotNull(
                                    chatId,
                                    displayTitle,
                                    latestMessage.targetPeerId.takeIf { it.isNotBlank() },
                                ),
                            preserveActiveBubbles = true,
                        )
                        return
                    }
                    postChatNotification(
                        context = activeContext,
                        mode = mode,
                        chatId = chatId,
                        displayTitle = displayTitle,
                        latestMessage = latestMessage,
                        unreadMessages = unreadMessages,
                        externalReplyKey = externalReplyKey,
                    )
                }
            }
        context.sendOrderedBroadcast(
            broadcastIntent,
            null,
            resultReceiver,
            null,
            Activity.RESULT_OK,
            null,
            null,
        )
        val channelId = if (mode == ChatNotifyMode.HIGH) CHANNEL_ID_HIGH else CHANNEL_ID_SILENT
        return ChatNotificationDispatchOutcome.Posted(notificationIdForChat(chatId), channelId)
    }

    @Suppress("LongParameterList")
    fun postChatNotification(
        context: Context,
        mode: ChatNotifyMode,
        chatId: String,
        displayTitle: String,
        latestMessage: ChatMessageEntity,
        unreadMessages: List<ChatMessageEntity>,
        suppressBubbleNotification: Boolean = false,
        onlyAlertOnce: Boolean = (mode == ChatNotifyMode.SILENT),
        externalReplyKey: String = "",
    ): ChatNotificationDispatchOutcome {
        if (mode == ChatNotifyMode.NONE) return ChatNotificationDispatchOutcome.Disabled
        if (!hasPostNotificationPermission(context)) {
            return ChatNotificationDispatchOutcome.MissingPermission
        }
        val nm =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return ChatNotificationDispatchOutcome.Failed("NotificationManager unavailable")

        val channelId = ensureChannel(nm, mode)
        val notificationId = notificationIdForChat(chatId)
        val effectiveMessages =
            unreadMessages
                .ifEmpty { listOf(latestMessage) }
                .takeLast(MAX_STACKED_MESSAGES)
        val resolvedPeerId =
            latestMessage.targetPeerId.ifBlank {
                effectiveMessages.lastOrNull { it.targetPeerId.isNotBlank() }?.targetPeerId.orEmpty()
            }
        val resolvedExternalReplyKey =
            if (resolvedPeerId.isBlank()) {
                externalReplyKey.ifBlank {
                    ExternalNotificationReplyRegistry
                        .findTarget(
                            chatId = chatId,
                            chatTitle = displayTitle,
                            messages = effectiveMessages,
                        )?.key
                        .orEmpty()
                }
            } else {
                ""
            }

        val avatarPath = PeerProfileImageStore.resolvePeerImagePath(context, peerId = resolvedPeerId, name = displayTitle)
        val customAvatar = if (avatarPath.isNotBlank()) PeerProfileImageStore.loadBitmap(context, avatarPath, maxDimPx = 192) else null
        val avatarBitmap =
            customAvatar?.let { createCircularAvatarBitmap(it, AVATAR_SIZE_PX) }
                ?: createAvatarBitmap(displayTitle)
        val adaptiveAvatarIcon =
            customAvatar?.let {
                IconCompat.createWithAdaptiveBitmap(createAdaptiveSquareAvatarBitmap(it, ADAPTIVE_CUSTOM_AVATAR_SIZE_PX))
            } ?: IconCompat.createWithAdaptiveBitmap(createAdaptiveAvatarBitmap(displayTitle))
        val shortcut = publishConversationShortcut(context, chatId, displayTitle, resolvedPeerId)
        val chatPartner = buildChatPartnerPerson(displayTitle.ifBlank { chatId }, shortcut.id, adaptiveAvatarIcon)
        val style =
            buildMessagingStyle(
                displayTitle = displayTitle,
                messages = effectiveMessages,
                avatarBitmap = avatarBitmap,
                shortcutId = shortcut.id,
                isPeerDirectChat = resolvedPeerId.isNotBlank(),
            )
        val openPendingIntent = buildOpenChatPendingIntent(context, chatId, displayTitle, notificationId)
        val bubbleMetadata =
            buildBubbleMetadata(
                context = context,
                chatId = chatId,
                displayTitle = displayTitle,
                peerId = resolvedPeerId,
                externalReplyKey = resolvedExternalReplyKey,
                notificationId = notificationId,
                adaptiveIcon = adaptiveAvatarIcon,
                suppressNotification = suppressBubbleNotification,
            )
        val markReadAction = buildMarkReadAction(context, chatId, notificationId)

        val priority =
            if (mode == ChatNotifyMode.HIGH) {
                NotificationCompat.PRIORITY_HIGH
            } else {
                NotificationCompat.PRIORITY_LOW
            }

        val notificationExtras =
            Bundle().apply {
                putString(EXTRA_CHAT_ID, chatId)
                putString(EXTRA_DISPLAY_TITLE, displayTitle)
                if (resolvedPeerId.isNotBlank()) {
                    putString(EXTRA_PEER_ID, resolvedPeerId)
                }
                if (resolvedExternalReplyKey.isNotBlank()) {
                    putString(EXTRA_EXTERNAL_REPLY_KEY, resolvedExternalReplyKey)
                }
                if (latestMessage.sender.isNotBlank()) {
                    putString(EXTRA_SENDER, latestMessage.sender)
                }
            }

        val previewText = formatNotificationMessageText(latestMessage)
        val builder =
            NotificationCompat.Builder(context, channelId)
                .setSmallIcon(dev.zophop.core.engine.R.drawable.ic_notification)
                .setLargeIcon(avatarBitmap)
                .setColor(WHATSAPP_ACCENT_COLOR)
                .setContentTitle(displayTitle)
                .setContentText(previewText)
                .setStyle(style)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setPriority(priority)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setNumber(effectiveMessages.size)
                .setShortcutId(shortcut.id)
                .setLocusId(LocusIdCompat(shortcut.id))
                .addPerson(chatPartner)
                .setAllowSystemGeneratedContextualActions(true)
                .setGroup(NOTIFICATION_GROUP_KEY)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setAutoCancel(true)
                .setOnlyAlertOnce(onlyAlertOnce || suppressBubbleNotification)
                .setWhen(latestMessage.timestamp)
                .setShowWhen(true)
                .addExtras(notificationExtras)
                .setContentIntent(openPendingIntent)

        if (bubbleMetadata != null) {
            builder.setBubbleMetadata(bubbleMetadata)
        }

        if (resolvedPeerId.isNotBlank() || resolvedExternalReplyKey.isNotBlank()) {
            builder.addAction(
                buildReplyAction(
                    context = context,
                    chatId = chatId,
                    chatTitle = displayTitle,
                    peerId = resolvedPeerId,
                    externalReplyKey = resolvedExternalReplyKey,
                    notificationId = notificationId,
                ),
            )
        }
        if (latestMessage.direction == ChatDirection.INCOMING && isSmartChatActionsEnabled(context)) {
            ChatContextualActionEngine
                .extractFastActions(
                    body = latestMessage.body,
                    sender = latestMessage.sender,
                    topic = latestMessage.topic,
                    workflowName = latestMessage.workflowName,
                    direction = latestMessage.direction,
                    maxActions = 1,
                ).firstOrNull()
                ?.let { contextualAction ->
                    builder.addAction(
                        buildContextualNotificationAction(
                            context = context,
                            chatId = chatId,
                            chatTitle = displayTitle,
                            peerId = resolvedPeerId,
                            notificationId = notificationId,
                            action = contextualAction,
                        ),
                    )
                }
        }
        builder.addAction(markReadAction)

        if (mode == ChatNotifyMode.HIGH && !suppressBubbleNotification) {
            builder
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setVibrate(VIBRATION_PATTERN)
        } else {
            builder.setSilent(true)
        }

        return dispatchBuiltNotification(
            context = context,
            nm = nm,
            channelId = channelId,
            notificationId = notificationId,
            builder = builder,
            hasBubble = bubbleMetadata != null,
        )
    }

    @Suppress("LongParameterList")
    private fun dispatchBuiltNotification(
        context: Context,
        nm: NotificationManager,
        channelId: String,
        notificationId: Int,
        builder: NotificationCompat.Builder,
        hasBubble: Boolean,
    ): ChatNotificationDispatchOutcome =
        try {
            notifyWithBubbleFallback(
                notificationId = notificationId,
                builder = builder,
                hasBubble = hasBubble,
                notifyFn = { id, notification -> nm.notify(id, notification) },
            )
            reconcileGroupSummary(context, nm, channelId, postIfMultiple = true)
            ChatNotificationDispatchOutcome.Posted(notificationId, channelId)
        } catch (e: SecurityException) {
            ChatNotificationDispatchOutcome.Failed(e.message ?: "SecurityException")
        } catch (e: IllegalStateException) {
            ChatNotificationDispatchOutcome.Failed(e.message ?: "IllegalStateException")
        } catch (e: IllegalArgumentException) {
            ChatNotificationDispatchOutcome.Failed(e.message ?: "IllegalArgumentException")
        }

    @androidx.annotation.VisibleForTesting
    fun notifyWithBubbleFallback(
        notificationId: Int,
        builder: NotificationCompat.Builder,
        hasBubble: Boolean,
        notifyFn: (Int, Notification) -> Unit,
    ) {
        try {
            notifyFn(notificationId, builder.build())
        } catch (e: IllegalArgumentException) {
            if (hasBubble) {
                builder.setBubbleMetadata(null)
                notifyFn(notificationId, builder.build())
            } else {
                throw e
            }
        }
    }

    private fun ensureChannel(
        nm: NotificationManager,
        mode: ChatNotifyMode,
    ): String {
        val isHigh = mode == ChatNotifyMode.HIGH
        val channelId = if (isHigh) CHANNEL_ID_HIGH else CHANNEL_ID_SILENT
        val channel =
            if (isHigh) {
                val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                val audioAttrs =
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                NotificationChannel(
                    channelId,
                    "Chat Messages",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "Heads-up alerts for incoming chat and Message Sink messages"
                    enableVibration(true)
                    vibrationPattern = VIBRATION_PATTERN
                    enableLights(true)
                    lightColor = WHATSAPP_ACCENT_COLOR
                    lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                    setShowBadge(true)
                    setSound(soundUri, audioAttrs)
                }
            } else {
                NotificationChannel(
                    channelId,
                    "Chat Messages (Silent)",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Silent notifications when Message Sink stores new chat messages"
                    setSound(null, null)
                    enableVibration(false)
                }
            }
        nm.createNotificationChannel(channel)
        return channelId
    }

    private fun reconcileGroupSummary(
        context: Context,
        nm: NotificationManager,
        channelId: String,
        postIfMultiple: Boolean,
        excludedIds: Set<Int> = emptySet(),
        cachedActiveNotifications: Array<StatusBarNotification>? = null,
    ) {
        val activeNotifications =
            cachedActiveNotifications ?: runCatching { nm.activeNotifications }.getOrNull().orEmpty()
        val activeChildren =
            activeNotifications.filter { sbn ->
                val isSuppressedBubble =
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                        (sbn.notification.flags and Notification.FLAG_BUBBLE) != 0 &&
                        sbn.notification.bubbleMetadata?.isNotificationSuppressed == true
                sbn.id != GROUP_SUMMARY_NOTIFICATION_ID &&
                    sbn.id !in excludedIds &&
                    sbn.notification.group == NOTIFICATION_GROUP_KEY &&
                    !isSuppressedBubble
            }
        if (!postIfMultiple || activeChildren.size < 2) {
            val hasActiveSummary =
                cachedActiveNotifications == null ||
                    activeNotifications.any { it.id == GROUP_SUMMARY_NOTIFICATION_ID }
            if (hasActiveSummary) {
                nm.cancel(GROUP_SUMMARY_NOTIFICATION_ID)
            }
            return
        }
        val inboxStyle =
            NotificationCompat.InboxStyle()
                .setBigContentTitle("${activeChildren.size} active chats")
                .setSummaryText("ZopHop Chats")
        activeChildren.take(MAX_STACKED_MESSAGES).forEach { sbn ->
            val title = sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val text = sbn.notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
            if (title.isNotBlank() || text.isNotBlank()) {
                inboxStyle.addLine(if (title.isNotBlank()) "$title: $text" else text)
            }
        }
        val summary =
            NotificationCompat.Builder(context, channelId)
                .setSmallIcon(dev.zophop.core.engine.R.drawable.ic_notification)
                .setColor(WHATSAPP_ACCENT_COLOR)
                .setContentTitle("ZopHop Chats")
                .setContentText("${activeChildren.size} unread conversations")
                .setStyle(inboxStyle)
                .setGroup(NOTIFICATION_GROUP_KEY)
                .setGroupSummary(true)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setAutoCancel(true)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .build()
        runCatching { nm.notify(GROUP_SUMMARY_NOTIFICATION_ID, summary) }
    }

    private fun buildChatPartnerPerson(
        name: String,
        shortcutId: String,
        icon: IconCompat,
    ): Person =
        Person.Builder()
            .setName(name.ifBlank { "Chat" })
            .setKey(shortcutId)
            .setIcon(icon)
            .setImportant(true)
            .build()

    @Suppress("LongParameterList")
    private fun buildBubbleMetadata(
        context: Context,
        chatId: String,
        displayTitle: String,
        peerId: String,
        externalReplyKey: String,
        notificationId: Int,
        adaptiveIcon: IconCompat,
        suppressNotification: Boolean,
    ): NotificationCompat.BubbleMetadata? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val safeTitle = displayTitle.ifBlank { chatId }.ifBlank { "Chat" }
        val bubbleIntent =
            Intent(Intent.ACTION_VIEW).apply {
                setPackage(context.packageName)
                setClassName(context, "dev.zophop.ui.chats.ChatBubbleActivity")
                data = "zophop://chat/${Uri.encode(normalizeChatKey(chatId.ifBlank { safeTitle }))}".toUri()
                putExtra(EXTRA_OPEN_CHAT_ID, chatId)
                putExtra(EXTRA_OPEN_CHAT_TITLE, safeTitle)
                if (peerId.isNotBlank()) {
                    putExtra(EXTRA_PEER_ID, peerId)
                }
                if (externalReplyKey.isNotBlank()) {
                    putExtra(EXTRA_EXTERNAL_REPLY_KEY, externalReplyKey)
                }
                putExtra(EXTRA_CHAT_NOTIFICATION_ID, notificationId)
            }
        val bubblePendingIntentFlags =
            PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_MUTABLE
                } else {
                    PendingIntent.FLAG_IMMUTABLE
                }
        val bubblePendingIntent =
            PendingIntent.getActivity(
                context,
                notificationId + ACTION_REQUEST_CODE_BUBBLE_OFFSET,
                bubbleIntent,
                bubblePendingIntentFlags,
            )
        return NotificationCompat.BubbleMetadata
            .Builder(bubblePendingIntent, adaptiveIcon)
            .setDesiredHeight(BUBBLE_DESIRED_HEIGHT_DP)
            .setAutoExpandBubble(false)
            .setSuppressNotification(suppressNotification)
            .build()
    }

    private fun buildMessagingStyle(
        displayTitle: String,
        messages: List<ChatMessageEntity>,
        avatarBitmap: Bitmap,
        shortcutId: String,
        isPeerDirectChat: Boolean = false,
    ): NotificationCompat.MessagingStyle {
        val localUser =
            Person.Builder()
                .setName("You")
                .setKey("zophop_local_user")
                .build()
        val incomingMessages = messages.filter { it.direction != ChatDirection.OUTGOING }
        val distinctIncomingSenders = incomingMessages.map { it.sender.trim().lowercase() }.distinct()
        val isGroup =
            !isPeerDirectChat &&
                (
                    distinctIncomingSenders.size > 1 ||
                        incomingMessages.lastOrNull()?.sender?.equals(displayTitle, ignoreCase = true) == false
                )
        val avatarIcon = IconCompat.createWithBitmap(avatarBitmap)

        val style =
            NotificationCompat.MessagingStyle(localUser)
                .setConversationTitle(displayTitle)
                .setGroupConversation(isGroup)

        messages.forEach { msg ->
            val msgText = formatNotificationMessageText(msg)
            if (msg.direction == ChatDirection.OUTGOING) {
                style.addMessage(msgText, msg.timestamp, null as Person?)
            } else {
                val senderName = msg.sender.ifBlank { displayTitle.ifBlank { "System" } }
                val matchesPartner = isPeerDirectChat || senderName.equals(displayTitle, ignoreCase = true)
                val senderIcon =
                    if (matchesPartner) {
                        avatarIcon
                    } else {
                        IconCompat.createWithBitmap(createAvatarBitmap(senderName))
                    }
                val senderPerson =
                    Person.Builder()
                        .setName(senderName)
                        .setKey(if (matchesPartner) shortcutId else senderName.lowercase())
                        .setIcon(senderIcon)
                        .build()
                style.addMessage(msgText, msg.timestamp, senderPerson)
            }
        }
        return style
    }

    private fun formatNotificationMessageText(message: ChatMessageEntity): String {
        val formatted =
            if (message.messageType.isNotBlank() && message.messageType != ChatMessageType.TEXT) {
                ChatRichContentFormatter.formatPreview(
                    messageType = message.messageType,
                    body = message.body,
                    payloadJson = message.payloadJson,
                )
            } else {
                message.body
            }
        return if (message.replyToMessageId.isNotBlank() && message.replyToPreview.isNotBlank()) {
            "↩ ${message.replyToPreview.take(40)}: $formatted"
        } else {
            formatted
        }
    }

    private fun createAdaptiveAvatarBitmap(name: String): Bitmap {
        val bitmap = createBitmap(ADAPTIVE_AVATAR_SIZE_PX, ADAPTIVE_AVATAR_SIZE_PX)
        val canvas = Canvas(bitmap)
        val bgColor = AVATAR_COLORS[(normalizeChatKey(name).hashCode() and NOTIFICATION_ID_MASK) % AVATAR_COLORS.size]
        canvas.drawColor(bgColor)

        val initials = extractInitials(name)
        val textPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = ADAPTIVE_AVATAR_SIZE_PX * ADAPTIVE_AVATAR_TEXT_RATIO
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
        val center = ADAPTIVE_AVATAR_SIZE_PX / 2f
        val textY = center - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(initials, center, textY, textPaint)
        return bitmap
    }

    private fun createAvatarBitmap(name: String): Bitmap {
        val bitmap = createBitmap(AVATAR_SIZE_PX, AVATAR_SIZE_PX)
        val canvas = Canvas(bitmap)
        val bgColor = AVATAR_COLORS[(normalizeChatKey(name).hashCode() and NOTIFICATION_ID_MASK) % AVATAR_COLORS.size]
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
        val radius = AVATAR_SIZE_PX / 2f
        canvas.drawCircle(radius, radius, radius, bgPaint)

        val initials = extractInitials(name)
        val textPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = AVATAR_SIZE_PX * AVATAR_TEXT_SIZE_RATIO
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
        val textY = radius - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(initials, radius, textY, textPaint)
        return bitmap
    }

    internal fun createAdaptiveSquareAvatarBitmap(
        source: Bitmap,
        sizePx: Int = ADAPTIVE_CUSTOM_AVATAR_SIZE_PX,
    ): Bitmap {
        val square = createCenterCroppedSquareBitmap(source, sizePx)
        val output = createBitmap(sizePx, sizePx)
        val canvas = Canvas(output)
        // Adaptive icons only guarantee the inner 72/108 (~66.7%) safe zone is visible inside launcher masks.
        // Place the avatar inside a 72% centered region over a darkened edge-sampled bleed background.
        val edgeColor = square.getPixel(sizePx / 2, 0)
        val bleedColor =
            android.graphics.Color.rgb(
                (android.graphics.Color.red(edgeColor) * 0.65f).toInt(),
                (android.graphics.Color.green(edgeColor) * 0.65f).toInt(),
                (android.graphics.Color.blue(edgeColor) * 0.65f).toInt(),
            )
        canvas.drawColor(bleedColor)
        val safeSize = (sizePx * 0.72f).toInt().coerceAtLeast(1)
        val inset = (sizePx - safeSize) / 2
        val dstRect = Rect(inset, inset, inset + safeSize, inset + safeSize)
        val srcRect = Rect(0, 0, square.width, square.height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(square, srcRect, dstRect, paint)
        return output
    }

    private fun createCenterCroppedSquareBitmap(
        source: Bitmap,
        sizePx: Int,
    ): Bitmap {
        val srcWidth = source.width.coerceAtLeast(1)
        val srcHeight = source.height.coerceAtLeast(1)
        val cropSize = minOf(srcWidth, srcHeight)
        val srcLeft = (srcWidth - cropSize) / 2
        val srcTop = (srcHeight - cropSize) / 2
        val srcRect = Rect(srcLeft, srcTop, srcLeft + cropSize, srcTop + cropSize)
        val dstRect = Rect(0, 0, sizePx, sizePx)
        val output = createBitmap(sizePx, sizePx)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, srcRect, dstRect, paint)
        return output
    }

    private fun createCircularAvatarBitmap(
        source: Bitmap,
        sizePx: Int,
    ): Bitmap {
        val square = createCenterCroppedSquareBitmap(source, sizePx)
        val output = createBitmap(sizePx, sizePx)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
        canvas.drawOval(rect, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(square, 0f, 0f, paint)
        return output
    }

    private fun extractInitials(name: String): String {
        val parts = name.trim().split(WHITESPACE_REGEX).filter { it.isNotBlank() }
        return when {
            parts.isEmpty() -> "Z"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "${parts[0].first()}${parts[1].first()}".uppercase()
        }
    }

    private fun buildOpenChatPendingIntent(
        context: Context,
        chatId: String,
        chatTitle: String,
        notificationId: Int,
    ): PendingIntent {
        val intent =
            Intent().apply {
                setClassName(context, "dev.zophop.ui.MainActivity")
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_CHAT_ID, chatId)
                putExtra(EXTRA_OPEN_CHAT_TITLE, chatTitle)
                putExtra(EXTRA_CHAT_NOTIFICATION_ID, notificationId)
            }
        return PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildMarkReadAction(
        context: Context,
        chatId: String,
        notificationId: Int,
    ): NotificationCompat.Action {
        val intent =
            Intent(ACTION_MARK_CHAT_READ).apply {
                setPackage(context.packageName)
                setClassName(context, "dev.zophop.receiver.ChatNotificationActionReceiver")
                putExtra(EXTRA_CHAT_ID, chatId)
                putExtra(EXTRA_CHAT_NOTIFICATION_ID, notificationId)
            }
        val markReadPendingIntent =
            PendingIntent.getBroadcast(
                context,
                notificationId + 1,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        return NotificationCompat.Action.Builder(
            dev.zophop.core.engine.R.drawable.ic_mark_read,
            "Mark as read",
            markReadPendingIntent,
        ).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
            .setShowsUserInterface(false)
            .build()
    }

    @Suppress("LongParameterList")
    private fun buildReplyAction(
        context: Context,
        chatId: String,
        chatTitle: String,
        peerId: String,
        externalReplyKey: String,
        notificationId: Int,
    ): NotificationCompat.Action {
        val remoteInput =
            RemoteInput.Builder(EXTRA_REPLY_TEXT_KEY)
                .setLabel("Reply")
                .build()
        val intent =
            Intent(ACTION_REPLY_CHAT).apply {
                setPackage(context.packageName)
                setClassName(context, "dev.zophop.receiver.ChatNotificationActionReceiver")
                putExtra(EXTRA_CHAT_ID, chatId)
                putExtra(EXTRA_CHAT_TITLE, chatTitle)
                if (peerId.isNotBlank()) {
                    putExtra(EXTRA_PEER_ID, peerId)
                }
                if (externalReplyKey.isNotBlank()) {
                    putExtra(EXTRA_EXTERNAL_REPLY_KEY, externalReplyKey)
                }
                putExtra(EXTRA_CHAT_NOTIFICATION_ID, notificationId)
            }
        val replyPendingIntent =
            PendingIntent.getBroadcast(
                context,
                notificationId + 2,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
        return NotificationCompat.Action.Builder(
            dev.zophop.core.engine.R.drawable.ic_reply,
            "Reply",
            replyPendingIntent,
        ).addRemoteInput(remoteInput)
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .setAllowGeneratedReplies(true)
            .build()
    }

    private fun isSmartChatActionsEnabled(context: Context): Boolean =
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_FILE_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLE_SMART_CHAT_ACTIONS, true)
        }.getOrDefault(true)

    @Suppress("LongParameterList")
    private fun buildContextualNotificationAction(
        context: Context,
        chatId: String,
        chatTitle: String,
        peerId: String,
        notificationId: Int,
        action: ChatContextualAction,
    ): NotificationCompat.Action {
        val pendingIntent =
            if (action.type == ChatContextualActionType.COPY_OTP) {
                val otpCode = action.payload["otp"].orEmpty().ifBlank { action.primaryValue }
                val intent =
                    Intent(ACTION_COPY_OTP).apply {
                        setPackage(context.packageName)
                        setClassName(context, "dev.zophop.receiver.ChatNotificationActionReceiver")
                        putExtra(EXTRA_CHAT_ID, chatId)
                        putExtra(EXTRA_CHAT_TITLE, chatTitle)
                        if (peerId.isNotBlank()) putExtra(EXTRA_PEER_ID, peerId)
                        putExtra(EXTRA_CHAT_NOTIFICATION_ID, notificationId)
                        putExtra(EXTRA_OTP_CODE, otpCode)
                    }
                PendingIntent.getBroadcast(
                    context,
                    notificationId + ACTION_REQUEST_CODE_CONTEXTUAL_OFFSET,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            } else {
                val targetIntent = buildContextualActivityIntent(action)
                PendingIntent.getActivity(
                    context,
                    notificationId + ACTION_REQUEST_CODE_CONTEXTUAL_OFFSET,
                    targetIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
        return NotificationCompat.Action
            .Builder(0, action.label, pendingIntent)
            .setShowsUserInterface(action.type != ChatContextualActionType.COPY_OTP)
            .build()
    }

    private fun buildContextualActivityIntent(action: ChatContextualAction): Intent =
        when (action.type) {
            ChatContextualActionType.OPEN_MAPS -> {
                val query = action.payload["query"].orEmpty().ifBlank { action.primaryValue }
                val geoUri = action.payload["geoUri"].orEmpty().ifBlank { "geo:0,0?q=${Uri.encode(query)}" }
                Intent(Intent.ACTION_VIEW, geoUri.toUri()).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            ChatContextualActionType.SAVE_CONTACT ->
                Intent(ContactsContract.Intents.Insert.ACTION).apply {
                    type = ContactsContract.RawContacts.CONTENT_TYPE
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    action.payload["name"]?.takeIf { it.isNotBlank() }?.let {
                        putExtra(ContactsContract.Intents.Insert.NAME, it)
                    }
                    action.payload["phone"]?.takeIf { it.isNotBlank() }?.let {
                        putExtra(ContactsContract.Intents.Insert.PHONE, it)
                    }
                    action.payload["email"]?.takeIf { it.isNotBlank() }?.let {
                        putExtra(ContactsContract.Intents.Insert.EMAIL, it)
                    }
                    action.payload["company"]?.takeIf { it.isNotBlank() }?.let {
                        putExtra(ContactsContract.Intents.Insert.COMPANY, it)
                    }
                }
            ChatContextualActionType.ADD_CALENDAR_EVENT ->
                Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(
                        CalendarContract.Events.TITLE,
                        action.payload["title"].orEmpty().ifBlank { "Event" },
                    )
                    action.payload["description"]?.takeIf { it.isNotBlank() }?.let {
                        putExtra(CalendarContract.Events.DESCRIPTION, it)
                    }
                    action.payload["beginMillis"]?.toLongOrNull()?.takeIf { it > 0L }?.let { begin ->
                        putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                        putExtra(
                            CalendarContract.EXTRA_EVENT_END_TIME,
                            begin + DEFAULT_CALENDAR_EVENT_DURATION_MS,
                        )
                    }
                }
            ChatContextualActionType.OPEN_LINK -> {
                val url = action.payload["url"].orEmpty().ifBlank { action.primaryValue }
                Intent(Intent.ACTION_VIEW, url.toUri()).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            ChatContextualActionType.COPY_OTP -> Intent()
        }
}
