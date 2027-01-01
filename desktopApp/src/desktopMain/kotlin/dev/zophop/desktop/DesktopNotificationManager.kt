package dev.zophop.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.CheckboxMenuItem
import java.awt.Color
import java.awt.EventQueue
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.Taskbar
import java.awt.TrayIcon
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.util.Collections
import java.util.LinkedHashMap
import java.util.UUID
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine
import kotlin.math.PI
import kotlin.math.sin
import kotlin.time.Duration.Companion.milliseconds

enum class DesktopNotificationType {
    MESSAGE,
    CALL,
    SYSTEM,
}

data class DesktopInAppNotification(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val body: String,
    val type: DesktopNotificationType = DesktopNotificationType.SYSTEM,
    val chatId: String = "",
    val timestampMs: Long = System.currentTimeMillis(),
)

/**
 * Cross-platform Desktop notification, ringtone, Dock/Taskbar badge, and OS attention manager.
 * - macOS: SystemTray notifications attributed to ZopHop + Dock badge + Dock bounce (avoids osascript/Script Editor)
 * - Linux: notify-send (critical urgency for calls) with SystemTray fallback
 * - Windows / fallback: SystemTray balloon notifications with rendered ZopHop tray icon
 */
class DesktopNotificationManager(
    private val soundEnabledProvider: () -> Boolean = { true },
    private val isWindowFocusedProvider: () -> Boolean = { true },
    private val onActivateWindow: () -> Unit = {},
    private val onOpenChat: (chatId: String) -> Unit = {},
) {
    @Volatile
    var windowFocusedProvider: () -> Boolean = isWindowFocusedProvider

    @Volatile
    var activateWindowHandler: () -> Unit = onActivateWindow

    @Volatile
    var quitAppHandler: () -> Unit = {}

    @Volatile
    var toggleSoundHandler: (() -> Unit)? = null

    @Volatile
    var ringPhoneHandler: (() -> Unit)? = null

    @Volatile
    var openChatHandler: (chatId: String) -> Unit = onOpenChat

    @Volatile
    var replyHandler: ((chatId: String, replyText: String) -> Unit)? = null

    @Volatile
    var customActionHandler: ((chatId: String, actionId: String, replyText: String?) -> Unit)? = null

    @Volatile
    private var lastNotificationChatId: String = ""

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val osName = System.getProperty("os.name").orEmpty().lowercase()
    private val isLinux = "nux" in osName || "nix" in osName
    private val isMacOs = "mac" in osName
    private val isWindows = "win" in osName

    private val _inAppToast = MutableStateFlow<DesktopInAppNotification?>(null)
    val inAppToast: StateFlow<DesktopInAppNotification?> = _inAppToast.asStateFlow()

    private val _soundsEnabled = MutableStateFlow(runCatching { soundEnabledProvider() }.getOrDefault(true))
    val soundsEnabled: StateFlow<Boolean> = _soundsEnabled.asStateFlow()

    private val callAlertLock = Any()
    private val activeIncomingCallId = MutableStateFlow("")
    private var toastDismissJob: Job? = null
    private var ringtoneJob: Job? = null

    @Volatile
    private var activeRingtoneLine: SourceDataLine? = null

    private val activeOutgoingRingbackCallId = MutableStateFlow<String?>(null)
    private var outgoingRingbackJob: Job? = null

    @Volatile
    private var activeOutgoingRingbackLine: SourceDataLine? = null

    private val seenMessageNotificationIds =
        Collections.synchronizedSet(
            Collections.newSetFromMap(
                object : LinkedHashMap<String, Boolean>(MAX_SEEN_IDS, 0.75f, true) {
                    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean =
                        size > MAX_SEEN_IDS
                },
            ),
        )

    @Volatile
    private var trayIcon: TrayIcon? = null

    @Volatile
    private var trayPopupMenu: PopupMenu? = null

    @Volatile
    private var findMyPhoneVisible: Boolean = false

    private fun runOnEdt(block: () -> Unit) {
        if (EventQueue.isDispatchThread()) {
            runCatching(block)
        } else {
            runCatching { EventQueue.invokeLater { runCatching(block) } }
        }
    }

    fun updateSoundsEnabled(
        enabled: Boolean,
        notify: Boolean = false,
    ) {
        _soundsEnabled.value = enabled
        if (!enabled) {
            stopIncomingCallAlert()
            stopOutgoingRingback()
        }
        val menu = trayPopupMenu
        if (menu != null) {
            runOnEdt { rebuildTrayMenu(menu) }
        }
        if (notify) {
            emitInAppToast(
                DesktopInAppNotification(
                    title = if (enabled) "Sounds Enabled" else "Sounds Muted",
                    body =
                        if (enabled) {
                            "Message chimes and call ringtones are now on."
                        } else {
                            "Message chimes and call ringtones are muted. Banners still appear."
                        },
                    type = DesktopNotificationType.SYSTEM,
                ),
            )
        }
    }

    fun setFindMyPhoneVisible(visible: Boolean) {
        if (findMyPhoneVisible == visible && trayPopupMenu != null) return
        findMyPhoneVisible = visible
        val menu = trayPopupMenu ?: return
        runOnEdt { rebuildTrayMenu(menu) }
    }

    private fun rebuildTrayMenu(menu: PopupMenu) {
        val enabled = _soundsEnabled.value
        menu.removeAll()
        menu.add(
            MenuItem("Open ZopHop").apply {
                addActionListener { activateWindowHandler() }
            },
        )
        menu.add(
            CheckboxMenuItem(if (enabled) "Sounds: On" else "Sounds: Off", enabled).apply {
                addItemListener { toggleSoundHandler?.invoke() }
            },
        )
        if (findMyPhoneVisible) {
            menu.add(
                MenuItem("Find My Phone (Ring)").apply {
                    addActionListener { ringPhoneHandler?.invoke() }
                },
            )
        }
        menu.addSeparator()
        menu.add(
            MenuItem("Quit ZopHop").apply {
                addActionListener { quitAppHandler() }
            },
        )
    }

    fun ensureTrayIcon() {
        _soundsEnabled.value = runCatching { soundEnabledProvider() }.getOrDefault(true)
        if (!SystemTray.isSupported()) return
        runCatching {
            val tray = SystemTray.getSystemTray()
            val existing = tray.trayIcons.firstOrNull { it.toolTip?.startsWith("ZopHop") == true }
            if (existing != null) {
                trayIcon = existing
                val menu = existing.popupMenu
                if (menu != null) {
                    trayPopupMenu = menu
                    runOnEdt { rebuildTrayMenu(menu) }
                }
                return
            }
            val menu = PopupMenu().also { rebuildTrayMenu(it) }
            trayPopupMenu = menu
            val trayImage = createThemeAwareTrayImage()
            val icon =
                TrayIcon(trayImage, "ZopHop", menu).apply {
                    isImageAutoSize = true
                    addActionListener {
                        activateWindowHandler()
                        val targetChat = lastNotificationChatId
                        if (targetChat.isNotBlank()) {
                            openChatHandler(targetChat)
                        }
                    }
                }
            tray.add(icon)
            trayIcon = icon
        }
    }

    fun updateUnreadBadge(unreadCount: Int) {
        val label = if (unreadCount > 0) (if (unreadCount > 99) "99+" else unreadCount.toString()) else ""
        runCatching {
            if (Taskbar.isTaskbarSupported()) {
                val taskbar = Taskbar.getTaskbar()
                if (taskbar.isSupported(Taskbar.Feature.ICON_BADGE_TEXT)) {
                    taskbar.setIconBadge(label)
                }
            }
        }
        trayIcon?.toolTip = if (unreadCount > 0) "ZopHop ($label unread)" else "ZopHop"
    }

    fun notifyMessage(
        messageId: String,
        chatId: String,
        senderName: String,
        preview: String,
    ) {
        if (messageId.isNotBlank() && !seenMessageNotificationIds.add(messageId)) return
        val cleanTitle = senderName.ifBlank { "New Message" }
        val cleanBody = preview.ifBlank { "Sent a message" }
        val soundEnabled = soundEnabledProvider()

        val messageActions =
            listOf(
                DesktopNotificationAction(
                    id = ACTION_REPLY,
                    label = "Reply",
                    isTextInput = true,
                    placeholder = "Reply to $cleanTitle…",
                    submitLabel = "Send",
                ),
                DesktopNotificationAction(
                    id = ACTION_MARK_READ,
                    label = "Mark Read",
                ),
            )
        showOsNotification(
            DesktopNotificationPayload(
                id = messageId.ifBlank { UUID.randomUUID().toString() },
                title = cleanTitle,
                body = cleanBody,
                type = DesktopNotificationType.MESSAGE,
                chatId = chatId,
                actions = messageActions,
            ),
        )
        if (!windowFocusedProvider()) {
            requestTaskbarAttention(critical = false)
            emitInAppToast(
                DesktopInAppNotification(
                    title = cleanTitle,
                    body = cleanBody,
                    type = DesktopNotificationType.MESSAGE,
                    chatId = chatId,
                ),
            )
        } else if (soundEnabled) {
            playMessageChimeAsync()
        }
    }

    fun notifyIncomingCall(
        callId: String,
        callerName: String,
        mediaType: String,
    ) {
        val effectiveCallId = callId.trim()
        val shouldStartAlert =
            if (effectiveCallId.isEmpty()) {
                true
            } else {
                synchronized(callAlertLock) {
                    if (activeIncomingCallId.value == effectiveCallId && ringtoneJob?.isActive == true) {
                        return
                    }
                    if (activeIncomingCallId.value == effectiveCallId) {
                        false
                    } else {
                        activeIncomingCallId.value = effectiveCallId
                        true
                    }
                }
            }
        if (!shouldStartAlert) return

        val cleanCaller = callerName.ifBlank { "Unknown caller" }
        val callKind = if (mediaType.equals("VIDEO", ignoreCase = true)) "video" else "audio"
        val title = "Incoming $callKind call"
        val body = cleanCaller

        showOsNotification(
            DesktopNotificationPayload(
                id = effectiveCallId.ifBlank { UUID.randomUUID().toString() },
                title = title,
                body = body,
                type = DesktopNotificationType.CALL,
                actions =
                    listOf(
                        DesktopNotificationAction(id = ACTION_ANSWER, label = "Answer"),
                        DesktopNotificationAction(id = ACTION_DECLINE, label = "Decline"),
                    ),
            ),
        )
        requestTaskbarAttention(critical = true)
        activateWindowHandler()
        startRingtone(callId)
    }

    fun stopIncomingCallAlert(callId: String = "") {
        synchronized(callAlertLock) {
            if (callId.isBlank() || activeIncomingCallId.value == callId) {
                activeIncomingCallId.value = ""
                ringtoneJob?.cancel()
                ringtoneJob = null
                runCatching {
                    activeRingtoneLine?.stop()
                    activeRingtoneLine?.close()
                }
                activeRingtoneLine = null
            }
        }
    }

    fun notifySystem(
        title: String,
        body: String,
    ) {
        showOsNotification(
            title = title,
            body = body,
            type = DesktopNotificationType.SYSTEM,
        )
        emitInAppToast(
            DesktopInAppNotification(
                title = title,
                body = body,
                type = DesktopNotificationType.SYSTEM,
            ),
        )
    }

    fun notifyCompanionAlert(
        title: String,
        body: String,
        playSound: Boolean = true,
    ) {
        notifySystem(title = title, body = body)
        if (playSound && soundEnabledProvider()) {
            playMessageChimeAsync()
        }
    }

    fun sendTestNotification() {
        notifySystem(
            title = "ZopHop Notifications Enabled",
            body = "You will be notified here for incoming messages and calls.",
        )
        if (soundEnabledProvider()) {
            playMessageChimeAsync()
        }
    }

    fun dismissToast() {
        toastDismissJob?.cancel()
        _inAppToast.value = null
    }

    fun onToastClicked(toast: DesktopInAppNotification) {
        dismissToast()
        activateWindowHandler()
        if (toast.chatId.isNotBlank()) {
            openChatHandler(toast.chatId)
        }
    }

    fun shutdown() {
        stopIncomingCallAlert()
        stopOutgoingRingback()
        toastDismissJob?.cancel()
        scope.cancel()
        runCatching {
            val icon = trayIcon
            if (icon != null && SystemTray.isSupported()) {
                SystemTray.getSystemTray().remove(icon)
            }
        }
    }

    private fun emitInAppToast(toast: DesktopInAppNotification) {
        _inAppToast.value = toast
        toastDismissJob?.cancel()
        toastDismissJob =
            scope.launch {
                delay(TOAST_AUTO_DISMISS_MS.milliseconds)
                if (_inAppToast.value?.id == toast.id) {
                    _inAppToast.value = null
                }
            }
    }

    private fun requestTaskbarAttention(critical: Boolean) {
        runCatching {
            if (Taskbar.isTaskbarSupported()) {
                val taskbar = Taskbar.getTaskbar()
                if (taskbar.isSupported(Taskbar.Feature.USER_ATTENTION)) {
                    taskbar.requestUserAttention(true, critical)
                }
            }
        }
    }

    fun notifyWithActions(payload: DesktopNotificationPayload) {
        showOsNotification(payload)
    }

    private fun handleNativeNotificationEvent(event: DesktopNotificationEvent) {
        when (event) {
            is DesktopNotificationEvent.Clicked -> {
                activateWindowHandler()
                if (event.chatId.isNotBlank()) {
                    openChatHandler(event.chatId)
                }
            }
            is DesktopNotificationEvent.ActionInvoked -> {
                when (event.actionId) {
                    ACTION_REPLY -> {
                        val reply = event.replyText?.trim().orEmpty()
                        if (reply.isNotBlank() && event.chatId.isNotBlank()) {
                            replyHandler?.invoke(event.chatId, reply)
                        } else {
                            activateWindowHandler()
                            if (event.chatId.isNotBlank()) openChatHandler(event.chatId)
                        }
                    }
                    else -> customActionHandler?.invoke(event.chatId, event.actionId, event.replyText)
                }
            }
        }
    }

    private fun showOsNotification(
        title: String,
        body: String,
        type: DesktopNotificationType,
        chatId: String = "",
        actions: List<DesktopNotificationAction> = emptyList(),
    ) {
        showOsNotification(
            DesktopNotificationPayload(
                title = title,
                body = body,
                type = type,
                chatId = chatId,
                actions = actions,
            ),
        )
    }

    private fun showOsNotification(payload: DesktopNotificationPayload) {
        if (payload.chatId.isNotBlank()) {
            lastNotificationChatId = payload.chatId
        }
        scope.launch {
            val bridge: NativeDesktopNotificationBridge? =
                when {
                    isMacOs -> MacOsNativeNotificationBridge
                    isLinux -> LinuxNativeNotificationBridge
                    isWindows -> WindowsNativeNotificationBridge
                    else -> null
                }
            val delivered =
                bridge?.takeIf { it.isAvailable() }?.show(payload, ::handleNativeNotificationEvent) == true
            if (!delivered) {
                // Fallback to AWT SystemTray (keeps notifications attributed to ZopHop without Script Editor).
                showTrayNotification(payload.title, payload.body, payload.type)
            }
        }
    }

    private fun showTrayNotification(
        title: String,
        body: String,
        type: DesktopNotificationType,
    ) {
        ensureTrayIcon()
        val msgType =
            when (type) {
                DesktopNotificationType.CALL -> TrayIcon.MessageType.WARNING
                else -> TrayIcon.MessageType.INFO
            }
        runCatching {
            trayIcon?.displayMessage(title.take(MAX_TITLE_LEN), body.take(MAX_BODY_LEN), msgType)
        }
    }

    private fun startRingtone(callId: String) {
        if (!soundEnabledProvider() || callId.isBlank()) return
        synchronized(callAlertLock) {
            if (activeIncomingCallId.value == callId && ringtoneJob?.isActive == true) return
            activeIncomingCallId.value = callId
            ringtoneJob?.cancel()
            runCatching {
                activeRingtoneLine?.stop()
                activeRingtoneLine?.close()
            }
            activeRingtoneLine = null
            ringtoneJob =
                scope.launch {
                    val maxCycles = 20 // ~45s auto-stop safety
                    var cycle = 0
                    while (isActive && cycle < maxCycles && activeIncomingCallId.value == callId) {
                        playToneBurst(freqHz = 440.0, durationMs = 380, volume = 0.22, trackForRingtone = true)
                        if (!isActive || activeIncomingCallId.value != callId) break
                        delay(100.milliseconds)
                        playToneBurst(freqHz = 554.37, durationMs = 420, volume = 0.22, trackForRingtone = true)
                        delay(1400.milliseconds)
                        cycle++
                    }
                }
        }
    }

    fun startOutgoingRingback(callId: String) {
        if (!soundEnabledProvider() || callId.isBlank()) return
        synchronized(callAlertLock) {
            if (activeOutgoingRingbackCallId.value == callId && outgoingRingbackJob?.isActive == true) return
            stopOutgoingRingbackLocked()
            activeOutgoingRingbackCallId.value = callId
            outgoingRingbackJob =
                scope.launch {
                    val maxCycles = 18
                    var cycle = 0
                    while (isActive && cycle < maxCycles && activeOutgoingRingbackCallId.value == callId) {
                        playDualToneBurst(
                            freqHzA = 440.0,
                            freqHzB = 480.0,
                            durationMs = 1100,
                            volume = 0.08,
                        )
                        if (!isActive || activeOutgoingRingbackCallId.value != callId) break
                        delay(2600.milliseconds)
                        cycle++
                    }
                }
        }
    }

    fun stopOutgoingRingback(callId: String? = null) {
        synchronized(callAlertLock) {
            if (callId != null && activeOutgoingRingbackCallId.value != callId) return
            stopOutgoingRingbackLocked()
        }
    }

    private fun stopOutgoingRingbackLocked() {
        activeOutgoingRingbackCallId.value = null
        outgoingRingbackJob?.cancel()
        outgoingRingbackJob = null
        runCatching {
            activeOutgoingRingbackLine?.stop()
            activeOutgoingRingbackLine?.close()
        }
        activeOutgoingRingbackLine = null
    }

    private fun playDualToneBurst(
        freqHzA: Double,
        freqHzB: Double,
        durationMs: Int,
        volume: Double,
    ) {
        runCatching {
            val sampleRate = 22_050f
            val numSamples = (sampleRate * durationMs / 1000f).toInt()
            val fadeIn = (sampleRate * 0.08f).toInt().coerceAtLeast(1)
            val fadeOut = (sampleRate * 0.14f).toInt().coerceAtLeast(1)
            val pcm = ByteArray(numSamples)
            for (i in 0 until numSamples) {
                val env =
                    when {
                        i < fadeIn -> i / fadeIn.toDouble()
                        i > numSamples - fadeOut -> (numSamples - i).coerceAtLeast(0) / fadeOut.toDouble()
                        else -> 1.0
                    }
                val wave =
                    0.55 * sin(2.0 * PI * freqHzA * i / sampleRate) +
                        0.45 * sin(2.0 * PI * freqHzB * i / sampleRate)
                val sample = wave * env * volume
                pcm[i] = (sample * 127.0).toInt().coerceIn(-127, 127).toByte()
            }
            val format = AudioFormat(sampleRate, 8, 1, true, false)
            AudioSystem.getSourceDataLine(format).use { line ->
                activeOutgoingRingbackLine = line
                try {
                    line.open(format)
                    line.start()
                    line.write(pcm, 0, pcm.size)
                    line.drain()
                } finally {
                    if (activeOutgoingRingbackLine === line) {
                        activeOutgoingRingbackLine = null
                    }
                }
            }
        }
    }

    private fun playMessageChimeAsync() {
        scope.launch {
            playToneBurst(freqHz = 659.25, durationMs = 95, volume = 0.14)
            playToneBurst(freqHz = 880.0, durationMs = 120, volume = 0.12)
        }
    }

    private fun playToneBurst(
        freqHz: Double,
        durationMs: Int,
        volume: Double,
        trackForRingtone: Boolean = false,
    ) {
        runCatching {
            val sampleRate = 22_050f
            val numSamples = (sampleRate * durationMs / 1000f).toInt()
            val pcm = ByteArray(numSamples)
            for (i in 0 until numSamples) {
                val env =
                    when {
                        i < 120 -> i / 120.0
                        i > numSamples - 240 -> (numSamples - i).coerceAtLeast(0) / 240.0
                        else -> 1.0
                    }
                val sample = sin(2.0 * PI * freqHz * i / sampleRate) * env * volume
                pcm[i] = (sample * 127.0).toInt().coerceIn(-127, 127).toByte()
            }
            val format = AudioFormat(sampleRate, 8, 1, true, false)
            AudioSystem.getSourceDataLine(format).use { line ->
                if (trackForRingtone) {
                    activeRingtoneLine = line
                }
                try {
                    line.open(format)
                    line.start()
                    line.write(pcm, 0, pcm.size)
                    line.drain()
                } finally {
                    if (trackForRingtone && activeRingtoneLine === line) {
                        activeRingtoneLine = null
                    }
                }
            }
        }
    }

    companion object {
        private const val MAX_SEEN_IDS = 200
        private const val MAX_TITLE_LEN = 100
        private const val MAX_BODY_LEN = 220
        private const val TOAST_AUTO_DISMISS_MS = 4_500L

        fun createThemeAwareTrayImage(): BufferedImage {
            val os = System.getProperty("os.name").orEmpty().lowercase()
            return when {
                os.contains("mac") -> {
                    System.setProperty("apple.awt.enableTemplateImages", "true")
                    // macOS treats pure black + alpha template images as adaptive menu bar icons
                    renderZopHopTrayImage(size = 44, tint = Color.BLACK)
                }
                os.contains("win") -> {
                    val lightTaskbar = isWindowsLightTaskbar()
                    renderZopHopTrayImage(size = 32, tint = if (lightTaskbar) Color(0x11, 0x18, 0x27) else Color.WHITE)
                }
                else -> renderZopHopTrayImage(size = 32, tint = Color.WHITE)
            }
        }

        private fun isWindowsLightTaskbar(): Boolean =
            runCatching {
                val proc =
                    ProcessBuilder(
                        "reg",
                        "query",
                        "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
                        "/v",
                        "SystemUsesLightTheme",
                    ).redirectErrorStream(true).start()
                val output = proc.inputStream.bufferedReader().use { it.readText() }
                proc.waitFor()
                output.contains("0x1")
            }.getOrDefault(false)

        /**
         * Renders the monochrome ZopHop mark matching app/src/main/res/drawable/ic_notification.xml:
         * filled circle in [tint] with the bolt path and two end-ring nodes cut out as transparent.
         */
        fun renderZopHopTrayImage(
            size: Int,
            tint: Color = Color.WHITE,
        ): BufferedImage {
            val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics()
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
                val s = size / 24f

                // Outer filled circle (viewport 24x24, radius 11)
                g.composite = AlphaComposite.SrcOver
                g.color = tint
                g.fill(Ellipse2D.Float(1f * s, 1f * s, 22f * s, 22f * s))

                // Cut out the bolt path and outer node rings as transparent (matching ic_notification.xml)
                g.composite = AlphaComposite.Clear
                val bolt =
                    Path2D.Float().apply {
                        moveTo(14.81f * s, 5.65f * s)
                        lineTo(10.05f * s, 12.28f * s)
                        lineTo(14.25f * s, 12.28f * s)
                        lineTo(9.19f * s, 18.35f * s)
                    }
                g.stroke = BasicStroke(2.12f * s, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                g.draw(bolt)

                // Top-right and bottom-left outer node cutouts (radius 2.2)
                g.fill(Ellipse2D.Float((14.81f - 2.2f) * s, (5.65f - 2.2f) * s, 4.4f * s, 4.4f * s))
                g.fill(Ellipse2D.Float((9.19f - 2.2f) * s, (18.35f - 2.2f) * s, 4.4f * s, 4.4f * s))

                // Restore inner node dots (radius 0.85) in tint to preserve the hollow ring mark
                g.composite = AlphaComposite.SrcOver
                g.color = tint
                g.fill(Ellipse2D.Float((14.81f - 0.85f) * s, (5.65f - 0.85f) * s, 1.7f * s, 1.7f * s))
                g.fill(Ellipse2D.Float((9.19f - 0.85f) * s, (18.35f - 0.85f) * s, 1.7f * s, 1.7f * s))
            } finally {
                g.dispose()
            }
            return img
        }

        const val ACTION_REPLY = "reply"
        const val ACTION_MARK_READ = "mark_read"
        const val ACTION_ANSWER = "answer"
        const val ACTION_DECLINE = "decline"
    }
}
