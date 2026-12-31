package dev.zophop.plugin.api.miniapp

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Shared media abstraction across Chat, Calls, and Workflows supporting both
 * downloaded files (e.g., Immich) and authenticated streams (e.g., Jellyfin, Navidrome).
 *
 * Credentials are referenced by [credentialId] and resolved locally at playback time
 * so secrets never leak into chat payloads or backups.
 */
@Serializable
sealed class MediaRef {
    abstract val mimeType: String
    abstract val fileName: String
    abstract val sizeBytes: Long

    @Serializable
    @SerialName("LOCAL_FILE")
    data class LocalFile(
        val path: String,
        override val mimeType: String,
        override val fileName: String = "",
        override val sizeBytes: Long = 0L,
    ) : MediaRef()

    @Serializable
    @SerialName("ENCRYPTED_BLOB")
    data class EncryptedBlob(
        val blobId: String,
        override val mimeType: String,
        override val fileName: String = "",
        override val sizeBytes: Long = 0L,
        val sha256: String = "",
    ) : MediaRef()

    @Serializable
    @SerialName("AUTHENTICATED_STREAM")
    data class AuthenticatedStream(
        val credentialId: String,
        val url: String,
        override val mimeType: String,
        override val fileName: String = "",
        override val sizeBytes: Long = 0L,
        val sourceAppId: String = "",
        val thumbnailUrl: String = "",
    ) : MediaRef()
}
