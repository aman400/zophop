package dev.zophop.desktop

import dev.zophop.data.CredentialRepository
import dev.zophop.data.DatabaseEncryption
import dev.zophop.data.decryptStreamWithKey
import dev.zophop.data.encryptStreamWithKey
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.plugin.p2p.CompanionConfigSyncPayload
import dev.zophop.plugin.p2p.CompanionPeerSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Locale

class DesktopBlobTransferClientTest {
    private class FakeCredentialRepository(
        initial: List<Credential> = emptyList(),
    ) : CredentialRepository {
        private val items = MutableStateFlow(initial)

        override fun getAllCredentialsFlow(): Flow<List<Credential>> = items

        override suspend fun getAllCredentials(): List<Credential> = items.value

        override suspend fun getCredentialById(id: String): Credential? = items.value.firstOrNull { it.id == id }

        override suspend fun saveCredential(credential: Credential) {
            items.value = items.value.filterNot { it.id == credential.id } + credential
        }

        override suspend fun deleteCredential(id: String) {
            items.value = items.value.filterNot { it.id == id }
        }
    }

    @Test
    fun normalizeAndValidateBlobUrl_allowsHttpsAndLocalhost_rejectsRemoteHttp() {
        assertEquals(
            "https://blob.zophop.example",
            DesktopBlobTransferClient.normalizeAndValidateBlobUrl("https://blob.zophop.example/"),
        )
        assertEquals(
            "http://127.0.0.1:8081",
            DesktopBlobTransferClient.normalizeAndValidateBlobUrl("http://127.0.0.1:8081/"),
        )
        assertEquals(
            "http://localhost:8081",
            DesktopBlobTransferClient.normalizeAndValidateBlobUrl("http://localhost:8081"),
        )
        assertNull(DesktopBlobTransferClient.normalizeAndValidateBlobUrl("http://blob.zophop.example"))
        assertNull(DesktopBlobTransferClient.normalizeAndValidateBlobUrl("ftp://blob.zophop.example"))
        assertNull(DesktopBlobTransferClient.normalizeAndValidateBlobUrl(""))
    }

    @Test
    fun resolveBlobConfig_prefersPeerUrlAndMatchesStoredTokenByPrefix() =
        runTest {
            val repo =
                FakeCredentialRepository(
                    listOf(
                        Credential(
                            id = DesktopBlobTransferClient.COMPANION_SYNCED_BLOB_CRED_ID,
                            name = DesktopBlobTransferClient.COMPANION_SYNCED_BLOB_CRED_NAME,
                            type = CredentialType.BLOB_AUTH,
                            dataMap = mapOf("serverUrl" to "https://blob.example.com", "token" to "secret-tok"),
                        ),
                    ),
                )
            val defaultConfig = DesktopBlobTransferClient.resolveBlobConfig(repo)
            assertNotNull(defaultConfig)
            assertEquals("https://blob.example.com", defaultConfig?.serverUrl)
            assertEquals("secret-tok", defaultConfig?.authToken)

            val peerOverride = DesktopBlobTransferClient.resolveBlobConfig(repo, "https://other.example.com/")
            assertNotNull(peerOverride)
            assertEquals("https://other.example.com", peerOverride?.serverUrl)
            assertEquals("", peerOverride?.authToken)
        }

    @Test
    fun encryptAndDecryptStreamWithKey_roundTripsAndRejectsWrongKey() {
        val plain = ByteArray(100_000) { idx -> (idx * 31).toByte() }
        val expectedSha =
            MessageDigest
                .getInstance("SHA-256")
                .digest(plain)
                .joinToString("") { "%02x".format(Locale.ROOT, it) }
        val key = DatabaseEncryption.generateTransferKey()
        val wrongKey = DatabaseEncryption.generateTransferKey()

        val cipherOut = ByteArrayOutputStream()
        assertTrue(DatabaseEncryption.encryptStreamWithKey(ByteArrayInputStream(plain), cipherOut, key))
        val cipherBytes = cipherOut.toByteArray()

        val plainOut = ByteArrayOutputStream()
        val actualSha = DatabaseEncryption.decryptStreamWithKey(ByteArrayInputStream(cipherBytes), plainOut, key)
        assertEquals(expectedSha, actualSha)
        assertArrayEquals(plain, plainOut.toByteArray())

        val badOut = ByteArrayOutputStream()
        assertNull(DatabaseEncryption.decryptStreamWithKey(ByteArrayInputStream(cipherBytes), badOut, wrongKey))
    }

    @Test
    fun companionConfigSyncPayloadAndPeerSummary_roundTripBlobAndImmichFields() {
        val config =
            CompanionConfigSyncPayload(
                primaryPeerId = "peer-1",
                blobServerUrl = "https://blob.zophop.example",
                blobServerToken = "tok-123",
                immichServerUrl = "https://immich.zophop.example",
                immichApiKey = "immich-key-xyz",
                immichName = "Home Immich",
            )
        val decodedConfig = AppJson.decodeFromString<CompanionConfigSyncPayload>(AppJson.encodeToString(config))
        assertEquals("https://blob.zophop.example", decodedConfig.blobServerUrl)
        assertEquals("tok-123", decodedConfig.blobServerToken)
        assertEquals("https://immich.zophop.example", decodedConfig.immichServerUrl)
        assertEquals("immich-key-xyz", decodedConfig.immichApiKey)
        assertEquals("Home Immich", decodedConfig.immichName)

        // Older Android payloads without Immich fields must decode cleanly with empty defaults
        val legacyConfig = AppJson.decodeFromString<CompanionConfigSyncPayload>("""{"primaryPeerId":"peer-1"}""")
        assertEquals("", legacyConfig.immichServerUrl)
        assertEquals("", legacyConfig.immichApiKey)
        assertEquals("", legacyConfig.immichName)

        val peer =
            CompanionPeerSummary(
                peerId = "peer-2",
                name = "Alice",
                blobServerUrl = "https://alice-blob.example",
            )
        val decodedPeer = AppJson.decodeFromString<CompanionPeerSummary>(AppJson.encodeToString(peer))
        assertEquals("https://alice-blob.example", decodedPeer.blobServerUrl)
    }

    @Test
    fun resolveDesktopMediaTargetFile_sanitizesPathTraversalAndUsesDotExtension() {
        val tempRoot = java.nio.file.Files.createTempDirectory("zophop-media-test").toFile()
        try {
            val mediaDir = java.io.File(tempRoot, "media").apply { mkdirs() }
            val target = resolveDesktopMediaTargetFile(mediaDir, "abc-123", "../../evil/clip.mp4")
            assertEquals(mediaDir.canonicalPath, target.parentFile.canonicalPath)
            assertEquals("abc-123.mp4", target.name)
            val safeIdTarget = resolveDesktopMediaTargetFile(mediaDir, "../bad/id", "doc.pdf")
            assertEquals(mediaDir.canonicalPath, safeIdTarget.parentFile.canonicalPath)
            assertTrue(safeIdTarget.name.endsWith(".pdf"))
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
