package dev.zophop.data

import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DatabaseEncryptionTest {
    @Test
    fun testEncryptAndDecryptRoundTrip() {
        val originalToken = "sk_live_1234567890abcdef"
        val encrypted = DatabaseEncryption.encrypt(originalToken)

        assertTrue("Encrypted token must start with prefix", DatabaseEncryption.isEncrypted(encrypted))
        assertNotEquals("Encrypted token must not equal plaintext", originalToken, encrypted)

        val decrypted = DatabaseEncryption.decrypt(encrypted)
        assertEquals(originalToken, decrypted)
    }

    @Test
    fun testEncryptProducesUniqueCiphertextPerCall() {
        val originalToken = "sk_live_same_secret_value"
        val first = DatabaseEncryption.encrypt(originalToken)
        val second = DatabaseEncryption.encrypt(originalToken)

        assertNotEquals("Each encryption call must use a fresh provider-generated IV", first, second)
        assertEquals(originalToken, DatabaseEncryption.decrypt(first))
        assertEquals(originalToken, DatabaseEncryption.decrypt(second))
    }

    @Test
    fun testDecryptLegacyUnencryptedValueReturnsAsIs() {
        val legacyPlaintext = "plain_token_12345"
        val result = DatabaseEncryption.decrypt(legacyPlaintext)
        assertEquals(legacyPlaintext, result)
    }

    @Test
    fun testEmptyOrBlankEncryptionReturnsAsIs() {
        assertEquals("", DatabaseEncryption.encrypt(""))
        assertEquals("   ", DatabaseEncryption.encrypt("   "))
    }

    @Test
    fun testCredentialEntitySavesEncryptedTokenAndRestoresPlaintext() {
        val credential =
            Credential(
                id = "cred-1",
                name = "Ntfy Prod",
                type = CredentialType.NTFY_AUTH,
                dataMap =
                    mapOf(
                        "serverUrl" to "https://ntfy.sh",
                        "topic" to "prod_alerts",
                        "token" to "tk_super_secret_999",
                    ),
            )

        val entity = CredentialEntity.fromDomain(credential)

        // dataJson in database must NOT contain raw token plaintext
        assertFalse("dataJson must not contain plaintext token", entity.dataJson.contains("tk_super_secret_999"))
        assertTrue("dataJson must contain encrypted token prefix", entity.dataJson.contains("enc:v1:"))
        assertTrue("dataJson must still contain non-sensitive topic", entity.dataJson.contains("prod_alerts"))

        // When converted back to domain model, decrypted plaintext is seamlessly restored
        val restored = entity.toDomain()
        assertEquals("tk_super_secret_999", restored.dataMap["token"])
        assertEquals("https://ntfy.sh", restored.dataMap["serverUrl"])
        assertEquals("prod_alerts", restored.dataMap["topic"])
    }

    @Test
    fun testWorkflowEntitySavesEncryptedNodeConfigAndRestoresPlaintext() {
        val node =
            WorkflowNode(
                id = "node-ntfy",
                name = "ntfy Node",
                type = "NTFY_ACTION",
                configJson = """{"serverUrl":"https://ntfy.sh","topic":"alerts","token":"override_token_secret"}""",
            )
        val workflow =
            Workflow(
                id = "wf-1",
                name = "Test Workflow",
                nodes = listOf(node),
                connections = emptyList(),
            )

        val entity = WorkflowEntity.fromDomain(workflow)

        // graphJson in database must NOT contain raw token plaintext
        assertFalse("graphJson must not contain plaintext token", entity.graphJson.contains("override_token_secret"))
        assertTrue("graphJson must contain encrypted token prefix", entity.graphJson.contains("enc:v1:"))

        // When restored to domain model, configJson is seamlessly decrypted
        val restored = entity.toDomain()
        val restoredNode = restored.nodes.first()
        assertTrue("Restored node config must contain plaintext token", restoredNode.configJson.contains("override_token_secret"))
        assertFalse("Restored node config must not contain enc:v1:", restoredNode.configJson.contains("enc:v1:"))
    }

    @Test
    fun testHeadersAndSecretsEncryptedAcrossAllCredentialTypes() {
        val testCredentials =
            listOf(
                Credential(
                    id = "c1",
                    name = "Bearer",
                    type = CredentialType.BEARER_TOKEN,
                    dataMap = mapOf("token" to "secret_bearer_key_123"),
                ),
                Credential(
                    id = "c2",
                    name = "Basic",
                    type = CredentialType.BASIC_AUTH,
                    dataMap = mapOf("username" to "admin", "password" to "super_secret_pw_456"),
                ),
                Credential(
                    id = "c3",
                    name = "Gotify",
                    type = CredentialType.GOTIFY_AUTH,
                    dataMap = mapOf("serverUrl" to "https://gotify.net", "appToken" to "gotify_app_token_789"),
                ),
                Credential(
                    id = "c4",
                    name = "Telegram",
                    type = "TELEGRAM_AUTH",
                    dataMap = mapOf("token" to "telegram_bot_token_000"),
                ),
                Credential(
                    id = "c5",
                    name = "Custom Headers",
                    type = CredentialType.HEADER_SET,
                    dataMap = mapOf("headers" to "Authorization: Bearer my_secret_token\nX-Api-Key: custom_key_val"),
                ),
            )

        testCredentials.forEach { cred ->
            val entity = CredentialEntity.fromDomain(cred)
            assertTrue("Must contain enc:v1: for sensitive data in ${cred.type}", entity.dataJson.contains("enc:v1:"))
            cred.dataMap.filter { DatabaseEncryption.isSensitiveKey(it.key) }.values.forEach { secretVal ->
                assertFalse("Database dataJson must NOT contain plaintext secret $secretVal", entity.dataJson.contains(secretVal))
            }

            val restored = entity.toDomain()
            assertEquals("Restored dataMap for ${cred.type} must match original", cred.dataMap, restored.dataMap)
        }
    }

    @Test
    fun testHttpNodeHeadersAndAuthEncryptedInWorkflowEntity() {
        val httpNode =
            WorkflowNode(
                id = "node-http",
                name = "HTTP Webhook",
                type = "HTTP_ACTION",
                configJson = """{"url":"https://api.example.com","headers":"Authorization: Bearer token_999\nX-Secret: secret_val","bearerToken":"inline_bearer_xyz"}""",
            )
        val workflow =
            Workflow(
                id = "wf-http",
                name = "HTTP Workflow",
                nodes = listOf(httpNode),
                connections = emptyList(),
            )

        val entity = WorkflowEntity.fromDomain(workflow)
        assertFalse("graphJson must not contain plaintext header secret", entity.graphJson.contains("token_999"))
        assertFalse("graphJson must not contain plaintext inline bearer token", entity.graphJson.contains("inline_bearer_xyz"))
        assertTrue("graphJson must contain enc:v1: for sensitive keys", entity.graphJson.contains("enc:v1:"))

        val restored = entity.toDomain()
        val restoredHttpNode = restored.nodes.first()
        assertTrue("Restored node config must restore headers", restoredHttpNode.configJson.contains("Authorization: Bearer token_999"))
        assertTrue("Restored node config must restore bearerToken", restoredHttpNode.configJson.contains("inline_bearer_xyz"))
    }

    @Test
    fun testNestedJsonAndExpandedSensitiveKeysEncryptedPreservingCredentialId() {
        val node =
            WorkflowNode(
                id = "node-nested",
                name = "Nested Config",
                type = "HTTP_ACTION",
                configJson =
                    """{"credentialId":"cred_keep_plain_1","webhookUrl":"https://hooks.example.com/secret","nested":{"access_token":"nested_tok_abc","privateKey":"priv_key_xyz","label":"ok"}}""",
            )
        val workflow = Workflow(id = "wf-nested", name = "Nested", nodes = listOf(node))

        val entity = WorkflowEntity.fromDomain(workflow)
        assertTrue("credentialId must remain unencrypted for lookups", entity.graphJson.contains("cred_keep_plain_1"))
        assertFalse("webhookUrl must be encrypted", entity.graphJson.contains("https://hooks.example.com/secret"))
        assertFalse("nested access_token must be encrypted", entity.graphJson.contains("nested_tok_abc"))
        assertFalse("nested privateKey must be encrypted", entity.graphJson.contains("priv_key_xyz"))

        val restored = entity.toDomain().nodes.first()
        assertTrue(restored.configJson.contains("https://hooks.example.com/secret"))
        assertTrue(restored.configJson.contains("nested_tok_abc"))
        assertTrue(restored.configJson.contains("priv_key_xyz"))
    }

    @Test
    fun testWorkflowEntityEncryptsInlineHealthCheckAndChainedPreconditionSecrets() {
        val healthCheck =
            dev.zophop.domain.model.Precondition.HealthCheck(
                id = "hc_1",
                targetUrl = "https://api.example.com/health",
                headers = "Authorization: Bearer inline_hc_secret",
            )
        val chainCheck =
            dev.zophop.domain.model.Precondition.ChainCheck(
                id = "cc_1",
                name = "Chain",
                nodes =
                    listOf(
                        WorkflowNode(
                            id = "cn1",
                            name = "Auth Step",
                            type = "HTTP_ACTION",
                            configJson = """{"url":"https://api.example.com/auth","bearerToken":"chain_node_secret"}""",
                        ),
                    ),
            )
        val workflow =
            Workflow(
                id = "wf-prec-enc",
                name = "Prec Enc",
                nodes =
                    listOf(
                        WorkflowNode(
                            id = "n1",
                            name = "Action",
                            type = "HTTP_ACTION",
                            preconditions = listOf(healthCheck, chainCheck),
                        ),
                    ),
            )

        val entity = WorkflowEntity.fromDomain(workflow)
        assertFalse(entity.graphJson.contains("inline_hc_secret"))
        assertFalse(entity.graphJson.contains("chain_node_secret"))

        val restored = entity.toDomain()
        val restoredPrecs = restored.nodes.first().preconditions
        val restoredHc = restoredPrecs[0] as dev.zophop.domain.model.Precondition.HealthCheck
        val restoredCc = restoredPrecs[1] as dev.zophop.domain.model.Precondition.ChainCheck
        assertEquals("Authorization: Bearer inline_hc_secret", restoredHc.headers)
        assertTrue(restoredCc.nodes.first().configJson.contains("chain_node_secret"))
    }

    @Test
    fun testP2pIdentityAndPeerCredentialsEncryptedAtRestAndRestored() {
        val identity =
            Credential(
                id = "p2p-local-identity",
                name = "This Device P2P Identity",
                type = CredentialType.P2P_IDENTITY,
                dataMap =
                    mapOf(
                        "peerId" to "peer123",
                        "pinSha256" to "sha256/abc=",
                        "privateKey" to "super_secret_ec_private_key_1",
                        "previousPrivateKey" to "super_secret_ec_private_key_0",
                    ),
            )
        val peer =
            Credential(
                id = "peer-cred-1",
                name = "Home Tablet",
                type = CredentialType.P2P_PEER,
                dataMap =
                    mapOf(
                        "peerId" to "peer999",
                        "primaryEndpoint" to "https://100.64.0.9:8443",
                        "pinSha256" to "sha256/xyz=",
                        "sharedSecret" to "shared_hmac_secret_current",
                        "previousSharedSecret" to "shared_hmac_secret_prev",
                    ),
            )

        val idEntity = CredentialEntity.fromDomain(identity)
        assertFalse(idEntity.dataJson.contains("super_secret_ec_private_key_1"))
        assertFalse(idEntity.dataJson.contains("super_secret_ec_private_key_0"))
        assertTrue(idEntity.dataJson.contains("enc:v1:"))
        val restoredId = idEntity.toDomain()
        assertEquals(identity.dataMap, restoredId.dataMap)

        val peerEntity = CredentialEntity.fromDomain(peer)
        assertFalse(peerEntity.dataJson.contains("shared_hmac_secret_current"))
        assertFalse(peerEntity.dataJson.contains("shared_hmac_secret_prev"))
        assertTrue(peerEntity.dataJson.contains("enc:v1:"))
        val restoredPeer = peerEntity.toDomain()
        assertEquals(peer.dataMap, restoredPeer.dataMap)
    }
}
