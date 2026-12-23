package dev.zophop.domain.engine.executors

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
