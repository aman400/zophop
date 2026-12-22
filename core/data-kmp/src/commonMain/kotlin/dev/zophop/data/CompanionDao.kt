package dev.zophop.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CompanionDao {
    @Query("SELECT * FROM companion_devices ORDER BY isRevoked ASC, linkedAtMs DESC")
    fun getAllDevicesFlow(): Flow<List<CompanionDeviceEntity>>

    @Query("SELECT * FROM companion_devices WHERE isRevoked = 0 ORDER BY linkedAtMs DESC")
    fun getActiveDevicesFlow(): Flow<List<CompanionDeviceEntity>>

    @Query("SELECT * FROM companion_devices WHERE isRevoked = 0 ORDER BY linkedAtMs DESC")
    suspend fun getActiveDevices(): List<CompanionDeviceEntity>

    @Query("SELECT COUNT(*) FROM companion_devices WHERE isRevoked = 0")
    suspend fun countActiveDevices(): Int

    @Query("SELECT * FROM companion_devices WHERE desktopPeerId = :peerId LIMIT 1")
    suspend fun getDeviceByPeerId(peerId: String): CompanionDeviceEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDevice(device: CompanionDeviceEntity)

    @Query("UPDATE companion_devices SET isRevoked = 1, revokedAtMs = :revokedAtMs, sharedSecret = '' WHERE desktopPeerId = :peerId")
    suspend fun revokeDevice(
        peerId: String,
        revokedAtMs: Long,
    ): Int

    @Query("DELETE FROM companion_devices WHERE desktopPeerId = :peerId")
    suspend fun deleteDevice(peerId: String): Int

    @Query("UPDATE companion_devices SET lastSeenAtMs = :seenAtMs WHERE desktopPeerId = :peerId")
    suspend fun updateLastSeen(
        peerId: String,
        seenAtMs: Long,
    )

    @Query("UPDATE companion_devices SET lastAckedSeq = :seq, lastSeenAtMs = :seenAtMs WHERE desktopPeerId = :peerId")
    suspend fun updateLastAckedSeq(
        peerId: String,
        seq: Long,
        seenAtMs: Long,
    )

    @Query("UPDATE companion_devices SET capabilitiesJson = :capabilitiesJson WHERE desktopPeerId = :peerId")
    suspend fun updateCapabilities(
        peerId: String,
        capabilitiesJson: String,
    )

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChangeEvent(event: CompanionChangeLogEntity): Long

    @Query("SELECT * FROM companion_change_log WHERE seq > :sinceSeq ORDER BY seq ASC LIMIT :limit")
    suspend fun getEventsSince(
        sinceSeq: Long,
        limit: Int,
    ): List<CompanionChangeLogEntity>

    @Query("SELECT MAX(seq) FROM companion_change_log")
    suspend fun getLatestSeq(): Long?

    @Query("SELECT MIN(seq) FROM companion_change_log")
    suspend fun getOldestSeq(): Long?

    @Query("DELETE FROM companion_change_log WHERE createdAtMs < :cutoffMs")
    suspend fun pruneEventsOlderThan(cutoffMs: Long): Int

    @Query(
        """
        DELETE FROM companion_change_log
        WHERE seq <= (
            SELECT seq FROM companion_change_log
            ORDER BY seq DESC
            LIMIT 1 OFFSET :keepCount
        )
        """,
    )
    suspend fun pruneEventsKeepingLatest(keepCount: Int): Int
}
