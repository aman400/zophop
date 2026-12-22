package dev.zophop.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "companion_devices",
)
data class CompanionDeviceEntity(
    @PrimaryKey val desktopPeerId: String,
    val deviceName: String = "",
    val platform: String = "UNKNOWN",
    val pinSha256: String = "",
    val sharedSecret: String = "",
    val capabilitiesJson: String = "",
    val linkedAtMs: Long = currentEpochMillis(),
    val lastSeenAtMs: Long = 0L,
    val lastAckedSeq: Long = 0L,
    val isRevoked: Boolean = false,
    val revokedAtMs: Long = 0L,
)

@Entity(
    tableName = "companion_change_log",
    indices = [
        Index(value = ["createdAtMs"]),
        Index(value = ["chatId"]),
    ],
)
data class CompanionChangeLogEntity(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0L,
    val eventType: String,
    val entityId: String = "",
    val chatId: String = "",
    val targetPeerId: String = "",
    val payloadJson: String = "",
    val createdAtMs: Long = currentEpochMillis(),
)
