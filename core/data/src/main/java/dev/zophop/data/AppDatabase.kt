package dev.zophop.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dev.zophop.domain.model.generateShortWorkflowId

private val UUID_REGEX =
    Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

val MIGRATION_4_5 =
    object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val cursorPrec = db.query("PRAGMA table_info(`preconditions`)")
            val existingPrecColumns = mutableSetOf<String>()
            cursorPrec.use {
                val nameIndex = it.getColumnIndex("name")
                while (it.moveToNext()) {
                    if (nameIndex != -1) {
                        existingPrecColumns.add(it.getString(nameIndex))
                    }
                }
            }
            if ("minBatteryPercent" !in existingPrecColumns) {
                db.execSQL("ALTER TABLE `preconditions` ADD COLUMN `minBatteryPercent` INTEGER NOT NULL DEFAULT 15")
            }
            if ("requireCharging" !in existingPrecColumns) {
                db.execSQL("ALTER TABLE `preconditions` ADD COLUMN `requireCharging` INTEGER NOT NULL DEFAULT 0")
            }
            if ("retryStrategy" !in existingPrecColumns) {
                db.execSQL("ALTER TABLE `preconditions` ADD COLUMN `retryStrategy` TEXT NOT NULL DEFAULT 'FIXED'")
            }
            if ("queueTimeoutMinutes" !in existingPrecColumns) {
                db.execSQL("ALTER TABLE `preconditions` ADD COLUMN `queueTimeoutMinutes` INTEGER NOT NULL DEFAULT 10")
            }
            if ("icon" !in existingPrecColumns) {
                db.execSQL("ALTER TABLE `preconditions` ADD COLUMN `icon` TEXT NOT NULL DEFAULT ''")
            }

            val cursorWf = db.query("PRAGMA table_info(`workflows`)")
            val existingWfColumns = mutableSetOf<String>()
            cursorWf.use {
                val nameIndex = it.getColumnIndex("name")
                while (it.moveToNext()) {
                    if (nameIndex != -1) {
                        existingWfColumns.add(it.getString(nameIndex))
                    }
                }
            }
            if ("icon" !in existingWfColumns) {
                db.execSQL("ALTER TABLE `workflows` ADD COLUMN `icon` TEXT NOT NULL DEFAULT ''")
            }
            if ("createdAt" !in existingWfColumns) {
                db.execSQL("ALTER TABLE `workflows` ADD COLUMN `createdAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `workflows` SET `createdAt` = `updatedAt` WHERE `createdAt` = 0 AND `updatedAt` > 0")
            }

            shortenUuidWorkflowAndExecutionIds(db)
        }
    }

internal fun shortenUuidWorkflowAndExecutionIds(db: SupportSQLiteDatabase) {
    shortenUuidWorkflowIds(db)
    shortenUuidExecutionIds(db)
}

private fun nextUniqueShortId(usedIds: MutableSet<String>): String {
    var newId = generateShortWorkflowId()
    while (!usedIds.add(newId)) {
        newId = generateShortWorkflowId()
    }
    return newId
}

private fun querySingleColumn(
    db: SupportSQLiteDatabase,
    sql: String,
    column: String,
): List<String> {
    val results = mutableListOf<String>()
    db.query(sql).use { cursor ->
        val idx = cursor.getColumnIndex(column)
        while (cursor.moveToNext()) {
            if (idx != -1) results.add(cursor.getString(idx))
        }
    }
    return results
}

