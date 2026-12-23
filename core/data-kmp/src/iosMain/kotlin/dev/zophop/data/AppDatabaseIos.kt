package dev.zophop.data

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

fun createIosAppDatabase(dbPath: String): AppDatabase =
    Room
        .databaseBuilder<AppDatabase>(name = dbPath)
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .apply {
            ALL_MIGRATIONS.forEach { addMigrations(it) }
            fallbackToDestructiveMigrationFrom(dropAllTables = true, 1, 2, 3)
            fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
        }.build()
