package dev.zophop.plugin.immich

import dev.zophop.domain.model.CredentialType
import dev.zophop.plugin.api.CredentialSpec
import dev.zophop.plugin.api.miniapp.CompanionPermissionSpec
import dev.zophop.plugin.api.miniapp.MiniAppBackupPolicy
import dev.zophop.plugin.api.miniapp.MiniAppPermission
import dev.zophop.plugin.api.miniapp.MiniAppPlugin
import dev.zophop.plugin.api.miniapp.MiniAppResourceHints

/**
 * Reference [MiniAppPlugin] descriptor for Immich.
 * Wraps the existing [ImmichPluginModule] workflow/credential contributions and declares
 * scoped permissions for chat attachment picking, media push actions, and network access.
 */
object ImmichMiniAppPlugin : MiniAppPlugin {
    const val APP_ID = "dev.zophop.miniapp.immich"
    const val CAP_IMMICH_BROWSE = "IMMICH_BROWSE"
    const val CAP_IMMICH_PUSH = "IMMICH_PUSH"

    override val appId: String = APP_ID
    override val displayName: String = "Immich"
    override val description: String =
        "Share photos/videos from Immich in chats and push media to your Immich server via workflows."
    override val version: String = "1.0.0"
    override val apiVersion: Int = MiniAppPlugin.CURRENT_API_VERSION
    override val ownedCredentialTypes: Set<String> = setOf(CredentialType.IMMICH_AUTH)
    override val isLocalOnly: Boolean = false
    override val backupPolicy: MiniAppBackupPolicy = MiniAppBackupPolicy.EXCLUDED
    override val resourceHints: MiniAppResourceHints =
        MiniAppResourceHints(
            requiresCamera = false,
            requiresMic = false,
            runsInBackground = true,
            usesNetwork = true,
        )
    override val requiredPermissions: Set<MiniAppPermission> =
        setOf(
            MiniAppPermission.READ_OWN_CREDENTIALS,
            MiniAppPermission.REGISTER_WORKFLOW_NODES,
            MiniAppPermission.REGISTER_PRECONDITIONS,
            MiniAppPermission.CHAT_COMPOSER_ATTACH,
            MiniAppPermission.CHAT_MESSAGE_ACTION,
            MiniAppPermission.NETWORK_HTTP,
        )

    override fun credentialSpecs(): List<CredentialSpec> = ImmichPluginModule.getCredentialSpecs()

    override fun companionPermissions(): List<CompanionPermissionSpec> =
        listOf(
            CompanionPermissionSpec(
                key = CAP_IMMICH_BROWSE,
                title = "Browse & Attach Immich",
                description = "View Immich extension, browse gallery, and attach media to chats",
                groupId = "miniapp_immich",
                groupTitle = "Immich",
                iconKey = "photo_library",
                defaultGranted = true,
                appId = APP_ID,
                groupOrder = 70,
            ),
            CompanionPermissionSpec(
                key = CAP_IMMICH_PUSH,
                title = "Push Media to Immich",
                description = "Upload chat photos and videos to your Immich server",
                groupId = "miniapp_immich",
                groupTitle = "Immich",
                iconKey = "cloud_upload",
                defaultGranted = true,
                appId = APP_ID,
                groupOrder = 70,
            ),
        )
}
