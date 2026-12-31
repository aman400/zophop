package dev.zophop.data

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import dev.zophop.domain.model.generateShortWorkflowId

private val UUID_REGEX =
    Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

val MIGRATION_4_5 =
    object : Migration(4, 5) {
        override fun migrate(connection: SQLiteConnection) {
            val existingPrecColumns = queryTableColumns(connection, "preconditions")
            if ("minBatteryPercent" !in existingPrecColumns) {
                connection.execSQL("ALTER TABLE `preconditions` ADD COLUMN `minBatteryPercent` INTEGER NOT NULL DEFAULT 15")
            }
            if ("requireCharging" !in existingPrecColumns) {
                connection.execSQL("ALTER TABLE `preconditions` ADD COLUMN `requireCharging` INTEGER NOT NULL DEFAULT 0")
            }
            if ("retryStrategy" !in existingPrecColumns) {
                connection.execSQL("ALTER TABLE `preconditions` ADD COLUMN `retryStrategy` TEXT NOT NULL DEFAULT 'FIXED'")
            }
            if ("queueTimeoutMinutes" !in existingPrecColumns) {
                connection.execSQL("ALTER TABLE `preconditions` ADD COLUMN `queueTimeoutMinutes` INTEGER NOT NULL DEFAULT 10")
            }
            if ("icon" !in existingPrecColumns) {
                connection.execSQL("ALTER TABLE `preconditions` ADD COLUMN `icon` TEXT NOT NULL DEFAULT ''")
            }

            val existingWfColumns = queryTableColumns(connection, "workflows")
            if ("icon" !in existingWfColumns) {
                connection.execSQL("ALTER TABLE `workflows` ADD COLUMN `icon` TEXT NOT NULL DEFAULT ''")
            }
            if ("createdAt" !in existingWfColumns) {
                connection.execSQL("ALTER TABLE `workflows` ADD COLUMN `createdAt` INTEGER NOT NULL DEFAULT 0")
                connection.execSQL("UPDATE `workflows` SET `createdAt` = `updatedAt` WHERE `createdAt` = 0 AND `updatedAt` > 0")
            }

            shortenUuidWorkflowAndExecutionIds(connection)
        }
    }

internal fun shortenUuidWorkflowAndExecutionIds(connection: SQLiteConnection) {
    shortenUuidWorkflowIds(connection)
    shortenUuidExecutionIds(connection)
}

private fun nextUniqueShortId(usedIds: MutableSet<String>): String {
    var newId = generateShortWorkflowId()
    while (!usedIds.add(newId)) {
        newId = generateShortWorkflowId()
    }
    return newId
}

private fun querySingleColumn(
    connection: SQLiteConnection,
    sql: String,
    column: String,
): List<String> {
    val results = mutableListOf<String>()
    connection.prepare(sql).use { stmt ->
        val colCount = stmt.getColumnCount()
        val idx = (0 until colCount).firstOrNull { stmt.getColumnName(it) == column } ?: -1
        while (stmt.step()) {
            if (idx != -1 && !stmt.isNull(idx)) {
                results.add(stmt.getText(idx))
            }
        }
    }
    return results
}

private fun execUpdateWithTwoTextArgs(
    connection: SQLiteConnection,
    sql: String,
    arg1: String,
    arg2: String,
) {
    connection.prepare(sql).use { stmt ->
        stmt.bindText(1, arg1)
        stmt.bindText(2, arg2)
        stmt.step()
    }
}

private fun shortenUuidWorkflowIds(connection: SQLiteConnection) {
    val existingWfIds = querySingleColumn(connection, "SELECT `id` FROM `workflows`", "id")
    val usedWfIds = existingWfIds.toMutableSet()
    val wfIdMap = mutableMapOf<String, String>()
    existingWfIds.filter { UUID_REGEX.matches(it) }.forEach { oldId ->
        wfIdMap[oldId] = nextUniqueShortId(usedWfIds)
    }
    wfIdMap.forEach { (oldId, newId) ->
        execUpdateWithTwoTextArgs(connection, "UPDATE `workflows` SET `id` = ? WHERE `id` = ?", newId, oldId)
        execUpdateWithTwoTextArgs(
            connection,
            "UPDATE `workflow_execution_logs` SET `workflowId` = ? WHERE `workflowId` = ?",
            newId,
            oldId,
        )
    }

    val logWorkflowIds =
        querySingleColumn(connection, "SELECT DISTINCT `workflowId` FROM `workflow_execution_logs`", "workflowId")
    logWorkflowIds.filter { UUID_REGEX.matches(it) }.forEach { oldWfId ->
        val mappedId = wfIdMap.getOrPut(oldWfId) { nextUniqueShortId(usedWfIds) }
        execUpdateWithTwoTextArgs(
            connection,
            "UPDATE `workflow_execution_logs` SET `workflowId` = ? WHERE `workflowId` = ?",
            mappedId,
            oldWfId,
        )
    }
}

