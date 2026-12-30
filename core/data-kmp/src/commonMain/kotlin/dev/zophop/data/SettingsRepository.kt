package dev.zophop.data

import dev.zophop.domain.model.AppJson

object ServerType {
    const val NTFY = "NTFY"
    const val GOTIFY = "GOTIFY"
}

data class AppSettings(
    val nodes: List<DeliveryNode> = emptyList(),
    val allowlist: String = ".*",
    val keywordRegex: String = ".*",
    val senderRegex: String = ".*",
    val bodyParseRegex: String = "\\b\\d{4,8}\\b",
    val customMessageTemplate: String = "\${body}",
    val expiryMinutes: Int = 10,
    val maxRetries: Int = 5,
    val isEnabled: Boolean = false,
    val allowInsecureHttp: Boolean = false,
    val forwardNotifications: Boolean = false,
    val showWorkflowNotifications: Boolean = false,
    val maxParallelExecutions: Int = 3,
    val maxExecutionQueueSize: Int = 20,
    val autoClearEnabled: Boolean = false,
    val autoClearMinutes: Int = 1440,
    val lockCredentialsWithBiometric: Boolean = false,
    val dismissedBiometricBanner: Boolean = false,
    val themeMode: String = "SYSTEM",
    val themePalette: String = "EMERALD_AMBER",
    val timeFormat: String = "12H",
    val p2pServerEnabled: Boolean = false,
    val p2pListenPort: Int = 8443,
    val p2pNetworkMode: String = "VPN_AND_LAN",
    val enableSmartChatActions: Boolean = true,
    val enableInChatSounds: Boolean = true,
    val enterToSend: Boolean = false,
    val p2pChatRequireVpn: Boolean = false,
    val p2pChatRequireHealthCheck: Boolean = false,
    val p2pChatPreconditionIds: List<String> = emptyList(),
    val p2pChatMaxAutoRetries: Int = 5,
    val p2pChatRetryIntervalSeconds: Int = 15,
    val p2pChatQueueTimeoutMinutes: Int = 60,
    val p2pCallIceEnabled: Boolean = false,
    val p2pCallStunUrls: String = DEFAULT_P2P_CALL_STUN_URLS,
    val p2pCallTurnUrl: String = "",
    val p2pCallTurnUsername: String = "",
    val p2pCallTurnPassword: String = "",
    val p2pCallForceRelay: Boolean = false,
    val p2pCallWakeNodeId: String = "",
    val p2pCallTurnCredentialId: String = "",
    val p2pCallVideoQuality: String = CALL_VIDEO_QUALITY_HD,
    val p2pCallAudioQuality: String = CALL_AUDIO_QUALITY_STANDARD,
    val p2pCallAutoPipOnScreenShare: Boolean = false,
    val immichCredentialId: String = "",
    val immichAutoSaveImages: Boolean = false,
    val immichAutoSaveVideos: Boolean = false,
    val immichAutoSaveWifiOnly: Boolean = true,
    val p2pRelayEnabled: Boolean = false,
    val p2pRelayUrl: String = "",
    val p2pRelayToken: String = "",
    val p2pRelayCredentialId: String = "",
    val p2pBlobCredentialId: String = "",
    val p2pLargeFileTransferMode: String = FILE_TRANSFER_MODE_P2P_FIRST,
    val mapLibreStyleCredentialId: String = "",
    val mapLibreStyleUrl: String = "",
    val longTermLocationIdleMode: String = LONG_TERM_IDLE_ON_DEMAND,
    val longTermLocationPeriodicMinutes: Int = 30,
    val longTermLocationMinDistanceMeters: Int = 200,
    val desktopOperatingMode: String = DESKTOP_MODE_INDEPENDENT,
    val companionPrimaryPeerId: String = "",
    val companionPrimaryDeviceName: String = "",
    val companionEpochId: String = "",
    val companionLastSyncedSeq: Long = 0L,
    val companionSnapshotDone: Boolean = false,
) {
    companion object {
        const val DEFAULT_P2P_CALL_STUN_URLS =
            "stun:stun.l.google.com:19302,stun:stun1.l.google.com:19302"
        const val FILE_TRANSFER_MODE_P2P_FIRST = "P2P_FIRST"
        const val FILE_TRANSFER_MODE_SERVER_FIRST = "SERVER_FIRST"
        const val FILE_TRANSFER_MODE_P2P_ONLY = "P2P_ONLY"
        const val CALL_VIDEO_QUALITY_DATA_SAVER = "DATA_SAVER"
        const val CALL_VIDEO_QUALITY_BALANCED = "BALANCED"
        const val CALL_VIDEO_QUALITY_HD = "HD"
        const val CALL_AUDIO_QUALITY_DATA_SAVER = "DATA_SAVER"
        const val CALL_AUDIO_QUALITY_STANDARD = "STANDARD"
        const val CALL_AUDIO_QUALITY_HIGH = "HIGH"
        const val LONG_TERM_IDLE_ON_DEMAND = "ON_DEMAND_ONLY"
        const val LONG_TERM_IDLE_PASSIVE_AND_PERIODIC = "PASSIVE_AND_PERIODIC"
        const val DESKTOP_MODE_INDEPENDENT = "INDEPENDENT"
        const val DESKTOP_MODE_COMPANION = "COMPANION"
    }

    val allowlistItems: List<String>
        get() = allowlist.split(",", "\n").map { it.trim() }.filter { it.isNotEmpty() }

    val activeNodes: List<DeliveryNode>
        get() = nodes.filter { it.isEnabled && it.serverUrl.isNotBlank() }
}

