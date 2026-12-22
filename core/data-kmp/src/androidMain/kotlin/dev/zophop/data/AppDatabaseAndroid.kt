package dev.zophop.data

import android.content.Context
import androidx.room.Room

@Volatile
private var androidDbInstance: AppDatabase? = null

fun AppDatabase.Companion.getInstance(context: Context): AppDatabase =
    androidDbInstance ?: synchronized(this) {
        androidDbInstance ?: run {
            val builder =
                Room.databaseBuilder<AppDatabase>(
                    context = context.applicationContext,
                    name = "zophop_db",
                )
            ALL_MIGRATIONS.forEach { builder.addMigrations(it) }
            builder
                .fallbackToDestructiveMigrationFrom(dropAllTables = true, 1, 2, 3)
                .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                .build()
                .also { androidDbInstance = it }
        }
    }