private fun shortenUuidWorkflowIds(db: SupportSQLiteDatabase) {
    val existingWfIds = querySingleColumn(db, "SELECT `id` FROM `workflows`", "id")
    val usedWfIds = existingWfIds.toMutableSet()
    val wfIdMap = mutableMapOf<String, String>()
    existingWfIds.filter { UUID_REGEX.matches(it) }.forEach { oldId ->
        wfIdMap[oldId] = nextUniqueShortId(usedWfIds)
    }
    wfIdMap.forEach { (oldId, newId) ->
        db.execSQL("UPDATE `workflows` SET `id` = ? WHERE `id` = ?", arrayOf<Any>(newId, oldId))
        db.execSQL("UPDATE `workflow_execution_logs` SET `workflowId` = ? WHERE `workflowId` = ?", arrayOf<Any>(newId, oldId))
    }

    val logWorkflowIds = querySingleColumn(db, "SELECT DISTINCT `workflowId` FROM `workflow_execution_logs`", "workflowId")
    logWorkflowIds.filter { UUID_REGEX.matches(it) }.forEach { oldWfId ->
        val mappedId = wfIdMap.getOrPut(oldWfId) { nextUniqueShortId(usedWfIds) }
        db.execSQL(
            "UPDATE `workflow_execution_logs` SET `workflowId` = ? WHERE `workflowId` = ?",
            arrayOf<Any>(mappedId, oldWfId),
        )
    }
}

private fun shortenUuidExecutionIds(db: SupportSQLiteDatabase) {
    val logRows = mutableListOf<Pair<String, String>>()
    db.query("SELECT `id`, `logs` FROM `workflow_execution_logs`").use { cursor ->
        val idIdx = cursor.getColumnIndex("id")
        val logsIdx = cursor.getColumnIndex("logs")
        while (cursor.moveToNext()) {
            if (idIdx != -1) {
                logRows.add(cursor.getString(idIdx) to (if (logsIdx != -1) cursor.getString(logsIdx) ?: "" else ""))
            }
        }
    }

    val usedExecIds = logRows.map { it.first }.toMutableSet()
    val execIdMap = mutableMapOf<String, String>()
    logRows.filter { UUID_REGEX.matches(it.first) }.forEach { (oldExecId, _) ->
        execIdMap[oldExecId] = nextUniqueShortId(usedExecIds)
    }
    execIdMap.forEach { (oldExecId, newExecId) ->
        db.execSQL("UPDATE `workflow_execution_logs` SET `id` = ? WHERE `id` = ?", arrayOf<Any>(newExecId, oldExecId))
    }
    if (execIdMap.isEmpty()) return

    logRows.forEach { (oldExecId, logs) ->
        var updatedLogs = logs
        execIdMap.forEach { (oldRef, newRef) ->
            if (updatedLogs.contains(oldRef)) updatedLogs = updatedLogs.replace(oldRef, newRef)
        }
        if (updatedLogs != logs) {
            db.execSQL(
                "UPDATE `workflow_execution_logs` SET `logs` = ? WHERE `id` = ?",
                arrayOf<Any>(updatedLogs, execIdMap[oldExecId] ?: oldExecId),
            )
        }
    }
}

val MIGRATION_5_6 =
    object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val precColumns = queryTableColumns(db, "preconditions")
            if ("requiredSlot" !in precColumns) {
                db.execSQL("ALTER TABLE `preconditions` ADD COLUMN `requiredSlot` INTEGER NOT NULL DEFAULT -1")
            }
            val msgColumns = queryTableColumns(db, "queued_messages")
            if ("deliveredNodeIds" !in msgColumns) {
                db.execSQL("ALTER TABLE `queued_messages` ADD COLUMN `deliveredNodeIds` TEXT NOT NULL DEFAULT ''")
            }
        }
    }

private fun queryTableColumns(
    db: SupportSQLiteDatabase,
    tableName: String,
): Set<String> {
    val existingColumns = mutableSetOf<String>()
    db.query("PRAGMA table_info(`$tableName`)").use { cursor ->
        val nameIndex = cursor.getColumnIndex("name")
        while (cursor.moveToNext()) {
            if (nameIndex != -1) {
                existingColumns.add(cursor.getString(nameIndex))
            }
        }
    }
    return existingColumns
}

val MIGRATION_6_7 =
    object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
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
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_chat_messages_chatId_timestamp` ON `chat_messages` (`chatId`, `timestamp`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_chat_messages_timestamp` ON `chat_messages` (`timestamp`)",
            )
        }
    }

