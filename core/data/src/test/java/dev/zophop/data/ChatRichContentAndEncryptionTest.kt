package dev.zophop.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ChatRichContentAndEncryptionTest {
    @Test
    fun encryptAndDecryptBytes_roundTripAndRejectTampering() {
        val plain = ByteArray(4096) { (it * 31).toByte() }
        val encrypted = DatabaseEncryption.encryptBytes(plain)

        assertTrue(encrypted.size > plain.size)
        assertFalse(plain.contentEquals(encrypted))

        val decrypted = DatabaseEncryption.decryptBytes(encrypted)
        assertArrayEquals(plain, decrypted)

        // Tamper a ciphertext byte -> GCM tag check fails and returns null
        val tampered = encrypted.copyOf()
        tampered[tampered.lastIndex] = (tampered.last().toInt() xor 0xFF).toByte()
        assertNull(DatabaseEncryption.decryptBytes(tampered))

        // Unprefixed random bytes -> rejected
        assertNull(DatabaseEncryption.decryptBytes(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)))
    }

    @Test
    fun codec_photoUpTo15MbAndReply_roundTrips() {
        val rawPhoto = ByteArray(1_200_000) { (it % 251).toByte() }
        val thumb = ByteArray(512) { 0x42 }
        val payload =
            ChatRichPayload(
                mediaId = "media_photo_1",
                fileName = "sunset.jpg",
                mimeType = "image/jpeg",
                width = 1440,
                height = 1080,
                sizeBytes = rawPhoto.size.toLong(),
                sha256 = ChatRichContentCodec.sha256Hex(rawPhoto),
                thumbnailBase64 = Base64.getEncoder().encodeToString(thumb),
            )
        val msg =
            ChatMessageEntity(
                id = "msg_p1",
                chatId = "peer_a",
                chatTitle = "Peer A",
                sender = "You",
                body = "Look at this!",
                messageType = ChatMessageType.PHOTO,
                payloadJson = ChatRichContentCodec.encodePayload(payload),
                replyToMessageId = "orig_1",
                replyToSender = "Alice",
                replyToPreview = "Send pics",
                replyToType = ChatMessageType.TEXT,
            )

        val wire = ChatRichContentCodec.encodeOutgoingMessageWireBody(msg, rawPhoto)
        assertTrue(wire.startsWith(ChatRichLimits.WIRE_PREFIX))

        val decoded = ChatRichContentCodec.decodeWireBody(wire) as DecodedChatWire.Message
        assertEquals(ChatMessageType.PHOTO, decoded.messageType)
        assertEquals("Look at this!", decoded.body)
        assertEquals("orig_1", decoded.replyTo?.messageId)
        assertEquals("Alice", decoded.replyTo?.sender)
        assertEquals("Send pics", decoded.replyTo?.preview)
        assertEquals("sunset.jpg", decoded.payload?.fileName)
        assertEquals(1440, decoded.payload?.width)
        assertArrayEquals(rawPhoto, decoded.mediaBytes)
    }

    @Test
    fun codec_rejectsOversizedAttachmentAndSha256Mismatch() {
        val tooLarge = ByteArray(ChatRichLimits.MAX_ATTACHMENT_BYTES + 1)
        val msg =
            ChatMessageEntity(
                id = "msg_big",
                chatId = "peer_a",
                chatTitle = "Peer A",
                sender = "You",
                body = "",
                messageType = ChatMessageType.FILE,
                payloadJson =
                    ChatRichContentCodec.encodePayload(
                        ChatRichPayload(
                            mediaId = "big1",
                            fileName = "big.bin",
                            mimeType = "application/octet-stream",
                            sizeBytes = tooLarge.size.toLong(),
                            sha256 = ChatRichContentCodec.sha256Hex(tooLarge),
                        ),
                    ),
            )

        val threw =
            runCatching {
                ChatRichContentCodec.encodeOutgoingMessageWireBody(msg, tooLarge)
            }.isFailure
        assertTrue("Encoding attachment > 1.5 MiB should throw", threw)

        // Construct an oversized inbound packet manually
        val oversizedBase64 = Base64.getEncoder().encodeToString(tooLarge)
        val oversizedWire =
            ChatRichLimits.WIRE_PREFIX +
                """{"v":1,"kind":"FILE","payload":{"mediaId":"m1","fileName":"x.bin"},"inlineDataBase64":"$oversizedBase64"}"""
        val decodedOversized = ChatRichContentCodec.decodeWireBody(oversizedWire)
        assertTrue(decodedOversized is DecodedChatWire.Invalid)

        // Tampered SHA-256 on valid-size packet
        val validBytes = "hello world".toByteArray()
        val validB64 = Base64.getEncoder().encodeToString(validBytes)
        val badHashWire =
            ChatRichLimits.WIRE_PREFIX +
                """{"v":1,"kind":"FILE","payload":{"mediaId":"m2","fileName":"ok.txt","sha256":"0000deadbeef"},"inlineDataBase64":"$validB64"}"""
        val decodedBadHash = ChatRichContentCodec.decodeWireBody(badHashWire)
        assertTrue(decodedBadHash is DecodedChatWire.Invalid)
    }

    @Test
    fun codec_sanitizesFilenamesMediaIdContactAndLocationBounds() {
        assertEquals("passwd", ChatRichContentCodec.sanitizeFileName("../../etc/passwd"))
        assertEquals("attachment.bin", ChatRichContentCodec.sanitizeFileName("   /../..   "))
        assertEquals("abc_1-2", ChatRichContentCodec.sanitizeMediaId("../abc_1-2!@#"))

        // Contact roundtrip
        val contactMsg =
            ChatMessageEntity(
                id = "msg_c1",
                chatId = "peer",
                chatTitle = "Peer",
                sender = "You",
                body = "",
                messageType = ChatMessageType.CONTACT,
                payloadJson =
                    ChatRichContentCodec.encodePayload(
                        ChatRichPayload(
                            displayName = "Jane Doe",
                            phones = listOf(ChatContactField("Mobile", "+15550199")),
                            emails = listOf(ChatContactField("Work", "jane@example.com")),
                        ),
                    ),
            )
        val contactWire = ChatRichContentCodec.encodeOutgoingMessageWireBody(contactMsg)
        val decodedContact = ChatRichContentCodec.decodeWireBody(contactWire) as DecodedChatWire.Message
        assertEquals(ChatMessageType.CONTACT, decodedContact.messageType)
        assertEquals("Jane Doe", decodedContact.payload?.displayName)
        assertEquals("+15550199", decodedContact.payload?.phones?.single()?.value)

        // Invalid GPS bounds rejected
        val badLocWire =
            ChatRichLimits.WIRE_PREFIX +
                """{"v":1,"kind":"LOCATION","payload":{"latitude":95.5,"longitude":12.0}}"""
        assertTrue(ChatRichContentCodec.decodeWireBody(badLocWire) is DecodedChatWire.Invalid)

        // Valid location
        val goodLocWire =
            ChatRichLimits.WIRE_PREFIX +
                """{"v":1,"kind":"LOCATION","text":"Meet here","payload":{"latitude":37.422,"longitude":-122.084,"label":"Googleplex"}}"""
        val decodedLoc = ChatRichContentCodec.decodeWireBody(goodLocWire) as DecodedChatWire.Message
        assertEquals(ChatMessageType.LOCATION, decodedLoc.messageType)
        assertEquals("Meet here", decodedLoc.body)
        assertEquals(37.422, decodedLoc.payload?.latitude ?: 0.0, 0.0001)
    }

    @Test
    fun codec_reactionWireAndFormatterPreviews() {
        val wireAdd = ChatRichContentCodec.encodeReactionWireBody("m100", "🔥", removed = false, updatedAt = 123456L)
        val decodedAdd = ChatRichContentCodec.decodeWireBody(wireAdd) as DecodedChatWire.Reaction
        assertEquals("m100", decodedAdd.targetMessageId)
        assertEquals("🔥", decodedAdd.emoji)
        assertFalse(decodedAdd.removed)
        assertEquals(123456L, decodedAdd.updatedAt)

        val wireRemove = ChatRichContentCodec.encodeReactionWireBody("m100", "", removed = true, updatedAt = 200000L)
        val decodedRemove = ChatRichContentCodec.decodeWireBody(wireRemove) as DecodedChatWire.Reaction
        assertTrue(decodedRemove.removed)
        assertEquals(200000L, decodedRemove.updatedAt)

        assertEquals("📷 Photo", ChatRichContentFormatter.formatPreview(ChatMessageType.PHOTO, "", ""))
        assertEquals("📷 Sunset", ChatRichContentFormatter.formatPreview(ChatMessageType.PHOTO, "Sunset", ""))
        assertEquals(
            "📎 report.pdf",
            ChatRichContentFormatter.formatPreview(
                ChatMessageType.FILE,
                "",
                ChatRichContentCodec.encodePayload(ChatRichPayload(fileName = "report.pdf")),
            ),
        )
        assertEquals(
            "👤 Bob",
            ChatRichContentFormatter.formatPreview(
                ChatMessageType.CONTACT,
                "",
                ChatRichContentCodec.encodePayload(ChatRichPayload(displayName = "Bob")),
            ),
        )
        assertEquals(
            "📍 Central Park",
            ChatRichContentFormatter.formatPreview(
                ChatMessageType.LOCATION,
                "",
                ChatRichContentCodec.encodePayload(ChatRichPayload(latitude = 40.78, longitude = -73.96, label = "Central Park")),
            ),
        )
        assertNotEquals("0 B", ChatRichContentFormatter.formatByteSize(1536L))
    }

    @Test
    fun codec_pdfPageCountAndPhotoAlbumMetadataRoundTripAndSanitize() {
        val rawPdf = "%PDF-1.4 sample".toByteArray()
        val pdfMsg =
            ChatMessageEntity(
                id = "msg_pdf_meta",
                chatId = "peer_a",
                chatTitle = "Peer A",
                sender = "You",
                body = "Contract",
                messageType = ChatMessageType.FILE,
                payloadJson =
                    ChatRichContentCodec.encodePayload(
                        ChatRichPayload(
                            mediaId = "pdf_1",
                            fileName = "contract.pdf",
                            mimeType = "application/pdf",
                            sizeBytes = rawPdf.size.toLong(),
                            sha256 = ChatRichContentCodec.sha256Hex(rawPdf),
                            pageCount = 12,
                        ),
                    ),
            )
        val decodedPdf =
            ChatRichContentCodec.decodeWireBody(
                ChatRichContentCodec.encodeOutgoingMessageWireBody(pdfMsg, rawPdf),
            ) as DecodedChatWire.Message
        assertEquals(12, decodedPdf.payload?.pageCount)

        val albumBytes = ByteArray(1024) { 0x33 }
        val albumMsg =
            ChatMessageEntity(
                id = "msg_album_2",
                chatId = "peer_a",
                chatTitle = "Peer A",
                sender = "You",
                body = "",
                messageType = ChatMessageType.PHOTO,
                payloadJson =
                    ChatRichContentCodec.encodePayload(
                        ChatRichPayload(
                            mediaId = "alb_p2",
                            fileName = "img2.jpg",
                            mimeType = "image/jpeg",
                            sizeBytes = albumBytes.size.toLong(),
                            sha256 = ChatRichContentCodec.sha256Hex(albumBytes),
                            albumId = "album_xyz",
                            albumIndex = 2,
                            albumTotal = 5,
                        ),
                    ),
            )
        val decodedAlbum =
            ChatRichContentCodec.decodeWireBody(
                ChatRichContentCodec.encodeOutgoingMessageWireBody(albumMsg, albumBytes),
            ) as DecodedChatWire.Message
        assertEquals("album_xyz", decodedAlbum.payload?.albumId)
        assertEquals(2, decodedAlbum.payload?.albumIndex)
        assertEquals(5, decodedAlbum.payload?.albumTotal)
    }

    @Test
    fun callFormatter_formatsOutcomesAndDurations() {
        assertEquals("42s", ChatRichContentFormatter.formatCallDuration(42L))
        assertEquals("3m 05s", ChatRichContentFormatter.formatCallDuration(185L))
        assertEquals("1h 02m 09s", ChatRichContentFormatter.formatCallDuration(3729L))

        val completedPayload =
            ChatRichContentCodec.encodePayload(
                ChatRichPayload(
                    callId = "call-1",
                    callMediaType = "AUDIO",
                    callOutcome = "COMPLETED",
                    callDurationSeconds = 185L,
                ),
            )
        assertEquals(
            "📞 Voice call • 3m 05s",
            ChatRichContentFormatter.formatPreview(ChatMessageType.CALL, "", completedPayload),
        )

        val missedPayload =
            ChatRichContentCodec.encodePayload(
                ChatRichPayload(callId = "call-2", callMediaType = "AUDIO", callOutcome = "MISSED"),
            )
        assertEquals(
            "📞 Missed Voice call",
            ChatRichContentFormatter.formatPreview(ChatMessageType.CALL, "", missedPayload),
        )

        val declinedPayload =
            ChatRichContentCodec.encodePayload(
                ChatRichPayload(callId = "call-3", callMediaType = "VIDEO", callOutcome = "DECLINED"),
            )
        assertEquals(
            "📞 Declined Video call",
            ChatRichContentFormatter.formatPreview(ChatMessageType.CALL, "", declinedPayload),
        )

        val busyPayload =
            ChatRichPayload(callId = "call-4", callMediaType = "AUDIO", callOutcome = "BUSY")
        assertEquals("📞 Busy Voice call", ChatRichContentFormatter.formatCallPreview(busyPayload))

        val canceledPayload =
            ChatRichPayload(callId = "call-5", callMediaType = "AUDIO", callOutcome = "CANCELED")
        assertEquals("📞 Canceled Voice call", ChatRichContentFormatter.formatCallPreview(canceledPayload))
    }
}
