package dev.zophop.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopNativeNotificationTest {
    private val samplePayload =
        DesktopNotificationPayload(
            id = "msg-42",
            title = "Alice & Bob <Team>",
            body = "Are we still on for 5pm?",
            type = DesktopNotificationType.MESSAGE,
            chatId = "chat-99",
            actions =
                listOf(
                    DesktopNotificationAction(
                        id = "reply",
                        label = "Reply",
                        isTextInput = true,
                        placeholder = "Type reply…",
                    ),
                    DesktopNotificationAction(
                        id = "mark_read",
                        label = "Mark Read",
                    ),
                ),
        )

    @Test
    fun linuxNotifySendBuilderAndParserHandleClickAndActions() {
        val args = LinuxNativeNotificationBridge.buildNotifySendCommand(samplePayload)
        assertTrue(args.contains("--wait"))
        assertTrue(args.contains("--action=default=Open"))
        assertTrue(args.contains("--action=reply=Reply"))
        assertTrue(args.contains("--action=mark_read=Mark Read"))

        val click = LinuxNativeNotificationBridge.parseNotifySendOutput(samplePayload, "default")
        assertEquals(DesktopNotificationEvent.Clicked("msg-42", "chat-99"), click)

        val act = LinuxNativeNotificationBridge.parseNotifySendOutput(samplePayload, "mark_read")
        assertEquals(
            DesktopNotificationEvent.ActionInvoked("msg-42", "chat-99", "mark_read", null),
            act,
        )
    }

    @Test
    fun windowsToastXmlEscapesStringsAndParsesReply() {
        val xml = WindowsNativeNotificationBridge.buildToastXml(samplePayload)
        assertTrue(xml.contains("Alice &amp; Bob &lt;Team&gt;"))
        assertTrue(xml.contains("<input id=\"replyText\" type=\"text\""))
        assertTrue(xml.contains("arguments=\"action:reply\""))
        assertTrue(xml.contains("arguments=\"action:mark_read\""))

        val click = WindowsNativeNotificationBridge.parseCallbackLine(samplePayload, "click")
        assertEquals(DesktopNotificationEvent.Clicked("msg-42", "chat-99"), click)

        val reply =
            WindowsNativeNotificationBridge.parseCallbackLine(samplePayload, "action:reply|On my way!")
        assertEquals(
            DesktopNotificationEvent.ActionInvoked("msg-42", "chat-99", "reply", "On my way!"),
            reply,
        )
    }

    @Test
    fun macOsHelperParserHandlesClickAndInlineReply() {
        val click = MacOsNativeNotificationBridge.parseHelperOutput(samplePayload, "CLICK")
        assertEquals(DesktopNotificationEvent.Clicked("msg-42", "chat-99"), click)

        val reply = MacOsNativeNotificationBridge.parseHelperOutput(samplePayload, "ACTION:reply|Sure!")
        assertEquals(
            DesktopNotificationEvent.ActionInvoked("msg-42", "chat-99", "reply", "Sure!"),
            reply,
        )
    }
}
