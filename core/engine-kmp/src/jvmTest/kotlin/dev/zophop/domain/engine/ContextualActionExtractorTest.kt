package dev.zophop.domain.engine

import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextualActionExtractorTest {
    @Test
    fun extractActionsCachedSkipsNonTextMediaTypesAndCachesResults() {
        val contactMsg =
            ChatMessageEntity(
                id = "m-contact",
                chatId = "c1",
                chatTitle = "Bank",
                direction = ChatDirection.INCOMING,
                sender = "Bank",
                messageType = ChatMessageType.CONTACT,
                body = "OTP 123456",
            )
        assertTrue(ContextualActionExtractor.extractActionsCached(contactMsg, "OTP 123456").isEmpty())

        val textMsg =
            ChatMessageEntity(
                id = "m-text-1",
                chatId = "c1",
                chatTitle = "Auth",
                direction = ChatDirection.INCOMING,
                sender = "Auth",
                messageType = ChatMessageType.TEXT,
                body = "Your verification code is 748291",
            )
        val first = ContextualActionExtractor.extractActionsCached(textMsg, textMsg.body)
        val second = ContextualActionExtractor.extractActionsCached(textMsg, textMsg.body)
        assertEquals(1, first.size)
        assertEquals(ContextualActionType.COPY_OTP, first.first().type)
        assertSame(first, second)
    }

    @Test
    fun extractFastActionsPrioritizesAndCapsMaxActions() {
        val richBody =
            """
            Your login OTP is 654321.
            Meet at 12.9716, 77.5946 on 2026-12-22 14:30.
            Name: Jane Doe
            Email: jane@example.com
            Phone: +1 415 555 0199
            Link: https://example.com/agenda
            """.trimIndent()

        val all = ContextualActionExtractor.extractFastActions(body = richBody, maxActions = 5)
        assertEquals(
            listOf(
                ContextualActionType.COPY_OTP,
                ContextualActionType.OPEN_MAPS,
                ContextualActionType.SAVE_CONTACT,
                ContextualActionType.ADD_CALENDAR_EVENT,
                ContextualActionType.OPEN_LINK,
            ),
            all.map { it.type },
        )

        val capped = ContextualActionExtractor.extractFastActions(body = richBody, maxActions = 2)
        assertEquals(listOf(ContextualActionType.COPY_OTP, ContextualActionType.OPEN_MAPS), capped.map { it.type })
    }

    @Test
    fun extractContactActionParsesStructuredAndInlineContacts() {
        val structured =
            ContextualActionExtractor.extractFastActions(
                body = "Name: Alex Rivera\nCompany: Acme Corp\nPhone: +1 (415) 555-0123\nEmail: alex@acme.com",
            )
        val contact = structured.firstOrNull { it.type == ContextualActionType.SAVE_CONTACT }
        assertNotNull(contact)
        assertEquals("Alex Rivera", contact!!.payload["name"])
        assertEquals("Acme Corp", contact.payload["company"])
        assertEquals("alex@acme.com", contact.payload["email"])
        assertEquals("+1 (415) 555-0123", contact.payload["phone"])

        val inline =
            ContextualActionExtractor.extractFastActions(
                body = "Contact Priya Sharma at priya.sharma@example.org for details.",
            )
        val inlineContact = inline.firstOrNull { it.type == ContextualActionType.SAVE_CONTACT }
        assertNotNull(inlineContact)
        assertEquals("Priya Sharma", inlineContact!!.payload["name"])
        assertEquals("priya.sharma@example.org", inlineContact.payload["email"])
    }

    @Test
    fun phoneValidationAndDateParsingHandleEdgeCases() {
        assertTrue(ContextualActionExtractor.isValidPhoneCandidate("+91 98765 43210"))
        assertTrue(ContextualActionExtractor.isValidPhoneCandidate("9876543210"))
        assertFalse(ContextualActionExtractor.isValidPhoneCandidate("123456"))
        assertFalse(ContextualActionExtractor.isValidPhoneCandidate("2026-12-22"))

        assertNotNull(ContextualActionExtractor.parseBestEffortMillis("2026-12-22 14:30"))
        assertNotNull(ContextualActionExtractor.parseBestEffortMillis("2026-12-22"))
        assertNotNull(ContextualActionExtractor.parseBestEffortMillis("Dec 22, 2026 09:15"))
        assertNull(ContextualActionExtractor.parseBestEffortMillis("not-a-date"))
    }
}
