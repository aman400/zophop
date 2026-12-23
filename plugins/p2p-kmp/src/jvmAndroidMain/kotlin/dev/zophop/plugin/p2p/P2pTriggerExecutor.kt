package dev.zophop.plugin.p2p

import dev.zophop.data.CredentialRepository
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.ExecutionContext
import dev.zophop.plugin.api.ExecutionLogFormatter
import dev.zophop.plugin.api.NodeExecutionResult
import dev.zophop.plugin.api.NodeExecutor
import dev.zophop.plugin.api.PlatformContext
import dev.zophop.plugin.api.RegexSafety

class P2pTriggerExecutor(
    private val credentialRepository: Any? = null,
) : NodeExecutor {
    override suspend fun execute(
        node: WorkflowNode,
        context: ExecutionContext,
        appContext: PlatformContext?,
    ): NodeExecutionResult {
        val config = parseJsonObjectSafe(node.configJson)
        val requiredCredId = config.optString("credentialId", "").trim()
        val peerIdFilter = config.optString("peerIdFilter", ".*").trim().ifBlank { ".*" }
        val topicFilter = config.optString("topicFilter", ".*").trim().ifBlank { ".*" }
        val bodyRegex = config.optString("bodyRegex", ".*").trim().ifBlank { ".*" }

        val incomingPeerId = context.getString("peer_id", "").ifBlank { config.optString("testPeerId", "test-peer") }
        val incomingPeerName =
            context
                .getString("peer_name", "")
                .ifBlank { context.getString("sender", "").ifBlank { config.optString("testPeerName", "Test Peer") } }
        val incomingTopic = context.getString("topic", "").ifBlank { config.optString("testTopic", "message") }
        val incomingBody =
            context
                .getString("body", "")
                .ifBlank { context.getString("text", "").ifBlank { config.optString("testBody", "") } }
        val incomingIp = context.getString("peer_ip", "").ifBlank { "100.64.0.10" }
        val incomingVpnIface = context.getString("vpn_interface", "").ifBlank { "vpn" }
        val incomingTimestamp = context.getString("timestamp", "").ifBlank { p2pCurrentEpochMillis().toString() }
        val incomingKeyVersion = context.getString("key_version", "").ifBlank { "1" }
        val incomingMessageId = context.getString("message_id", "")

        val filterFailure =
            checkCredentialAndFilters(
                requiredCredId = requiredCredId,
                peerIdFilter = peerIdFilter,
                topicFilter = topicFilter,
                bodyRegex = bodyRegex,
                incomingPeerId = incomingPeerId,
                incomingPeerName = incomingPeerName,
                incomingTopic = incomingTopic,
                incomingBody = incomingBody,
            )
        if (filterFailure != null) {
            return filterFailure
        }

        context.set("body", incomingBody)
        context.set("text", incomingBody)
        context.set("sender", incomingPeerName)
        context.set("topic", incomingTopic)
        context.set("peer_id", incomingPeerId)
        context.set("peer_name", incomingPeerName)
        context.set("peer_ip", incomingIp)
        context.set("vpn_interface", incomingVpnIface)
        context.set("timestamp", incomingTimestamp)
        context.set("key_version", incomingKeyVersion)
        context.set("message_id", incomingMessageId)

        val details =
            "Peer: $incomingPeerName ($incomingPeerId)\n" +
                "Topic: $incomingTopic\n" +
                "Peer IP: $incomingIp ($incomingVpnIface)\n" +
                "Key Version: $incomingKeyVersion\n" +
                "Message Length: ${incomingBody.length} chars"
        val log =
            ExecutionLogFormatter.buildStructuredLog(
                summary = "P2P message trigger matched peer '$incomingPeerName' on topic '$incomingTopic'",
                sections =
                    listOf(
                        "P2P Trigger Details" to details,
                        "Message Preview" to ExecutionLogFormatter.previewText(incomingBody, 500),
                    ),
            )
        return NodeExecutionResult.Success(logMessage = log)
    }

    suspend fun matchesInbound(
        node: WorkflowNode,
        peerId: String,
        peerName: String,
        topic: String,
        body: String,
    ): Boolean {
        val config = parseJsonObjectSafe(node.configJson)
        val requiredCredId = config.optString("credentialId", "").trim()
        val peerIdFilter = config.optString("peerIdFilter", ".*").trim().ifBlank { ".*" }
        val topicFilter = config.optString("topicFilter", ".*").trim().ifBlank { ".*" }
        val bodyRegex = config.optString("bodyRegex", ".*").trim().ifBlank { ".*" }
        return checkCredentialAndFilters(
            requiredCredId = requiredCredId,
            peerIdFilter = peerIdFilter,
            topicFilter = topicFilter,
            bodyRegex = bodyRegex,
            incomingPeerId = peerId,
            incomingPeerName = peerName,
            incomingTopic = topic,
            incomingBody = body,
        ) == null
    }

    @Suppress("LongParameterList")
    private suspend fun checkCredentialAndFilters(
        requiredCredId: String,
        peerIdFilter: String,
        topicFilter: String,
        bodyRegex: String,
        incomingPeerId: String,
        incomingPeerName: String,
        incomingTopic: String,
        incomingBody: String,
    ): NodeExecutionResult? {
        if (requiredCredId.isNotBlank()) {
            val credRepo = credentialRepository as? CredentialRepository
            val expectedPeer = credRepo?.let { P2pIdentityStore.findPeerByCredentialId(it, requiredCredId) }
            if (expectedPeer != null && expectedPeer.peerId.isNotBlank() && !expectedPeer.peerId.equals(incomingPeerId, ignoreCase = true)) {
                return NodeExecutionResult.Ignored(
                    "Inbound P2P peer '$incomingPeerId' did not match selected credential peer '${expectedPeer.peerId}'",
                )
            }
        }

        val regexCheckError =
            validatePatternOrNull(peerIdFilter, "peer filter")
                ?: validatePatternOrNull(topicFilter, "topic filter")
                ?: validatePatternOrNull(bodyRegex, "body filter")

        return when {
            regexCheckError != null -> NodeExecutionResult.Failed(regexCheckError)
            !matchesRegex(incomingPeerId, peerIdFilter) && !matchesRegex(incomingPeerName, peerIdFilter) ->
                NodeExecutionResult.Ignored("Peer '$incomingPeerId' did not match peer filter '$peerIdFilter'")
            !matchesRegex(incomingTopic, topicFilter) ->
                NodeExecutionResult.Ignored("Topic '$incomingTopic' did not match topic filter '$topicFilter'")
            !matchesRegex(incomingBody, bodyRegex) ->
                NodeExecutionResult.Ignored("Message body did not match body regex '$bodyRegex'")
            else -> null
        }
    }

    private fun validatePatternOrNull(
        pattern: String,
        label: String,
    ): String? {
        if (pattern.isBlank() || pattern == ".*") return null
        val err = RegexSafety.validatePattern(pattern)
        return err?.let { "Invalid $label regex: $it" }
    }

    private fun matchesRegex(
        input: String,
        pattern: String,
    ): Boolean {
        if (pattern.isBlank() || pattern == ".*") return true
        return try {
            val compiled = RegexSafety.safeCompile(pattern, setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            RegexSafety.safeContainsMatchIn(compiled, input)
        } catch (_: IllegalArgumentException) {
            false
        }
    }
}
