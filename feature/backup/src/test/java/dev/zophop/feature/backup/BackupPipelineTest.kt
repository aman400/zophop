package dev.zophop.feature.backup

import dev.zophop.data.PreconditionEntity
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.Workflow
import dev.zophop.plugin.api.miniapp.BackupSectionInterceptor
import dev.zophop.plugin.api.miniapp.InMemoryMiniAppStorage
import dev.zophop.plugin.api.miniapp.MiniAppBackupImportResult
import dev.zophop.plugin.api.miniapp.MiniAppBackupPolicy
import dev.zophop.plugin.api.miniapp.MiniAppConflictStrategy
import dev.zophop.plugin.api.miniapp.MiniAppPlugin
import dev.zophop.plugin.api.miniapp.MiniAppRegistry
import dev.zophop.plugin.api.miniapp.MiniAppStorage
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

class BackupPipelineTest {
    @After
    fun tearDown() {
        MiniAppRegistry.clear()
    }

    private fun fakePlugin(
        id: String,
        name: String = id,
        policy: MiniAppBackupPolicy = MiniAppBackupPolicy.INCLUDED_BY_DEFAULT,
        exportPayload: String? = """{"items":[1,2]}""",
        itemCount: Int = 2,
        throwOnExport: Boolean = false,
        throwOnImport: Boolean = false,
        onImport: ((MiniAppStorage, String, MiniAppConflictStrategy) -> Int)? = null,
        onAfterRestoreHook: () -> Unit = {},
    ): MiniAppPlugin =
        object : MiniAppPlugin {
            override val appId: String = id
            override val displayName: String = name
            override val description: String = "test"
            override val backupPolicy: MiniAppBackupPolicy = policy

            override fun backupInterceptor(): BackupSectionInterceptor =
                object : BackupSectionInterceptor {
                    override val appId: String = id
                    override val schemaVersion: Int = 1
                    override val policy: MiniAppBackupPolicy = policy
                    override val displayName: String = name

                    override suspend fun countItems(storage: MiniAppStorage): Int = itemCount

                    override suspend fun exportJson(storage: MiniAppStorage): String? {
                        if (throwOnExport) error("boom export")
                        return exportPayload
                    }

                    override suspend fun importJson(
                        storage: MiniAppStorage,
                        payloadJson: String,
                        schemaVersion: Int,
                    ) {
                        importSection(storage, payloadJson, schemaVersion, MiniAppConflictStrategy.OVERWRITE)
                    }

                    override suspend fun importSection(
                        storage: MiniAppStorage,
                        payloadJson: String,
                        schemaVersion: Int,
                        strategy: MiniAppConflictStrategy,
                    ): MiniAppBackupImportResult {
                        if (throwOnImport) error("boom import")
                        val count = onImport?.invoke(storage, payloadJson, strategy) ?: run {
                            storage.put("restored", payloadJson)
                            itemCount
                        }
                        return MiniAppBackupImportResult(importedCount = count)
                    }

                    override suspend fun onAfterRestore() {
                        onAfterRestoreHook()
                    }
                }
        }

