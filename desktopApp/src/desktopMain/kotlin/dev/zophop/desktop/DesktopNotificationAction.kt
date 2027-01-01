package dev.zophop.desktop

import java.util.UUID

/**
 * Custom button or inline text-reply action attached to a desktop notification.
 */
data class DesktopNotificationAction(
    val id: String,
    val label: String,
    val isTextInput: Boolean = false,
    val placeholder: String = "Type a reply…",
    val submitLabel: String = "Send",
)

/**
 * Rich desktop notification payload supporting click routing, inline reply, and custom buttons.
 */
data class DesktopNotificationPayload(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val body: String,
    val type: DesktopNotificationType = DesktopNotificationType.SYSTEM,
    val chatId: String = "",
    val actions: List<DesktopNotificationAction> = emptyList(),
)

/**
 * Callback event emitted when the user interacts with a native OS desktop notification.
 */
sealed interface DesktopNotificationEvent {
    val notificationId: String
    val chatId: String

    data class Clicked(
        override val notificationId: String,
        override val chatId: String,
    ) : DesktopNotificationEvent

    data class ActionInvoked(
        override val notificationId: String,
        override val chatId: String,
        val actionId: String,
        val replyText: String? = null,
    ) : DesktopNotificationEvent
}

/**
 * Platform-specific native desktop notification provider (macOS / Linux / Windows).
 */
interface NativeDesktopNotificationBridge {
    fun isAvailable(): Boolean

    /**
     * Attempts to show [payload] natively and invoke [onEvent] asynchronously on interaction.
     * Returns `false` if the native bridge is unavailable or failed to launch (caller should fall back to TrayIcon).
     */
    fun show(
        payload: DesktopNotificationPayload,
        onEvent: (DesktopNotificationEvent) -> Unit,
    ): Boolean
}

internal fun escapeXmlText(raw: String): String =
    buildString(raw.length) {
        for (ch in raw) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }
