package dev.zophop.plugin.p2p

import dev.zophop.plugin.api.miniapp.CompanionPermissionRegistry
import dev.zophop.plugin.api.miniapp.CompanionPermissionSpec
import kotlinx.serialization.Serializable

object CompanionCapability {
    const val CHAT_READ = "CHAT_READ"
    const val CHAT_SEND = "CHAT_SEND"
    const val MEDIA_SYNC = "MEDIA_SYNC"
    const val WORKFLOW_SINK_READ = "WORKFLOW_SINK_READ"
    const val CALL_CONTROL = "CALL_CONTROL"
    const val CALL_MEDIA = "CALL_MEDIA"
    const val CALL_HISTORY_READ = "CALL_HISTORY_READ"
    const val LOCATION_VIEW = "LOCATION_VIEW"
    const val CREDENTIALS_VIEW = "CREDENTIALS_VIEW"
    const val SETTINGS_VIEW = "SETTINGS_VIEW"
    const val APPS_VIEW = "APPS_VIEW"

    private const val GROUP_MESSAGING = "messaging"
    private const val GROUP_CALLS_LOCATION = "calls_location"
    private const val GROUP_SECURITY_SETTINGS = "security_settings"
    private const val GROUP_APPS = "apps"

    private val CORE_SPECS: List<CompanionPermissionSpec> =
        listOf(
            CompanionPermissionSpec(
                key = CHAT_READ,
                title = "Read Chats",
                description = "View synced conversations and messages",
                groupId = GROUP_MESSAGING,
                groupTitle = "Messaging & Workflows",
                iconKey = "chat",
                defaultGranted = true,
                groupOrder = 10,
            ),
            CompanionPermissionSpec(
                key = CHAT_SEND,
                title = "Send Messages",
                description = "Reply and send messages from desktop",
                groupId = GROUP_MESSAGING,
                groupTitle = "Messaging & Workflows",
                iconKey = "send",
                defaultGranted = true,
                groupOrder = 10,
            ),
            CompanionPermissionSpec(
                key = WORKFLOW_SINK_READ,
                title = "Workflow Sinks",
                description = "View workflow message sink threads",
                groupId = GROUP_MESSAGING,
                groupTitle = "Messaging & Workflows",
                iconKey = "workflow",
                defaultGranted = true,
                groupOrder = 10,
            ),
            CompanionPermissionSpec(
                key = MEDIA_SYNC,
                title = "Media Sync",
                description = "Sync photos, videos, and file attachments",
                groupId = GROUP_MESSAGING,
                groupTitle = "Messaging & Workflows",
                iconKey = "media",
                defaultGranted = true,
                groupOrder = 10,
            ),
            CompanionPermissionSpec(
                key = CALL_CONTROL,
                title = "Call Control",
                description = "Answer, decline, and manage calls",
                groupId = GROUP_CALLS_LOCATION,
                groupTitle = "Calls & Location",
                iconKey = "call",
                defaultGranted = true,
                groupOrder = 20,
            ),
            CompanionPermissionSpec(
                key = CALL_MEDIA,
                title = "Audio/Video Calls",
                description = "Make and receive encrypted calls",
                groupId = GROUP_CALLS_LOCATION,
                groupTitle = "Calls & Location",
                iconKey = "videocam",
                defaultGranted = true,
                groupOrder = 20,
            ),
            CompanionPermissionSpec(
                key = CALL_HISTORY_READ,
                title = "Call History",
                description = "View recent incoming and outgoing calls",
                groupId = GROUP_CALLS_LOCATION,
                groupTitle = "Calls & Location",
                iconKey = "history",
                defaultGranted = true,
                groupOrder = 20,
            ),
            CompanionPermissionSpec(
                key = LOCATION_VIEW,
                title = "Live Location",
                description = "View shared live location maps",
                groupId = GROUP_CALLS_LOCATION,
                groupTitle = "Calls & Location",
                iconKey = "location",
                defaultGranted = true,
                groupOrder = 20,
            ),
            CompanionPermissionSpec(
                key = CREDENTIALS_VIEW,
                title = "Credentials",
                description = "View and manage saved Vault credentials",
                groupId = GROUP_SECURITY_SETTINGS,
                groupTitle = "Security & Settings",
                iconKey = "lock",
                defaultGranted = true,
                groupOrder = 30,
            ),
            CompanionPermissionSpec(
                key = SETTINGS_VIEW,
                title = "Settings",
                description = "Access synced phone relay and backup settings",
                groupId = GROUP_SECURITY_SETTINGS,
                groupTitle = "Security & Settings",
                iconKey = "settings",
                defaultGranted = true,
                groupOrder = 30,
            ),
            CompanionPermissionSpec(
                key = APPS_VIEW,
                title = "Apps & Extensions",
                description = "Access the Mini Apps & Extensions section on desktop",
                groupId = GROUP_APPS,
                groupTitle = "Apps & Extensions",
                iconKey = "apps",
                defaultGranted = true,
                groupOrder = 40,
            ),
        )

