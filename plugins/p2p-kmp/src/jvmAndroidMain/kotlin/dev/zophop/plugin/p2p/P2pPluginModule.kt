package dev.zophop.plugin.p2p

import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.ConfigFieldSpec
import dev.zophop.plugin.api.CredentialSpec
import dev.zophop.plugin.api.NodeCategory
import dev.zophop.plugin.api.NodeExecutor
import dev.zophop.plugin.api.NodePluginManifest
import dev.zophop.plugin.api.NodePluginModule
import dev.zophop.plugin.api.RegexSafety
import okhttp3.OkHttpClient

object P2pPluginModule : NodePluginModule {
    override val moduleId: String = "p2p-plugin-module"

    private val peerCredentialSpec =
        CredentialSpec(
            typeId = CredentialType.P2P_PEER,
            displayName = "P2P Paired Peer",
            description = "Pinned TLS SPKI certificate & HMAC/E2EE shared secret for a paired ZopHop peer",
            fields =
                listOf(
                    ConfigFieldSpec.TextField(
                        key = "peerId",
                        label = "Peer ID",
                        placeholder = "16-char peer identifier",
                    ),
                    ConfigFieldSpec.TextField(
                        key = "deviceName",
                        label = "Device Name",
                        placeholder = "Pixel 9 Pro",
                    ),
                    ConfigFieldSpec.TextField(
                        key = "primaryEndpoint",
                        label = "Primary HTTPS Endpoint (VPN / Tailscale)",
                        placeholder = "https://100.64.0.10:8443",
                    ),
                    ConfigFieldSpec.TextField(
                        key = "fallbackEndpoint",
                        label = "Fallback HTTPS Endpoint (LAN)",
                        placeholder = "https://192.168.1.50:8443",
                    ),
                    ConfigFieldSpec.TextField(
                        key = "pinSha256",
                        label = "Pinned TLS SPKI SHA-256",
                        placeholder = "sha256/...",
                    ),
                    ConfigFieldSpec.TextField(
                        key = "sharedSecret",
                        label = "Shared Auth & E2EE Secret",
                        isSecret = true,
                    ),
                ),
        )

    private val localIdentityCredentialSpec =
        CredentialSpec(
            typeId = CredentialType.P2P_IDENTITY,
            displayName = "This Device P2P Identity",
            description = "Device-local ECDSA P-256 TLS certificate and private key for the P2P listener",
            fields =
                listOf(
                    ConfigFieldSpec.TextField(key = "peerId", label = "Local Peer ID"),
                    ConfigFieldSpec.TextField(key = "deviceName", label = "Device Name"),
                    ConfigFieldSpec.TextField(key = "listenPort", label = "Listen Port"),
                    ConfigFieldSpec.TextField(key = "networkMode", label = "Network Mode"),
                    ConfigFieldSpec.TextField(key = "pinSha256", label = "Local SPKI Pin"),
                    ConfigFieldSpec.TextField(key = "certPem", label = "Certificate PEM"),
                    ConfigFieldSpec.TextField(key = "privateKey", label = "Private Key (PKCS#8)", isSecret = true),
                ),
        )

    private val blobAuthCredentialSpec =
        CredentialSpec(
            typeId = CredentialType.BLOB_AUTH,
            displayName = "ZopHop Server",
            description = "Authentication for your self-hosted ZopHop Server (encrypted backups & >1.5MB file transfers).",
            fields =
                listOf(
                    ConfigFieldSpec.TextField(
                        key = "serverUrl",
                        label = "ZopHop Server URL",
                        placeholder = "https://server.yourdomain.com",
                    ),
                    ConfigFieldSpec.TextField(
                        key = "token",
                        label = "User Token",
                        placeholder = "zph_u_... (from Admin Dashboard / Account Portal)",
                        isSecret = true,
                    ),
                ),
        )

