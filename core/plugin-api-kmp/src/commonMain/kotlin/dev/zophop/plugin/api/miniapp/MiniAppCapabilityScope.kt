package dev.zophop.plugin.api.miniapp

/**
 * Explicit capability scopes declared by a [MiniAppPlugin].
 * Prevents mini apps from accessing unrelated credentials, P2P sync, or call media silently.
 */
enum class MiniAppPermission {
    READ_OWN_CREDENTIALS,
    WRITE_OWN_CREDENTIALS,
    PRIVATE_LOCAL_STORAGE,
    BIOMETRIC_LOCK_REQUIRED,
    REGISTER_WORKFLOW_NODES,
    REGISTER_PRECONDITIONS,
    CHAT_COMPOSER_ATTACH,
    CHAT_MESSAGE_ACTION,
    CHAT_BUBBLE_ACCESSORY,
    CHAT_RENDER_WIDGET,
    CHAT_SEND_MESSAGE,
    CALL_SIGNAL_INTERCEPT,
    CALL_VIDEO_FRAME_PROCESSOR,
    CALL_AUDIO_FRAME_TAP,
    CALL_RECORDING_WITH_DISCLOSURE,
    CALL_IN_CALL_ACTION,
    CALL_OVERLAY_HUD,
    P2P_ENVELOPE_SYNC,
    BACKUP_CONTRIBUTION,
    NETWORK_HTTP,
}

/**
 * Scoped runtime capability descriptor enforced by host registries before invoking a mini app.
 */
data class MiniAppCapabilityScope(
    val appId: String,
    val grantedPermissions: Set<MiniAppPermission>,
    val ownedCredentialTypes: Set<String> = emptySet(),
    val isLocalOnly: Boolean = false,
) {
    fun hasPermission(permission: MiniAppPermission): Boolean = grantedPermissions.contains(permission)

    fun canAccessCredentialType(credentialType: String): Boolean =
        hasPermission(MiniAppPermission.READ_OWN_CREDENTIALS) &&
            ownedCredentialTypes.any { it.equals(credentialType, ignoreCase = true) }

    fun canSyncOverP2p(): Boolean = !isLocalOnly && hasPermission(MiniAppPermission.P2P_ENVELOPE_SYNC)

    fun requiresPeerDisclosureForAudio(): Boolean =
        hasPermission(MiniAppPermission.CALL_RECORDING_WITH_DISCLOSURE)
}
