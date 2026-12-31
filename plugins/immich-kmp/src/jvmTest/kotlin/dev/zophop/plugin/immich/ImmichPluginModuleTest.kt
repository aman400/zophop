package dev.zophop.plugin.immich

import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImmichPluginModuleTest {
    @Test
    fun manifestAndCredentialSpec_areConfigured() {
        val manifests = ImmichPluginModule.getManifests()
        assertEquals(1, manifests.size)
        val manifest = manifests.single()
        assertEquals(ImmichPluginModule.ACTION_UPLOAD, manifest.typeId)
        assertEquals(CredentialType.IMMICH_AUTH, manifest.requiredCredentialType)
        assertNotNull(manifest.credentialSpec)
        assertNotNull(ImmichPluginModule.createExecutor(manifest.typeId, OkHttpClient(), null))
    }

    @Test
    fun validateConfig_checksUrlAndCredentials() {
        assertNotNull(ImmichPluginModule.validateConfig(ImmichPluginModule.ACTION_UPLOAD, "{}"))
        assertNotNull(
            ImmichPluginModule.validateConfig(
                ImmichPluginModule.ACTION_UPLOAD,
                """{"serverUrl":"ftp://bad","apiKey":"k"}""",
            ),
        )
        assertNull(
            ImmichPluginModule.validateConfig(
                ImmichPluginModule.ACTION_UPLOAD,
                """{"serverUrl":"https://immich.example.com","apiKey":"k"}""",
            ),
        )
        assertNull(
            ImmichPluginModule.validateConfig(
                ImmichPluginModule.ACTION_UPLOAD,
                """{"credentialId":"cred-1"}""",
            ),
        )
    }

    @Test
    fun resolveConfigs_filtersAndNormalizesImmichCredentials() {
        val creds =
            listOf(
                Credential(
                    id = "c1",
                    name = "Home Immich",
                    type = CredentialType.IMMICH_AUTH,
                    dataMap = mapOf("serverUrl" to "https://immich.example.com/", "apiKey" to "secret-key"),
                ),
                Credential(
                    id = "c2",
                    name = "Other",
                    type = CredentialType.NTFY_AUTH,
                    dataMap = mapOf("serverUrl" to "https://ntfy.example.com"),
                ),
            )
        val resolved = ImmichClient.resolveConfigs(creds)
        assertEquals(1, resolved.size)
        assertEquals("https://immich.example.com", resolved.single().serverUrl)
        assertEquals("secret-key", resolved.single().apiKey)
        assertTrue(ImmichPluginModule.getHttpCredentialAdapters().any { it.supportedCredentialType == CredentialType.IMMICH_AUTH })
    }
}
