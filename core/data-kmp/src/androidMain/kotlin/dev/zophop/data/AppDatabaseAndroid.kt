package dev.zophop.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File
import java.util.Base64

private const val ANDROID_DB_NAME = "zophop_db"
private val SQLITE_PLAIN_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

@Volatile
private var androidDbInstance: AppDatabase? = null

fun AppDatabase.Companion.getInstance(context: Context): AppDatabase =
    androidDbInstance ?: synchronized(this) {
        androidDbInstance ?: run {
            val appContext = context.applicationContext
            if (isJvmTestRuntime()) {
                val testBuilder =
                    Room.databaseBuilder<AppDatabase>(
                        context = appContext,
                        name = ANDROID_DB_NAME,
                    )
                ALL_MIGRATIONS.forEach { testBuilder.addMigrations(it) }
                testBuilder
                    .fallbackToDestructiveMigrationFrom(dropAllTables = true, 1, 2, 3)
                    .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                    .build()
                    .also { androidDbInstance = it }
            } else {
                System.loadLibrary("sqlcipher")
                val rawKey = PlatformKeyStore.getOrCreateSqlCipherPassphrase(appContext)
                // Encode as a printable Base64 passphrase so SQLCipher's `ATTACH ... KEY '...'`,
                // `SQLiteDatabase.openDatabase(..., bytes, ...)`, and `SupportOpenHelperFactory(bytes)`
                // all apply identical key derivation with zero raw-vs-passphrase mismatch.
                val passphraseStr = Base64.getEncoder().encodeToString(rawKey)
                val passphraseBytes = passphraseStr.toByteArray(Charsets.UTF_8)
                rawKey.fill(0)
                try {
                    migratePlaintextDbToSqlCipherIfNeeded(
                        dbFile = appContext.getDatabasePath(ANDROID_DB_NAME),
                        passphraseStr = passphraseStr,
                        passphraseBytes = passphraseBytes,
                    )
                    val factory = SupportOpenHelperFactory(passphraseBytes.copyOf())
                    val builder =
                        Room.databaseBuilder<AppDatabase>(
                            context = appContext,
                            name = ANDROID_DB_NAME,
                        )
                    ALL_MIGRATIONS.forEach { builder.addMigrations(it) }
                    builder
                        .openHelperFactory(factory)
                        .fallbackToDestructiveMigrationFrom(dropAllTables = true, 1, 2, 3)
                        .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                        .build()
                        .also { androidDbInstance = it }
                } finally {
                    passphraseBytes.fill(0)
                }
            }
        }
    }

/**
 * Performs a one-time safe plaintext SQLite -> SQLCipher migration for existing installs:
 * 1. Checkpoints any pending WAL frames into the main DB file.
 * 2. Exports schema & rows via `sqlcipher_export`.
 * 3. Preserves `PRAGMA user_version` (which `sqlcipher_export` does NOT copy).
 * 4. Verifies the encrypted copy opens and matches `user_version`.
 * 5. Swaps files via a `.plain.bak` backup so a mid-swap crash never loses the original DB.
 */
private fun migratePlaintextDbToSqlCipherIfNeeded(
    dbFile: File,
    passphraseStr: String,
    passphraseBytes: ByteArray,
) {
    if (!dbFile.exists() || dbFile.length() < SQLITE_PLAIN_HEADER.size) return
    val header = ByteArray(SQLITE_PLAIN_HEADER.size)
    dbFile.inputStream().use { it.read(header) }
    if (!header.contentEquals(SQLITE_PLAIN_HEADER)) return

    dbFile.parentFile?.mkdirs()
    val tempEncrypted = File(dbFile.parentFile, "${dbFile.name}.sqlcipher.tmp")
    val backupPlain = File(dbFile.parentFile, "${dbFile.name}.plain.bak")
    if (tempEncrypted.exists()) tempEncrypted.delete()
    if (backupPlain.exists()) backupPlain.delete()

    // Pre-create the encrypted target DB file via SQLCipher so it exists on disk with the
    // correct app UID/SELinux label and header before ATTACH (SQLCipher 4.22.0 / Android ENOENT fix).
    net.zetetic.database.sqlcipher.SQLiteDatabase
        .openDatabase(
            tempEncrypted.absolutePath,
            passphraseBytes.copyOf(),
            null,
            SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY,
            null,
            null,
        ).close()

    val escapedPath = tempEncrypted.absolutePath.replace("'", "''")
    val escapedPass = passphraseStr.replace("'", "''")
    val userVersion: Int
    val plainDb =
        net.zetetic.database.sqlcipher.SQLiteDatabase.openDatabase(
            dbFile.absolutePath,
            "",
            null,
            SQLiteDatabase.OPEN_READWRITE,
            null,
            null,
        )
    try {
        // `PRAGMA wal_checkpoint(TRUNCATE)` returns a result row (busy, log, checkpointed); use rawQuery.
        plainDb.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null)?.use { it.moveToFirst() }
        userVersion = plainDb.version
        plainDb.execSQL("ATTACH DATABASE '$escapedPath' AS encrypted KEY '$escapedPass'")
        plainDb.rawQuery("SELECT sqlcipher_export('encrypted')", null)?.use { it.moveToFirst() }
        plainDb.execSQL("DETACH DATABASE encrypted")
    } finally {
        plainDb.close()
    }
    check(tempEncrypted.exists() && tempEncrypted.length() > 0L) {
        "SQLCipher migration produced an empty database file"
    }

    // Open the exported encrypted DB directly as `main` (avoids SQLCipher pooled-connection
    // issues with `PRAGMA encrypted.user_version`), verify tables were exported, and set user_version.
    val encryptedDb =
        net.zetetic.database.sqlcipher.SQLiteDatabase.openDatabase(
            tempEncrypted.absolutePath,
            passphraseBytes.copyOf(),
            null,
            SQLiteDatabase.OPEN_READWRITE,
            null,
            null,
        )
    try {
        val tableCount =
            encryptedDb
                .rawQuery("SELECT count(*) FROM sqlite_master WHERE type = 'table'", null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getInt(0) else 0
                } ?: 0
        check(tableCount > 0) {
            "SQLCipher migration exported 0 tables"
        }
        encryptedDb.version = userVersion
        check(encryptedDb.version == userVersion) {
            "SQLCipher migration user_version mismatch: expected $userVersion, got ${encryptedDb.version}"
        }
    } finally {
        encryptedDb.close()
    }

    // Safe swap via backup so the plaintext file is never deleted before the encrypted file is in place.
    check(dbFile.renameTo(backupPlain)) {
        "Failed to stage plaintext database backup for SQLCipher swap"
    }
    if (!tempEncrypted.renameTo(dbFile)) {
        backupPlain.renameTo(dbFile)
        error("Failed to move encrypted SQLCipher database into place; restored plaintext database")
    }
    File(dbFile.parentFile, "${dbFile.name}-wal").delete()
    File(dbFile.parentFile, "${dbFile.name}-shm").delete()
    backupPlain.delete()
}
