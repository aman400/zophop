package dev.zophop.plugin.immich

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

data class ImmichPendingUpload(
    val mediaId: String,
    val fileName: String,
    val mimeType: String,
    val messageType: String,
    val createdAtMillis: Long,
)

object ImmichMediaSyncStore {
    private const val PREFS_NAME = "zophop_immich_sync_prefs"
    private const val KEY_SAVED_MAP = "saved_media_map"
    private const val KEY_PENDING_LIST = "pending_uploads"

    private val lock = Any()
    private val _syncVersion = MutableStateFlow(0)
    val syncVersion: StateFlow<Int> = _syncVersion.asStateFlow()

    fun isMediaSaved(
        context: Context,
        mediaId: String,
    ): Boolean {
        if (mediaId.isBlank()) return false
        synchronized(lock) {
            val map = readSavedMapLocked(context)
            return map.has(mediaId)
        }
    }

    fun markMediaSaved(
        context: Context,
        mediaId: String,
        immichAssetId: String = "",
    ) {
        if (mediaId.isBlank()) return
        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val map = readSavedMapLocked(context)
            map.put(mediaId, immichAssetId.ifBlank { "saved" })
            prefs.edit().putString(KEY_SAVED_MAP, map.toString()).apply()
        }
        _syncVersion.value = _syncVersion.value + 1
    }

    fun enqueuePendingUpload(
        context: Context,
        item: ImmichPendingUpload,
    ) {
        if (item.mediaId.isBlank()) return
        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val existing = readPendingLocked(context).filterNot { it.mediaId == item.mediaId }
            val updated = existing + item
            writePendingLocked(prefs, updated)
        }
    }

    fun listPendingUploads(context: Context): List<ImmichPendingUpload> =
        synchronized(lock) {
            readPendingLocked(context)
        }

    fun removePendingUploads(
        context: Context,
        mediaIds: Set<String>,
    ) {
        if (mediaIds.isEmpty()) return
        synchronized(lock) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val remaining = readPendingLocked(context).filterNot { it.mediaId in mediaIds }
            writePendingLocked(prefs, remaining)
        }
    }

    private fun readSavedMapLocked(context: Context): JSONObject {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_SAVED_MAP, "").orEmpty()
        return runCatching { if (raw.isBlank()) JSONObject() else JSONObject(raw) }.getOrElse { JSONObject() }
    }

    private fun readPendingLocked(context: Context): List<ImmichPendingUpload> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_PENDING_LIST, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val mediaId = obj.optString("mediaId").trim()
                    if (mediaId.isBlank()) continue
                    add(
                        ImmichPendingUpload(
                            mediaId = mediaId,
                            fileName = obj.optString("fileName"),
                            mimeType = obj.optString("mimeType"),
                            messageType = obj.optString("messageType"),
                            createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis()),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writePendingLocked(
        prefs: android.content.SharedPreferences,
        items: List<ImmichPendingUpload>,
    ) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("mediaId", item.mediaId)
                    .put("fileName", item.fileName)
                    .put("mimeType", item.mimeType)
                    .put("messageType", item.messageType)
                    .put("createdAtMillis", item.createdAtMillis),
            )
        }
        prefs.edit().putString(KEY_PENDING_LIST, arr.toString()).apply()
    }
}