private fun shortenUuidExecutionIds(connection: SQLiteConnection) {
    val logRows = mutableListOf<Pair<String, String>>()
    connection.prepare("SELECT `id`, `logs` FROM `workflow_execution_logs`").use { stmt ->
        val colCount = stmt.getColumnCount()
        val idIdx = (0 until colCount).firstOrNull { stmt.getColumnName(it) == "id" } ?: -1
        val logsIdx = (0 until colCount).firstOrNull { stmt.getColumnName(it) == "logs" } ?: -1
        while (stmt.step()) {
            if (idIdx != -1 && !stmt.isNull(idIdx)) {
                val id = stmt.getText(idIdx)
                val logs = if (logsIdx != -1 && !stmt.isNull(logsIdx)) stmt.getText(logsIdx) else ""
                logRows.add(id to logs)
            }
        }
    }

    val usedExecIds = logRows.map { it.first }.toMutableSet()
    val execIdMap = mutableMapOf<String, String>()
    logRows.filter { UUID_REGEX.matches(it.first) }.forEach { (oldExecId, _) ->
        execIdMap[oldExecId] = nextUniqueShortId(usedExecIds)
    }
    execIdMap.forEach { (oldExecId, newExecId) ->
        execUpdateWithTwoTextArgs(
            connection,
            "UPDATE `workflow_execution_logs` SET `id` = ? WHERE `id` = ?",
            newExecId,
            oldExecId,
        )
    }
    if (execIdMap.isEmpty()) return

    logRows.forEach { (oldExecId, logs) ->
        var updatedLogs = logs
        execIdMap.forEach { (oldRef, newRef) ->
            if (updatedLogs.contains(oldRef)) updatedLogs = updatedLogs.replace(oldRef, newRef)
        }
        if (updatedLogs != logs) {
            execUpdateWithTwoTextArgs(
                connection,
                "UPDATE `workflow_execution_logs` SET `logs` = ? WHERE `id` = ?",
                updatedLogs,
                execIdMap[oldExecId] ?: oldExecId,
            )
        }
    }
}

val MIGRATION_5_6 =
    object : Migration(5, 6) {
        override fun migrate(connection: SQLiteConnection) {
            val precColumns = queryTableColumns(connection, "preconditions")
            if ("requiredSlot" !in precColumns) {
                connection.execSQL("ALTER TABLE `preconditions` ADD COLUMN `requiredSlot` INTEGER NOT NULL DEFAULT -1")
            }
            val msgColumns = queryTableColumns(connection, "queued_messages")
            if ("deliveredNodeIds" !in msgColumns) {
                connection.execSQL("ALTER TABLE `queued_messages` ADD COLUMN `deliveredNodeIds` TEXT NOT NULL DEFAULT ''")
            }
        }
    }

private fun queryTableColumns(
    connection: SQLiteConnection,
    tableName: String,
): Set<String> {
    val existingColumns = mutableSetOf<String>()
    connection.prepare("PRAGMA table_info(`$tableName`)").use { stmt ->
        val colCount = stmt.getColumnCount()
        val nameIndex = (0 until colCount).firstOrNull { stmt.getColumnName(it) == "name" } ?: -1
        while (stmt.step()) {
            if (nameIndex != -1 && !stmt.isNull(nameIndex)) {
                existingColumns.add(stmt.getText(nameIndex))
            }
        }
    }
    return existingColumns
}

