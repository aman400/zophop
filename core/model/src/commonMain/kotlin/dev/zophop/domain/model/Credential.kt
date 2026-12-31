package dev.zophop.domain.model

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames

object CredentialType {
    const val BEARER_TOKEN = "BEARER_TOKEN"
    const val BASIC_AUTH = "BASIC_AUTH"
    const val HEADER_SET = "HEADER_SET"
    const val NTFY_AUTH = "NTFY_AUTH"
    const val GOTIFY_AUTH = "GOTIFY_AUTH"
    const val BLOB_AUTH = "BLOB_AUTH"
    const val RELAY_AUTH = "RELAY_AUTH"
    const val P2P_PEER = "P2P_PEER"
    const val P2P_IDENTITY = "P2P_IDENTITY"
    const val MAPLIBRE_STYLE = "MAPLIBRE_STYLE"
    const val IMMICH_AUTH = "IMMICH_AUTH"
    const val TELEGRAM_AUTH = "TELEGRAM_AUTH"
    const val TELEGRAM_BOT = "TELEGRAM_BOT"
    const val SMTP_AUTH = "SMTP_AUTH"

    fun isCompatibleWith(
        credentialType: String,
        requiredCredentialType: String?,
    ): Boolean {
        if (requiredCredentialType.isNullOrBlank()) return true
        return when (requiredCredentialType) {
            NTFY_AUTH -> credentialType == NTFY_AUTH || credentialType == BEARER_TOKEN || credentialType == HEADER_SET
            GOTIFY_AUTH -> credentialType == GOTIFY_AUTH
            BLOB_AUTH -> credentialType == BLOB_AUTH || credentialType == BEARER_TOKEN
            RELAY_AUTH ->
                credentialType == RELAY_AUTH ||
                    credentialType == BEARER_TOKEN ||
                    credentialType == BASIC_AUTH ||
                    credentialType == HEADER_SET
            MAPLIBRE_STYLE ->
                credentialType == MAPLIBRE_STYLE ||
                    credentialType == BEARER_TOKEN ||
                    credentialType == HEADER_SET
            IMMICH_AUTH ->
                credentialType == IMMICH_AUTH ||
                    credentialType == BEARER_TOKEN
            P2P_PEER -> credentialType == P2P_PEER
            P2P_IDENTITY -> credentialType == P2P_IDENTITY
            BEARER_TOKEN -> credentialType == BEARER_TOKEN || credentialType == HEADER_SET
            BASIC_AUTH -> credentialType == BASIC_AUTH || credentialType == HEADER_SET
            HEADER_SET -> credentialType == HEADER_SET
            else -> credentialType.equals(requiredCredentialType, ignoreCase = true) || credentialType == BEARER_TOKEN
        }
    }
}

@Serializable
data class Credential(
    val id: String = generateRandomUuid(),
    val name: String,
    val type: String,
    @OptIn(ExperimentalSerializationApi::class)
    @JsonNames("data", "dataJson")
    val dataMap: Map<String, String> = emptyMap(),
    val createdAt: Long = currentEpochMillis(),
    val updatedAt: Long = currentEpochMillis(),
)
