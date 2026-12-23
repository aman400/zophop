package dev.zophop.data

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowNode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class LiveUpgradeCompatibilityTest {
    @Test
    fun v12DatabaseAndEncryptedArtifactsSurviveKmpUpgradeWithZeroDataLoss() =
        runTest {
            val tempDir = Files.createTempDirectory("zophop_v12_upgrade_test").toFile()
            try {
                val dbFile = tempDir.resolve("zophop_db")
                val schemaFile =
                    listOf(
                        File("schemas/dev.zophop.data.AppDatabase/12.json"),
                        File("core/data-kmp/schemas/dev.zophop.data.AppDatabase/12.json"),
                    ).first { it.exists() }
                val schemaRoot = AppJson.parseToJsonElement(schemaFile.readText()).jsonObject["database"]!!.jsonObject
                val identityHash = schemaRoot["identityHash"]!!.jsonPrimitive.content

                val encryptedBody = DatabaseEncryption.encrypt("Hello from live Android v12!")
                val encryptedPayload = DatabaseEncryption.encrypt("""{"fileName":"doc.pdf"}""")
                val encryptedReply = DatabaseEncryption.encrypt("Previous message")
                val encryptedEmoji = DatabaseEncryption.encrypt("👍")
                val encryptedCredJson = DatabaseEncryption.encryptNodeConfig("""{"privateKey":"PEM_SECRET","pinSha256":"abc123"}""")
                val encryptedNodeConfig = DatabaseEncryption.encryptNodeConfig("""{"token":"ntfy_secret_token"}""")

                // Seed a pre-existing v12 database using the exact exported live Android v12 schema
                val rawConn = BundledSQLiteDriver().open(dbFile.absolutePath)
                try {
                    rawConn.execSQL("PRAGMA user_version = 12")
                    schemaRoot["entities"]!!.jsonArray.forEach { entityElem ->
                        val entityObj = entityElem.jsonObject
                        val tableName = entityObj["tableName"]!!.jsonPrimitive.content
                        val createSql = entityObj["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", tableName)
                        rawConn.execSQL(createSql)
                        entityObj["indices"]?.jsonArray?.forEach { idxElem ->
                            val idxSql = idxElem.jsonObject["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", tableName)
                            rawConn.execSQL(idxSql)
                        }
                    }
                    schemaRoot["setupQueries"]?.jsonArray?.forEach { queryElem ->
                        rawConn.execSQL(queryElem.jsonPrimitive.content)
                    }
                    rawConn.prepare("INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES (42, ?)").use { stmt ->
                        stmt.bindText(1, identityHash)
                        stmt.step()
                    }

                    // Insert live-style rows
                    rawConn.prepare(
                        "INSERT INTO `credentials` (`id`, `name`, `type`, `dataJson`, `createdAt`, `updatedAt`) VALUES (?, ?, ?, ?, 1000, 2000)",
                    ).use { stmt ->
                        stmt.bindText(1, "p2p-self")
                        stmt.bindText(2, "My Identity")
                        stmt.bindText(3, CredentialType.P2P_IDENTITY)
                        stmt.bindText(4, encryptedCredJson)
                        stmt.step()
                    }

                    val graphJson =
                        WorkflowEntity.fromDomain(
                            Workflow(
                                id = "WF123456",
                                name = "Live WF",
                                nodes = listOf(WorkflowNode(id = "n1", name = "Ntfy", type = "NTFY_ACTION", configJson = encryptedNodeConfig)),
                            ),
                        ).graphJson
                    rawConn.prepare(
                        "INSERT INTO `workflows` (`id`, `name`, `description`, `isEnabled`, `icon`, `graphJson`, `createdAt`, `updatedAt`) VALUES ('WF123456', 'Live WF', '', 1, '', ?, 1000, 2000)",
                    ).use { stmt ->
                        stmt.bindText(1, graphJson)
                        stmt.step()
                    }

                    rawConn.prepare(
                        """
                        INSERT INTO `chat_messages` (
                            `id`, `chatId`, `chatTitle`, `sender`, `body`, `topic`, `workflowId`, `workflowName`,
                            `executionId`, `nodeId`, `sourceType`, `direction`, `isRead`, `timestamp`, `targetPeerId`,
                            `deliveryStatus`, `errorMessage`, `retryAttemptCount`, `nextRetryAtMs`, `queueDeadlineMs`,
                            `preconditionIdsJson`, `messageType`, `payloadJson`, `replyToMessageId`, `replyToSender`,
                            `replyToPreview`, `replyToType`, `isDeleted`, `deletedAt`, `deletedBy`, `pendingDeleteSync`,
                            `isPinned`, `pinnedAt`, `isStarred`
                        ) VALUES (
                            'msg-1', 'chat-1', 'Peer', 'Peer', ?, '', '', '',
                            '', '', 'P2P', 'INCOMING', 1, 5000, 'peer-1',
                            'DELIVERED', '', 0, 0, 0,
                            '', 'FILE', ?, 'msg-0', 'Peer',
                            ?, 'TEXT', 0, 0, '', 0,
                            1, 5001, 1
                        )
                        """.trimIndent(),
                    ).use { stmt ->
                        stmt.bindText(1, encryptedBody)
                        stmt.bindText(2, encryptedPayload)
                        stmt.bindText(3, encryptedReply)
                        stmt.step()
                    }

                    rawConn.prepare(
                        "INSERT INTO `chat_message_reactions` (`messageId`, `chatId`, `reactorPeerId`, `reactorName`, `emoji`, `isRemoved`, `updatedAt`, `pendingSync`, `lastEventId`, `targetPeerId`) VALUES ('msg-1', 'chat-1', 'peer-1', 'Peer', ?, 0, 6000, 0, 'ev-1', 'peer-1')",
                    ).use { stmt ->
                        stmt.bindText(1, encryptedEmoji)
                        stmt.step()
                    }
                } finally {
                    rawConn.close()
                }

                // Open with KMP Room database and verify zero data loss
                val db = createJvmAppDatabase(dbFile.absolutePath)
                try {
                    val credRepo = RoomCredentialRepository(db.credentialDao())
                    val cred: Credential? = credRepo.getCredentialById("p2p-self")
                    assertNotNull(cred)
                    assertEquals("PEM_SECRET", cred!!.dataMap["privateKey"])
                    assertEquals("abc123", cred.dataMap["pinSha256"])

                    val wfRepo = RoomWorkflowRepository(db.workflowDao(), db.preconditionDao())
                    val wf = wfRepo.getWorkflowById("WF123456")
                    assertNotNull(wf)
                    assertTrue(wf!!.nodes.first().configJson.contains("ntfy_secret_token"))

                    val chatRepo = RoomChatRepository(db.chatDao())
                    val messages = chatRepo.getMessagesForChatFlow("chat-1").first()
                    assertEquals(1, messages.size)
                    assertEquals("Hello from live Android v12!", messages[0].body)
                    assertEquals("""{"fileName":"doc.pdf"}""", messages[0].payloadJson)
                    assertEquals("Previous message", messages[0].replyToPreview)
                    assertTrue(messages[0].isPinned)
                    assertTrue(messages[0].isStarred)

                    val reactions = chatRepo.getReactionsForChatFlow("chat-1").first()
                    assertEquals(1, reactions.size)
                    assertEquals("👍", reactions[0].emoji)
                } finally {
                    db.close()
                }

                // Verify ZMEDIA2 block encryption/decryption round-trip + SettingsStorage
                val nonce = DatabaseEncryption.generateZMedia2FileNonce()
                val plainBlock = "Binary ZMEDIA2 media payload".encodeToByteArray()
                val encryptedBlock = DatabaseEncryption.encryptZMedia2Block(plainBlock, 0, plainBlock.size, 0, nonce)
                val decryptedBlock = DatabaseEncryption.decryptZMedia2Block(encryptedBlock, encryptedBlock.size, 0, nonce)
                assertArrayEquals(plainBlock, decryptedBlock)

                val settingsStorage = JvmSettingsStorage(tempDir.resolve("prefs.properties"))
                val settingsRepo = EncryptedSettingsRepository(settingsStorage)
                val saved = AppSettings(p2pRelayToken = "relay_secret_123", p2pServerEnabled = true)
                settingsRepo.saveSettings(saved)
                val reloaded = EncryptedSettingsRepository(JvmSettingsStorage(tempDir.resolve("prefs.properties"))).getSettings()
                assertEquals("relay_secret_123", reloaded.p2pRelayToken)
                assertTrue(reloaded.p2pServerEnabled)
            } finally {
                tempDir.deleteRecursively()
            }
        }
}