    init {
        ensureCoreRegistered()
    }

    fun ensureCoreRegistered() {
        CompanionPermissionRegistry.registerGroup(GROUP_MESSAGING, "Messaging & Workflows", order = 10)
        CompanionPermissionRegistry.registerGroup(GROUP_CALLS_LOCATION, "Calls & Location", order = 20)
        CompanionPermissionRegistry.registerGroup(GROUP_SECURITY_SETTINGS, "Security & Settings", order = 30)
        CompanionPermissionRegistry.registerGroup(GROUP_APPS, "Apps & Extensions", order = 40)
        CompanionPermissionRegistry.registerPermissions(CORE_SPECS)
    }

    val DEFAULT_CAPABILITIES: Set<String>
        get() {
            ensureCoreRegistered()
            return CompanionPermissionRegistry.defaultKeys()
        }

    fun isValid(capability: String): Boolean {
        ensureCoreRegistered()
        return CompanionPermissionRegistry.isValid(capability)
    }
}

object CompanionPlatform {
    const val MAC = "MAC"
    const val WINDOWS = "WINDOWS"
    const val LINUX = "LINUX"
    const val IOS = "IOS"
    const val IPADOS = "IPADOS"
    const val UNKNOWN = "UNKNOWN"
}

object CompanionEventType {
    const val PEER_UPSERT = "PEER_UPSERT"
    const val PEER_REMOVED = "PEER_REMOVED"
    const val LOCAL_PROFILE_UPDATED = "LOCAL_PROFILE_UPDATED"
    const val MESSAGE_UPSERT = "MESSAGE_UPSERT"
    const val MESSAGE_STATUS_UPDATED = "MESSAGE_STATUS_UPDATED"
    const val MESSAGE_DELETED = "MESSAGE_DELETED"
    const val MESSAGE_PIN_CHANGED = "MESSAGE_PIN_CHANGED"
    const val MESSAGE_STAR_CHANGED = "MESSAGE_STAR_CHANGED"
    const val CHAT_MARKED_READ = "CHAT_MARKED_READ"
    const val REACTION_UPSERT = "REACTION_UPSERT"
    const val TYPING_STATE = "TYPING_STATE"
    const val LIVE_LOCATION_UPDATE = "LIVE_LOCATION_UPDATE"
    const val LIVE_LOCATION_STOP = "LIVE_LOCATION_STOP"
    const val CONFIG_SYNC = "CONFIG_SYNC"
    const val COMPANION_REVOKED = "COMPANION_REVOKED"
    const val FIND_MY_DEVICE_STATE = "FIND_MY_DEVICE_STATE"
    const val COMPANION_NOTIFICATION = "COMPANION_NOTIFICATION"
}

