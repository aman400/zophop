package dev.zophop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniAppWireCodecTest {
    @Test
    fun miniAppCard_roundTrip() {
        val payload =
            ChatRichPayload(
                miniAppId = "dev.zophop.miniapp.appointments",
                miniAppCardType = "APPOINTMENT",
                miniAppPayloadJson = """{"appointmentId":"a1","title":"Dentist"}""",
            )
        val msg =
            ChatMessageEntity(
                id = "m1",
                chatId = "c1",
                chatTitle = "Peer",
                sender = "You",
                body = "Dentist",
                messageType = ChatMessageType.MINI_APP_CARD,
                payloadJson = ChatRichContentCodec.encodePayload(payload),
            )
        val wire = ChatRichContentCodec.encodeOutgoingMessageWireBody(msg)
        val decoded = ChatRichContentCodec.decodeWireBody(wire)
        assertTrue(decoded is DecodedChatWire.Message)
        val m = decoded as DecodedChatWire.Message
        assertEquals(ChatMessageType.MINI_APP_CARD, m.messageType)
        assertEquals("dev.zophop.miniapp.appointments", m.payload?.miniAppId)
        assertEquals("APPOINTMENT", m.payload?.miniAppCardType)
        assertEquals("""{"appointmentId":"a1","title":"Dentist"}""", m.payload?.miniAppPayloadJson)
    }

    @Test
    fun miniAppEnvelope_roundTrip() {
        val wire =
            ChatRichContentCodec.encodeMiniAppEnvelopeWireBody(
                appId = "dev.zophop.miniapp.appointments",
                payloadJson = """{"action":"RSVP_UPDATE","appointmentId":"a1","rsvpStatus":"ACCEPTED"}""",
            )
        val decoded = ChatRichContentCodec.decodeWireBody(wire)
        assertTrue(decoded is DecodedChatWire.MiniAppEnvelope)
        val env = decoded as DecodedChatWire.MiniAppEnvelope
        assertEquals("dev.zophop.miniapp.appointments", env.appId)
        assertTrue(env.payloadJson.contains("ACCEPTED"))
    }

    @Test
    fun miniAppEnvelope_missingFieldsRejected() {
        val wire = ChatRichLimits.WIRE_PREFIX + """{"v":1,"kind":"MINI_APP_ENVELOPE","miniAppId":"","miniAppEnvelopeJson":"{}"}"""
        val decoded = ChatRichContentCodec.decodeWireBody(wire)
        assertTrue(decoded is DecodedChatWire.Invalid)
    }
}
