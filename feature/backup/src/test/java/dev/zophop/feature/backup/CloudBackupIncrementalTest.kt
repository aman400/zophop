package dev.zophop.feature.backup

import com.sun.net.httpserver.HttpServer
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.ChatMessageType
import dev.zophop.data.ChatReactionEntity
import dev.zophop.data.ChatRichContentCodec
import dev.zophop.data.ChatRichPayload
import dev.zophop.data.DatabaseEncryption
import dev.zophop.data.PreconditionEntity
import dev.zophop.data.StreamMediaSaveResult
import dev.zophop.data.decryptStreamWithKey
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.Workflow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class CloudBackupIncrementalTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class InMemoryCloudBridge(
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

        override suspend fun getModifiedChatMessagesSince(sinceMs: Long): List<ChatMessageEntity> =
            messages.filter { it.editedAt > sinceMs || it.deletedAt > sinceMs }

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

        override suspend fun getChatReactionsUpdatedSince(sinceMs: Long): List<ChatReactionEntity> =
            reactions.filter { it.updatedAt > sinceMs }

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
    }

    @Test
    fun incrementalBackup_onlyUploadsNewAndModifiedDelta_andRestoresFullHistory() = runTest {
        val storedObjects = ConcurrentHashMap<String, ByteArray>()
        val uploadedKeys = mutableListOf<String>()
        val snapshots = mutableListOf<CloudSnapshotRecord>()

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/backup/v1/snapshots") { ex ->
            val resp = """{"snapshots":${AppJson.encodeToString(kotlinx.serialization.builtins.ListSerializer(CloudSnapshotRecord.serializer()), snapshots)}}"""
            ex.sendResponseHeaders(200, resp.toByteArray().size.toLong())
            ex.responseBody.use { it.write(resp.toByteArray()) }
        }
        server.createContext("/backup/v1/snapshots/commit") { ex ->
            val body = ex.requestBody.bufferedReader().readText()
            val obj = AppJson.parseToJsonElement(body).jsonObject
            val snap =
                CloudSnapshotRecord(
                    id = "snap_${snapshots.size + 1}",
                    kind = obj["kind"]!!.jsonPrimitive.content,
                    manifestObjectKey = obj["manifest_object_key"]!!.jsonPrimitive.content,
                    chatBytes = obj["chat_bytes"]!!.jsonPrimitive.content.toLong(),
                    mediaBytes = obj["media_bytes"]!!.jsonPrimitive.content.toLong(),
                    messageCount = obj["message_count"]!!.jsonPrimitive.content.toInt(),
                    mediaCount = obj["media_count"]!!.jsonPrimitive.content.toInt(),
                    workflowsCount = obj["workflows_count"]?.jsonPrimitive?.content?.toInt() ?: 0,
                    credentialsCount = obj["credentials_count"]?.jsonPrimitive?.content?.toInt() ?: 0,
                    preconditionsCount = obj["preconditions_count"]?.jsonPrimitive?.content?.toInt() ?: 0,
                    createdAt = (snapshots.size + 1).toLong() * 1000L,
                )
            snapshots.add(snap)
            val resp = AppJson.encodeToString(CloudSnapshotRecord.serializer(), snap)
            ex.sendResponseHeaders(200, resp.toByteArray().size.toLong())
            ex.responseBody.use { it.write(resp.toByteArray()) }
        }
        server.createContext("/backup/v1/objects/presign-put") { ex ->
            val body = ex.requestBody.bufferedReader().readText()
            val items = AppJson.parseToJsonElement(body).jsonObject["objects"]!!.jsonArray
            val existing = mutableListOf<String>()
            val urls = mutableListOf<CloudPresignedTarget>()
            for (el in items) {
                val key = el.jsonObject["key"]!!.jsonPrimitive.content
                if (storedObjects.containsKey(key)) {
                    existing.add(key)
                } else {
                    urls.add(CloudPresignedTarget(key = key, url = "/backup/v1/objects/raw/$key", useRawPath = true))
                }
            }
            val resp =
                AppJson.encodeToString(
                    CloudPresignPutResponse.serializer(),
                    CloudPresignPutResponse(existingKeys = existing, uploadUrls = urls),
                )
            ex.sendResponseHeaders(200, resp.toByteArray().size.toLong())
            ex.responseBody.use { it.write(resp.toByteArray()) }
        }
        server.createContext("/backup/v1/objects/presign-get") { ex ->
            val body = ex.requestBody.bufferedReader().readText()
            val keys = AppJson.parseToJsonElement(body).jsonObject["keys"]!!.jsonArray.map { it.jsonPrimitive.content }
            val urls = keys.map { CloudPresignedTarget(key = it, url = "/backup/v1/objects/raw/$it", useRawPath = true) }
            val resp = AppJson.encodeToString(CloudPresignGetResponse.serializer(), CloudPresignGetResponse(urls))
            ex.sendResponseHeaders(200, resp.toByteArray().size.toLong())
            ex.responseBody.use { it.write(resp.toByteArray()) }
        }
        server.createContext("/backup/v1/objects/raw/") { ex ->
            val key = ex.requestURI.path.removePrefix("/backup/v1/objects/raw/")
            if (ex.requestMethod == "PUT") {
                val bytes = ex.requestBody.readBytes()
                storedObjects[key] = bytes
                uploadedKeys.add(key)
                ex.sendResponseHeaders(200, 2)
                ex.responseBody.use { it.write("{}".toByteArray()) }
            } else {
                val bytes = storedObjects[key]!!
                ex.sendResponseHeaders(200, bytes.size.toLong())
                ex.responseBody.use { it.write(bytes) }
            }
        }
        server.start()

        try {
            val serverUrl = "http://127.0.0.1:${server.address.port}"
            val brk = BackupEnvelopeCrypto.generateBackupRootKey()
            val engine = CloudBackupSyncEngine()
            val scratch = tempFolder.newFolder("scratch")

            val bridge =
                InMemoryCloudBridge(
                    workflows = mutableListOf(Workflow(id = "wf_1", name = "Test", nodes = emptyList())),
                    messages =
                        mutableListOf(
                            ChatMessageEntity(
                                id = "m1",
                                chatId = "c1",
                                chatTitle = "Alice",
                                sender = "Alice",
                                body = "First",
                                timestamp = 100L,
                                messageType = ChatMessageType.PHOTO,
                                payloadJson =
                                    ChatRichContentCodec.encodePayload(
                                        ChatRichPayload(mediaId = "pic1", sha256 = "sha_pic1"),
                                    ),
                            ),
                        ),
                    mediaFiles = mutableMapOf("pic1" to "pic1-bytes".toByteArray()),
                )
            val service = DefaultBackupService(bridge)
            val opts = ExportOptions(includeChats = true, includeMedia = true)

            // Run 1: Full initial backup
            engine.uploadSnapshot(bridge, service, serverUrl, "sess", brk, opts, scratch)
            assertEquals(1, snapshots.size)
            val uploadsAfterRun1 = uploadedKeys.toList()
            assertTrue(uploadsAfterRun1.any { it.startsWith("config/") })
            assertTrue(uploadsAfterRun1.any { it.startsWith("chats/delta-") })
            assertTrue(uploadsAfterRun1.any { it.startsWith("media/") })
            uploadedKeys.clear()

            // Run 2: Add 1 new message + 1 new photo, edit m1; keep config & pic1 unchanged
            bridge.messages[0] = bridge.messages[0].copy(body = "First (edited)", isEdited = true, editedAt = 500L)
            bridge.messages.add(
                ChatMessageEntity(
                    id = "m2",
                    chatId = "c1",
                    chatTitle = "Alice",
                    sender = "Me",
                    body = "Second",
                    timestamp = 200L,
                    messageType = ChatMessageType.PHOTO,
                    payloadJson =
                        ChatRichContentCodec.encodePayload(
                            ChatRichPayload(mediaId = "pic2", sha256 = "sha_pic2"),
                        ),
                ),
            )
            bridge.mediaFiles["pic2"] = "pic2-bytes".toByteArray()

            val snap2 = engine.uploadSnapshot(bridge, service, serverUrl, "sess", brk, opts, scratch)
            assertEquals(2, snapshots.size)
            // Config and pic1 MUST NOT be re-uploaded!
            assertEquals(0, uploadedKeys.count { it.startsWith("config/") })
            assertEquals(1, uploadedKeys.count { it.startsWith("media/") })
            assertEquals(1, uploadedKeys.count { it.startsWith("chats/delta-") })

            // Run 3: Zero changes MUST NOT commit a 0-byte diff snapshot
            uploadedKeys.clear()
            val snap3 = engine.uploadSnapshotIfChanged(bridge, service, serverUrl, "sess", brk, opts, scratch)
            assertEquals(null, snap3)
            assertEquals(2, snapshots.size)
            assertTrue(uploadedKeys.isEmpty())

            // Restore into a fresh empty bridge and verify both m1 (edited) and m2 + pic1 & pic2 are restored!
            val restoreBridge = InMemoryCloudBridge()
            val result =
                engine.restoreSnapshot(
                    bridge = restoreBridge,
                    serverUrl = serverUrl,
                    sessionToken = "sess",
                    brk = brk,
                    snapshot = snap2,
                    scratchDir = scratch,
                )
            assertEquals(1, result.importedWorkflowsCount)
            assertEquals(2, restoreBridge.messages.size)
            assertEquals("First (edited)", restoreBridge.messages.first { it.id == "m1" }.body)
            assertEquals("Second", restoreBridge.messages.first { it.id == "m2" }.body)
            assertTrue(restoreBridge.hasMediaFile("pic1"))
            assertTrue(restoreBridge.hasMediaFile("pic2"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun zmedia2StreamWithKey_roundTripsMultiBlockAndReportsProgress() {
        val blockSize = DatabaseEncryption.ZMEDIA2_DEFAULT_BLOCK_SIZE
        val plain = ByteArray(blockSize * 4 + 13_337) { idx -> (idx * 37 + 11).toByte() }
        val expectedSha =
            MessageDigest
                .getInstance("SHA-256")
                .digest(plain)
                .joinToString("") { "%02x".format(Locale.ROOT, it) }
        val key = BackupEnvelopeCrypto.generateBackupRootKey()
        val wrongKey = BackupEnvelopeCrypto.generateBackupRootKey()
        val progressUpdates = mutableListOf<Pair<Long, Long>>()

        val cipherOut = ByteArrayOutputStream()
        val ok =
            BackupEnvelopeCrypto.encryptZMedia2StreamWithKey(
                input = ByteArrayInputStream(plain),
                output = cipherOut,
                key = key,
                totalPlainBytes = plain.size.toLong(),
                onProgress = { done, total -> progressUpdates.add(done to total) },
            )
        assertTrue(ok)
        val cipherBytes = cipherOut.toByteArray()
        assertTrue(DatabaseEncryption.isZMedia2Magic(cipherBytes.copyOfRange(0, 8)))
        assertEquals(5, progressUpdates.size)
        assertEquals(plain.size.toLong() to plain.size.toLong(), progressUpdates.last())

        val plainOut = ByteArrayOutputStream()
        val actualSha = DatabaseEncryption.decryptStreamWithKey(ByteArrayInputStream(cipherBytes), plainOut, key)
        assertEquals(expectedSha, actualSha)
        assertArrayEquals(plain, plainOut.toByteArray())

        // Wrong key rejected
        assertNull(DatabaseEncryption.decryptStreamWithKey(ByteArrayInputStream(cipherBytes), ByteArrayOutputStream(), wrongKey))

        // Tampered ciphertext rejected
        val tampered = cipherBytes.copyOf()
        tampered[tampered.size - 10] = (tampered[tampered.size - 10].toInt() xor 0xFF).toByte()
        assertFalse(BackupEnvelopeCrypto.decryptStreamWithKey(ByteArrayInputStream(tampered), ByteArrayOutputStream(), key))
    }

    @Test
    fun decryptStreamWithKey_remainsBackwardCompatibleWithZMedia1() {
        val plain = ByteArray(100_000) { idx -> (idx * 17 + 3).toByte() }
        val expectedSha =
            MessageDigest
                .getInstance("SHA-256")
                .digest(plain)
                .joinToString("") { "%02x".format(Locale.ROOT, it) }
        val key = BackupEnvelopeCrypto.generateBackupRootKey()

        val cipherOut = ByteArrayOutputStream()
        assertTrue(BackupEnvelopeCrypto.encryptStreamWithKey(ByteArrayInputStream(plain), cipherOut, key))
        val cipherBytes = cipherOut.toByteArray()
        assertTrue(DatabaseEncryption.isZMedia1Magic(cipherBytes.copyOfRange(0, 8)))

        val plainOut = ByteArrayOutputStream()
        val actualSha = DatabaseEncryption.decryptStreamWithKey(ByteArrayInputStream(cipherBytes), plainOut, key)
        assertEquals(expectedSha, actualSha)
        assertArrayEquals(plain, plainOut.toByteArray())
    }
}
