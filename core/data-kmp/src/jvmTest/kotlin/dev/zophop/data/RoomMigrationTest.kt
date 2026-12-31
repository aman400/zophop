package dev.zophop.data

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomMigrationTest {
    private fun queryColumns(
        conn: SQLiteConnection,
        table: String,
    ): Set<String> {
        val cols = mutableSetOf<String>()
        conn.prepare("PRAGMA table_info(`$table`)").use { stmt ->
            val nameIdx = (0 until stmt.getColumnCount()).first { stmt.getColumnName(it) == "name" }
            while (stmt.step()) {
                cols.add(stmt.getText(nameIdx))
            }
        }
        return cols
    }

    private fun tableExists(
        conn: SQLiteConnection,
        table: String,
    ): Boolean {
        conn.prepare("SELECT name FROM sqlite_master WHERE type='table' AND name=?").use { stmt ->
            stmt.bindText(1, table)
            return stmt.step()
        }
    }

    private fun indexExists(
        conn: SQLiteConnection,
        indexName: String,
    ): Boolean {
        conn.prepare("SELECT name FROM sqlite_master WHERE type='index' AND name=?").use { stmt ->
            stmt.bindText(1, indexName)
            return stmt.step()
        }
    }

    @Test
    fun testMigrationConstantsAndVersion() {
        assertNotNull(MIGRATION_4_5)
        assertNotNull(MIGRATION_5_6)
        assertNotNull(MIGRATION_6_7)
        assertNotNull(MIGRATION_7_8)
        assertNotNull(MIGRATION_8_9)
        assertNotNull(MIGRATION_9_10)
        assertNotNull(MIGRATION_10_11)
        assertNotNull(MIGRATION_11_12)
        assertNotNull(MIGRATION_12_13)
        assertNotNull(MIGRATION_13_14)
        assertNotNull(MIGRATION_14_15)
        assertNotNull(MIGRATION_15_16)

        assertEquals(12, ALL_MIGRATIONS.size)
        assertEquals(4, MIGRATION_4_5.startVersion)
        assertEquals(5, MIGRATION_4_5.endVersion)
        assertEquals(5, MIGRATION_5_6.startVersion)
        assertEquals(6, MIGRATION_5_6.endVersion)
        assertEquals(6, MIGRATION_6_7.startVersion)
        assertEquals(7, MIGRATION_6_7.endVersion)
        assertEquals(7, MIGRATION_7_8.startVersion)
        assertEquals(8, MIGRATION_7_8.endVersion)
        assertEquals(8, MIGRATION_8_9.startVersion)
        assertEquals(9, MIGRATION_8_9.endVersion)
        assertEquals(9, MIGRATION_9_10.startVersion)
        assertEquals(10, MIGRATION_9_10.endVersion)
        assertEquals(10, MIGRATION_10_11.startVersion)
        assertEquals(11, MIGRATION_10_11.endVersion)
        assertEquals(11, MIGRATION_11_12.startVersion)
        assertEquals(12, MIGRATION_11_12.endVersion)
        assertEquals(12, MIGRATION_12_13.startVersion)
        assertEquals(13, MIGRATION_12_13.endVersion)
        assertEquals(13, MIGRATION_13_14.startVersion)
        assertEquals(14, MIGRATION_13_14.endVersion)
        assertEquals(14, MIGRATION_14_15.startVersion)
        assertEquals(15, MIGRATION_14_15.endVersion)
        assertEquals(15, MIGRATION_15_16.startVersion)
        assertEquals(16, MIGRATION_15_16.endVersion)
    }

    @Test
    fun testMigration4to5ExecutesAltersAndShortensUuids() {
        val conn = BundledSQLiteDriver().open(":memory:")
        try {
            conn.execSQL("CREATE TABLE `preconditions` (`id` TEXT NOT NULL PRIMARY KEY)")
            conn.execSQL(
                "CREATE TABLE `workflows` (`id` TEXT NOT NULL PRIMARY KEY, `updatedAt` INTEGER NOT NULL DEFAULT 0)",
            )
            conn.execSQL(
                "CREATE TABLE `workflow_execution_logs` (`id` TEXT NOT NULL PRIMARY KEY, `workflowId` TEXT NOT NULL, `logs` TEXT NOT NULL)",
            )
            val oldWfUuid = "11111111-2222-3333-4444-555555555555"
            val oldExecUuid = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
            conn.execSQL("INSERT INTO `workflows` (`id`, `updatedAt`) VALUES ('$oldWfUuid', 12345)")
            conn.execSQL(
                "INSERT INTO `workflow_execution_logs` (`id`, `workflowId`, `logs`) VALUES ('$oldExecUuid', '$oldWfUuid', 'ref:$oldExecUuid')",
            )

            MIGRATION_4_5.migrate(conn)
            // Idempotent second run skips already-present columns
            MIGRATION_4_5.migrate(conn)

            val precCols = queryColumns(conn, "preconditions")
            assertTrue("minBatteryPercent" in precCols)
            assertTrue("requireCharging" in precCols)
            assertTrue("retryStrategy" in precCols)
            assertTrue("queueTimeoutMinutes" in precCols)
            assertTrue("icon" in precCols)

            val wfCols = queryColumns(conn, "workflows")
            assertTrue("icon" in wfCols)
            assertTrue("createdAt" in wfCols)

            conn.prepare("SELECT `id`, `createdAt` FROM `workflows`").use { stmt ->
                assertTrue(stmt.step())
                val newWfId = stmt.getText(0)
                assertEquals(8, newWfId.length)
                assertEquals(12345L, stmt.getLong(1))

                conn.prepare("SELECT `id`, `workflowId`, `logs` FROM `workflow_execution_logs`").use { logStmt ->
                    assertTrue(logStmt.step())
                    val newExecId = logStmt.getText(0)
                    assertEquals(8, newExecId.length)
                    assertEquals(newWfId, logStmt.getText(1))
                    assertEquals("ref:$newExecId", logStmt.getText(2))
                }
            }
        } finally {
            conn.close()
        }
    }

    @Test
    fun testMigrations5to12AddExpectedTablesAndColumnsIdempotently() {
        val conn = BundledSQLiteDriver().open(":memory:")
        try {
            conn.execSQL("CREATE TABLE `preconditions` (`id` TEXT NOT NULL PRIMARY KEY)")
            conn.execSQL("CREATE TABLE `queued_messages` (`id` TEXT NOT NULL PRIMARY KEY)")

            MIGRATION_5_6.migrate(conn)
            MIGRATION_5_6.migrate(conn)
            assertTrue("requiredSlot" in queryColumns(conn, "preconditions"))
            assertTrue("deliveredNodeIds" in queryColumns(conn, "queued_messages"))

            MIGRATION_6_7.migrate(conn)
            assertTrue(tableExists(conn, "chat_messages"))
            assertTrue(indexExists(conn, "index_chat_messages_chatId_timestamp"))
            assertTrue(indexExists(conn, "index_chat_messages_timestamp"))

            MIGRATION_7_8.migrate(conn)
            MIGRATION_7_8.migrate(conn)
            val cols8 = queryColumns(conn, "chat_messages")
            assertTrue("targetPeerId" in cols8)
            assertTrue("deliveryStatus" in cols8)
            assertTrue("errorMessage" in cols8)

            MIGRATION_8_9.migrate(conn)
            MIGRATION_8_9.migrate(conn)
            val cols9 = queryColumns(conn, "chat_messages")
            assertTrue("retryAttemptCount" in cols9)
            assertTrue("nextRetryAtMs" in cols9)
            assertTrue("queueDeadlineMs" in cols9)
            assertTrue("preconditionIdsJson" in cols9)

            MIGRATION_9_10.migrate(conn)
            MIGRATION_9_10.migrate(conn)
            val cols10 = queryColumns(conn, "chat_messages")
            assertTrue("messageType" in cols10)
            assertTrue("payloadJson" in cols10)
            assertTrue("replyToMessageId" in cols10)
            assertTrue("replyToSender" in cols10)
            assertTrue("replyToPreview" in cols10)
            assertTrue("replyToType" in cols10)
            assertTrue(tableExists(conn, "chat_message_reactions"))
            assertTrue(indexExists(conn, "index_chat_message_reactions_chatId"))

            MIGRATION_10_11.migrate(conn)
            MIGRATION_10_11.migrate(conn)
            val cols11 = queryColumns(conn, "chat_messages")
            assertTrue("isDeleted" in cols11)
            assertTrue("deletedAt" in cols11)
            assertTrue("deletedBy" in cols11)
            assertTrue("pendingDeleteSync" in cols11)

            MIGRATION_11_12.migrate(conn)
            MIGRATION_11_12.migrate(conn)
            val cols12 = queryColumns(conn, "chat_messages")
            assertTrue("isPinned" in cols12)
            assertTrue("pinnedAt" in cols12)
            assertTrue("isStarred" in cols12)

            MIGRATION_12_13.migrate(conn)
            MIGRATION_12_13.migrate(conn)
            assertTrue(tableExists(conn, "companion_devices"))
            assertTrue(tableExists(conn, "companion_change_log"))
            assertTrue(indexExists(conn, "index_companion_change_log_createdAtMs"))
            assertTrue(indexExists(conn, "index_companion_change_log_chatId"))
            val devCols = queryColumns(conn, "companion_devices")
            assertTrue("desktopPeerId" in devCols)
            assertTrue("sharedSecret" in devCols)
            assertTrue("capabilitiesJson" in devCols)
            assertTrue("isRevoked" in devCols)

            MIGRATION_13_14.migrate(conn)
            MIGRATION_13_14.migrate(conn)
            val cols14 = queryColumns(conn, "chat_messages")
            assertTrue("isEdited" in cols14)
            assertTrue("editedAt" in cols14)
            assertTrue("pendingEditSync" in cols14)
        } finally {
            conn.close()
        }
    }
}