object CompanionCommandType {
    const val SEND_MESSAGE = "SEND_MESSAGE"
    const val MARK_CHAT_READ = "MARK_CHAT_READ"
    const val TOGGLE_REACTION = "TOGGLE_REACTION"
    const val DELETE_MESSAGE = "DELETE_MESSAGE"
    const val EDIT_MESSAGE = "EDIT_MESSAGE"
    const val TOGGLE_PIN = "TOGGLE_PIN"
    const val TOGGLE_STAR = "TOGGLE_STAR"
    const val SET_TYPING = "SET_TYPING"
    const val REQUEST_LIVE_LOCATION = "REQUEST_LIVE_LOCATION"
    const val WATCH_LIVE_LOCATION = "WATCH_LIVE_LOCATION"
    const val STOP_WATCH_LIVE_LOCATION = "STOP_WATCH_LIVE_LOCATION"
    const val UPDATE_LOCAL_PROFILE = "UPDATE_LOCAL_PROFILE"
    const val FIND_MY_DEVICE_RING = "FIND_MY_DEVICE_RING"
    const val FIND_MY_DEVICE_STOP = "FIND_MY_DEVICE_STOP"
    const val UNLINK_COMPANION = "UNLINK_COMPANION"
}

object CompanionCallEventType {
    const val INCOMING_RINGING = "INCOMING_RINGING"
    const val OUTGOING_RINGING = "OUTGOING_RINGING"
    const val ANSWERED_ELSEWHERE = "ANSWERED_ELSEWHERE"
    const val DECLINED_ON_COMPANION = "DECLINED_ON_COMPANION"
    const val TAKEN_ON_COMPANION = "TAKEN_ON_COMPANION"
    const val CALL_ENDED = "CALL_ENDED"
}

object CompanionSyncScope {
    const val FULL_SNAPSHOT = "FULL_SNAPSHOT"
    const val INCREMENTAL = "INCREMENTAL"
    const val OLDER_MESSAGES = "OLDER_MESSAGES"
    const val PEER_PROFILES = "PEER_PROFILES"
}

object CompanionTopicHelper {
    val ALL_COMPANION_TOPICS: Set<String> =
        setOf(
            P2pConstants.COMPANION_PAIR_CONFIRM_TOPIC,
            P2pConstants.COMPANION_SYNC_REQ_TOPIC,
            P2pConstants.COMPANION_SYNC_BATCH_TOPIC,
            P2pConstants.COMPANION_EVENT_TOPIC,
            P2pConstants.COMPANION_CMD_TOPIC,
            P2pConstants.COMPANION_CMD_ACK_TOPIC,
            P2pConstants.COMPANION_MEDIA_REQ_TOPIC,
            P2pConstants.COMPANION_MEDIA_RESP_TOPIC,
            P2pConstants.COMPANION_CALL_EVENT_TOPIC,
            P2pConstants.COMPANION_CALL_SIGNAL_TOPIC,
            P2pConstants.COMPANION_PRESENCE_TOPIC,
        )

    fun isCompanionTopic(topic: String): Boolean = topic.lowercase() in ALL_COMPANION_TOPICS
}

object CompanionSasHelper {
    /**
     * Derives a deterministic 6-digit Short Authentication String (SAS) code shown on both
     * the primary Android phone and the companion device during pairing approval.
     */
    fun deriveSixDigitCode(
        primaryPeerId: String,
        companionPeerId: String,
        sharedSecret: String,
        pairingToken: String,
    ): String {
        val material =
            listOf(
                primaryPeerId.trim().lowercase(),
                companionPeerId.trim().lowercase(),
                sharedSecret.trim(),
                pairingToken.trim(),
            ).joinToString("|")
        val digestHex = p2pSha256Hex(material.encodeToByteArray())
        val numeric = digestHex.take(8).toLong(16) % 1_000_000L
        return numeric.toString().padStart(6, '0')
    }
}

@Serializable
data class CompanionPairConfirmPacket(
    val primaryPeerId: String,
    val companionPeerId: String,
    val status: String, // "APPROVED", "REJECTED", "LIMIT_REACHED"
    val sasCode: String = "",
    val capabilities: List<String> = emptyList(),
    val epochId: String = "",
    val reason: String = "",
    val timestampMs: Long = p2pCurrentEpochMillis(),
)

