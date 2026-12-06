package dev.zophop.plugin.p2p

import android.content.Context
import dev.zophop.data.CredentialRepository
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.ExecutionLogFormatter
import dev.zophop.plugin.api.NodeExecutionResult
import dev.zophop.plugin.api.NodeExecutor
import kotlinx.serialization.json.JsonObject
import java.util.UUID

class P2pActionExecutor(
    private val credentialRepository: Any? = null,
    private val p2pClient: P2pClient = P2pClient(),
) : NodeExecutor {
    override suspend fun execute(
        node: WorkflowNode,
        context: ExecutionContext,
        appContext: Context?,
    ): NodeExecutionResult {
        val credRepo = credentialRepository as? CredentialRepository
        val config = parseJsonObjectSafe(node.configJson)
        val peer = credRepo?.let { resolveTargetPeer(it, config.optString("credentialId", "").trim(), config.optString("peerId", "").trim()) }
        val topic = context.interpolate(config.optString("topic", "message").ifBlank { "message" }).trim()
        val body = resolveMessageBody(context, config.optString("body", ""))

        return when {
            credRepo == null -> NodeExecutionResult.Failed("Credential repository unavailable for P2P dispatch")
            peer == null -> NodeExecutionResult.Failed("No paired P2P Peer credential attached to node")
            body.isBlank() -> NodeExecutionResult.Failed("P2P message body is empty")
            else -> dispatchMessage(credRepo, peer, node.id, config, context, topic, body)
        }
    }

    private suspend fun resolveTargetPeer(
        credRepo: CredentialRepository,
        credentialId: String,
        peerIdConfig: String,
    ): P2pPeerConfig? =
        when {
            credentialId.isNotBlank() -> P2pIdentityStore.findPeerByCredentialId(credRepo, credentialId)
            peerIdConfig.isNotBlank() -> P2pIdentityStore.findPeerByPeerId(credRepo, peerIdConfig)
            else -> null
        }

    private fun resolveMessageBody(
        context: ExecutionContext,
        rawBodyTemplate: String,
    ): String =
        if (rawBodyTemplate.isNotBlank()) {
            context.interpolate(rawBodyTemplate)
        } else {
            context.getString("formatted_payload", "").ifEmpty {
                context.getString("payload", "").ifEmpty {
                    context.getString("body", "")
                }
            }
        }

    @Suppress("LongParameterList")
    private suspend fun dispatchMessage(
        credRepo: CredentialRepository,
        peer: P2pPeerConfig,
        nodeId: String,
        config: JsonObject,
        context: ExecutionContext,
        topic: String,
        body: String,
    ): NodeExecutionResult {
        val transport = config.optString("transport", "HTTPS").trim().uppercase()
        val encryptPayload = config.optString("encryptPayload", "true").equals("true", ignoreCase = true)
        val requireVpn = config.optString("requireVpn", "false").equals("true", ignoreCase = true)
        val endpointOverride = context.interpolate(config.optString("endpointOverride", "")).trim()
        val timeoutSeconds = config.optString("timeoutSeconds", "10").toLongOrNull() ?: 10L
        val executionId = context.getString("execution_id", "").trim()
        val msgIdKey = "p2p_outbound_message_id_$nodeId"
        val messageId =
            context
                .getString(msgIdKey, "")
                .trim()
                .ifBlank {
                    if (executionId.isNotBlank()) "p2p_${executionId}_$nodeId" else UUID.randomUUID().toString()
                }.also { context.set(msgIdKey, it) }

        val localIdentity = P2pIdentityStore.ensureLocalIdentity(credRepo)
        val localEndpoints = P2pNetworkUtils.detectLocalEndpoints(localIdentity.listenPort)

        val outcome =
            p2pClient.sendMessage(
                P2pMessageSendRequest(
                    peer = peer,
                    localIdentity = localIdentity,
                    topic = topic,
                    body = body,
                    messageId = messageId,
                    transport = transport,
                    encryptPayload = encryptPayload,
                    requireVpn = requireVpn,
                    endpointOverride = endpointOverride,
                    localVpnEndpoint = localEndpoints.vpnEndpoint,
                    localLanEndpoint = localEndpoints.lanEndpoint,
                    timeoutSeconds = timeoutSeconds,
                ),
            )

        if (!outcome.isSuccess) {
            val safeError =
                ExecutionLogFormatter.redactSecrets(
                    outcome.errorReason,
                    listOf(peer.sharedSecret, peer.previousSharedSecret),
                )
            return NodeExecutionResult.Failed("P2P send to '${peer.name}' failed: $safeError")
        }

        val secondaryCandidate =
            listOf(peer.primaryEndpoint, peer.fallbackEndpoint)
                .map { it.trim().trimEnd('/') }
                .firstOrNull { it.isNotBlank() && it != outcome.endpointUsed }
                .orEmpty()
        P2pIdentityStore.recordSuccessfulEndpoint(
            credentialRepository = credRepo,
            peerId = peer.peerId,
            endpointUsed = outcome.endpointUsed,
            secondaryCandidateEndpoint = secondaryCandidate,
            lastSeenAt = System.currentTimeMillis(),
        )

        val ackText = outcome.ack?.let { "${it.status} (${it.triggeredWorkflows} workflows)" } ?: "ok"
        context.set("p2p_status", outcome.ack?.status ?: "ok")
        context.set("p2p_ack", ackText)
        context.set("p2p_message_id", messageId)
        context.set("p2p_endpoint_used", outcome.endpointUsed)
        context.set("p2p_peer_id", peer.peerId)
        context.set("p2p_latency_ms", outcome.latencyMs.toString())

        val details =
            "Peer: ${peer.name} (${peer.peerId})\n" +
                "Endpoint: ${outcome.endpointUsed}\n" +
                "Transport: $transport | E2EE: $encryptPayload | VPN-only: $requireVpn\n" +
                "Topic: $topic\n" +
                "Ack: $ackText\n" +
                "Latency: ${outcome.latencyMs} ms"
        val log =
            ExecutionLogFormatter.buildStructuredLog(
                summary = "Delivered P2P message to '${peer.name}' via ${outcome.endpointUsed}",
                sections =
                    listOf(
                        "P2P Delivery Details" to details,
                        "Body Preview" to ExecutionLogFormatter.previewText(body, 500),
                    ),
            )
        return NodeExecutionResult.Success(outputPort = "main", logMessage = log)
    }
}
