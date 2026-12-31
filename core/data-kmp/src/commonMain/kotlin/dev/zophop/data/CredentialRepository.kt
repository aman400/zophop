package dev.zophop.data

import dev.zophop.domain.model.Credential
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map

interface CredentialRepository {
    fun getAllCredentialsFlow(): Flow<List<Credential>>

    suspend fun getAllCredentials(): List<Credential> =
        getAllCredentialsFlow().firstOrNull().orEmpty()

    suspend fun getCredentialById(id: String): Credential?

    suspend fun getCredentialsByType(type: String): List<Credential> =
        getAllCredentials().filter { it.type == type }

    suspend fun saveCredential(credential: Credential)

    suspend fun deleteCredential(id: String)
}

class RoomCredentialRepository(
    private val credentialDao: CredentialDao,
) : CredentialRepository {
    override fun getAllCredentialsFlow(): Flow<List<Credential>> =
        credentialDao.getAllCredentialsFlow().map { entities ->
            entities.map { it.toDomain() }
        }

    override suspend fun getCredentialById(id: String): Credential? = credentialDao.getCredentialById(id)?.toDomain()

    override suspend fun getCredentialsByType(type: String): List<Credential> =
        credentialDao.getCredentialsByType(type).map { it.toDomain() }

    override suspend fun saveCredential(credential: Credential) {
        val updated = credential.copy(updatedAt = currentEpochMillis())
        credentialDao.insertOrUpdateCredential(CredentialEntity.fromDomain(updated))
    }

    override suspend fun deleteCredential(id: String) {
        credentialDao.deleteCredentialById(id)
    }
}