interface SettingsRepository {
    fun getSettings(): AppSettings

    fun saveSettings(settings: AppSettings)

    fun setEnabled(enabled: Boolean)
}

class EncryptedSettingsRepository(
    private val storage: SettingsStorage,
) : SettingsRepository {
    override fun getSettings(): AppSettings {
        val rawNodesStored = storage.getString(KEY_DELIVERY_NODES, "")
        val rawNodes = DatabaseEncryption.decrypt(rawNodesStored)
        val nodes = deserializeNodes(rawNodes).ifEmpty { resolveLegacyMigratedNodes() }

        return AppSettings(
            nodes = nodes,
            allowlist = decryptPreferenceString(KEY_ALLOWLIST, ".*"),
            keywordRegex = decryptPreferenceString(KEY_KEYWORD_REGEX, ".*"),
            senderRegex = decryptPreferenceString(KEY_SENDER_REGEX, ".*"),
            bodyParseRegex = decryptPreferenceString(KEY_BODY_PARSE_REGEX, "\\b\\d{4,8}\\b"),
            customMessageTemplate = decryptPreferenceString(KEY_CUSTOM_MESSAGE_TEMPLATE, "\${body}"),
            expiryMinutes = storage.getInt(KEY_EXPIRY_MINUTES, 10),
            maxRetries = storage.getInt(KEY_MAX_RETRIES, 5),
            isEnabled = storage.getBoolean(KEY_IS_ENABLED, false),
            allowInsecureHttp = storage.getBoolean(KEY_ALLOW_INSECURE_HTTP, false),
            forwardNotifications = storage.getBoolean(KEY_FORWARD_NOTIFICATIONS, false),
            showWorkflowNotifications = storage.getBoolean(KEY_SHOW_WORKFLOW_NOTIFICATIONS, false),
            maxParallelExecutions = storage.getInt(KEY_MAX_PARALLEL_EXECUTIONS, 3),
            maxExecutionQueueSize = storage.getInt(KEY_MAX_EXECUTION_QUEUE_SIZE, 20),
            autoClearEnabled = storage.getBoolean(KEY_AUTO_CLEAR_ENABLED, false),
            autoClearMinutes = storage.getInt(KEY_AUTO_CLEAR_MINUTES, 1440),
            lockCredentialsWithBiometric = storage.getBoolean(KEY_LOCK_CREDENTIALS_WITH_BIOMETRIC, false),
            dismissedBiometricBanner = storage.getBoolean(KEY_DISMISSED_BIOMETRIC_BANNER, false),
            themeMode = getNonBlankString(KEY_THEME_MODE, "SYSTEM"),
            themePalette = getNonBlankString(KEY_THEME_PALETTE, "EMERALD_AMBER"),
            timeFormat = getNonBlankString(KEY_TIME_FORMAT, "12H"),
            p2pServerEnabled = storage.getBoolean(KEY_P2P_SERVER_ENABLED, false),
            p2pListenPort = storage.getInt(KEY_P2P_LISTEN_PORT, 8443).coerceIn(1024, 65535),
            p2pNetworkMode = getNonBlankString(KEY_P2P_NETWORK_MODE, "VPN_AND_LAN"),
            enableSmartChatActions = storage.getBoolean(KEY_ENABLE_SMART_CHAT_ACTIONS, true),
            enableInChatSounds = storage.getBoolean(KEY_ENABLE_IN_CHAT_SOUNDS, true),
            enterToSend = storage.getBoolean(KEY_ENTER_TO_SEND, false),
            p2pChatRequireVpn = storage.getBoolean(KEY_P2P_CHAT_REQUIRE_VPN, false),
            p2pChatRequireHealthCheck = storage.getBoolean(KEY_P2P_CHAT_REQUIRE_HEALTH_CHECK, false),
            p2pChatPreconditionIds = deserializeIdList(storage.getString(KEY_P2P_CHAT_PRECONDITION_IDS, "")),
            p2pChatMaxAutoRetries = storage.getInt(KEY_P2P_CHAT_MAX_AUTO_RETRIES, 5).coerceIn(0, 25),
            p2pChatRetryIntervalSeconds = storage.getInt(KEY_P2P_CHAT_RETRY_INTERVAL_SECONDS, 15).coerceIn(5, 3600),
            p2pChatQueueTimeoutMinutes = storage.getInt(KEY_P2P_CHAT_QUEUE_TIMEOUT_MINUTES, 60).coerceIn(1, 10080),
            p2pCallIceEnabled = storage.getBoolean(KEY_P2P_CALL_ICE_ENABLED, false),
            p2pCallStunUrls = decryptPreferenceString(KEY_P2P_CALL_STUN_URLS, AppSettings.DEFAULT_P2P_CALL_STUN_URLS),
            p2pCallTurnUrl = decryptPreferenceString(KEY_P2P_CALL_TURN_URL, ""),
            p2pCallTurnUsername = decryptPreferenceString(KEY_P2P_CALL_TURN_USERNAME, ""),
            p2pCallTurnPassword = decryptPreferenceString(KEY_P2P_CALL_TURN_PASSWORD, ""),
            p2pCallForceRelay = storage.getBoolean(KEY_P2P_CALL_FORCE_RELAY, false),
            p2pCallWakeNodeId = decryptPreferenceString(KEY_P2P_CALL_WAKE_NODE_ID, ""),
            p2pCallTurnCredentialId = decryptPreferenceString(KEY_P2P_CALL_TURN_CREDENTIAL_ID, ""),
            p2pCallVideoQuality =
                getNonBlankString(KEY_P2P_CALL_VIDEO_QUALITY, AppSettings.CALL_VIDEO_QUALITY_HD),
            p2pCallAudioQuality =
                getNonBlankString(KEY_P2P_CALL_AUDIO_QUALITY, AppSettings.CALL_AUDIO_QUALITY_STANDARD),
            p2pCallAutoPipOnScreenShare =
                storage.getBoolean(KEY_P2P_CALL_AUTO_PIP_ON_SCREEN_SHARE, false),
            immichCredentialId = decryptPreferenceString(KEY_IMMICH_CREDENTIAL_ID, ""),
            immichAutoSaveImages = storage.getBoolean(KEY_IMMICH_AUTO_SAVE_IMAGES, false),
            immichAutoSaveVideos = storage.getBoolean(KEY_IMMICH_AUTO_SAVE_VIDEOS, false),
            immichAutoSaveWifiOnly = storage.getBoolean(KEY_IMMICH_AUTO_SAVE_WIFI_ONLY, true),
            p2pRelayEnabled = storage.getBoolean(KEY_P2P_RELAY_ENABLED, false),
            p2pRelayUrl = decryptPreferenceString(KEY_P2P_RELAY_URL, ""),
            p2pRelayToken = decryptPreferenceString(KEY_P2P_RELAY_TOKEN, ""),
            p2pRelayCredentialId = decryptPreferenceString(KEY_P2P_RELAY_CREDENTIAL_ID, ""),
            p2pBlobCredentialId = decryptPreferenceString(KEY_P2P_BLOB_CREDENTIAL_ID, ""),
            p2pLargeFileTransferMode =
                getNonBlankString(KEY_P2P_LARGE_FILE_TRANSFER_MODE, AppSettings.FILE_TRANSFER_MODE_P2P_FIRST),
            mapLibreStyleCredentialId = decryptPreferenceString(KEY_MAPLIBRE_STYLE_CREDENTIAL_ID, ""),
            mapLibreStyleUrl = decryptPreferenceString(KEY_MAPLIBRE_STYLE_URL, ""),
            longTermLocationIdleMode =
                getNonBlankString(KEY_LONG_TERM_LOCATION_IDLE_MODE, AppSettings.LONG_TERM_IDLE_ON_DEMAND),
            longTermLocationPeriodicMinutes =
                storage.getInt(KEY_LONG_TERM_LOCATION_PERIODIC_MINUTES, 30).coerceIn(15, 120),
            longTermLocationMinDistanceMeters =
                storage.getInt(KEY_LONG_TERM_LOCATION_MIN_DISTANCE_METERS, 200).coerceIn(50, 2000),
            desktopOperatingMode =
                getNonBlankString(KEY_DESKTOP_OPERATING_MODE, AppSettings.DESKTOP_MODE_INDEPENDENT),
            companionPrimaryPeerId = decryptPreferenceString(KEY_COMPANION_PRIMARY_PEER_ID, ""),
            companionPrimaryDeviceName = decryptPreferenceString(KEY_COMPANION_PRIMARY_DEVICE_NAME, ""),
            companionEpochId = storage.getString(KEY_COMPANION_EPOCH_ID, ""),
            companionLastSyncedSeq = storage.getString(KEY_COMPANION_LAST_SYNCED_SEQ, "0").toLongOrNull() ?: 0L,
            companionSnapshotDone = storage.getBoolean(KEY_COMPANION_SNAPSHOT_DONE, false),
        )
    }

    private fun getNonBlankString(
        key: String,
        default: String,
    ): String = storage.getString(key, default).takeIf { it.isNotBlank() } ?: default

    private fun encryptPreferenceValue(value: String): String =
        if (value.isBlank()) value else DatabaseEncryption.encrypt(value)

    private fun decryptPreferenceString(
        key: String,
        default: String,
    ): String {
        val stored = storage.getString(key, "").takeIf { it.isNotEmpty() } ?: return default
        if (!DatabaseEncryption.isEncrypted(stored)) return stored
        val decrypted = DatabaseEncryption.decrypt(stored)
        return if (decrypted.isEmpty() && stored.isNotEmpty()) default else decrypted
    }

    private fun resolveLegacyMigratedNodes(): List<DeliveryNode> {
        val legacyType = storage.getString(KEY_SERVER_TYPE, ServerType.NTFY).ifEmpty { ServerType.NTFY }
        val legacyUrl = storage.getString(KEY_SERVER_URL, "")
        val legacyTopic = storage.getString(KEY_TOPIC, "")
        val legacyToken = DatabaseEncryption.decrypt(storage.getString(KEY_TOKEN, ""))

        val ntfyUrl = storage.getString(KEY_NTFY_SERVER_URL, "").ifEmpty { if (legacyType == ServerType.NTFY) legacyUrl else "" }
        val gotifyUrl = storage.getString(KEY_GOTIFY_SERVER_URL, "").ifEmpty { if (legacyType == ServerType.GOTIFY) legacyUrl else "" }
        val activeUrl = if (legacyType == ServerType.GOTIFY) gotifyUrl.ifBlank { legacyUrl } else ntfyUrl.ifBlank { legacyUrl }

        if (activeUrl.isBlank()) return emptyList()

        return listOf(
            DeliveryNode(
                id = "default-migrated-node",
                name = if (legacyType == ServerType.GOTIFY) "Gotify Target Node" else "ntfy Target Node",
                serverType = legacyType,
                serverUrl = activeUrl,
                topic =
                    if (legacyType == ServerType.GOTIFY) {
                        ""
                    } else {
                        storage.getString(KEY_NTFY_TOPIC, legacyTopic)
                    },
                token =
                    DatabaseEncryption.decrypt(
                        if (legacyType == ServerType.GOTIFY) {
                            storage.getString(KEY_GOTIFY_TOKEN, legacyToken)
                        } else {
                            storage.getString(KEY_NTFY_TOKEN, legacyToken)
                        },
                    ),
                isEnabled = true,
            ),
        )
    }

    override fun saveSettings(settings: AppSettings) {
        val serializedNodes = serializeNodes(settings.nodes)
        val encryptedNodes =
            if (serializedNodes.isBlank()) "" else DatabaseEncryption.encrypt(serializedNodes)
        with(storage) {
            putString(KEY_DELIVERY_NODES, encryptedNodes)
            putString(KEY_ALLOWLIST, encryptPreferenceValue(settings.allowlist))
            putString(KEY_KEYWORD_REGEX, encryptPreferenceValue(settings.keywordRegex))
            putString(KEY_SENDER_REGEX, encryptPreferenceValue(settings.senderRegex))
            putString(KEY_BODY_PARSE_REGEX, encryptPreferenceValue(settings.bodyParseRegex))
            putString(KEY_CUSTOM_MESSAGE_TEMPLATE, encryptPreferenceValue(settings.customMessageTemplate))
            putInt(KEY_EXPIRY_MINUTES, settings.expiryMinutes)
            putInt(KEY_MAX_RETRIES, settings.maxRetries)
            putBoolean(KEY_IS_ENABLED, settings.isEnabled)
            putBoolean(KEY_ALLOW_INSECURE_HTTP, settings.allowInsecureHttp)
            putBoolean(KEY_FORWARD_NOTIFICATIONS, settings.forwardNotifications)
            putBoolean(KEY_SHOW_WORKFLOW_NOTIFICATIONS, settings.showWorkflowNotifications)
            putInt(KEY_MAX_PARALLEL_EXECUTIONS, settings.maxParallelExecutions)
            putInt(KEY_MAX_EXECUTION_QUEUE_SIZE, settings.maxExecutionQueueSize)
            putBoolean(KEY_AUTO_CLEAR_ENABLED, settings.autoClearEnabled)
            putInt(KEY_AUTO_CLEAR_MINUTES, settings.autoClearMinutes)
            putBoolean(KEY_LOCK_CREDENTIALS_WITH_BIOMETRIC, settings.lockCredentialsWithBiometric)
            putBoolean(KEY_DISMISSED_BIOMETRIC_BANNER, settings.dismissedBiometricBanner)
            putString(KEY_THEME_MODE, settings.themeMode)
            putString(KEY_THEME_PALETTE, settings.themePalette)
            putString(KEY_TIME_FORMAT, settings.timeFormat)
            putBoolean(KEY_P2P_SERVER_ENABLED, settings.p2pServerEnabled)
            putInt(KEY_P2P_LISTEN_PORT, settings.p2pListenPort.coerceIn(1024, 65535))
            putString(KEY_P2P_NETWORK_MODE, settings.p2pNetworkMode)
            putBoolean(KEY_ENABLE_SMART_CHAT_ACTIONS, settings.enableSmartChatActions)
            putBoolean(KEY_ENABLE_IN_CHAT_SOUNDS, settings.enableInChatSounds)
            putBoolean(KEY_ENTER_TO_SEND, settings.enterToSend)
            putBoolean(KEY_P2P_CHAT_REQUIRE_VPN, settings.p2pChatRequireVpn)
            putBoolean(KEY_P2P_CHAT_REQUIRE_HEALTH_CHECK, settings.p2pChatRequireHealthCheck)
            putString(KEY_P2P_CHAT_PRECONDITION_IDS, serializeIdList(settings.p2pChatPreconditionIds))
            putInt(KEY_P2P_CHAT_MAX_AUTO_RETRIES, settings.p2pChatMaxAutoRetries.coerceIn(0, 25))
            putInt(KEY_P2P_CHAT_RETRY_INTERVAL_SECONDS, settings.p2pChatRetryIntervalSeconds.coerceIn(5, 3600))
            putInt(KEY_P2P_CHAT_QUEUE_TIMEOUT_MINUTES, settings.p2pChatQueueTimeoutMinutes.coerceIn(1, 10080))
            putBoolean(KEY_P2P_CALL_ICE_ENABLED, settings.p2pCallIceEnabled)
            putString(KEY_P2P_CALL_STUN_URLS, encryptPreferenceValue(settings.p2pCallStunUrls.trim()))
            putString(KEY_P2P_CALL_TURN_URL, encryptPreferenceValue(settings.p2pCallTurnUrl.trim()))
            putString(KEY_P2P_CALL_TURN_USERNAME, encryptPreferenceValue(settings.p2pCallTurnUsername.trim()))
            putString(KEY_P2P_CALL_TURN_PASSWORD, encryptPreferenceValue(settings.p2pCallTurnPassword))
            putBoolean(KEY_P2P_CALL_FORCE_RELAY, settings.p2pCallForceRelay)
            putString(KEY_P2P_CALL_WAKE_NODE_ID, encryptPreferenceValue(settings.p2pCallWakeNodeId.trim()))
            putString(KEY_P2P_CALL_TURN_CREDENTIAL_ID, encryptPreferenceValue(settings.p2pCallTurnCredentialId.trim()))
            putString(
                KEY_P2P_CALL_VIDEO_QUALITY,
                settings.p2pCallVideoQuality.ifBlank { AppSettings.CALL_VIDEO_QUALITY_HD },
            )
            putString(
                KEY_P2P_CALL_AUDIO_QUALITY,
                settings.p2pCallAudioQuality.ifBlank { AppSettings.CALL_AUDIO_QUALITY_STANDARD },
            )
            putBoolean(KEY_P2P_CALL_AUTO_PIP_ON_SCREEN_SHARE, settings.p2pCallAutoPipOnScreenShare)
            putString(KEY_IMMICH_CREDENTIAL_ID, encryptPreferenceValue(settings.immichCredentialId.trim()))
            putBoolean(KEY_IMMICH_AUTO_SAVE_IMAGES, settings.immichAutoSaveImages)
            putBoolean(KEY_IMMICH_AUTO_SAVE_VIDEOS, settings.immichAutoSaveVideos)
            putBoolean(KEY_IMMICH_AUTO_SAVE_WIFI_ONLY, settings.immichAutoSaveWifiOnly)
            putBoolean(KEY_P2P_RELAY_ENABLED, settings.p2pRelayEnabled)
            putString(KEY_P2P_RELAY_URL, encryptPreferenceValue(settings.p2pRelayUrl.trim()))
            putString(KEY_P2P_RELAY_TOKEN, encryptPreferenceValue(settings.p2pRelayToken.trim()))
            putString(KEY_P2P_RELAY_CREDENTIAL_ID, encryptPreferenceValue(settings.p2pRelayCredentialId.trim()))
            putString(KEY_P2P_BLOB_CREDENTIAL_ID, encryptPreferenceValue(settings.p2pBlobCredentialId.trim()))
            putString(
                KEY_P2P_LARGE_FILE_TRANSFER_MODE,
                settings.p2pLargeFileTransferMode.ifBlank { AppSettings.FILE_TRANSFER_MODE_P2P_FIRST },
            )
            putString(
                KEY_MAPLIBRE_STYLE_CREDENTIAL_ID,
                encryptPreferenceValue(settings.mapLibreStyleCredentialId.trim()),
            )
            putString(KEY_MAPLIBRE_STYLE_URL, encryptPreferenceValue(settings.mapLibreStyleUrl.trim()))
            putString(
                KEY_LONG_TERM_LOCATION_IDLE_MODE,
                settings.longTermLocationIdleMode.ifBlank { AppSettings.LONG_TERM_IDLE_ON_DEMAND },
            )
            putInt(
                KEY_LONG_TERM_LOCATION_PERIODIC_MINUTES,
                settings.longTermLocationPeriodicMinutes.coerceIn(15, 120),
            )
            putInt(
                KEY_LONG_TERM_LOCATION_MIN_DISTANCE_METERS,
                settings.longTermLocationMinDistanceMeters.coerceIn(50, 2000),
            )
            putString(
                KEY_DESKTOP_OPERATING_MODE,
                settings.desktopOperatingMode.ifBlank { AppSettings.DESKTOP_MODE_INDEPENDENT },
            )
            putString(KEY_COMPANION_PRIMARY_PEER_ID, encryptPreferenceValue(settings.companionPrimaryPeerId.trim()))
            putString(KEY_COMPANION_PRIMARY_DEVICE_NAME, encryptPreferenceValue(settings.companionPrimaryDeviceName.trim()))
            putString(KEY_COMPANION_EPOCH_ID, settings.companionEpochId.trim())
            putString(KEY_COMPANION_LAST_SYNCED_SEQ, settings.companionLastSyncedSeq.coerceAtLeast(0L).toString())
            putBoolean(KEY_COMPANION_SNAPSHOT_DONE, settings.companionSnapshotDone)
        }
    }

    override fun setEnabled(enabled: Boolean) {
        storage.putBoolean(KEY_IS_ENABLED, enabled)
    }

    companion object {
        internal const val PREFS_FILE_NAME = "zophop_encrypted_prefs"
        private const val KEY_SERVER_TYPE = "server_type"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_TOPIC = "topic"
        private const val KEY_TOKEN = "token"
        private const val KEY_NTFY_SERVER_URL = "ntfy_server_url"
        private const val KEY_NTFY_TOPIC = "ntfy_topic"
        private const val KEY_NTFY_TOKEN = "ntfy_token"
        private const val KEY_GOTIFY_SERVER_URL = "gotify_server_url"
        private const val KEY_GOTIFY_TOKEN = "gotify_token"
        private const val KEY_DELIVERY_NODES = "delivery_nodes"
        private const val KEY_ALLOWLIST = "allowlist"
        private const val KEY_KEYWORD_REGEX = "keyword_regex"
        private const val KEY_SENDER_REGEX = "sender_regex"
        private const val KEY_BODY_PARSE_REGEX = "body_parse_regex"
        private const val KEY_CUSTOM_MESSAGE_TEMPLATE = "custom_message_template"
        private const val KEY_EXPIRY_MINUTES = "expiry_minutes"
        private const val KEY_MAX_RETRIES = "max_retries"
        private const val KEY_IS_ENABLED = "is_enabled"
        private const val KEY_ALLOW_INSECURE_HTTP = "allow_insecure_http"
        private const val KEY_FORWARD_NOTIFICATIONS = "forward_notifications"
        private const val KEY_SHOW_WORKFLOW_NOTIFICATIONS = "show_workflow_notifications"
        private const val KEY_MAX_PARALLEL_EXECUTIONS = "max_parallel_executions"
        private const val KEY_MAX_EXECUTION_QUEUE_SIZE = "max_execution_queue_size"
        private const val KEY_AUTO_CLEAR_ENABLED = "auto_clear_enabled"
        private const val KEY_AUTO_CLEAR_MINUTES = "auto_clear_minutes"
        private const val KEY_LOCK_CREDENTIALS_WITH_BIOMETRIC = "lock_credentials_with_biometric"
        private const val KEY_DISMISSED_BIOMETRIC_BANNER = "dismissed_biometric_banner"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_THEME_PALETTE = "theme_palette"
        private const val KEY_TIME_FORMAT = "time_format"
        private const val KEY_P2P_SERVER_ENABLED = "p2p_server_enabled"
        private const val KEY_P2P_LISTEN_PORT = "p2p_listen_port"
        private const val KEY_P2P_NETWORK_MODE = "p2p_network_mode"
        private const val KEY_ENABLE_SMART_CHAT_ACTIONS = "enable_smart_chat_actions"
        private const val KEY_ENABLE_IN_CHAT_SOUNDS = "enable_in_chat_sounds"
        private const val KEY_ENTER_TO_SEND = "enter_to_send"
        private const val KEY_P2P_CHAT_REQUIRE_VPN = "p2p_chat_require_vpn"
        private const val KEY_P2P_CHAT_REQUIRE_HEALTH_CHECK = "p2p_chat_require_health_check"
        private const val KEY_P2P_CHAT_PRECONDITION_IDS = "p2p_chat_precondition_ids"
        private const val KEY_P2P_CHAT_MAX_AUTO_RETRIES = "p2p_chat_max_auto_retries"
        private const val KEY_P2P_CHAT_RETRY_INTERVAL_SECONDS = "p2p_chat_retry_interval_seconds"
        private const val KEY_P2P_CHAT_QUEUE_TIMEOUT_MINUTES = "p2p_chat_queue_timeout_minutes"
        private const val KEY_P2P_CALL_ICE_ENABLED = "p2p_call_ice_enabled"
        private const val KEY_P2P_CALL_STUN_URLS = "p2p_call_stun_urls"
        private const val KEY_P2P_CALL_TURN_URL = "p2p_call_turn_url"
        private const val KEY_P2P_CALL_TURN_USERNAME = "p2p_call_turn_username"
        private const val KEY_P2P_CALL_TURN_PASSWORD = "p2p_call_turn_password"
        private const val KEY_P2P_CALL_FORCE_RELAY = "p2p_call_force_relay"
        private const val KEY_P2P_CALL_WAKE_NODE_ID = "p2p_call_wake_node_id"
        private const val KEY_P2P_CALL_TURN_CREDENTIAL_ID = "p2p_call_turn_credential_id"
        private const val KEY_P2P_CALL_VIDEO_QUALITY = "p2p_call_video_quality"
        private const val KEY_P2P_CALL_AUDIO_QUALITY = "p2p_call_audio_quality"
        private const val KEY_P2P_CALL_AUTO_PIP_ON_SCREEN_SHARE = "p2p_call_auto_pip_on_screen_share"
        private const val KEY_IMMICH_CREDENTIAL_ID = "immich_credential_id"
        private const val KEY_IMMICH_AUTO_SAVE_IMAGES = "immich_auto_save_images"
        private const val KEY_IMMICH_AUTO_SAVE_VIDEOS = "immich_auto_save_videos"
        private const val KEY_IMMICH_AUTO_SAVE_WIFI_ONLY = "immich_auto_save_wifi_only"
        private const val KEY_P2P_RELAY_ENABLED = "p2p_relay_enabled"
        private const val KEY_P2P_RELAY_URL = "p2p_relay_url"
        private const val KEY_P2P_RELAY_TOKEN = "p2p_relay_token"
        private const val KEY_P2P_RELAY_CREDENTIAL_ID = "p2p_relay_credential_id"
        private const val KEY_P2P_BLOB_CREDENTIAL_ID = "p2p_blob_credential_id"
        private const val KEY_P2P_LARGE_FILE_TRANSFER_MODE = "p2p_large_file_transfer_mode"
        private const val KEY_MAPLIBRE_STYLE_CREDENTIAL_ID = "maplibre_style_credential_id"
        private const val KEY_MAPLIBRE_STYLE_URL = "maplibre_style_url"
        private const val KEY_LONG_TERM_LOCATION_IDLE_MODE = "long_term_location_idle_mode"
        private const val KEY_LONG_TERM_LOCATION_PERIODIC_MINUTES = "long_term_location_periodic_minutes"
        private const val KEY_LONG_TERM_LOCATION_MIN_DISTANCE_METERS = "long_term_location_min_distance_meters"
        private const val KEY_DESKTOP_OPERATING_MODE = "desktop_operating_mode"
        private const val KEY_COMPANION_PRIMARY_PEER_ID = "companion_primary_peer_id"
        private const val KEY_COMPANION_PRIMARY_DEVICE_NAME = "companion_primary_device_name"
        private const val KEY_COMPANION_EPOCH_ID = "companion_epoch_id"
        private const val KEY_COMPANION_LAST_SYNCED_SEQ = "companion_last_synced_seq"
        private const val KEY_COMPANION_SNAPSHOT_DONE = "companion_snapshot_done"

        private fun serializeIdList(ids: List<String>): String =
            ids.map { it.trim() }.filter { it.isNotEmpty() }.distinct().joinToString(",")

        private fun deserializeIdList(raw: String?): List<String> =
            raw.orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        fun serializeNodes(nodes: List<DeliveryNode>): String =
            if (nodes.isEmpty()) "" else AppJson.encodeToString(nodes)

        fun deserializeNodes(raw: String): List<DeliveryNode> {
            val trimmed = raw.trim()
            return when {
                trimmed.isBlank() -> emptyList()
                trimmed.startsWith("[") ->
                    runCatching { AppJson.decodeFromString<List<DeliveryNode>>(trimmed) }
                        .getOrDefault(emptyList())
                else -> deserializeLegacyNodes(trimmed)
            }
        }

        private fun deserializeLegacyNodes(raw: String): List<DeliveryNode> =
            raw.split("|||").mapNotNull { entry ->
                val parts = entry.split(":::")
                if (parts.size >= 7) {
                    DeliveryNode(
                        id = parts[0],
                        name = parts[1],
                        serverType = parts[2],
                        serverUrl = parts[3],
                        topic = parts[4],
                        token = parts[5],
                        isEnabled = parts[6].toBooleanStrictOrNull() ?: true,
                        requireInternet = if (parts.size >= 8) parts[7].toBooleanStrictOrNull() ?: true else true,
                        requireVpn = if (parts.size >= 9) parts[8].toBooleanStrictOrNull() ?: false else false,
                        requireHealthcheck = if (parts.size >= 10) parts[9].toBooleanStrictOrNull() ?: false else false,
                        customHealthcheckUrl = if (parts.size >= 11) parts[10] else "",
                        healthcheckMethod = if (parts.size >= 12 && parts[11].isNotBlank()) parts[11] else "GET",
                        healthcheckHeaders = if (parts.size >= 13) parts[12].replace("___", "\n") else "",
                        healthcheckExpectedStatus = if (parts.size >= 14) parts[13].toIntOrNull() ?: 200 else 200,
                    )
                } else {
                    null
                }
            }
    }
}
