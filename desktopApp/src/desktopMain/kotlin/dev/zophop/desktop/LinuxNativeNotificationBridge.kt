package dev.zophop.desktop

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Linux native notification bridge using `notify-send` (libnotify 0.8+ `--action --wait`).
 *
 * Supports:
 * - Click-to-open-chat (`--action=default=Open`)
 * - Custom action buttons (`--action=<id>=<label>`)
 * - Direct reply fallback via `zenity --entry` when a text-input action is invoked
 */
object LinuxNativeNotificationBridge : NativeDesktopNotificationBridge {
    private val notifySendAvailable: Boolean by lazy {
        hasExecutable("notify-send")
    }

    private val zenityAvailable: Boolean by lazy {
        hasExecutable("zenity")
    }

    private fun hasExecutable(name: String): Boolean =
        runCatching {
            val path = System.getenv("PATH").orEmpty()
            path.split(File.pathSeparatorChar).any { dir ->
                dir.isNotBlank() && File(dir, name).canExecute()
            }
        }.getOrDefault(false)

    override fun isAvailable(): Boolean = notifySendAvailable

    internal fun buildNotifySendCommand(payload: DesktopNotificationPayload): List<String> {
        val urgency = if (payload.type == DesktopNotificationType.CALL) "critical" else "normal"
        val args =
            mutableListOf(
                "notify-send",
                "--app-name=ZopHop",
                "--urgency=$urgency",
                "--wait",
                "--action=default=Open",
            )
        for (action in payload.actions) {
            args += "--action=${action.id}=${action.label}"
        }
        args += "--"
        args += payload.title.take(MAX_LINUX_TITLE_LEN)
        args += payload.body.take(MAX_LINUX_BODY_LEN)
        return args
    }

    internal fun parseNotifySendOutput(
        payload: DesktopNotificationPayload,
        output: String,
    ): DesktopNotificationEvent? {
        val token = output.trim()
        if (token.isEmpty()) return null
        if (token == "default") {
            return DesktopNotificationEvent.Clicked(payload.id, payload.chatId)
        }
        val matched = payload.actions.firstOrNull { it.id == token } ?: return null
        return DesktopNotificationEvent.ActionInvoked(
            notificationId = payload.id,
            chatId = payload.chatId,
            actionId = matched.id,
            replyText = null,
        )
    }

    override fun show(
        payload: DesktopNotificationPayload,
        onEvent: (DesktopNotificationEvent) -> Unit,
    ): Boolean {
        if (!notifySendAvailable) return false
        return runCatching {
            val proc =
                ProcessBuilder(buildNotifySendCommand(payload))
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start()
            val output = proc.inputStream.bufferedReader().readText().trim()
            val exited = proc.waitFor(NOTIFY_WAIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!exited) {
                proc.destroyForcibly()
                return@runCatching true
            }
            val parsed = parseNotifySendOutput(payload, output)
            if (parsed is DesktopNotificationEvent.ActionInvoked) {
                val action = payload.actions.firstOrNull { it.id == parsed.actionId }
                if (action?.isTextInput == true && zenityAvailable) {
                    val reply = promptZenityReply(payload.title, action.placeholder)
                    if (!reply.isNullOrBlank()) {
                        onEvent(parsed.copy(replyText = reply))
                    }
                } else {
                    onEvent(parsed)
                }
            } else if (parsed != null) {
                onEvent(parsed)
            }
            true
        }.getOrDefault(false)
    }

    private fun promptZenityReply(
        title: String,
        placeholder: String,
    ): String? =
        runCatching {
            val proc =
                ProcessBuilder(
                    "zenity",
                    "--entry",
                    "--title=Reply to $title",
                    "--text=$placeholder",
                ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            val reply = proc.inputStream.bufferedReader().readText().trim()
            val ok = proc.waitFor(60L, TimeUnit.SECONDS) && proc.exitValue() == 0
            if (ok) reply.takeIf { it.isNotBlank() } else null
        }.getOrNull()

    private const val MAX_LINUX_TITLE_LEN = 120
    private const val MAX_LINUX_BODY_LEN = 400
    private const val NOTIFY_WAIT_TIMEOUT_SECONDS = 120L
}