val MIGRATION_7_8 =
    object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val cols = queryTableColumns(db, "chat_messages")
            if ("targetPeerId" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `targetPeerId` TEXT NOT NULL DEFAULT ''")
            }
            if ("deliveryStatus" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `deliveryStatus` TEXT NOT NULL DEFAULT 'DELIVERED'")
            }
            if ("errorMessage" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `errorMessage` TEXT NOT NULL DEFAULT ''")
            }
        }
    }

val MIGRATION_8_9 =
    object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val cols = queryTableColumns(db, "chat_messages")
            if ("retryAttemptCount" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `retryAttemptCount` INTEGER NOT NULL DEFAULT 0")
            }
            if ("nextRetryAtMs" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `nextRetryAtMs` INTEGER NOT NULL DEFAULT 0")
            }
            if ("queueDeadlineMs" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `queueDeadlineMs` INTEGER NOT NULL DEFAULT 0")
            }
            if ("preconditionIdsJson" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `preconditionIdsJson` TEXT NOT NULL DEFAULT ''")
            }
        }
    }

val MIGRATION_9_10 =
    object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val cursor = db.query("PRAGMA table_info(`chat_messages`)")
            val cols = mutableSetOf<String>()
            cursor.use {
                val nameIndex = it.getColumnIndex("name")
                while (it.moveToNext()) {
                    if (nameIndex != -1) {
                        cols.add(it.getString(nameIndex))
                    }
                }
            }
            if ("messageType" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `messageType` TEXT NOT NULL DEFAULT 'TEXT'")
            }
            if ("payloadJson" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `payloadJson` TEXT NOT NULL DEFAULT ''")
            }
            if ("replyToMessageId" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `replyToMessageId` TEXT NOT NULL DEFAULT ''")
            }
            if ("replyToSender" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `replyToSender` TEXT NOT NULL DEFAULT ''")
            }
            if ("replyToPreview" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `replyToPreview` TEXT NOT NULL DEFAULT ''")
            }
            if ("replyToType" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `replyToType` TEXT NOT NULL DEFAULT ''")
            }

            db.execSQL(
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
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_chat_message_reactions_chatId` ON `chat_message_reactions` (`chatId`)",
            )
        }
    }

val MIGRATION_10_11 =
    object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val cols = queryTableColumns(db, "chat_messages")
            if ("isDeleted" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `isDeleted` INTEGER NOT NULL DEFAULT 0")
            }
            if ("deletedAt" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `deletedAt` INTEGER NOT NULL DEFAULT 0")
            }
            if ("deletedBy" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `deletedBy` TEXT NOT NULL DEFAULT ''")
            }
            if ("pendingDeleteSync" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `pendingDeleteSync` INTEGER NOT NULL DEFAULT 0")
            }
        }
    }

val MIGRATION_11_12 =
    object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val cols = queryTableColumns(db, "chat_messages")
            if ("isPinned" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `isPinned` INTEGER NOT NULL DEFAULT 0")
            }
            if ("pinnedAt" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `pinnedAt` INTEGER NOT NULL DEFAULT 0")
            }
            if ("isStarred" !in cols) {
                db.execSQL("ALTER TABLE `chat_messages` ADD COLUMN `isStarred` INTEGER NOT NULL DEFAULT 0")
            }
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
    )

@Database(
    entities = [
        MessageEntity::class,
        WorkflowEntity::class,
        WorkflowExecutionLogEntity::class,
        CredentialEntity::class,
        PreconditionEntity::class,
        ChatMessageEntity::class,
        ChatReactionEntity::class,
    ],
    version = 12,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao

    abstract fun workflowDao(): WorkflowDao

    abstract fun credentialDao(): CredentialDao

    abstract fun preconditionDao(): PreconditionDao

    abstract fun chatDao(): ChatDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                val builder =
                    Room.databaseBuilder(
                        context.applicationContext,
                        AppDatabase::class.java,
                        "zophop_db",
                    )
                ALL_MIGRATIONS.forEach { builder.addMigrations(it) }
                val instance =
                    builder
                        .fallbackToDestructiveMigrationFrom(dropAllTables = true, 1, 2, 3)
                        .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                        .build()
                INSTANCE = instance
                instance
            }
    }
}
