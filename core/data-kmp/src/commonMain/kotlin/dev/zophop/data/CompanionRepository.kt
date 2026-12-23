package dev.zophop.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface CompanionRepository {
    fun getAllDevicesFlow(): Flow<List<CompanionDeviceEntity>>

    fun getActiveDevicesFlow(): Flow<List<CompanionDeviceEntity>>

    suspend fun getActiveDevices(): List<CompanionDeviceEntity>

    suspend fun countActiveDevices(): Int

    suspend fun getDeviceByPeerId(peerId: String): CompanionDeviceEntity?

    suspend fun upsertDevice(device: CompanionDeviceEntity)

    suspend fun revokeDevice(peerId: String): Boolean

    suspend fun deleteDevice(peerId: String): Boolean

    suspend fun updateLastSeen(
        peerId: String,
        seenAtMs: Long = currentEpochMillis(),
    )

    suspend fun updateLastAckedSeq(
        peerId: String,
        seq: Long,
        seenAtMs: Long = currentEpochMillis(),
    )

    suspend fun updateCapabilities(
        peerId: String,
        capabilitiesJson: String,
    )

    suspend fun appendChangeEvent(
        eventType: String,
        entityId: String = "",
        chatId: String = "",
        targetPeerId: String = "",
        payloadJson: String = "",
        createdAtMs: Long = currentEpochMillis(),
    ): Long

    suspend fun getEventsSince(
        sinceSeq: Long,
        limit: Int = DEFAULT_EVENT_PAGE_SIZE,
    ): List<CompanionChangeLogEntity>

    suspend fun getLatestSeq(): Long

    suspend fun getOldestSeq(): Long?

    suspend fun pruneChangeLog(
        maxAgeMs: Long = DEFAULT_RETENTION_MS,
        maxEvents: Int = DEFAULT_MAX_EVENTS,
    )

    companion object {
        const val DEFAULT_EVENT_PAGE_SIZE = 200
        const val DEFAULT_RETENTION_MS = 14L * 24L * 60L * 60L * 1000L
        const val DEFAULT_MAX_EVENTS = 10_000
    }
}

class RoomCompanionRepository(
    private val dao: CompanionDao,
) : CompanionRepository {
    override fun getAllDevicesFlow(): Flow<List<CompanionDeviceEntity>> =
        dao.getAllDevicesFlow().map { list -> list.map(::decryptDevice) }

    override fun getActiveDevicesFlow(): Flow<List<CompanionDeviceEntity>> =
        dao.getActiveDevicesFlow().map { list -> list.map(::decryptDevice) }

    override suspend fun getActiveDevices(): List<CompanionDeviceEntity> =
        dao.getActiveDevices().map(::decryptDevice)

    override suspend fun countActiveDevices(): Int = dao.countActiveDevices()

    override suspend fun getDeviceByPeerId(peerId: String): CompanionDeviceEntity? =
        dao.getDeviceByPeerId(peerId)?.let(::decryptDevice)

    override suspend fun upsertDevice(device: CompanionDeviceEntity) {
        dao.upsertDevice(encryptDevice(device))
    }

    override suspend fun revokeDevice(peerId: String): Boolean =
        dao.revokeDevice(peerId, currentEpochMillis()) > 0

    override suspend fun deleteDevice(peerId: String): Boolean =
        dao.deleteDevice(peerId) > 0

    override suspend fun updateLastSeen(
        peerId: String,
        seenAtMs: Long,
    ) {
        dao.updateLastSeen(peerId, seenAtMs)
    }

    override suspend fun updateLastAckedSeq(
        peerId: String,
        seq: Long,
        seenAtMs: Long,
    ) {
        dao.updateLastAckedSeq(peerId, seq, seenAtMs)
    }

    override suspend fun updateCapabilities(
        peerId: String,
        capabilitiesJson: String,
    ) {
        dao.updateCapabilities(peerId, capabilitiesJson)
    }

    override suspend fun appendChangeEvent(
        eventType: String,
        entityId: String,
        chatId: String,
        targetPeerId: String,
        payloadJson: String,
        createdAtMs: Long,
    ): Long {
        val encryptedPayload =
            if (payloadJson.isBlank()) "" else DatabaseEncryption.encrypt(payloadJson)
        return dao.insertChangeEvent(
            CompanionChangeLogEntity(
                eventType = eventType,
                entityId = entityId,
                chatId = chatId,
                targetPeerId = targetPeerId,
                payloadJson = encryptedPayload,
                createdAtMs = createdAtMs,
            ),
        )
    }

    override suspend fun getEventsSince(
        sinceSeq: Long,
        limit: Int,
    ): List<CompanionChangeLogEntity> =
        dao.getEventsSince(sinceSeq, limit).map { event ->
            event.copy(
                payloadJson =
                    if (event.payloadJson.isBlank()) "" else DatabaseEncryption.decrypt(event.payloadJson),
            )
        }

    override suspend fun getLatestSeq(): Long = dao.getLatestSeq() ?: 0L

    override suspend fun getOldestSeq(): Long? = dao.getOldestSeq()

    override suspend fun pruneChangeLog(
        maxAgeMs: Long,
        maxEvents: Int,
    ) {
        val cutoff = currentEpochMillis() - maxAgeMs
        dao.pruneEventsOlderThan(cutoff)
        if (maxEvents > 0) {
            dao.pruneEventsKeepingLatest(maxEvents)
        }
    }

    private fun encryptDevice(device: CompanionDeviceEntity): CompanionDeviceEntity =
        device.copy(
            sharedSecret =
                if (device.sharedSecret.isBlank()) "" else DatabaseEncryption.encrypt(device.sharedSecret),
        )

    private fun decryptDevice(device: CompanionDeviceEntity): CompanionDeviceEntity =
        device.copy(
            sharedSecret =
                if (device.sharedSecret.isBlank()) "" else DatabaseEncryption.decrypt(device.sharedSecret),
        )
}