    @Test
    fun exportChainIsolatesFailuresAndRespectsPolicy() = runTest {
        val good = fakePlugin("dev.test.good", name = "Good App", policy = MiniAppBackupPolicy.INCLUDED_BY_DEFAULT)
        val bad = fakePlugin("dev.test.bad", name = "Bad App", policy = MiniAppBackupPolicy.INCLUDED_BY_DEFAULT, throwOnExport = true)
        val optIn = fakePlugin("dev.test.optin", name = "Private App", policy = MiniAppBackupPolicy.OPT_IN_ENCRYPTED)
        val excluded = fakePlugin("dev.test.excluded", name = "Excluded App", policy = MiniAppBackupPolicy.EXCLUDED)
        val storages = mapOf(
            "dev.test.good" to InMemoryMiniAppStorage("dev.test.good"),
            "dev.test.bad" to InMemoryMiniAppStorage("dev.test.bad"),
            "dev.test.optin" to InMemoryMiniAppStorage("dev.test.optin"),
            "dev.test.excluded" to InMemoryMiniAppStorage("dev.test.excluded"),
        )
        val interceptors = listOfNotNull(good.backupInterceptor(), bad.backupInterceptor(), optIn.backupInterceptor(), excluded.backupInterceptor())

        // Unencrypted export with explicit opt-in selection should skip Private App with a warning,
        // isolate Bad App failure, and still export Good App.
        val result =
            BackupChain.runExport(
                BackupExportContext(
                    isEncrypted = false,
                    includeMiniApps = true,
                    selectedMiniAppIds = setOf("dev.test.good", "dev.test.bad", "dev.test.optin", "dev.test.excluded"),
                    storageProvider = { storages[it] },
                    isEnabledProvider = { true },
                ),
                interceptors = interceptors,
            )

        assertTrue(result.miniAppSections.containsKey("dev.test.good"))
        assertFalse(result.miniAppSections.containsKey("dev.test.bad"))
        assertFalse(result.miniAppSections.containsKey("dev.test.optin"))
        assertFalse(result.miniAppSections.containsKey("dev.test.excluded"))
        assertTrue(result.warnings.any { it.contains("Bad App") })
        assertTrue(result.warnings.any { it.contains("Private App") })

        // Explicit confirmation allows OPT_IN_ENCRYPTED unencrypted export
        val allowed =
            BackupChain.runExport(
                BackupExportContext(
                    isEncrypted = false,
                    includeMiniApps = true,
                    selectedMiniAppIds = setOf("dev.test.optin"),
                    storageProvider = { storages[it] },
                    isEnabledProvider = { true },
                    allowOptInEncryptedUnencrypted = true,
                ),
                interceptors = interceptors,
            )
        assertTrue(allowed.miniAppSections.containsKey("dev.test.optin"))
    }

    @Test
    fun restoreChainHandlesDisabledAndMissingAppsAndCallsRehydrate() = runTest {
        var rehydrated = false
        var seenStrategy: MiniAppConflictStrategy? = null
        val disabledPlugin =
            fakePlugin(
                id = "dev.test.disabled",
                name = "Cycle Tracker",
                policy = MiniAppBackupPolicy.OPT_IN_ENCRYPTED,
                onImport = { _, _, strat ->
                    seenStrategy = strat
                    3
                },
                onAfterRestoreHook = { rehydrated = true },
            )
        val storages = mapOf("dev.test.disabled" to InMemoryMiniAppStorage("dev.test.disabled"))

        val result =
            BackupChain.runRestore(
                BackupRestoreContext(
                    strategy = ImportConflictStrategy.KEEP_BOTH,
                    restoreMiniApps = true,
                    selectedMiniAppIds = null,
                    incomingSections =
                        mapOf(
                            "dev.test.disabled" to MiniAppBackupPayload(1, """{"cycles":[]}""", itemCount = 3, displayName = "Cycle Tracker"),
                            "dev.test.missing" to MiniAppBackupPayload(1, """{}""", itemCount = 1, displayName = "Missing App"),
                        ),
                    storageProvider = { storages[it] },
                    isEnabledProvider = { false },
                ),
                interceptors = listOfNotNull(disabledPlugin.backupInterceptor()),
            )

        assertTrue(rehydrated)
        assertEquals(MiniAppConflictStrategy.KEEP_BOTH, seenStrategy)
        assertEquals(3, result.restoredCountsByAppId["dev.test.disabled"])
        assertTrue(result.disabledPluginAppIds.contains("dev.test.disabled"))
        assertTrue(result.missingPluginAppIds.contains("dev.test.missing"))
        assertTrue(result.warnings.any { it.contains("currently disabled") })
        assertTrue(result.warnings.any { it.contains("not installed") })
    }

