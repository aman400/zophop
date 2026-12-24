package dev.zophop.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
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
 * - macOS: native Notification Center banners via osascript + Dock badge + Dock bounce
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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val osName = System.getProperty("os.name").orEmpty().lowercase()
    private val isMac = "mac" in osName || "darwin" in osName
    private val isLinux = "nux" in osName || "nix" in osName

    private val _inAppToast = MutableStateFlow<DesktopInAppNotification?>(null)
    val inAppToast: StateFlow<DesktopInAppNotification?> = _inAppToast.asStateFlow()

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

    fun setFindMyPhoneVisible(visible: Boolean) {
        if (findMyPhoneVisible == visible && trayPopupMenu != null) return
        findMyPhoneVisible = visible
        runCatching {
            val menu = trayPopupMenu ?: return
            rebuildTrayMenu(menu)
        }
    }

    private fun rebuildTrayMenu(menu: PopupMenu) {
        menu.removeAll()
        menu.add(
            MenuItem("Open ZopHop").apply {
                addActionListener { activateWindowHandler() }
            },
        )
        menu.add(
            MenuItem("Toggle Sounds").apply {
                addActionListener { toggleSoundHandler?.invoke() }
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
        if (!SystemTray.isSupported()) return
        runCatching {
            val tray = SystemTray.getSystemTray()
            val existing = tray.trayIcons.firstOrNull { it.toolTip?.startsWith("ZopHop") == true }
            if (existing != null) {
                trayIcon = existing
                val menu = existing.popupMenu
                if (menu != null) {
                    trayPopupMenu = menu
                    rebuildTrayMenu(menu)
                }
                return
            }
            val menu = PopupMenu().also { rebuildTrayMenu(it) }
            trayPopupMenu = menu
            val trayImage = createThemeAwareTrayImage()
            val icon =
                TrayIcon(trayImage, "ZopHop", menu).apply {
                    isImageAutoSize = true
                    addActionListener { activateWindowHandler() }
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

        showOsNotification(
            title = cleanTitle,
            body = cleanBody,
            type = DesktopNotificationType.MESSAGE,
            playSound = soundEnabled,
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
        val shouldStartAlert =
            synchronized(callAlertLock) {
                if (activeIncomingCallId.value == callId && ringtoneJob?.isActive == true) {
                    return
                }
                if (callId.isNotBlank() && activeIncomingCallId.value == callId) {
                    false
                } else {
                    activeIncomingCallId.value = callId
                    true
                }
            }
        if (!shouldStartAlert) return

        val cleanCaller = callerName.ifBlank { "Unknown caller" }
        val callKind = if (mediaType.equals("VIDEO", ignoreCase = true)) "video" else "audio"
        val title = "Incoming $callKind call"
        val body = cleanCaller

        showOsNotification(
            title = title,
            body = body,
            type = DesktopNotificationType.CALL,
            playSound = false, // We play our own looping ringtone below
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
            playSound = false,
        )
        emitInAppToast(
            DesktopInAppNotification(
                title = title,
                body = body,
                type = DesktopNotificationType.SYSTEM,
            ),
        )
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

    private fun showOsNotification(
        title: String,
        body: String,
        type: DesktopNotificationType,
        playSound: Boolean,
    ) {
        scope.launch {
            val delivered =
                when {
                    isMac -> showMacNotification(title, body, playSound, type)
                    isLinux -> showLinuxNotification(title, body, type)
                    else -> false
                }
            if (!delivered) {
                showTrayNotification(title, body, type)
            }
        }
    }

    private fun showMacNotification(
        title: String,
        body: String,
        playSound: Boolean,
        type: DesktopNotificationType,
    ): Boolean {
        val safeTitle = escapeAppleScript(title.take(MAX_TITLE_LEN))
        val safeBody = escapeAppleScript(body.take(MAX_BODY_LEN))
        val soundClause =
            when {
                !playSound -> ""
                type == DesktopNotificationType.CALL -> " sound name \"Glass\""
                else -> " sound name \"default\""
            }
        val script = "display notification \"$safeBody\" with title \"$safeTitle\"$soundClause"
        return runCatching {
            val proc = ProcessBuilder("osascript", "-e", script).start()
            proc.waitFor() == 0
        }.getOrDefault(false)
    }

    private fun showLinuxNotification(
        title: String,
        body: String,
        type: DesktopNotificationType,
    ): Boolean {
        val urgency = if (type == DesktopNotificationType.CALL) "critical" else "normal"
        return runCatching {
            val proc =
                ProcessBuilder(
                    "notify-send",
                    "--app-name=ZopHop",
                    "--urgency=$urgency",
                    title.take(MAX_TITLE_LEN),
                    body.take(MAX_BODY_LEN),
                ).start()
            proc.waitFor() == 0
        }.getOrDefault(false)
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
        if (!soundEnabledProvider()) return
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

    private fun escapeAppleScript(raw: String): String =
        raw
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", " ")
            .replace("\r", " ")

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
    }
}
