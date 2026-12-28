package dev.zophop.feature.backup

import com.sun.net.httpserver.HttpServer
import dev.zophop.data.PreconditionEntity
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.Workflow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupCompatibilityTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeCompatBridge(
        private val installedVersion: String = "4.4.0",
    ) : BackupBridge {
        val workflows = mutableListOf<Workflow>()
        val credentials = mutableListOf<Credential>()
        val preconditions = mutableListOf<PreconditionEntity>()

        override suspend fun getWorkflows(): List<Workflow> = workflows.toList()

        override suspend fun getCredentials(): List<Credential> = credentials.toList()

        override suspend fun getPreconditions(): List<PreconditionEntity> = preconditions.toList()

        override suspend fun saveWorkflows(workflows: List<Workflow>) {
            this.workflows.addAll(workflows)
        }

        override suspend fun saveCredentials(credentials: List<Credential>) {
            this.credentials.addAll(credentials)
        }

        override suspend fun savePreconditions(preconditions: List<PreconditionEntity>) {
            this.preconditions.addAll(preconditions)
        }

        override fun getAppVersion(): String = installedVersion
    }

    @Test
    fun parseImport_acceptsLegacyV1BundleWithoutVersionFieldOrNewFields() {
        val legacyJson =
            """
            {
              "type": "ZOPHOP_BACKUP",
              "workflows": [
                {
                  "id": "WFLEG1",
                  "name": "Legacy Flow",
                  "graphJson": "{\"nodes\":[{\"id\":\"n1\",\"name\":\"T\",\"type\":\"MANUAL_TRIGGER\",\"configJson\":\"{}\"}],\"connections\":[]}"
                }
              ],
              "credentials": [],
              "preconditions": []
            }
            """.trimIndent()

        val parsed = BackupSerializer.parseImport(legacyJson, currentAppVersion = "4.4.0")
        assertEquals(1, parsed.schemaVersion)
        assertEquals(1, parsed.workflows.size)
        assertEquals("WFLEG1", parsed.workflows.single().id)
        assertEquals(1, parsed.workflows.single().nodes.size)
        assertTrue(parsed.warnings.isEmpty())
    }

    @Test
    fun parseImport_rejectsFutureAndInvalidBundleVersions() {
        val futureJson =
            """
            {
              "type": "ZOPHOP_BACKUP",
              "version": 99,
              "workflows": [],
              "credentials": [],
              "preconditions": []
            }
            """.trimIndent()
        assertThrowsUnsupported { BackupSerializer.parseImport(futureJson) }

        val zeroJson =
            """
            {
              "type": "ZOPHOP_BACKUP",
              "version": 0,
              "workflows": [],
              "credentials": [],
              "preconditions": []
            }
            """.trimIndent()
        assertThrowsUnsupported { BackupSerializer.parseImport(zeroJson) }

        val nonNumericJson =
            """
            {
              "type": "ZOPHOP_BACKUP",
              "version": "two",
              "workflows": [],
              "credentials": [],
              "preconditions": []
            }
            """.trimIndent()
        assertThrowsUnsupported { BackupSerializer.parseImport(nonNumericJson) }
    }

    @Test
    fun parseImport_enforcesMinAppVersionAndWarnsOnNewerAppVersionAndUnknownKeys() {
        val requiresNewerJson =
            """
            {
              "type": "ZOPHOP_BACKUP",
              "version": 1,
              "appVersion": "5.0.0",
              "minAppVersion": "4.9.0",
              "futureBundleField": true,
              "workflows": [],
              "credentials": [],
              "preconditions": []
            }
            """.trimIndent()
        assertThrowsUnsupported { BackupSerializer.parseImport(requiresNewerJson, currentAppVersion = "4.4.0") }

        val newerOptionalJson =
            """
            {
              "type": "ZOPHOP_BACKUP",
              "version": 1,
              "appVersion": "5.2.0",
              "futureBundleField": "hello",
              "workflows": [],
              "credentials": [],
              "preconditions": []
            }
            """.trimIndent()
        val parsed = BackupSerializer.parseImport(newerOptionalJson, currentAppVersion = "4.4.0")
        assertTrue(parsed.warnings.any { it.contains("5.2.0") })
        assertTrue(parsed.warnings.any { it.contains("futureBundleField") })
    }

    @Test
    fun parseImport_skipsUnknownWorkflowPreconditionInsteadOfCoercingToInternetCheck() {
        val futurePreconditionJson =
            """
            {
              "type": "ZOPHOP_BACKUP",
              "version": 1,
              "workflows": [
                {
                  "id": "WFFUT1",
                  "name": "Future Flow",
                  "nodes": [
                    {
                      "id": "n1",
                      "name": "Trigger",
                      "type": "MANUAL_TRIGGER",
                      "configJson": "{}",
                      "preconditions": [
                        {
                          "id": "p_future",
                          "type": "QUANTUM_SATELLITE_CHECK",
                          "isEnabled": true
                        },
                        {
                          "id": "p_known",
                          "type": "VPN_CHECK",
                          "isEnabled": true
                        }
                      ]
                    }
                  ],
                  "connections": []
                }
              ],
              "credentials": [],
              "preconditions": []
            }
            """.trimIndent()

        val parsed = BackupSerializer.parseImport(futurePreconditionJson)
        val nodePreconditions = parsed.workflows.single().nodes.single().preconditions
        assertEquals(1, nodePreconditions.size)
        assertEquals("p_known", nodePreconditions.single().id)
        assertTrue(parsed.unknownPreconditionTypes.contains("QUANTUM_SATELLITE_CHECK"))
        assertTrue(parsed.warnings.any { it.contains("QUANTUM_SATELLITE_CHECK") })
    }

    @Test
    fun parseImport_preservesUnknownPreconditionEntityWithWarning() {
        val json =
            """
            {
              "type": "ZOPHOP_BACKUP",
              "version": 1,
              "workflows": [],
              "credentials": [],
              "preconditions": [
                {
                  "id": "pe_future",
                  "name": "Future Rule",
                  "type": "NFC_TAG_CHECK"
                }
              ]
            }
            """.trimIndent()

        val parsed = BackupSerializer.parseImport(json)
        assertEquals(1, parsed.preconditions.size)
        assertEquals("NFC_TAG_CHECK", parsed.preconditions.single().type)
        assertTrue(parsed.unknownPreconditionTypes.contains("NFC_TAG_CHECK"))
        assertTrue(parsed.warnings.any { it.contains("NFC_TAG_CHECK") })
    }

    @Test
    fun parseImport_arrayDoesNotSwallowUnsupportedVersionException() {
        val arrJson =
            """
            [
              {
                "type": "ZOPHOP_BACKUP",
                "version": 42,
                "workflows": [],
                "credentials": [],
                "preconditions": []
              }
            ]
            """.trimIndent()

        assertThrowsUnsupported { BackupSerializer.parseImport(arrJson) }
    }

    @Test
    fun readArchiveManifest_backfillsLegacyV1ArchiveAndRejectsFutureVersionsAndWrongType() =
        runTest {
            val legacyZip = tempFolder.newFile("legacy-v1.zophopbackup")
            val legacyConfig =
                BackupSerializer.createBackupJson(
                    workflows = listOf(Workflow(id = "WF1", name = "Old WF")),
                    credentials = listOf(Credential(id = "C1", name = "Old Cred", type = "BEARER_TOKEN")),
                )
            writeZip(
                legacyZip,
                mapOf(
                    "manifest.json" to """{"version":1,"includesConfig":true,"isEncrypted":false}""",
                    "config.json" to legacyConfig,
                ),
            )
            val legacyManifest = BackupArchiveCodec.readArchiveManifest(legacyZip, currentAppVersion = "4.4.0")
            assertEquals(1, legacyManifest.version)
            assertEquals(BackupCompatibility.BACKUP_ARCHIVE_TYPE, legacyManifest.type)
            assertEquals(1, legacyManifest.workflowsCount)
            assertEquals(1, legacyManifest.credentialsCount)

            val futureZip = tempFolder.newFile("future.zophopbackup")
            writeZip(
                futureZip,
                mapOf(
                    "manifest.json" to """{"version":99,"type":"ZOPHOP_BACKUP_ARCHIVE"}""",
                ),
            )
            assertThrowsUnsupported { BackupArchiveCodec.readArchiveManifest(futureZip) }

            val badTypeZip = tempFolder.newFile("badtype.zophopbackup")
            writeZip(
                badTypeZip,
                mapOf(
                    "manifest.json" to """{"version":2,"type":"OTHER_APP_ARCHIVE"}""",
                ),
            )
            try {
                BackupArchiveCodec.readArchiveManifest(badTypeZip)
                fail("Expected IllegalArgumentException for wrong archive type")
            } catch (_: IllegalArgumentException) {
            }

            val warningZip = tempFolder.newFile("newer-fields.zophopbackup")
            writeZip(
                warningZip,
                mapOf(
                    "manifest.json" to
                        """{"version":2,"type":"ZOPHOP_BACKUP_ARCHIVE","includesConfig":true,"appVersion":"6.0.0","futureManifestFlag":123}""",
                    "config.json" to legacyConfig,
                ),
            )
            val result =
                BackupArchiveCodec.importArchiveFromFile(
                    bridge = FakeCompatBridge(installedVersion = "4.4.0"),
                    archiveFile = warningZip,
                )
            assertEquals(1, result.importedWorkflowsCount)
            assertTrue(result.warnings.any { it.contains("6.0.0") })
            assertTrue(result.warnings.any { it.contains("futureManifestFlag") })
        }

    @Test
    fun validateKeyEnvelope_acceptsV1AndRejectsFutureOrZero() {
        val ok = BackupCompatibility.validateKeyEnvelope(BackupKeyEnvelope(version = 1))
        assertTrue(ok.warnings.isEmpty())

        assertThrowsUnsupported {
            BackupCompatibility.validateKeyEnvelope(BackupKeyEnvelope(version = 0))
        }
        assertThrowsUnsupported {
            BackupCompatibility.validateKeyEnvelope(BackupKeyEnvelope(version = 2))
        }
    }

    @Test
    fun validateCloudSnapshotManifest_enforcesSchemaAadAndMinAppVersion() {
        // Pre-AAD v1 snapshot (schemaVersion defaults to 1, aadVersion = 0)
        val preAad =
            CloudSnapshotManifest(
                snapshotId = "s0",
                createdAt = 1L,
                includesConfig = true,
                includesChats = false,
                includesMedia = false,
                aadVersion = 0,
                schemaVersion = 1,
            )
        assertTrue(BackupCompatibility.validateCloudSnapshotManifest(preAad).warnings.isEmpty())

        // Future schemaVersion rejected
        assertThrowsUnsupported {
            BackupCompatibility.validateCloudSnapshotManifest(preAad.copy(schemaVersion = 2))
        }
        // Future aadVersion rejected
        assertThrowsUnsupported {
            BackupCompatibility.validateCloudSnapshotManifest(preAad.copy(aadVersion = 2))
        }
        // minAppVersion newer than installed rejected
        assertThrowsUnsupported {
            BackupCompatibility.validateCloudSnapshotManifest(
                preAad.copy(minAppVersion = "5.0.0"),
                currentAppVersion = "4.4.0",
            )
        }
        // Newer appVersion + unknown field warns
        val check =
            BackupCompatibility.validateCloudSnapshotManifest(
                preAad.copy(appVersion = "5.1.0"),
                rawJson = """{"snapshotId":"s0","createdAt":1,"includesConfig":true,"includesChats":false,"newKey":"x"}""",
                currentAppVersion = "4.4.0",
            )
        assertTrue(check.warnings.any { it.contains("5.1.0") })
        assertTrue(check.warnings.any { it.contains("newKey") })
    }

    @Test
    fun cloudBackupSyncEngine_rejectsFutureSchemaManifestAndSurfacesWarningsOnRestore() =
        runTest {
            val objects = ConcurrentHashMap<String, ByteArray>()
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            val baseUrl = "http://127.0.0.1:${server.address.port}"
            server.createContext("/backup/v1/objects/presign-get") { ex ->
                val body = ex.requestBody.readBytes().toString(Charsets.UTF_8)
                val keys = AppJson.parseToJsonElement(body).jsonObject["keys"]!!.jsonArray.map { it.jsonPrimitive.content }
                val urls =
                    keys.joinToString(",") { k ->
                        """{"key":"$k","url":"$baseUrl/obj/$k","use_raw_path":false}"""
                    }
                val resp = """{"download_urls":[$urls]}""".toByteArray(Charsets.UTF_8)
                ex.responseHeaders.add("Content-Type", "application/json")
                ex.sendResponseHeaders(200, resp.size.toLong())
                ex.responseBody.use { it.write(resp) }
            }
            server.createContext("/obj/") { ex ->
                val key = ex.requestURI.path.removePrefix("/obj/")
                val data = objects[key]
                if (data == null) {
                    ex.sendResponseHeaders(404, 0)
                    ex.responseBody.close()
                } else {
                    ex.sendResponseHeaders(200, data.size.toLong())
                    ex.responseBody.use { it.write(data) }
                }
            }
            server.start()
            try {
                val brk = BackupEnvelopeCrypto.generateBackupRootKey()
                val chatKey = BackupEnvelopeCrypto.deriveSubkey(brk, BackupEnvelopeCrypto.INFO_CHAT)
                val engine = CloudBackupSyncEngine()
                val scratch = tempFolder.newFolder("cloud-scratch")

                val futureManifestJson =
                    """
                    {
                      "snapshotId": "snap_future",
                      "createdAt": 1000,
                      "includesConfig": false,
                      "includesChats": false,
                      "includesMedia": false,
                      "schemaVersion": 99,
                      "aadVersion": 1
                    }
                    """.trimIndent()
                val futureKey = "snapshots/snap_future/manifest.json.enc"
                objects[futureKey] =
                    BackupEnvelopeCrypto.encryptBytesWithKey(futureManifestJson.toByteArray(Charsets.UTF_8), chatKey)

                val futureRecord =
                    CloudSnapshotRecord(
                        id = "snap_future",
                        manifestObjectKey = futureKey,
                        createdAt = 1000L,
                    )
                try {
                    engine.restoreSnapshot(
                        bridge = FakeCompatBridge(installedVersion = "4.4.0"),
                        serverUrl = baseUrl,
                        sessionToken = "tok",
                        brk = brk,
                        snapshot = futureRecord,
                        scratchDir = scratch,
                    )
                    fail("Expected UnsupportedBackupVersionException for future cloud manifest")
                } catch (_: UnsupportedBackupVersionException) {
                }

                val warnManifestJson =
                    """
                    {
                      "snapshotId": "snap_warn",
                      "createdAt": 2000,
                      "includesConfig": false,
                      "includesChats": false,
                      "includesMedia": false,
                      "schemaVersion": 1,
                      "aadVersion": 1,
                      "appVersion": "5.3.0",
                      "futureCloudKey": true
                    }
                    """.trimIndent()
                val warnKey = "snapshots/snap_warn/manifest.json.enc"
                objects[warnKey] =
                    BackupEnvelopeCrypto.encryptBytesWithKey(warnManifestJson.toByteArray(Charsets.UTF_8), chatKey)
                val result =
                    engine.restoreSnapshot(
                        bridge = FakeCompatBridge(installedVersion = "4.4.0"),
                        serverUrl = baseUrl,
                        sessionToken = "tok",
                        brk = brk,
                        snapshot = CloudSnapshotRecord(id = "snap_warn", manifestObjectKey = warnKey, createdAt = 2000L),
                        scratchDir = scratch,
                    )
                assertTrue(result.warnings.any { it.contains("5.3.0") })
                assertTrue(result.warnings.any { it.contains("futureCloudKey") })
            } finally {
                server.stop(0)
            }
        }

    @Test
    fun isAppVersionOlderThan_handlesSemverPrereleasesAndMalformedInputs() {
        assertTrue(BackupCompatibility.isAppVersionOlderThan("4.4.0", "4.5.0"))
        assertTrue(BackupCompatibility.isAppVersionOlderThan("4.4", "4.4.1"))
        assertTrue(BackupCompatibility.isAppVersionOlderThan("v4.4.0-beta.1", "4.5.0"))
        assertFalse(BackupCompatibility.isAppVersionOlderThan("4.4.0", "4.4.0"))
        assertFalse(BackupCompatibility.isAppVersionOlderThan("4.4.0+build.1", "4.4.0"))
        assertFalse(BackupCompatibility.isAppVersionOlderThan("4.5.0", "4.4.0"))
        assertFalse(BackupCompatibility.isAppVersionOlderThan("", "4.4.0"))
        assertFalse(BackupCompatibility.isAppVersionOlderThan("dev", "4.4.0"))
    }

    private fun writeZip(
        target: File,
        entries: Map<String, String>,
    ) {
        ZipOutputStream(target.outputStream()).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
    }

    private fun assertThrowsUnsupported(block: () -> Unit) {
        try {
            block()
            fail("Expected UnsupportedBackupVersionException")
        } catch (_: UnsupportedBackupVersionException) {
            // Expected
        }
    }
}