    private val relayAuthCredentialSpec =
        CredentialSpec(
            typeId = CredentialType.RELAY_AUTH,
            displayName = "Relay Server Auth",
            description = "Credentials for your WSS Signaling Relay or TURN Media Relay server.",
            fields =
                listOf(
                    ConfigFieldSpec.TextField(
                        key = "relayUrl",
                        label = "Relay Server URL (WSS or TURN URI)",
                        placeholder = "wss://turn.yourdomain.com/p2p/v1/relay",
                    ),
                    ConfigFieldSpec.TextField(
                        key = "stunUrls",
                        label = "STUN Servers (optional, comma-separated)",
                        placeholder = "stun:stun.l.google.com:19302",
                    ),
                    ConfigFieldSpec.TextField(
                        key = "username",
                        label = "Username (TURN, optional)",
                        placeholder = "Optional TURN username",
                    ),
                    ConfigFieldSpec.TextField(
                        key = "token",
                        label = "Auth Token / Password",
                        placeholder = "Relay bearer token or TURN password",
                        isSecret = true,
                    ),
                ),
        )

    override fun validateConfig(
        typeId: String,
        configJson: String,
    ): String? {
        val config = parseJsonObjectSafe(configJson)
        return when {
            typeId.contains("P2P_MESSAGE_TRIGGER", ignoreCase = true) -> validateTriggerConfig(config)
            typeId.contains("P2P_MESSAGE_ACTION", ignoreCase = true) -> validateActionConfig(config)
            else -> null
        }
    }

    private fun validateTriggerConfig(config: kotlinx.serialization.json.JsonObject): String? {
        val peerFilter = config.optString("peerIdFilter", ".*").trim()
        val topicFilter = config.optString("topicFilter", ".*").trim()
        val bodyRegex = config.optString("bodyRegex", ".*").trim()
        return checkRegex(peerFilter, "peer filter")
            ?: checkRegex(topicFilter, "topic filter")
            ?: checkRegex(bodyRegex, "body filter")
    }

    private fun validateActionConfig(config: kotlinx.serialization.json.JsonObject): String? {
        val credentialId = config.optString("credentialId", "").trim()
        val endpointOverride = config.optString("endpointOverride", "").trim()
        val body = config.optString("body", "").trim()
        return when {
            credentialId.isBlank() && endpointOverride.isBlank() ->
                "Attach a paired P2P Peer credential (or specify an endpoint override)."
            endpointOverride.isNotBlank() && !endpointOverride.startsWith("https://", ignoreCase = true) ->
                "Endpoint override must start with https:// (mTLS/SPKI-pinned)."
            body.isBlank() ->
                "Message body cannot be blank."
            else ->
                null
        }
    }

    private fun checkRegex(
        pattern: String,
        label: String,
    ): String? {
        if (pattern.isBlank() || pattern == ".*") return null
        val err = RegexSafety.validatePattern(pattern)
        return err?.let { "Invalid $label regex: $it" }
    }

