package dev.zophop.core.ui.credentials

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CredentialStateAndRegistryTest {
    private class FakeSectionPlugin(
        override val id: String,
        override val priority: Int,
        private val matchType: String,
    ) : CredentialSectionPlugin {
        override fun matches(
            credentialType: String,
            credentialId: String?,
        ): Boolean = credentialType.equals(matchType, ignoreCase = true) || matchType == "*"

        @Composable
        override fun Content(
            credentialType: String,
            credentialId: String?,
            dataMap: Map<String, String>,
            onDataChanged: (Map<String, String>) -> Unit,
            modifier: Modifier,
        ) = Unit
    }

    @Test
    fun `registry orders plugins by priority and supports resolveAll`() {
        val registry =
            CredentialSectionRegistry(
                listOf(
                    FakeSectionPlugin("fallback", 10, "*"),
                    FakeSectionPlugin("immich", 100, CredentialType.IMMICH_AUTH),
                ),
            )
        assertEquals("immich", registry.resolvePrimary(CredentialType.IMMICH_AUTH, null)?.id)
        assertEquals(listOf("immich", "fallback"), registry.resolveAll(CredentialType.IMMICH_AUTH, null).map { it.id })
        assertEquals("fallback", registry.resolvePrimary(CredentialType.NTFY_AUTH, null)?.id)
    }

    @Test
    fun `form state tracks dirty state validation and secret visibility`() {
        val form = CredentialFormState(initialName = "My Ntfy", initialType = CredentialType.NTFY_AUTH, initialDataMap = mapOf("token" to "abc"))
        assertFalse(form.isDirty)
        assertTrue(form.isValid())

        form.updateField("token", "xyz")
        assertTrue(form.isDirty)
        form.toggleFieldVisibility("token")
        assertTrue(form.isFieldRevealed("token"))
        form.hideAllSecrets()
        assertFalse(form.isFieldRevealed("token"))

        form.selectType(CredentialType.GOTIFY_AUTH)
        assertEquals(emptyMap(), form.dataMap)
    }

    @Test
    fun `filter sort and linked workflow helpers work across types`() {
        val c1 = Credential(id = "c1", name = "Alpha", type = CredentialType.NTFY_AUTH, dataMap = emptyMap())
        val c2 = Credential(id = "c2", name = "Beta", type = CredentialType.BEARER_TOKEN, dataMap = emptyMap())
        val wf =
            Workflow(
                id = "w1",
                name = "Test",
                isEnabled = true,
                nodes = listOf(WorkflowNode(id = "n1", name = "HTTP", type = NodeType.HTTP_ACTION, configJson = """{"credentialId":"c2"}""")),
            )

        assertEquals(listOf("w1"), findCredentialLinkedWorkflows(listOf(wf), "c2").map { it.id })
        assertEquals(listOf("c2"), filterAndSortCredentials(listOf(c1, c2), setOf("c2"), inUseOnly = true).map { it.id })
        assertEquals(listOf("c2", "c1"), filterAndSortCredentials(listOf(c1, c2), sortOption = CredentialSortOption.TYPE).map { it.id })
        assertEquals(listOf(CredentialType.BEARER_TOKEN, CredentialType.NTFY_AUTH), extractAvailableCredentialTypes(listOf(c1, c2)))
    }

    @Test
    fun `healthcheck protocol host and log level classifiers`() {
        assertEquals(
            CredentialProbeProtocol.HTTP,
            resolveCredentialHealthcheckProtocol(CredentialType.NTFY_AUTH, mapOf("serverUrl" to "http://localhost:8080")),
        )
        assertEquals(
            CredentialProbeProtocol.SMTP,
            resolveCredentialHealthcheckProtocol(CredentialType.SMTP_AUTH, mapOf("smtpHost" to "smtp.example.com")),
        )
        assertEquals(
            "smtp.example.com",
            resolveCredentialHealthcheckTargetHost(CredentialType.SMTP_AUTH, mapOf("smtpHost" to "smtp.example.com")),
        )
        assertEquals(CredentialProbeLogLevel.SUCCESS, classifyProbeLogLevel("PASS: 200 OK"))
        assertEquals(CredentialProbeLogLevel.ERROR, classifyProbeLogLevel("FAIL: Timeout"))
        assertEquals(CredentialProbeLogLevel.COMMAND, classifyProbeLogLevel("> GET /health"))
    }
}
