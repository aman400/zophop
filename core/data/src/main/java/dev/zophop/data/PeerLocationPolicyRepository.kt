package dev.zophop.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import dev.zophop.domain.model.AppJson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

object LiveLocationMode {
    const val OFF = "OFF"
    const val TIMED = "TIMED"
    const val ALWAYS = "ALWAYS"
}

object LiveLocationPolicyStatus {
    const val ACTIVE = "ACTIVE"
    const val PAUSED_PERMISSION_REVOKED = "PAUSED_PERMISSION_REVOKED"
    const val BACKGROUND_PERMISSION_MISSING = "BACKGROUND_PERMISSION_MISSING"
}

@Serializable
data class PeerLocationSharePolicy(
    val peerId: String,
    val chatId: String = "",
    val mode: String = LiveLocationMode.OFF,
    val isApproximate: Boolean = false,
    val expiresAtMs: Long = 0L,
    val sessionId: String = "",
    val lastSentLat: Double = 0.0,
    val lastSentLng: Double = 0.0,
    val lastSentAtMs: Long = 0L,
    val lastAccessedAtMs: Long = 0L,
    val status: String = LiveLocationPolicyStatus.ACTIVE,
) {
    fun isActiveNow(nowMs: Long = System.currentTimeMillis()): Boolean =
        when (mode) {
            LiveLocationMode.ALWAYS -> true
            LiveLocationMode.TIMED -> expiresAtMs > nowMs
            else -> false
        }
}

interface PeerLocationPolicyRepository {
    val policies: StateFlow<Map<String, PeerLocationSharePolicy>>

    fun getAllPolicies(): Map<String, PeerLocationSharePolicy>

    fun getPolicy(peerId: String): PeerLocationSharePolicy?

    fun upsertPolicy(policy: PeerLocationSharePolicy)

    fun removePolicy(peerId: String)

    fun updateAllStatuses(status: String)
}

class EncryptedPeerLocationPolicyRepository(
    context: Context,
) : PeerLocationPolicyRepository {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_FILE_NAME, Context.MODE_PRIVATE)

    private val lock = Any()
    private val _policies = MutableStateFlow(loadPoliciesLocked())
    override val policies: StateFlow<Map<String, PeerLocationSharePolicy>> = _policies.asStateFlow()

    override fun getAllPolicies(): Map<String, PeerLocationSharePolicy> = _policies.value

    override fun getPolicy(peerId: String): PeerLocationSharePolicy? = _policies.value[peerId]

    override fun upsertPolicy(policy: PeerLocationSharePolicy) {
        synchronized(lock) {
            val updated = _policies.value.toMutableMap()
            if (policy.mode == LiveLocationMode.OFF) {
                updated.remove(policy.peerId)
            } else {
                updated[policy.peerId] = policy
            }
            savePoliciesLocked(updated)
            _policies.value = updated
        }
    }

    override fun removePolicy(peerId: String) {
        synchronized(lock) {
            val updated = _policies.value.toMutableMap()
            if (updated.remove(peerId) != null) {
                savePoliciesLocked(updated)
                _policies.value = updated
            }
        }
    }

    override fun updateAllStatuses(status: String) {
        synchronized(lock) {
            val current = _policies.value
            if (current.isEmpty()) return
            val updated = current.mapValues { (_, p) -> p.copy(status = status) }
            if (updated != current) {
                savePoliciesLocked(updated)
                _policies.value = updated
            }
        }
    }

    private fun loadPoliciesLocked(): Map<String, PeerLocationSharePolicy> {
        val stored = prefs.getString(KEY_POLICIES, "").orEmpty()
        val decrypted =
            when {
                stored.isBlank() -> ""
                DatabaseEncryption.isEncrypted(stored) -> DatabaseEncryption.decrypt(stored)
                else -> stored
            }
        return if (decrypted.isBlank()) {
            emptyMap()
        } else {
            runCatching {
                AppJson.decodeFromString<List<PeerLocationSharePolicy>>(decrypted)
                    .filter { it.peerId.isNotBlank() && it.mode != LiveLocationMode.OFF }
                    .associateBy { it.peerId }
            }.getOrDefault(emptyMap())
        }
    }

    private fun savePoliciesLocked(map: Map<String, PeerLocationSharePolicy>) {
        val serialized =
            if (map.isEmpty()) {
                ""
            } else {
                DatabaseEncryption.encrypt(AppJson.encodeToString(map.values.toList()))
            }
        prefs.edit { putString(KEY_POLICIES, serialized) }
    }

    companion object {
        private const val PREFS_FILE_NAME = "zophop_peer_location_policies"
        private const val KEY_POLICIES = "policies_json"
    }
}
