package dev.zophop.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * macOS native notification bridge backed by the `ZopHopNotifier` `UNUserNotificationCenter` helper.
 *
 * Looks for a bundled signed `ZopHopNotifier` executable next to the `.app` bundle (or in `~/.zophop/bin/`).
 * Supports native Notification Center click routing, `UNTextInputNotificationAction` inline reply,
 * and `UNNotificationAction` custom buttons. Falls back cleanly to AWT `TrayIcon` when not bundled.
 */
object MacOsNativeNotificationBridge : NativeDesktopNotificationBridge {
    private val isMacOs: Boolean =
        System.getProperty("os.name").orEmpty().lowercase().contains("mac")

    private val json = Json { encodeDefaults = true }

    @Serializable
    private data class WireAction(
        val id: String,
        val label: String,
        val isTextInput: Boolean,
        val placeholder: String,
        val submitLabel: String,
    )

    @Serializable
    private data class WirePayload(
        val id: String,
        val title: String,
        val body: String,
        val chatId: String,
        val actions: List<WireAction>,
    )

    private fun resolveHelperBinary(): File? {
        if (!isMacOs) return null
        val candidates =
            listOfNotNull(
                System.getProperty("zophop.macos.notifier")?.let(::File),
                File(System.getProperty("user.home"), ".zophop/bin/ZopHopNotifier.app/Contents/MacOS/ZopHopNotifier"),
                File("desktopApp/native/macos/build/ZopHopNotifier.app/Contents/MacOS/ZopHopNotifier"),
                File(System.getProperty("user.home"), ".zophop/bin/ZopHopNotifier"),
                File("desktopApp/native/macos/ZopHopNotifier"),
            )
        return candidates.firstOrNull { it.isFile && it.canExecute() }
    }

    override fun isAvailable(): Boolean = resolveHelperBinary() != null

    internal fun parseHelperOutput(
        payload: DesktopNotificationPayload,
        line: String,
    ): DesktopNotificationEvent? {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed == "CLICK") {
            return DesktopNotificationEvent.Clicked(payload.id, payload.chatId)
        }
        if (trimmed.startsWith("ACTION:")) {
            val rest = trimmed.removePrefix("ACTION:")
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
        val helper = resolveHelperBinary() ?: return false
        val wire =
            WirePayload(
                id = payload.id,
                title = payload.title,
                body = payload.body,
                chatId = payload.chatId,
                actions =
                    payload.actions.map {
                        WireAction(
                            id = it.id,
                            label = it.label,
                            isTextInput = it.isTextInput,
                            placeholder = it.placeholder,
                            submitLabel = it.submitLabel,
                        )
                    },
            )
        return runCatching {
            val proc =
                ProcessBuilder(helper.absolutePath)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start()
            proc.outputStream.bufferedWriter().use {
                it.write(json.encodeToString(wire))
            }
            val outputRef = java.util.concurrent.atomic.AtomicReference("")
            val readerThread =
                Thread {
                    outputRef.set(
                        runCatching { proc.inputStream.bufferedReader().readText().trim() }.getOrDefault(""),
                    )
                }.apply {
                    isDaemon = true
                    name = "zophop-macos-notifier-reader"
                    start()
                }
            val exited = proc.waitFor(70L, TimeUnit.SECONDS)
            if (!exited) {
                proc.destroyForcibly()
                return@runCatching true
            }
            readerThread.join(1_000L)
            parseHelperOutput(payload, outputRef.get())?.let(onEvent)
            true
        }.getOrDefault(false)
    }
}