val MIGRATION_6_7 =
    object : Migration(6, 7) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `chat_messages` (
                    `id` TEXT NOT NULL,
                    `chatId` TEXT NOT NULL,
                    `chatTitle` TEXT NOT NULL,
                    `sender` TEXT NOT NULL,
                    `body` TEXT NOT NULL,
                    `topic` TEXT NOT NULL,
                    `workflowId` TEXT NOT NULL,
                    `workflowName` TEXT NOT NULL,
                    `executionId` TEXT NOT NULL,
                    `nodeId` TEXT NOT NULL,
                    `sourceType` TEXT NOT NULL,
                    `direction` TEXT NOT NULL,
                    `isRead` INTEGER NOT NULL,
                    `timestamp` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent(),
            )
            connection.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_chat_messages_chatId_timestamp` ON `chat_messages` (`chatId`, `timestamp`)",
            )
            connection.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_chat_messages_timestamp` ON `chat_messages` (`timestamp`)",
            )
        }
    }

val MIGRATION_7_8 =
    object : Migration(7, 8) {
        override fun migrate(connection: SQLiteConnection) {
            val cols = queryTableColumns(connection, "chat_messages")
            if ("targetPeerId" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `targetPeerId` TEXT NOT NULL DEFAULT ''")
            }
            if ("deliveryStatus" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `deliveryStatus` TEXT NOT NULL DEFAULT 'DELIVERED'")
            }
            if ("errorMessage" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `errorMessage` TEXT NOT NULL DEFAULT ''")
            }
        }
    }

val MIGRATION_8_9 =
    object : Migration(8, 9) {
        override fun migrate(connection: SQLiteConnection) {
            val cols = queryTableColumns(connection, "chat_messages")
            if ("retryAttemptCount" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `retryAttemptCount` INTEGER NOT NULL DEFAULT 0")
            }
            if ("nextRetryAtMs" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `nextRetryAtMs` INTEGER NOT NULL DEFAULT 0")
            }
            if ("queueDeadlineMs" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `queueDeadlineMs` INTEGER NOT NULL DEFAULT 0")
            }
            if ("preconditionIdsJson" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `preconditionIdsJson` TEXT NOT NULL DEFAULT ''")
            }
        }
    }

