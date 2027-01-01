package dev.zophop.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Entity(
    tableName = "mini_app_storage",
    primaryKeys = ["appId", "storageKey"],
)
data class MiniAppStorageEntity(
    val appId: String,
    val storageKey: String,
    val valueJson: String,
    val updatedAt: Long,
)

@Dao
interface MiniAppStorageDao {
    @Query("SELECT valueJson FROM mini_app_storage WHERE appId = :appId AND storageKey = :key LIMIT 1")
    suspend fun get(
        appId: String,
        key: String,
    ): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: MiniAppStorageEntity)

    @Query("DELETE FROM mini_app_storage WHERE appId = :appId AND storageKey = :key")
    suspend fun delete(
        appId: String,
        key: String,
    )

    @Query("DELETE FROM mini_app_storage WHERE appId = :appId")
    suspend fun clearForApp(appId: String)

    @Query("SELECT storageKey FROM mini_app_storage WHERE appId = :appId ORDER BY storageKey ASC")
    suspend fun listKeys(appId: String): List<String>

    @Query("SELECT storageKey FROM mini_app_storage WHERE appId = :appId AND storageKey LIKE :prefix || '%' ESCAPE '\\' ORDER BY storageKey ASC")
    suspend fun listKeysWithPrefix(
        appId: String,
        prefix: String,
    ): List<String>
}