    @Test
    fun archiveRoundTripWritesModularPerAppEntries() = runTest {
        val srcStorage = InMemoryMiniAppStorage("dev.test.events").apply { put("appt:1", """{"id":"1"}""") }
        val dstStorage = InMemoryMiniAppStorage("dev.test.events")
        val plugin = fakePlugin("dev.test.events", name = "Events", exportPayload = """{"id":"1"}""", itemCount = 1)
        MiniAppRegistry.register(plugin)

        val srcBridge = FakeMiniAppBridge(mapOf("dev.test.events" to srcStorage))
        val dstBridge = FakeMiniAppBridge(mapOf("dev.test.events" to dstStorage))
        val tmpZip = File.createTempFile("zophop_miniapp_test_", ".zophopbackup")
        try {
            val manifest =
                BackupArchiveCodec.exportArchiveToFile(
                    bridge = srcBridge,
                    options = ExportOptions(
                        includeWorkflows = false,
                        includeCredentials = false,
                        includePreconditions = false,
                        includeMiniApps = true,
                        encryptSecrets = true,
                        password = "secret-password",
                    ),
                    outFile = tmpZip,
                    configJson = null,
                )
            assertTrue(manifest.includesMiniApps)
            assertEquals(1, manifest.miniAppCount)
            assertEquals(listOf("dev.test.events"), manifest.miniAppIds)

            ZipFile(tmpZip).use { zip ->
                assertNotNull(zip.getEntry("miniapps/dev.test.events.json.enc"))
            }

            // Selective restore skipping mini apps
            val skipped =
                BackupArchiveCodec.importArchiveFromFile(
                    bridge = dstBridge,
                    archiveFile = tmpZip,
                    passphrase = "secret-password",
                    restoreMiniApps = false,
                )
            assertEquals(0, skipped.importedMiniAppSectionsCount)
            assertEquals(null, dstStorage.get("restored"))

            // Full mini-app restore
            val restored =
                BackupArchiveCodec.importArchiveFromFile(
                    bridge = dstBridge,
                    archiveFile = tmpZip,
                    passphrase = "secret-password",
                    restoreMiniApps = true,
                )
            assertEquals(1, restored.importedMiniAppSectionsCount)
            assertEquals("""{"id":"1"}""", dstStorage.get("restored"))
        } finally {
            tmpZip.delete()
        }
    }

    @Test
    fun backupCompatibilityRecognizesMiniAppSectionsWithoutWarnings() {
        val json =
            """{"version":1,"type":"ZOPHOP_BACKUP","workflows":[],"credentials":[],"preconditions":[],"miniAppSections":{"dev.test.events":{"schemaVersion":1,"payloadJson":"{}"}}}"""
        val parsed = BackupSerializer.parseImport(json)
        assertEquals(1, parsed.miniAppSections.size)
        assertTrue(parsed.warnings.none { it.contains("miniAppSections") })
    }