val MIGRATION_9_10 =
    object : Migration(9, 10) {
        override fun migrate(connection: SQLiteConnection) {
            val cols = queryTableColumns(connection, "chat_messages")
            if ("messageType" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `messageType` TEXT NOT NULL DEFAULT 'TEXT'")
            }
            if ("payloadJson" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `payloadJson` TEXT NOT NULL DEFAULT ''")
            }
            if ("replyToMessageId" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `replyToMessageId` TEXT NOT NULL DEFAULT ''")
            }
            if ("replyToSender" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `replyToSender` TEXT NOT NULL DEFAULT ''")
            }
            if ("replyToPreview" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `replyToPreview` TEXT NOT NULL DEFAULT ''")
            }
            if ("replyToType" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `replyToType` TEXT NOT NULL DEFAULT ''")
            }

            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `chat_message_reactions` (
                    `messageId` TEXT NOT NULL,
                    `chatId` TEXT NOT NULL,
                    `reactorPeerId` TEXT NOT NULL,
                    `reactorName` TEXT NOT NULL,
                    `emoji` TEXT NOT NULL,
                    `isRemoved` INTEGER NOT NULL DEFAULT 0,
                    `updatedAt` INTEGER NOT NULL,
                    `pendingSync` INTEGER NOT NULL DEFAULT 0,
                    `lastEventId` TEXT NOT NULL DEFAULT '',
                    `targetPeerId` TEXT NOT NULL DEFAULT '',
                    PRIMARY KEY(`messageId`, `reactorPeerId`),
                    FOREIGN KEY(`messageId`) REFERENCES `chat_messages`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            connection.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_chat_message_reactions_chatId` ON `chat_message_reactions` (`chatId`)",
            )
        }
    }

val MIGRATION_10_11 =
    object : Migration(10, 11) {
        override fun migrate(connection: SQLiteConnection) {
            val cols = queryTableColumns(connection, "chat_messages")
            if ("isDeleted" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `isDeleted` INTEGER NOT NULL DEFAULT 0")
            }
            if ("deletedAt" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `deletedAt` INTEGER NOT NULL DEFAULT 0")
            }
            if ("deletedBy" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `deletedBy` TEXT NOT NULL DEFAULT ''")
            }
            if ("pendingDeleteSync" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `pendingDeleteSync` INTEGER NOT NULL DEFAULT 0")
            }
        }
    }

val MIGRATION_11_12 =
    object : Migration(11, 12) {
        override fun migrate(connection: SQLiteConnection) {
            val cols = queryTableColumns(connection, "chat_messages")
            if ("isPinned" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `isPinned` INTEGER NOT NULL DEFAULT 0")
            }
            if ("pinnedAt" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `pinnedAt` INTEGER NOT NULL DEFAULT 0")
            }
            if ("isStarred" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `isStarred` INTEGER NOT NULL DEFAULT 0")
            }
        }
    }

val MIGRATION_12_13 =
    object : Migration(12, 13) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `companion_devices` (
                    `desktopPeerId` TEXT NOT NULL,
                    `deviceName` TEXT NOT NULL,
                    `platform` TEXT NOT NULL,
                    `pinSha256` TEXT NOT NULL,
                    `sharedSecret` TEXT NOT NULL,
                    `capabilitiesJson` TEXT NOT NULL,
                    `linkedAtMs` INTEGER NOT NULL,
                    `lastSeenAtMs` INTEGER NOT NULL,
                    `lastAckedSeq` INTEGER NOT NULL,
                    `isRevoked` INTEGER NOT NULL,
                    `revokedAtMs` INTEGER NOT NULL,
                    PRIMARY KEY(`desktopPeerId`)
                )
                """.trimIndent(),
            )
            connection.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `companion_change_log` (
                    `seq` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `eventType` TEXT NOT NULL,
                    `entityId` TEXT NOT NULL,
                    `chatId` TEXT NOT NULL,
                    `targetPeerId` TEXT NOT NULL,
                    `payloadJson` TEXT NOT NULL,
                    `createdAtMs` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            connection.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_companion_change_log_createdAtMs` ON `companion_change_log` (`createdAtMs`)",
            )
            connection.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_companion_change_log_chatId` ON `companion_change_log` (`chatId`)",
            )
        }
    }

val MIGRATION_13_14 =
    object : Migration(13, 14) {
        override fun migrate(connection: SQLiteConnection) {
            val cols = queryTableColumns(connection, "chat_messages")
            if ("isEdited" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `isEdited` INTEGER NOT NULL DEFAULT 0")
            }
            if ("editedAt" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `editedAt` INTEGER NOT NULL DEFAULT 0")
            }
            if ("pendingEditSync" !in cols) {
                connection.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `pendingEditSync` INTEGER NOT NULL DEFAULT 0")
            }
        }
    }

val MIGRATION_14_15 =
    object : Migration(14, 15) {
        override fun migrate(connection: SQLiteConnection) {
            val cols = queryTableColumns(connection, "chat_messages")
            if ("pendingReadReceiptSync" !in cols) {
                connection.execSQL(
                    "ALTER TABLE `chat_messages` ADD COLUMN `pendingReadReceiptSync` INTEGER NOT NULL DEFAULT 0",
                )
            }
        }
    }

val MIGRATION_15_16 =
    object : Migration(15, 16) {
        override fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "CREATE TABLE IF NOT EXISTS `mini_app_storage` (" +
                    "`appId` TEXT NOT NULL, " +
                    "`storageKey` TEXT NOT NULL, " +
                    "`valueJson` TEXT NOT NULL, " +
                    "`updatedAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`appId`, `storageKey`)" +
                    ")",
            )
        }
    }

val ALL_MIGRATIONS =
    arrayOf(
        MIGRATION_4_5,
        MIGRATION_5_6,
        MIGRATION_6_7,
        MIGRATION_7_8,
        MIGRATION_8_9,
        MIGRATION_9_10,
        MIGRATION_10_11,
        MIGRATION_11_12,
        MIGRATION_12_13,
        MIGRATION_13_14,
        MIGRATION_14_15,
        MIGRATION_15_16,
    )

@Suppress("NO_ACTUAL_FOR_EXPECT")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}

@Database(
    entities = [
        MessageEntity::class,
        WorkflowEntity::class,
        WorkflowExecutionLogEntity::class,
        CredentialEntity::class,
        PreconditionEntity::class,
        ChatMessageEntity::class,
        ChatReactionEntity::class,
        CompanionDeviceEntity::class,
        CompanionChangeLogEntity::class,
        MiniAppStorageEntity::class,
    ],
    version = 16,
    exportSchema = true,
)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao

    abstract fun workflowDao(): WorkflowDao

    abstract fun credentialDao(): CredentialDao

    abstract fun preconditionDao(): PreconditionDao

    abstract fun chatDao(): ChatDao

    abstract fun companionDao(): CompanionDao

    abstract fun miniAppStorageDao(): MiniAppStorageDao

    companion object
}
