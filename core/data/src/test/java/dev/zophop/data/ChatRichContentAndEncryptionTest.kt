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
        val tooLarge = ByteArray(ChatRichLimits.MAX_INLINE_TRANSFER_BYTES + 1)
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

    @Test
    fun codec_audioMessageRoundTripsWithDurationWaveformAndReply_andClampsOversizedMetadata() {
        val rawAudio = ByteArray(16_384) { (it * 13).toByte() }
        val waveform = listOf(12, 34, 88, 64, 20, 46, 95, 30)
        val payload =
            ChatRichPayload(
                mediaId = "audio_1",
                fileName = "voice_note.m4a",
                mimeType = "audio/mp4",
                sizeBytes = rawAudio.size.toLong(),
                sha256 = ChatRichContentCodec.sha256Hex(rawAudio),
                durationMs = 42_500L,
                waveformSamples = waveform,
            )
        val msg =
            ChatMessageEntity(
                id = "msg_audio_1",
                chatId = "peer_a",
                chatTitle = "Peer A",
                sender = "You",
                body = "",
                messageType = ChatMessageType.AUDIO,
                payloadJson = ChatRichContentCodec.encodePayload(payload),
                replyToMessageId = "orig_text",
                replyToSender = "Peer A",
                replyToPreview = "Hey!",
                replyToType = ChatMessageType.TEXT,
            )

        val wire = ChatRichContentCodec.encodeOutgoingMessageWireBody(msg, rawAudio)
        val decoded = ChatRichContentCodec.decodeWireBody(wire) as DecodedChatWire.Message
        assertEquals(ChatMessageType.AUDIO, decoded.messageType)
        assertEquals("voice_note.m4a", decoded.payload?.fileName)
        assertEquals("audio/mp4", decoded.payload?.mimeType)
        assertEquals(42_500L, decoded.payload?.durationMs)
        assertEquals(waveform, decoded.payload?.waveformSamples)
        assertEquals("orig_text", decoded.replyTo?.messageId)
        assertArrayEquals(rawAudio, decoded.mediaBytes)

        // Clamping of oversized durationMs & waveformSamples + SHA-256 mismatch rejection
        val largeWaveform = (0 until 120).map { if (it % 2 == 0) 250 else -15 }.joinToString(",")
        val validB64 = Base64.getEncoder().encodeToString(rawAudio)
        val clampedWire =
            ChatRichLimits.WIRE_PREFIX +
                """{"v":1,"kind":"AUDIO","payload":{"mediaId":"a_clamp","durationMs":999999999,"waveformSamples":[$largeWaveform]},"inlineDataBase64":"$validB64"}"""
        val decodedClamped = ChatRichContentCodec.decodeWireBody(clampedWire) as DecodedChatWire.Message
        assertEquals(ChatRichLimits.MAX_AUDIO_DURATION_MS, decodedClamped.payload?.durationMs)
        assertEquals(ChatRichLimits.MAX_AUDIO_WAVEFORM_SAMPLES, decodedClamped.payload?.waveformSamples?.size)
        assertTrue(decodedClamped.payload?.waveformSamples?.all { it in 0..100 } == true)

        val badShaWire =
            ChatRichLimits.WIRE_PREFIX +
                """{"v":1,"kind":"AUDIO","payload":{"mediaId":"a_bad","sha256":"deadbeef"},"inlineDataBase64":"$validB64"}"""
        assertTrue(ChatRichContentCodec.decodeWireBody(badShaWire) is DecodedChatWire.Invalid)
    }

    @Test
    fun audioFormatter_formatsPreviewsAndDurations() {
        assertEquals("0:00", ChatRichContentFormatter.formatAudioDuration(0L))
        assertEquals("0:42", ChatRichContentFormatter.formatAudioDuration(42_000L))
        assertEquals("2:05", ChatRichContentFormatter.formatAudioDuration(125_000L))

        assertEquals(
            "🎤 Voice message",
            ChatRichContentFormatter.formatPreview(ChatMessageType.AUDIO, "", ""),
        )
        val payloadWithDuration = ChatRichContentCodec.encodePayload(ChatRichPayload(durationMs = 42_000L))
        assertEquals(
            "🎤 Voice message (0:42)",
            ChatRichContentFormatter.formatPreview(ChatMessageType.AUDIO, "", payloadWithDuration),
        )
        assertEquals(
            "🎤 Voice message (0:42) • Note",
            ChatRichContentFormatter.formatPreview(ChatMessageType.AUDIO, "Note", payloadWithDuration),
        )
    }

    @Test
    fun transferStreamReencryption_roundTripsAndRejectsWrongKeyOrTamper() {
        val plain = ByteArray(150_000) { (it * 17 + 3).toByte() }
        val expectedSha = ChatRichContentCodec.sha256Hex(plain)
        val transferKey = DatabaseEncryption.generateTransferKey()
        assertEquals(32, transferKey.size)

        val localEncrypted = java.io.ByteArrayOutputStream()
        assertTrue(DatabaseEncryption.encryptStream(plain.inputStream(), localEncrypted))

        val transferEncrypted = java.io.ByteArrayOutputStream()
        assertTrue(
            DatabaseEncryption.reencryptLocalToTransferStream(
                localEncrypted.toByteArray().inputStream(),
                transferEncrypted,
                transferKey,
            ),
        )
        assertFalse(plain.contentEquals(transferEncrypted.toByteArray()))

        val reimportedLocal = java.io.ByteArrayOutputStream()
        val actualSha =
            DatabaseEncryption.reencryptTransferToLocalStream(
                transferEncrypted.toByteArray().inputStream(),
                reimportedLocal,
                transferKey,
            )
        assertEquals(expectedSha, actualSha)

        val decryptedOut = java.io.ByteArrayOutputStream()
        assertTrue(
            DatabaseEncryption.decryptStream(reimportedLocal.toByteArray().inputStream(), decryptedOut),
        )
        assertArrayEquals(plain, decryptedOut.toByteArray())

        // Wrong key must fail GCM tag verification
        val wrongKey = DatabaseEncryption.generateTransferKey()
        assertNull(
            DatabaseEncryption.reencryptTransferToLocalStream(
                transferEncrypted.toByteArray().inputStream(),
                java.io.ByteArrayOutputStream(),
                wrongKey,
            ),
        )
    }

    @Test
    fun codec_videoBlobFallbackMetadata_preservesKeyAndDefaultsVideoMime() {
        val wire =
            ChatRichLimits.WIRE_PREFIX +
                """{"v":1,"kind":"VIDEO","payload":{"mediaId":"vid_1","blobId":"11111111-1111-1111-1111-111111111111","blobEncryptionKey":"YWJj","sizeBytes":2097152}}"""
        val decoded = ChatRichContentCodec.decodeWireBody(wire) as DecodedChatWire.Message
        assertEquals(ChatMessageType.VIDEO, decoded.messageType)
        assertEquals("video.mp4", decoded.payload?.fileName)
        assertEquals("video/mp4", decoded.payload?.mimeType)
        assertEquals("11111111-1111-1111-1111-111111111111", decoded.payload?.blobId)
        assertEquals("YWJj", decoded.payload?.blobEncryptionKey)
    }

    @Test
    fun chatTransferState_predicatesCoverActivePausedCancelledFailedAndCompleted() {
        val uploadingP2p =
            ChatRichPayload(
                mediaId = "m1",
                transferMode = "P2P_WEBRTC",
                transferStatus = "UPLOADING",
                sizeBytes = 5_000_000L,
                completedChunks = 2,
                totalChunks = 10,
            )
        assertTrue(ChatTransferState.isActiveTransfer(uploadingP2p))
        assertFalse(ChatTransferState.isPaused(uploadingP2p))
        assertFalse(ChatTransferState.isCancelledOrFailed(uploadingP2p))
        assertTrue(ChatTransferState.isPausableTransfer(uploadingP2p, isOutgoing = true))
        assertTrue(ChatTransferState.isPausableTransfer(uploadingP2p, isOutgoing = false))

        val blobDownload =
            uploadingP2p.copy(
                transferMode = "BLOB_SERVER",
                transferStatus = "DOWNLOADING",
            )
        assertTrue(ChatTransferState.isActiveTransfer(blobDownload))
        assertFalse(ChatTransferState.isPausableTransfer(blobDownload, isOutgoing = false))
        assertTrue(ChatTransferState.isPausableTransfer(blobDownload.copy(transferStatus = "UPLOADING"), isOutgoing = true))

        val paused = uploadingP2p.copy(transferStatus = "PAUSED")
        assertFalse(ChatTransferState.isActiveTransfer(paused))
        assertTrue(ChatTransferState.isPaused(paused))
        assertTrue(ChatTransferState.isResumableTransfer(paused, isOutgoing = true))
        assertTrue(ChatTransferState.isResumableTransfer(paused, isOutgoing = false))

        val cancelled = uploadingP2p.copy(transferStatus = "CANCELLED")
        val canceledAlias = uploadingP2p.copy(transferStatus = "CANCELED")
        val failed = uploadingP2p.copy(transferStatus = "FAILED")
        assertTrue(ChatTransferState.isCancelled(cancelled))
        assertTrue(ChatTransferState.isCancelled(canceledAlias))
        assertTrue(ChatTransferState.isFailed(failed))
        assertTrue(ChatTransferState.isCancelledOrFailed(cancelled))
        assertTrue(ChatTransferState.isCancelledOrFailed(failed))
        assertFalse(ChatTransferState.isActiveTransfer(cancelled))
        assertFalse(ChatTransferState.isActiveTransfer(failed))

        val baseFileMsg =
            ChatMessageEntity(
                id = "msg_f1",
                chatId = "peer",
                chatTitle = "Peer",
                sender = "Peer",
                body = "",
                direction = ChatDirection.INCOMING,
                messageType = ChatMessageType.FILE,
            )
        assertFalse(ChatTransferState.isMediaTransferComplete(baseFileMsg, uploadingP2p))
        assertFalse(ChatTransferState.isMediaTransferComplete(baseFileMsg, paused))
        assertFalse(ChatTransferState.isMediaTransferComplete(baseFileMsg, cancelled))
        assertFalse(ChatTransferState.isMediaTransferComplete(baseFileMsg, failed))
        assertFalse(
            ChatTransferState.isMediaTransferComplete(
                baseFileMsg,
                uploadingP2p.copy(transferStatus = "", completedChunks = 3, totalChunks = 10),
            ),
        )
        assertFalse(
            ChatTransferState.isMediaTransferComplete(
                baseFileMsg.copy(
                    direction = ChatDirection.OUTGOING,
                    deliveryStatus = ChatDeliveryStatus.FAILED,
                ),
                uploadingP2p.copy(transferStatus = "COMPLETED", completedChunks = 10, totalChunks = 10),
            ),
        )
        assertTrue(
            ChatTransferState.isMediaTransferComplete(
                baseFileMsg,
                uploadingP2p.copy(transferStatus = "COMPLETED", completedChunks = 10, totalChunks = 10),
            ),
        )
        val textMsg =
            ChatMessageEntity(
                id = "msg_t1",
                chatId = "peer",
                chatTitle = "Peer",
                sender = "Peer",
                body = "hello",
                messageType = ChatMessageType.TEXT,
            )
        assertTrue(ChatTransferState.isMediaTransferComplete(textMsg, null))
    }
}