    override fun getManifests(): List<NodePluginManifest> =
        listOf(
            NodePluginManifest(
                typeId = "dev.zophop.plugin.p2p.P2P_MESSAGE_TRIGGER",
                displayName = "P2P Message Trigger",
                description = "Triggers workflow when a paired peer sends a pinned-TLS P2P message over VPN or LAN",
                category = NodeCategory.TRIGGER,
                iconResName = "ic_node_p2p_trigger",
                requiredCredentialType = CredentialType.P2P_PEER,
                supportsCredentials = true,
                credentialSpec = peerCredentialSpec,
                triggerTestPayload = """{"peer_id":"peer-demo-1","peer_name":"Tablet Node","topic":"otp","body":"OTP 482910"}""",
                outputVariables =
                    listOf(
                        "body",
                        "text",
                        "sender",
                        "topic",
                        "peer_id",
                        "peer_name",
                        "peer_ip",
                        "vpn_interface",
                        "timestamp",
                        "key_version",
                        "message_id",
                    ),
                defaultConfigJson = """{"peerIdFilter":".*","topicFilter":".*","bodyRegex":".*"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.TextField(
                            key = "peerIdFilter",
                            label = "Peer ID / Name Regex (Optional)",
                            placeholder = ".*",
                            tooltip = "Filter incoming messages by paired peer ID or device name regex. Attach a P2P Peer credential above to restrict to a single peer.",
                        ),
                        ConfigFieldSpec.TextField(
                            key = "topicFilter",
                            label = "Topic Filter Regex",
                            placeholder = ".*|otp|alert",
                        ),
                        ConfigFieldSpec.TextField(
                            key = "bodyRegex",
                            label = "Body Filter Regex",
                            placeholder = ".*",
                        ),
                        ConfigFieldSpec.TextField(
                            key = "testTopic",
                            label = "Simulated Topic",
                            placeholder = "otp",
                            isTestField = true,
                        ),
                        ConfigFieldSpec.CodeTemplateField(
                            key = "testBody",
                            label = "Simulated P2P Message Body",
                            minLines = 2,
                            isTestField = true,
                        ),
                    ),
            ),
            NodePluginManifest(
                typeId = "dev.zophop.plugin.p2p.P2P_MESSAGE_ACTION",
                displayName = "Send P2P Message",
                description = "Delivers an encrypted, SPKI-pinned message directly to a paired peer over VPN or LAN",
                category = NodeCategory.ACTION,
                iconResName = "ic_node_p2p_action",
                requiredCredentialType = CredentialType.P2P_PEER,
                supportsCredentials = true,
                credentialSpec = peerCredentialSpec,
                outputVariables = listOf("p2p_status", "p2p_ack", "p2p_endpoint_used", "p2p_peer_id", "p2p_latency_ms"),
                defaultConfigJson =
                    """{"topic":"message","body":"${'$'}{body}","transport":"HTTPS","encryptPayload":"true","requireVpn":"false"}""",
                configSchema =
                    listOf(
                        ConfigFieldSpec.TextField(
                            key = "topic",
                            label = "Topic",
                            placeholder = "otp",
                        ),
                        ConfigFieldSpec.CodeTemplateField(
                            key = "body",
                            label = "Message Body",
                            minLines = 3,
                            tooltip = "Payload delivered to the peer (supports \${body}, \${sender}, \${code}, etc.)",
                        ),
                        ConfigFieldSpec.DropdownField(
                            key = "transport",
                            label = "Transport Protocol",
                            options =
                                listOf(
                                    "HTTPS" to "HTTPS POST (Pinned TLS)",
                                    "WSS" to "WebSocket (WSS Pinned TLS)",
                                    "AUTO" to "Auto (WSS with HTTPS fallback)",
                                ),
                        ),
                        ConfigFieldSpec.DropdownField(
                            key = "encryptPayload",
                            label = "Body E2EE (AES-256-GCM)",
                            options =
                                listOf(
                                    "true" to "Enabled (Recommended)",
                                    "false" to "Disabled (TLS-only)",
                                ),
                        ),
                        ConfigFieldSpec.DropdownField(
                            key = "requireVpn",
                            label = "Require Mesh VPN Endpoint",
                            options =
                                listOf(
                                    "false" to "Prefer VPN, fallback to LAN",
                                    "true" to "Strict VPN-only (100.64.0.0/10 or *.ts.net)",
                                ),
                        ),
                        ConfigFieldSpec.TextField(
                            key = "endpointOverride",
                            label = "Endpoint Override (Optional)",
                            placeholder = "https://phone-2.tailnet.ts.net:8443",
                        ),
                    ),
            ),
        )

    private val immichAuthCredentialSpec =
        CredentialSpec(
            typeId = CredentialType.IMMICH_AUTH,
            displayName = "Immich",
            description = "Connect your self-hosted Immich photo & video library (share from chat & auto-save media).",
            fields =
                listOf(
                    ConfigFieldSpec.TextField(
                        key = "serverUrl",
                        label = "Immich Server URL",
                        placeholder = "https://photos.yourdomain.com",
                    ),
                    ConfigFieldSpec.TextField(
                        key = "apiKey",
                        label = "API Key",
                        placeholder = "Paste API key from Immich Account Settings → API Keys",
                        isSecret = true,
                    ),
                ),
        )

    override fun getCredentialSpecs(): List<CredentialSpec> =
        listOf(
            peerCredentialSpec,
            localIdentityCredentialSpec,
            blobAuthCredentialSpec,
            relayAuthCredentialSpec,
            immichAuthCredentialSpec,
        )

    override fun createExecutor(
        typeId: String,
        okHttpClient: OkHttpClient,
        credentialRepository: Any?,
    ): NodeExecutor? =
        when {
            typeId.contains("P2P_MESSAGE_TRIGGER", ignoreCase = true) ->
                P2pTriggerExecutor(credentialRepository)
            typeId.contains("P2P_MESSAGE_ACTION", ignoreCase = true) ->
                P2pActionExecutor(credentialRepository)
            else -> null
        }
}
