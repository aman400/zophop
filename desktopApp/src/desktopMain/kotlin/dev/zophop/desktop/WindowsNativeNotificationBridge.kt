package dev.zophop.desktop

import java.util.concurrent.TimeUnit

/**
 * Windows 10/11 native ToastNotificationManager bridge via PowerShell WinRT XML.
 *
 * Supports:
 * - Click-to-open-chat
 * - Native inline `<input type="text">` direct reply
 * - Native custom `<action>` buttons
 */
object WindowsNativeNotificationBridge : NativeDesktopNotificationBridge {
    private val isWindows: Boolean =
        System.getProperty("os.name").orEmpty().lowercase().contains("win")

    override fun isAvailable(): Boolean = isWindows

    internal fun buildToastXml(payload: DesktopNotificationPayload): String {
        val title = escapeXmlText(payload.title.take(MAX_WIN_TITLE_LEN))
        val body = escapeXmlText(payload.body.take(MAX_WIN_BODY_LEN))
        val textInputAction = payload.actions.firstOrNull { it.isTextInput }
        val actionsXml =
            buildString {
                if (payload.actions.isNotEmpty()) {
                    append("<actions>")
                    if (textInputAction != null) {
                        append(
                            "<input id=\"replyText\" type=\"text\" placeHolderContent=\"" +
                                escapeXmlText(textInputAction.placeholder) + "\"/>",
                        )
                    }
                    for (action in payload.actions) {
                        val content = escapeXmlText(action.label)
                        val arg = escapeXmlText("action:${action.id}")
                        val extra = if (action.isTextInput) " hint-inputId=\"replyText\"" else ""
                        append("<action content=\"$content\" arguments=\"$arg\" activationType=\"foreground\"$extra/>")
                    }
                    append("</actions>")
                }
            }
        return "<toast launch=\"click\" activationType=\"foreground\">" +
            "<visual><binding template=\"ToastGeneric\">" +
            "<text>$title</text>" +
            "<text>$body</text>" +
            "</binding></visual>" +
            actionsXml +
            "</toast>"
    }

    internal fun parseCallbackLine(
        payload: DesktopNotificationPayload,
        line: String,
    ): DesktopNotificationEvent? {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed == "dismissed") return null
        if (trimmed == "click") {
            return DesktopNotificationEvent.Clicked(payload.id, payload.chatId)
        }
        if (trimmed.startsWith("action:")) {
            val rest = trimmed.removePrefix("action:")
            val sep = rest.indexOf('|')
            val actionId = if (sep >= 0) rest.substring(0, sep) else rest
            val replyText = if (sep >= 0) rest.substring(sep + 1).ifBlank { null } else null
            return DesktopNotificationEvent.ActionInvoked(
                notificationId = payload.id,
                chatId = payload.chatId,
                actionId = actionId,
                replyText = replyText,
            )
        }
        return null
    }

    override fun show(
        payload: DesktopNotificationPayload,
        onEvent: (DesktopNotificationEvent) -> Unit,
    ): Boolean {
        if (!isWindows) return false
        val xml = buildToastXml(payload)
        val script =
            """
            [Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime] | Out-Null
            [Windows.Data.Xml.Dom.XmlDocument, Windows.Data.Xml.Dom.XmlDocument, ContentType = WindowsRuntime] | Out-Null
            ${'$'}xml = New-Object Windows.Data.Xml.Dom.XmlDocument
            ${'$'}xml.LoadXml(${'$'}env:ZOPHOP_TOAST_XML)
            ${'$'}toast = New-Object Windows.UI.Notifications.ToastNotification ${'$'}xml
            ${'$'}done = [System.Threading.ManualResetEventSlim]::new(${'$'}false)
            ${'$'}result = ""
            Register-ObjectEvent -InputObject ${'$'}toast -EventName Activated -Action {
                ${'$'}argsStr = [string]${'$'}EventArgs.Arguments
                ${'$'}reply = ""
                try { ${'$'}reply = [string]${'$'}EventArgs.UserInput['replyText'] } catch {}
                if (${'$'}argsStr.StartsWith("action:")) {
                    ${'$'}script:result = "${'$'}argsStr|${'$'}reply"
                } else {
                    ${'$'}script:result = "click"
                }
                ${'$'}done.Set()
            } | Out-Null
            Register-ObjectEvent -InputObject ${'$'}toast -EventName Dismissed -Action {
                ${'$'}script:result = "dismissed"
                ${'$'}done.Set()
            } | Out-Null
            ${'$'}notifier = [Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier("ZopHop")
            ${'$'}notifier.Show(${'$'}toast)
            ${'$'}done.Wait(60000) | Out-Null
            Write-Output ${'$'}result
            """.trimIndent()

        return runCatching {
            val pb =
                ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command", script)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
            pb.environment()["ZOPHOP_TOAST_XML"] = xml
            val proc = pb.start()
            val out = proc.inputStream.bufferedReader().readText().trim()
            val exited = proc.waitFor(70L, TimeUnit.SECONDS)
            if (!exited) {
                proc.destroyForcibly()
                return@runCatching true
            }
            parseCallbackLine(payload, out)?.let(onEvent)
            true
        }.getOrDefault(false)
    }

    private const val MAX_WIN_TITLE_LEN = 120
    private const val MAX_WIN_BODY_LEN = 400
}