@Serializable
data class CompanionSyncCursor(
    val epochId: String = "",
    val lastSeq: Long = 0L,
    val snapshotDone: Boolean = false,
)

@Serializable
data class CompanionPeerSummary(
    val peerId: String,
    val name: String = "",
    val deviceName: String = "",
    val username: String = "",
    val primaryEndpoint: String = "",
    val fallbackEndpoint: String = "",
    val lastSeenAt: Long = 0L,
    val isOnline: Boolean = false,
    val remoteProfileUpdatedAt: Long = 0L,
    val avatarBase64: String = "",
    val coverBase64: String = "",
    val hasAvatar: Boolean = false,
    val hasCover: Boolean = false,
    val blobServerUrl: String = "",
)

@Serializable
data class CompanionMessageSnapshot(
    val id: String,
    val chatId: String,
    val chatTitle: String,
    val sender: String,
    val body: String,
    val topic: String = "",
    val workflowId: String = "",
    val workflowName: String = "",
    val executionId: String = "",
    val nodeId: String = "",
    val sourceType: String = "P2P",
    val direction: String = "INCOMING",
    val isRead: Boolean = false,
    val timestamp: Long = 0L,
    val targetPeerId: String = "",
    val deliveryStatus: String = "DELIVERED",
    val errorMessage: String = "",
    val messageType: String = "TEXT",
    val payloadJson: String = "",
    val replyToMessageId: String = "",
    val replyToSender: String = "",
    val replyToPreview: String = "",
    val replyToType: String = "",
    val isDeleted: Boolean = false,
    val deletedAt: Long = 0L,
    val deletedBy: String = "",
    val isPinned: Boolean = false,
    val pinnedAt: Long = 0L,
    val isStarred: Boolean = false,
    val isEdited: Boolean = false,
    val editedAt: Long = 0L,
)

@Serializable
data class CompanionReactionSnapshot(
    val messageId: String,
    val chatId: String,
    val reactorPeerId: String,
    val reactorName: String,
    val emoji: String,
    val isRemoved: Boolean = false,
    val updatedAt: Long = 0L,
    val lastEventId: String = "",
    val targetPeerId: String = "",
)

@Serializable
data class CompanionConfigSyncPayload(
    val primaryPeerId: String,
    val primaryDeviceName: String = "",
    val primaryUsername: String = "",
    val relayEnabled: Boolean = false,
    val relayUrl: String = "",
    val relayToken: String = "",
    val callIceEnabled: Boolean = false,
    val callStunUrls: String = "",
    val callTurnUrl: String = "",
    val callTurnUsername: String = "",
    val callTurnPassword: String = "",
    val callForceRelay: Boolean = false,
    val mapLibreStyleUrl: String = "",
    val blobServerUrl: String = "",
    val blobServerToken: String = "",
    val immichServerUrl: String = "",
    val immichApiKey: String = "",
    val immichName: String = "",
    val capabilities: List<String> = emptyList(),
    val epochId: String = "",
)

@Serializable
data class CompanionSyncRequest(
    val requestId: String = p2pRandomUuid(),
    val scope: String = CompanionSyncScope.INCREMENTAL,
    val epochId: String = "",
    val sinceSeq: Long = 0L,
    val chatId: String = "",
    val beforeTimestamp: Long = 0L,
    val limitPerChat: Int = P2pConstants.COMPANION_INITIAL_MESSAGES_PER_CHAT,
    val includeWorkflowSinks: Boolean = true,
)

@Serializable
data class CompanionSyncBatch(
    val requestId: String = "",
    val scope: String = CompanionSyncScope.INCREMENTAL,
    val epochId: String = "",
    val status: String = "OK", // "OK", "RESYNC_REQUIRED", "FORBIDDEN"
    val latestSeq: Long = 0L,
    val hasMore: Boolean = false,
    val nextPageToken: String = "",
    val localProfile: P2pProfileSyncPayload? = null,
    val config: CompanionConfigSyncPayload? = null,
    val peers: List<CompanionPeerSummary> = emptyList(),
    val messages: List<CompanionMessageSnapshot> = emptyList(),
    val reactions: List<CompanionReactionSnapshot> = emptyList(),
    val events: List<CompanionEventPacket> = emptyList(),
)

