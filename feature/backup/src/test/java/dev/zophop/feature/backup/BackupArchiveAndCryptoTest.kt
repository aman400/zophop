package dev.zophop.feature.backup

import dev.zophop.data.ChatDeliveryStatus
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.PreconditionEntity
import dev.zophop.data.StreamMediaSaveResult
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.Workflow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64

class BackupArchiveAndCryptoTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeArchiveBridge(
        val workflows: MutableList<Workflow> = mutableListOf(),
        val credentials: MutableList<Credential> = mutableListOf(),
        val preconditions: MutableList<PreconditionEntity> = mutableListOf(),
        val messages: MutableList<ChatMessageEntity> = mutableListOf(),
        val reactions: MutableList<ChatReactionEntity> = mutableListOf(),
        val mediaFiles: MutableMap<String, ByteArray> = mutableMapOf(),
    ) : BackupBridge {
        override suspend fun getWorkflows(): List<Workflow> = workflows.toList()

        override suspend fun getCredentials(): List<Credential> = credentials.toList()

        override suspend fun getPreconditions(): List<PreconditionEntity> = preconditions.toList()

        override suspend fun saveWorkflows(workflows: List<Workflow>) {
            this.workflows.addAll(workflows)
        }

        override suspend fun saveCredentials(credentials: List<Credential>) {
            this.credentials.addAll(credentials)
        }

        override suspend fun savePreconditions(preconditions: List<PreconditionEntity>) {
            this.preconditions.addAll(preconditions)
        }

        override suspend fun getChatMessagesCount(): Int = messages.size

        override suspend fun getChatMessagesPageAfter(
            afterTimestamp: Long,
            afterId: String,
            limit: Int,
        ): List<ChatMessageEntity> =
            messages
                .sortedWith(compareBy<ChatMessageEntity> { it.timestamp }.thenBy { it.id })
                .filter { it.timestamp > afterTimestamp || (it.timestamp == afterTimestamp && it.id > afterId) }
                .take(limit)

        override suspend fun saveChatMessages(
            messages: List<ChatMessageEntity>,
            overwriteExisting: Boolean,
        ) {
            for (msg in messages) {
                val idx = this.messages.indexOfFirst { it.id == msg.id }
                if (idx == -1) {
                    this.messages.add(msg)
                } else if (overwriteExisting) {
                    this.messages[idx] = msg
                }
            }
        }

        override suspend fun getChatReactionsCount(): Int = reactions.size

        override suspend fun getChatReactionsPageAfter(
            afterMessageId: String,
            afterReactorPeerId: String,
            limit: Int,
        ): List<ChatReactionEntity> =
            reactions
                .sortedWith(compareBy<ChatReactionEntity> { it.messageId }.thenBy { it.reactorPeerId })
                .filter {
                    it.messageId > afterMessageId ||
                        (it.messageId == afterMessageId && it.reactorPeerId > afterReactorPeerId)
                }.take(limit)

        override suspend fun saveChatReactions(reactions: List<ChatReactionEntity>) {
            for (r in reactions) {
                val idx = this.reactions.indexOfFirst {
                    it.messageId == r.messageId && it.reactorPeerId == r.reactorPeerId
                }
                if (idx == -1) {
                    this.reactions.add(r)
                } else if (r.updatedAt >= this.reactions[idx].updatedAt) {
                    this.reactions[idx] = r
                }
            }
        }

        override fun hasMediaFile(mediaId: String): Boolean = mediaFiles.containsKey(mediaId)

        override fun getMediaFileSizeBytes(mediaId: String): Long = mediaFiles[mediaId]?.size?.toLong() ?: 0L

        override fun decryptMediaToStream(
            mediaId: String,
            outputStream: OutputStream,
        ): Boolean {
            val bytes = mediaFiles[mediaId] ?: return false
            outputStream.write(bytes)
            return true
        }

        override fun importMediaFromStream(
            mediaId: String,
            inputStream: InputStream,
        ): StreamMediaSaveResult {
            val out = ByteArrayOutputStream()
            inputStream.copyTo(out)
            val bytes = out.toByteArray()
            mediaFiles[mediaId] = bytes
            return StreamMediaSaveResult(success = true, sizeBytes = bytes.size.toLong(), sha256 = "ok")
        }

        override suspend fun hasLocalP2pIdentity(): Boolean =
            credentials.any { it.type.equals(CredentialType.P2P_IDENTITY, ignoreCase = true) }
    }

    @Test
    fun envelopeCrypto_passphraseAndPrfSlots_roundTripAndBlindKeys() {
        val brk = BackupEnvelopeCrypto.generateBackupRootKey()
        val recoverySlot = BackupEnvelopeCrypto.wrapKeySlotWithPassphrase(brk, "correct-horse-battery")
        val prfSecret = ByteArray(32) { (it + 7).toByte() }
        val credId = Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3, 4))
        val prfSlot = BackupEnvelopeCrypto.wrapKeySlotWithPrf(brk, prfSecret, credId)

        val unwrappedRecovery = BackupEnvelopeCrypto.unwrapKeySlotWithPassphrase(recoverySlot, "correct-horse-battery")
        val unwrappedPrf = BackupEnvelopeCrypto.unwrapKeySlotWithPrf(prfSlot, prfSecret)
        assertTrue(brk.contentEquals(unwrappedRecovery))
        assertTrue(brk.contentEquals(unwrappedPrf))

        var failed = false
        try {
            BackupEnvelopeCrypto.unwrapKeySlotWithPassphrase(recoverySlot, "wrong-password")
        } catch (_: SecurityException) {
            failed = true
        }
        assertTrue(failed)

        val indexKey1 = BackupEnvelopeCrypto.deriveSubkey(brk, BackupEnvelopeCrypto.INFO_MEDIA_INDEX)
        val indexKey2 = BackupEnvelopeCrypto.deriveSubkey(BackupEnvelopeCrypto.generateBackupRootKey(), BackupEnvelopeCrypto.INFO_MEDIA_INDEX)
        val rawSha = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        val blind1 = BackupEnvelopeCrypto.computeBlindMediaKey(indexKey1, rawSha)
        val blind2 = BackupEnvelopeCrypto.computeBlindMediaKey(indexKey2, rawSha)
        assertNotEquals(rawSha, blind1)
        assertNotEquals(blind1, blind2)
        assertEquals(64, blind1.length)
    }

    @Test
    fun archiveExportAndImport_separatesChatsAndFilteredMedia_andSanitizesPendingFlags() = runTest {
        val photoPayload =
            ChatRichContentCodec.encodePayload(
                ChatRichPayload(
                    mediaId = "media_photo_1",
                    fileName = "pic.jpg",
                    mimeType = "image/jpeg",
                    sha256 = "aaaa",
                    transferStatus = "UPLOADING",
                ),
            )
        val videoPayload =
            ChatRichContentCodec.encodePayload(
                ChatRichPayload(
                    mediaId = "media_video_1",
                    fileName = "clip.mp4",
                    mimeType = "video/mp4",
                    sha256 = "bbbb",
                    transferStatus = "COMPLETED",
                ),
            )

        val sourceBridge =
            FakeArchiveBridge(
                credentials =
                    mutableListOf(
                        Credential(
                            id = "cred_p2p",
                            name = "My Identity",
                            type = CredentialType.P2P_IDENTITY,
                            dataMap = mapOf("peerId" to "peer_123", "privateKey" to "secret_priv"),
                        ),
                    ),
                messages =
                    mutableListOf(
                        ChatMessageEntity(
                            id = "m1",
                            chatId = "chat_1",
                            chatTitle = "Alice",
                            sender = "Alice",
                            body = "Hello",
                            timestamp = 100L,
                            messageType = ChatMessageType.PHOTO,
                            payloadJson = photoPayload,
                            deliveryStatus = ChatDeliveryStatus.PENDING,
                            pendingEditSync = true,
                            pendingDeleteSync = true,
                        ),
                        ChatMessageEntity(
                            id = "m2",
                            chatId = "chat_1",
                            chatTitle = "Alice",
                            sender = "Me",
                            body = "Video",
                            timestamp = 200L,
                            messageType = ChatMessageType.VIDEO,
                            payloadJson = videoPayload,
                        ),
                    ),
                reactions =
                    mutableListOf(
                        ChatReactionEntity(
                            messageId = "m1",
                            chatId = "chat_1",
                            reactorPeerId = "peer_alice",
                            reactorName = "Alice",
                            emoji = "👍",
                            updatedAt = 300L,
                            pendingSync = true,
                        ),
                    ),
                mediaFiles =
                    mutableMapOf(
                        "media_photo_1" to "photo-bytes-123".toByteArray(),
                        "media_video_1" to "video-bytes-456".toByteArray(),
                    ),
            )

        val sourceService = DefaultBackupService(sourceBridge)
        val archiveFile = tempFolder.newFile("test.zophopbackup")

        val manifest =
            sourceService.exportArchive(
                options =
                    ExportOptions(
                        includeWorkflows = false,
                        includeCredentials = true,
                        includePreconditions = false,
                        includeChats = true,
                        includeMedia = true,
                        mediaFilter = MediaBackupFilter(includePhotos = true, includeVideos = false),
                        encryptSecrets = true,
                        password = "my-strong-passphrase",
                    ),
                outFile = archiveFile,
            )

        assertTrue(manifest.isEncrypted)
        assertEquals(0, manifest.workflowsCount)
        assertEquals(1, manifest.credentialsCount)
        assertEquals(0, manifest.preconditionsCount)
        assertEquals(2, manifest.messagesCount)
        assertEquals(1, manifest.reactionsCount)
        assertEquals(1, manifest.mediaCount) // Only photo, video filtered out

        val inspected = sourceService.inspectArchive(archiveFile)
        assertEquals(1, inspected.credentialsCount)
        assertEquals(0, inspected.workflowsCount)
        assertEquals(0, inspected.preconditionsCount)

        val targetBridge = FakeArchiveBridge()
        val targetService = DefaultBackupService(targetBridge)
        val importResult =
            targetService.importArchive(
                archiveFile = archiveFile,
                passphrase = "my-strong-passphrase",
                strategy = ImportConflictStrategy.SKIP_EXISTING,
            )

        assertEquals(1, importResult.importedCredentialsCount)
        assertEquals(2, importResult.importedMessagesCount)
        assertEquals(1, importResult.importedReactionsCount)
        assertEquals(1, importResult.importedMediaCount)

        val restoredM1 = targetBridge.messages.first { it.id == "m1" }
        assertEquals(ChatDeliveryStatus.FAILED, restoredM1.deliveryStatus)
        assertFalse(restoredM1.pendingEditSync)
        assertFalse(restoredM1.pendingDeleteSync)
        assertEquals("COMPLETED", ChatRichContentCodec.parsePayload(restoredM1.payloadJson)?.transferStatus)
        assertTrue(targetBridge.hasMediaFile("media_photo_1"))
        assertFalse(targetBridge.hasMediaFile("media_video_1"))
        assertFalse(targetBridge.reactions.first().pendingSync)
    }
}