    @Test
    fun optInEncryptedSkippedOnUnencryptedExport() = runTest {
        val optInStorage = InMemoryMiniAppStorage("dev.test.private")
        val optInPlugin = fakePlugin("dev.test.private", name = "Private", policy = MiniAppBackupPolicy.OPT_IN_ENCRYPTED, exportPayload = """{"secret":"yes"}""")
        MiniAppRegistry.register(optInPlugin)

        val service = DefaultBackupService(FakeMiniAppBridge(mapOf("dev.test.private" to optInStorage)))
        val json =
            service.exportBackup(
                ExportOptions(
                    includeWorkflows = false,
                    includeCredentials = false,
                    includePreconditions = false,
                    includeMiniApps = true,
                    selectedMiniAppIds = setOf("dev.test.private"),
                    encryptSecrets = false,
                    password = null,
                    allowOptInEncryptedUnencrypted = false,
                ),
            )
        assertFalse(json.contains(""""secret":"yes""""))
    }

    @Test
    fun archiveRestoresLegacyConfigMiniAppsEvenWhenCoreCategoriesUnchecked() = runTest {
        val dstStorage = InMemoryMiniAppStorage("dev.test.legacy")
        val plugin = fakePlugin("dev.test.legacy", name = "Legacy", exportPayload = """{"ok":true}""", itemCount = 1)
        MiniAppRegistry.register(plugin)

        val tmpZip = File.createTempFile("zophop_legacy_miniapp_", ".zophopbackup")
        try {
            val manifest =
                BackupArchiveManifest(
                    version = 2,
                    includesConfig = true,
                    includesMiniApps = false,
                    miniAppIds = emptyList(),
                )
            val configJson =
                """{"version":1,"type":"ZOPHOP_BACKUP","workflows":[],"credentials":[],"preconditions":[],"miniAppSections":{"dev.test.legacy":{"schemaVersion":1,"payloadJson":"{\"ok\":true}","itemCount":1}}}"""
            java.util.zip.ZipOutputStream(tmpZip.outputStream()).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("manifest.json"))
                zip.write(dev.zophop.domain.model.AppJson.encodeToString(manifest).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                zip.putNextEntry(java.util.zip.ZipEntry("config.json"))
                zip.write(configJson.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            val restored =
                BackupArchiveCodec.importArchiveFromFile(
                    bridge = FakeMiniAppBridge(mapOf("dev.test.legacy" to dstStorage)),
                    archiveFile = tmpZip,
                    restoreWorkflows = false,
                    restorePreconditions = false,
                    restoreCredentials = false,
                    restoreMiniApps = true,
                )
            assertEquals(1, restored.importedMiniAppSectionsCount)
            assertEquals("""{"ok":true}""", dstStorage.get("restored"))
        } finally {
            tmpZip.delete()
        }
    }

    @Test
    fun decryptBackupDataPreservesWarningsAndSchemaVersion() {
        val token = PasswordBasedEncryption.encrypt(BackupSerializer.VERIFICATION_SENTINEL, "pw1234")
        val parsed =
            ParsedBackupData(
                isEncrypted = true,
                verificationToken = token,
                schemaVersion = 1,
                warnings = listOf("newer field ignored"),
                unknownPreconditionTypes = setOf("FUTURE_CHECK"),
                skippedPreconditionsCount = 2,
            )
        val decrypted = BackupSerializer.decryptBackupData(parsed, "pw1234")
        assertFalse(decrypted.isEncrypted)
        assertEquals(listOf("newer field ignored"), decrypted.warnings)
        assertEquals(setOf("FUTURE_CHECK"), decrypted.unknownPreconditionTypes)
        assertEquals(2, decrypted.skippedPreconditionsCount)
    }

    @Test(expected = IllegalArgumentException::class)
    fun archiveExportRejectsUnsafeMiniAppTraversalId() = runTest {
        val evilStorage = InMemoryMiniAppStorage("..")
        val evilPlugin = fakePlugin("..", name = "Evil", exportPayload = """{"evil":true}""")
        MiniAppRegistry.register(evilPlugin)

        val tmpZip = File.createTempFile("zophop_evil_", ".zophopbackup")
        try {
            BackupArchiveCodec.exportArchiveToFile(
                bridge = FakeMiniAppBridge(mapOf(".." to evilStorage)),
                options = ExportOptions(
                    includeWorkflows = false,
                    includeCredentials = false,
                    includePreconditions = false,
                    includeMiniApps = true,
                    selectedMiniAppIds = setOf(".."),
                ),
                outFile = tmpZip,
            )
        } finally {
            tmpZip.delete()
        }
    }

    private class FakeMiniAppBridge(
        private val storages: Map<String, MiniAppStorage>,
    ) : BackupBridge {
        override suspend fun getWorkflows(): List<Workflow> = emptyList()

        override suspend fun getCredentials(): List<Credential> = emptyList()

        override suspend fun getPreconditions(): List<PreconditionEntity> = emptyList()

        override suspend fun saveWorkflows(workflows: List<Workflow>) {}

        override suspend fun saveCredentials(credentials: List<Credential>) {}

        override suspend fun savePreconditions(preconditions: List<PreconditionEntity>) {}

        override fun getMiniAppStorage(appId: String): MiniAppStorage? = storages[appId]
    }
}