@Serializable
data class CompanionEventPacket(
    val seq: Long = 0L,
    val epochId: String = "",
    val eventType: String,
    val entityId: String = "",
    val chatId: String = "",
    val targetPeerId: String = "",
    val payloadJson: String = "",
    val timestampMs: Long = p2pCurrentEpochMillis(),
)

@Serializable
data class CompanionCommandPacket(
    val commandId: String = p2pRandomUuid(),
    val commandType: String,
    val chatId: String = "",
    val targetPeerId: String = "",
    val messageId: String = "",
    val body: String = "",
    val messageType: String = "TEXT",
    val payloadJson: String = "",
    val replyToMessageId: String = "",
    val replyToSender: String = "",
    val replyToPreview: String = "",
    val replyToType: String = "",
    val emoji: String = "",
    val isTyping: Boolean = false,
    val liveSessionId: String = "",
    val leaseDurationMs: Long = 60_000L,
    val mediaBase64: String = "",
    val chunkIndex: Int = 0,
    val totalChunks: Int = 1,
    val timestampMs: Long = p2pCurrentEpochMillis(),
)

@Serializable
data class CompanionCommandAck(
    val commandId: String,
    val ok: Boolean,
    val canonicalMessageId: String = "",
    val deliveryStatus: String = "",
    val error: String = "",
    val timestampMs: Long = p2pCurrentEpochMillis(),
)

@Serializable
data class CompanionMediaRequest(
    val requestId: String = p2pRandomUuid(),
    val mediaId: String,
    val chatId: String = "",
    val thumbnailOnly: Boolean = false,
)

@Serializable
data class CompanionMediaResponse(
    val requestId: String = "",
    val mediaId: String,
    val ok: Boolean,
    val fileName: String = "",
    val mimeType: String = "",
    val sizeBytes: Long = 0L,
    val dataBase64: String = "",
    val transferMode: String = "INLINE", // "INLINE", "CHUNKED", "UNAVAILABLE"
    val error: String = "",
    val chunkIndex: Int = 0,
    val totalChunks: Int = 1,
)

@Serializable
data class CompanionCallEventPacket(
    val eventType: String,
    val callId: String,
    val remotePeerId: String,
    val remotePeerName: String = "",
    val chatId: String = "",
    val mediaType: String = "AUDIO", // "AUDIO", "VIDEO"
    val sourceDevicePeerId: String = "",
    val outcome: String = "",
    val durationSeconds: Long = 0L,
    val timestampMs: Long = p2pCurrentEpochMillis(),
)

@Serializable
data class CompanionProxiedCallSignal(
    val callId: String,
    val remotePeerId: String,
    val remotePeerName: String = "",
    val chatId: String = "",
    val direction: String, // "TO_REMOTE", "FROM_REMOTE"
    val callSignalJson: String,
    val timestampMs: Long = p2pCurrentEpochMillis(),
)

@Serializable
data class CompanionPresencePacket(
    val peerId: String,
    val deviceName: String = "",
    val isOnline: Boolean = true,
    val viaRelay: Boolean = false,
    val activeSeq: Long = 0L,
    val timestampMs: Long = p2pCurrentEpochMillis(),
)

@Serializable
data class FindMyDeviceStatePayload(
    val isRinging: Boolean,
    val sourceDeviceName: String = "",
)

@Serializable
data class CompanionNotificationPayload(
    val notificationId: String = p2pRandomUuid(),
    val title: String,
    val body: String,
    val workflowId: String = "",
    val workflowName: String = "",
    val sourceDeviceName: String = "",
    val playSound: Boolean = true,
    val otpCode: String = "",
    val timestampMs: Long = p2pCurrentEpochMillis(),
)
