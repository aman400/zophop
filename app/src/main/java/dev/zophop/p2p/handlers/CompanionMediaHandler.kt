package dev.zophop.p2p.handlers

import android.content.Context
import android.util.Base64
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.ChatRichLimits
import dev.zophop.data.CompanionDeviceEntity
import dev.zophop.data.CompanionRepository
import dev.zophop.domain.model.AppJson
import dev.zophop.plugin.p2p.CompanionCapability
import dev.zophop.plugin.p2p.CompanionCommandPacket
import dev.zophop.plugin.p2p.CompanionMediaRequest
import dev.zophop.plugin.p2p.CompanionMediaResponse
import dev.zophop.plugin.p2p.P2pConstants
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap

internal class CompanionMediaHandler(
    private val appContext: Context,
    private val companionRepository: CompanionRepository,
    private val sendToCompanion: suspend (desktopPeerId: String, topic: String, body: String) -> Unit,
) {
    private class PendingChunkBuffer(
        val slots: Array<ByteArray?>,
        val createdAtMs: Long = System.currentTimeMillis(),
    )

    private val pendingOutgoingChunks = ConcurrentHashMap<String, PendingChunkBuffer>()

    suspend fun handleCompanionMediaUpload(
        peerId: String,
        mediaId: String,
        input: InputStream,
    ): Boolean {
        val device = companionRepository.getDeviceByPeerId(peerId)
        val allowed =
            device != null &&
                !device.isRevoked &&
                CompanionCapability.CHAT_SEND in CompanionSyncHandler.parseCapabilities(device.capabilitiesJson)
        return if (!allowed) {
            false
        } else {
            val res =
                ChatMediaStore.saveEncryptedMediaFromStream(
                    context = appContext,
                    mediaId = mediaId,
                    inputStream = input,
                    maxBytes = ChatRichLimits.MAX_ATTACHMENT_BYTES,
                )
            res.success
        }
    }

    suspend fun checkCompanionMediaDownloadStatus(
        peerId: String,
        mediaId: String,
    ): Int {
        val device = companionRepository.getDeviceByPeerId(peerId)
        val allowed =
            device != null &&
                !device.isRevoked &&
                CompanionCapability.MEDIA_SYNC in CompanionSyncHandler.parseCapabilities(device.capabilitiesJson)
        return when {
            !allowed -> HTTP_FORBIDDEN
            !ChatMediaStore.hasMedia(appContext, mediaId) -> HTTP_NOT_FOUND
            else -> HTTP_OK
        }
    }

    suspend fun handleCompanionMediaDownload(
        peerId: String,
        mediaId: String,
        output: OutputStream,
    ): Boolean =
        if (checkCompanionMediaDownloadStatus(peerId, mediaId) != HTTP_OK) {
            false
        } else {
            ChatMediaStore.decryptToStream(
                context = appContext,
                mediaId = mediaId,
                outputStream = output,
            )
        }

    fun persistIncomingCommandMedia(
        cmd: CompanionCommandPacket,
        mediaId: String,
    ): Boolean =
        when {
            cmd.totalChunks > 1 && cmd.mediaBase64.isNotBlank() -> {
                val combined = assembleChunkedOutgoingMedia(cmd)
                if (combined == null) {
                    false
                } else {
                    if (mediaId.isNotBlank()) {
                        ChatMediaStore.saveEncryptedMedia(appContext, mediaId, combined)
                    }
                    true
                }
            }
            cmd.mediaBase64.isNotBlank() && mediaId.isNotBlank() -> {
                val raw = runCatching { Base64.decode(cmd.mediaBase64, Base64.DEFAULT) }.getOrNull()
                if (raw != null && raw.isNotEmpty()) {
                    ChatMediaStore.saveEncryptedMedia(appContext, mediaId, raw)
                }
                true
            }
            else -> true
        }

    fun resolveOutgoingMediaBytes(
        cmd: CompanionCommandPacket,
        mediaId: String,
    ): ByteArray? =
        when {
            mediaId.isNotBlank() && ChatMediaStore.hasMedia(appContext, mediaId) ->
                runCatching { ChatMediaStore.readDecryptedMedia(appContext, mediaId) }.getOrNull()
            cmd.mediaBase64.isNotBlank() ->
                runCatching { Base64.decode(cmd.mediaBase64, Base64.DEFAULT) }.getOrNull()
            else -> null
        }

    suspend fun handleMediaRequest(
        device: CompanionDeviceEntity,
        caps: Set<String>,
        req: CompanionMediaRequest,
    ) {
        val mediaFile = ChatMediaStore.getMediaFile(appContext, req.mediaId)
        val exists = ChatMediaStore.hasMedia(appContext, req.mediaId) && mediaFile != null
        val fileLength = if (exists) mediaFile.length() else 0L
        val tooLargeForRelay = fileLength > MAX_CHUNKED_COMPANION_MEDIA_BYTES + ENCRYPTION_OVERHEAD_TOLERANCE_BYTES
        val displayFileName =
            mediaFile?.name.orEmpty().takeUnless { it.endsWith(".enc", ignoreCase = true) }.orEmpty()
        when {
            CompanionCapability.MEDIA_SYNC !in caps ->
                sendToCompanion(
                    device.desktopPeerId,
                    P2pConstants.COMPANION_MEDIA_RESP_TOPIC,
                    AppJson.encodeToString(CompanionMediaResponse(req.requestId, req.mediaId, ok = false, error = "Forbidden")),
                )
            !exists ->
                sendToCompanion(
                    device.desktopPeerId,
                    P2pConstants.COMPANION_MEDIA_RESP_TOPIC,
                    AppJson.encodeToString(
                        CompanionMediaResponse(
                            req.requestId,
                            req.mediaId,
                            ok = false,
                            transferMode = "UNAVAILABLE",
                            error = "Not found",
                        ),
                    ),
                )
            tooLargeForRelay ->
                sendToCompanion(
                    device.desktopPeerId,
                    P2pConstants.COMPANION_MEDIA_RESP_TOPIC,
                    AppJson.encodeToString(
                        CompanionMediaResponse(
                            requestId = req.requestId,
                            mediaId = req.mediaId,
                            ok = false,
                            fileName = displayFileName,
                            sizeBytes = fileLength,
                            transferMode = "UNAVAILABLE",
                            error = "File exceeds companion relay transfer limit (16 MB)",
                        ),
                    ),
                )
            else -> {
                val decryptedBytes =
                    runCatching { ChatMediaStore.readDecryptedMedia(appContext, req.mediaId) }.getOrNull()
                when {
                    decryptedBytes == null ->
                        sendToCompanion(
                            device.desktopPeerId,
                            P2pConstants.COMPANION_MEDIA_RESP_TOPIC,
                            AppJson.encodeToString(
                                CompanionMediaResponse(
                                    req.requestId,
                                    req.mediaId,
                                    ok = false,
                                    transferMode = "UNAVAILABLE",
                                    error = "Not found",
                                ),
                            ),
                        )
                    decryptedBytes.size.toLong() > MAX_CHUNKED_COMPANION_MEDIA_BYTES ->
                        sendToCompanion(
                            device.desktopPeerId,
                            P2pConstants.COMPANION_MEDIA_RESP_TOPIC,
                            AppJson.encodeToString(
                                CompanionMediaResponse(
                                    requestId = req.requestId,
                                    mediaId = req.mediaId,
                                    ok = false,
                                    fileName = displayFileName,
                                    sizeBytes = decryptedBytes.size.toLong(),
                                    transferMode = "UNAVAILABLE",
                                    error = "File exceeds companion relay transfer limit (16 MB)",
                                ),
                            ),
                        )
                    decryptedBytes.size.toLong() > MAX_INLINE_MEDIA_BYTES ->
                        sendChunkedMediaResponse(device.desktopPeerId, req, displayFileName, decryptedBytes)
                    else -> {
                        val encoded = Base64.encodeToString(decryptedBytes, Base64.NO_WRAP)
                        sendToCompanion(
                            device.desktopPeerId,
                            P2pConstants.COMPANION_MEDIA_RESP_TOPIC,
                            AppJson.encodeToString(
                                CompanionMediaResponse(
                                    requestId = req.requestId,
                                    mediaId = req.mediaId,
                                    ok = true,
                                    fileName = displayFileName,
                                    sizeBytes = decryptedBytes.size.toLong(),
                                    dataBase64 = encoded,
                                    transferMode = "INLINE",
                                ),
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun assembleChunkedOutgoingMedia(cmd: CompanionCommandPacket): ByteArray? {
        val now = System.currentTimeMillis()
        pendingOutgoingChunks.entries.removeIf { (_, buf) -> now - buf.createdAtMs > CHUNK_ASSEMBLY_TTL_MS }
        val validBounds = cmd.totalChunks in 2..MAX_OUTGOING_RELAY_CHUNKS && cmd.chunkIndex in 0 until cmd.totalChunks
        val chunkBytes = if (validBounds) runCatching { Base64.decode(cmd.mediaBase64, Base64.DEFAULT) }.getOrNull() else null
        return if (chunkBytes == null) {
            null
        } else {
            val key = cmd.messageId.ifBlank { cmd.commandId }
            val buffer =
                pendingOutgoingChunks.computeIfAbsent(key) {
                    PendingChunkBuffer(slots = arrayOfNulls(cmd.totalChunks), createdAtMs = now)
                }
            val assembled: ByteArray? =
                synchronized(buffer) {
                    if (buffer.slots.size != cmd.totalChunks) {
                        null
                    } else {
                        buffer.slots[cmd.chunkIndex] = chunkBytes
                        if (buffer.slots.all { it != null }) {
                            val out = ByteArrayOutputStream()
                            buffer.slots.forEach { piece -> if (piece != null) out.write(piece) }
                            out.toByteArray()
                        } else {
                            null
                        }
                    }
                }
            if (assembled != null) pendingOutgoingChunks.remove(key)
            assembled
        }
    }

    private suspend fun sendChunkedMediaResponse(
        desktopPeerId: String,
        req: CompanionMediaRequest,
        fileName: String,
        decryptedBytes: ByteArray,
    ) {
        val chunkSize = CHUNK_RAW_BYTES
        val totalChunks = (decryptedBytes.size + chunkSize - 1) / chunkSize
        for (index in 0 until totalChunks) {
            val start = index * chunkSize
            val end = minOf(decryptedBytes.size, start + chunkSize)
            val slice = decryptedBytes.copyOfRange(start, end)
            val encodedChunk = Base64.encodeToString(slice, Base64.NO_WRAP)
            sendToCompanion(
                desktopPeerId,
                P2pConstants.COMPANION_MEDIA_RESP_TOPIC,
                AppJson.encodeToString(
                    CompanionMediaResponse(
                        requestId = req.requestId,
                        mediaId = req.mediaId,
                        ok = true,
                        fileName = fileName,
                        sizeBytes = decryptedBytes.size.toLong(),
                        dataBase64 = encodedChunk,
                        transferMode = "CHUNKED",
                        chunkIndex = index,
                        totalChunks = totalChunks,
                    ),
                ),
            )
        }
    }

    private companion object {
        private const val MAX_INLINE_MEDIA_BYTES = 700_000L
        private const val CHUNK_RAW_BYTES = 450_000
        private const val MAX_CHUNKED_COMPANION_MEDIA_BYTES = 16L * 1024L * 1024L
        private const val ENCRYPTION_OVERHEAD_TOLERANCE_BYTES = 64L * 1024L
        private const val MAX_OUTGOING_RELAY_CHUNKS = 64
        private const val CHUNK_ASSEMBLY_TTL_MS = 5L * 60L * 1000L
        private const val HTTP_OK = 200
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404
    }
}
