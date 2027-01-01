package dev.zophop.desktop

import dev.zophop.data.AppSettings
import dev.zophop.data.ChatDirection
import dev.zophop.data.ChatMessageEntity
import dev.zophop.data.LiveLocationMode
import dev.zophop.data.RoomCredentialRepository
import dev.zophop.data.createJvmAppDatabase
import dev.zophop.plugin.p2p.CompanionEventPacket
import dev.zophop.plugin.p2p.CompanionEventType
import dev.zophop.plugin.p2p.CompanionPeerSummary
import dev.zophop.plugin.p2p.CompanionSyncBatch
import dev.zophop.plugin.p2p.CompanionSyncScope
import dev.zophop.plugin.p2p.P2pIdentityStore
import dev.zophop.plugin.p2p.P2pPeerConfig
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Base64

class DesktopCompanionSyncAndFeaturesTest {
    @Test
    fun profileImageStore_saveAndClearUpdateVersionAndResolvePath() {
        val tempDir = Files.createTempDirectory("zophop_profile_test").toFile()
        try {
            val initialVersion = DesktopProfileImageStore.imageVersion.value
            val fakeBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)

            val savedPath =
                DesktopProfileImageStore.savePeerImageBytes(
                    profileDir = tempDir,
                    peerId = "peer-avatar-1",
                    imageBytes = fakeBytes,
                    isCover = false,
                )
            assertTrue(savedPath.isNotBlank())
            assertTrue(DesktopProfileImageStore.imageVersion.value > initialVersion)
            assertEquals(
                savedPath,
                DesktopProfileImageStore.resolvePeerImagePath(tempDir, "peer-avatar-1", isCover = false),
            )
            assertEquals(
                "",
                DesktopProfileImageStore.resolvePeerImagePath(tempDir, "peer-avatar-1", isCover = true),
            )

            val afterSaveVersion = DesktopProfileImageStore.imageVersion.value
            DesktopProfileImageStore.clearPeerImages(tempDir, "peer-avatar-1", isCover = false)
            assertTrue(DesktopProfileImageStore.imageVersion.value > afterSaveVersion)
            assertEquals(
                "",
                DesktopProfileImageStore.resolvePeerImagePath(tempDir, "peer-avatar-1", isCover = false),
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun liveLocationSession_isEffectivelyActiveHandlesTimedStoppedAndAlwaysOn() {
        val now = 1_000_000L
        val activeTimed =
            DesktopLiveLocationSession(
                sessionId = "s1",
                chatId = "p2p:peer1",
                peerId = "peer1",
                isOutgoing = false,
                mode = LiveLocationMode.TIMED,
                isActive = true,
                expiresAtMs = now + 60_000L,
            )
        assertTrue(activeTimed.isEffectivelyActive(now))
        assertFalse(activeTimed.isEffectivelyActive(now + 60_001L))

        val stopped = activeTimed.copy(isActive = false)
        assertFalse(stopped.isEffectivelyActive(now))

        val alwaysOn =
            activeTimed.copy(
                mode = LiveLocationMode.ALWAYS,
                expiresAtMs = now - 10_000L,
            )
        assertTrue(alwaysOn.isEffectivelyActive(now))
    }

    @Test
    fun callMediaEngine_preferredVideoDevicePersistsAndClearsBlank() {
        val engine = DesktopCallMediaEngine()
        assertNull(engine.getPreferredVideoDeviceName())

        engine.setPreferredVideoDeviceName("FaceTime HD Camera")
        assertEquals("FaceTime HD Camera", engine.getPreferredVideoDeviceName())

        engine.setPreferredVideoDeviceName("   ")
        assertNull(engine.getPreferredVideoDeviceName())

        engine.setPreferredVideoDeviceName(null)
        assertNull(engine.getPreferredVideoDeviceName())
    }

    @Test
    fun wipeAllCompanionData_removesCompanionAndBlobTmpOnly() {
        val appDir = Files.createTempDirectory("zophop_wipe_test").toFile()
        try {
            val standaloneDb = File(appDir, "zophop_db.sqlite").apply { writeText("standalone") }
            val settingsFile = File(appDir, "settings.properties").apply { writeText("mode=independent") }
            val compA = File(appDir, "companion/peer-a").apply { mkdirs() }
            val compB = File(appDir, "companion/peer-b").apply { mkdirs() }
            File(compA, "companion_peers.json").writeText("[]")
            File(compB, "zophop_db.sqlite").writeText("stale-b")
            val blobTmp = File(appDir, "blob_tmp").apply { mkdirs() }
            File(blobTmp, "part.bin").writeText("tmp")

            DesktopCompanionClient.wipeAllCompanionData(appDir)

            assertFalse(File(appDir, "companion").exists())
            assertFalse(blobTmp.exists())
            assertTrue(standaloneDb.exists())
            assertTrue(settingsFile.exists())
        } finally {
            appDir.deleteRecursively()
        }
    }

    @Test
    fun seedCompanionStorage_wipesOldCompanionAndSeedsNewPeerAndAvatar() =
        runBlocking {
            val appDir = Files.createTempDirectory("zophop_seed_test").toFile()
            val seedContainer = DesktopAppContainer(appDir = appDir)
            try {
                val localIdentity = P2pIdentityStore.ensureLocalIdentity(seedContainer.credentialRepository)
                seedContainer.shutdownAndAwait()

                val oldCompanionFile =
                    File(appDir, "companion/peer-old/stale.txt").apply {
                        parentFile.mkdirs()
                        writeText("old-data")
                    }
                val staleNewCompanionFile =
                    File(appDir, "companion/peer-new/old_cache.txt").apply {
                        parentFile.mkdirs()
                        writeText("stale-new")
                    }
                val avatarBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 9, 8, 7)
                val avatarB64 = Base64.getEncoder().encodeToString(avatarBytes)

                val newPeer =
                    P2pPeerConfig(
                        credentialId = "old-cred-id",
                        name = "New Phone",
                        peerId = "peer-new",
                        deviceName = "New Phone",
                        primaryEndpoint = "10.0.0.2:9443",
                        pinSha256 = "abc123",
                        sharedSecret = "secret",
                    )

                val seededPeer =
                    DesktopCompanionClient.seedCompanionStorage(
                        appDirRoot = appDir,
                        localIdentity = localIdentity,
                        primaryPeer = newPeer,
                        avatarBase64 = avatarB64,
                    )

                assertFalse(oldCompanionFile.exists())
                assertFalse(staleNewCompanionFile.exists())
                assertEquals("", seededPeer.credentialId)
                assertTrue(seededPeer.avatarUri.isNotBlank())
                assertTrue(File(seededPeer.avatarUri).exists())

                val compDb = createJvmAppDatabase(File(appDir, "companion/peer-new/zophop_db.sqlite").absolutePath)
                try {
                    val creds = RoomCredentialRepository(compDb.credentialDao())
                    val savedId = P2pIdentityStore.findLocalIdentityCredential(creds)?.let(P2pIdentityStore::credentialToIdentity)
                    assertEquals(localIdentity.peerId, savedId?.peerId)
                    assertNotNull(P2pIdentityStore.findPeerByPeerId(creds, "peer-new"))
                } finally {
                    compDb.close()
                }
            } finally {
                appDir.deleteRecursively()
            }
        }

    @Test
    fun switchToIndependentMode_clearsSettingsStateAndTriggersReload() {
        val appDir = Files.createTempDirectory("zophop_switch_test").toFile()
        var reloadCalled = false
        var reloadWipeFlag = false
        var reloadPending: PendingCompanionTransition? = null
        val container =
            DesktopAppContainer(
                appDir = appDir,
                onRequestStorageReload = { wipe, pending ->
                    reloadCalled = true
                    reloadWipeFlag = wipe
                    reloadPending = pending
                },
            )
        try {
            container.settingsRepository.saveSettings(
                container.settingsRepository.getSettings().copy(
                    desktopOperatingMode = AppSettings.DESKTOP_MODE_COMPANION,
                    companionPrimaryPeerId = "peer-a",
                    companionPrimaryDeviceName = "Phone A",
                    companionEpochId = "epoch-123",
                    companionLastSyncedSeq = 42L,
                    companionSnapshotDone = true,
                ),
            )
            container.companionClient.restorePendingApprovalState("peer-a", "Phone A", "123456")

            container.companionClient.switchToIndependentMode(wipeCompanionData = true)

            val saved = container.settingsRepository.getSettings()
            assertEquals(AppSettings.DESKTOP_MODE_INDEPENDENT, saved.desktopOperatingMode)
            assertEquals("", saved.companionPrimaryPeerId)
            assertEquals("", saved.companionPrimaryDeviceName)
            assertEquals("", saved.companionEpochId)
            assertEquals(0L, saved.companionLastSyncedSeq)
            assertFalse(saved.companionSnapshotDone)
            assertEquals(AppSettings.DESKTOP_MODE_INDEPENDENT, container.companionClient.state.value.operatingMode)
            assertTrue(reloadCalled)
            assertTrue(reloadWipeFlag)
            assertNull(reloadPending)
        } finally {
            container.shutdownAndAwait()
            appDir.deleteRecursively()
        }
    }

    @Test
    fun peerRemovedAndFullSnapshot_clearStalePeersImagesAndChats() =
        runBlocking {
            val appDir = Files.createTempDirectory("zophop_peer_remove_test").toFile()
            val container = DesktopAppContainer(appDir = appDir)
            try {
                val peerA = CompanionPeerSummary(peerId = "peer-a", name = "Phone A", deviceName = "Phone A")
                val peerB = CompanionPeerSummary(peerId = "peer-b", name = "Phone B", deviceName = "Phone B")
                container.companionClient.applySyncBatch(
                    batch =
                        CompanionSyncBatch(
                            requestId = "r1",
                            scope = CompanionSyncScope.FULL_SNAPSHOT,
                            epochId = "ep1",
                            status = "OK",
                            peers = listOf(peerA, peerB),
                        ),
                    viaRelay = false,
                )
                container.chatRepository.saveMessage(
                    ChatMessageEntity(
                        id = "m-a1",
                        chatId = "p2p:peer-a",
                        chatTitle = "Phone A",
                        sender = "Phone A",
                        body = "hi A",
                        direction = ChatDirection.INCOMING,
                        targetPeerId = "peer-a",
                        timestamp = 100L,
                    ),
                )
                container.chatRepository.saveMessage(
                    ChatMessageEntity(
                        id = "m-b1",
                        chatId = "p2p:peer-b",
                        chatTitle = "Phone B",
                        sender = "Phone B",
                        body = "hi B",
                        direction = ChatDirection.INCOMING,
                        targetPeerId = "peer-b",
                        timestamp = 200L,
                    ),
                )
                val fakeBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)
                DesktopProfileImageStore.savePeerImageBytes(container.profileDir, "peer-a", fakeBytes, isCover = false)

                container.companionClient.applyEvent(
                    ev =
                        CompanionEventPacket(
                            seq = 2L,
                            epochId = "ep1",
                            eventType = CompanionEventType.PEER_REMOVED,
                            entityId = "peer-a",
                            targetPeerId = "peer-a",
                        ),
                    viaRelay = false,
                )

                assertEquals(listOf("peer-b"), container.companionClient.syncedPeers.value.map { it.peerId })
                assertEquals("", DesktopProfileImageStore.resolvePeerImagePath(container.profileDir, "peer-a", isCover = false))
                assertTrue(container.chatRepository.getMessagesForChatFlow("p2p:peer-a").first().isEmpty())
                assertEquals(1, container.chatRepository.getMessagesForChatFlow("p2p:peer-b").first().size)

                // Empty FULL_SNAPSHOT must reconcile away the last remaining peer and its chat
                container.companionClient.applySyncBatch(
                    batch =
                        CompanionSyncBatch(
                            requestId = "r2",
                            scope = CompanionSyncScope.FULL_SNAPSHOT,
                            epochId = "ep1",
                            status = "OK",
                            peers = emptyList(),
                        ),
                    viaRelay = false,
                )

                assertTrue(container.companionClient.syncedPeers.value.isEmpty())
                assertTrue(container.chatRepository.getMessagesForChatFlow("p2p:peer-b").first().isEmpty())
            } finally {
                container.shutdownAndAwait()
                appDir.deleteRecursively()
            }
        }

    @Test
    fun renderZopHopTrayImage_isMonochromeWithTransparentCornersAndCutout() {
        val blackIcon = DesktopNotificationManager.renderZopHopTrayImage(44, java.awt.Color.BLACK)
        // Corners outside the circle must be transparent
        assertEquals(0, (blackIcon.getRGB(0, 0) ushr 24) and 0xFF)
        assertEquals(0, (blackIcon.getRGB(43, 43) ushr 24) and 0xFF)
        // Solid body pixel inside circle (left of bolt) must be opaque black
        val bodyPixel = blackIcon.getRGB(10, 22)
        assertEquals(255, (bodyPixel ushr 24) and 0xFF)
        assertEquals(0, (bodyPixel ushr 16) and 0xFF)
        assertEquals(0, (bodyPixel ushr 8) and 0xFF)
        assertEquals(0, bodyPixel and 0xFF)
        // Bolt cutout center pixel should be transparent
        val boltCutout = blackIcon.getRGB(22, 22)
        assertEquals(0, (boltCutout ushr 24) and 0xFF)
    }

    @Test
    fun companionState_hasCapabilityHonorsModeAndPermissions() {
        val independent = DesktopCompanionState(operatingMode = AppSettings.DESKTOP_MODE_INDEPENDENT)
        assertTrue(independent.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CHAT_SEND))
        assertTrue(independent.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.MEDIA_SYNC))

        val preSnapshot =
            DesktopCompanionState(
                operatingMode = AppSettings.DESKTOP_MODE_COMPANION,
                snapshotDone = false,
                capabilities = emptySet(),
            )
        // Fail closed before capabilities are synced from primary device.
        assertFalse(preSnapshot.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CHAT_READ))

        val restricted =
            DesktopCompanionState(
                operatingMode = AppSettings.DESKTOP_MODE_COMPANION,
                snapshotDone = true,
                capabilities = setOf(dev.zophop.plugin.p2p.CompanionCapability.CHAT_READ),
            )
        assertTrue(restricted.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CHAT_READ))
        assertFalse(restricted.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.CHAT_SEND))
        assertFalse(restricted.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.MEDIA_SYNC))
        assertFalse(restricted.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.LOCATION_VIEW))
        assertFalse(restricted.hasCapability(dev.zophop.plugin.p2p.CompanionCapability.APPS_VIEW))
        assertFalse(restricted.hasCapability(dev.zophop.plugin.periods.PeriodsMiniAppPlugin.CAP_PERIODS_VIEW))
        assertFalse(restricted.hasCapability(dev.zophop.plugin.appointments.AppointmentsMiniAppPlugin.CAP_EVENTS_VIEW))
        assertFalse(restricted.hasCapability(dev.zophop.plugin.immich.ImmichMiniAppPlugin.CAP_IMMICH_BROWSE))
    }

    @Test
    fun applyConfigSync_syncsImmichWhenImmichPermissionGrantedWithoutCredentialsView() =
        runBlocking {
            val appDir = Files.createTempDirectory("zophop_immich_perm_sync_test").toFile()
            val container = DesktopAppContainer(appDir)
            try {
                val withImmichPerm =
                    dev.zophop.plugin.p2p.CompanionConfigSyncPayload(
                        primaryPeerId = "phone-1",
                        immichServerUrl = "https://immich.example.com",
                        immichApiKey = "secret-api-key",
                        immichName = "Home Immich",
                        capabilities = listOf(dev.zophop.plugin.immich.ImmichMiniAppPlugin.CAP_IMMICH_BROWSE),
                    )
                container.companionClient.applyEvent(
                    CompanionEventPacket(
                        seq = 0L,
                        epochId = "ep1",
                        eventType = CompanionEventType.CONFIG_SYNC,
                        payloadJson = dev.zophop.domain.model.AppJson.encodeToString(withImmichPerm),
                    ),
                    viaRelay = false,
                )
                val deadline = System.currentTimeMillis() + 2_000L
                var saved =
                    container.credentialRepository.getCredentialById(
                        DesktopCompanionClient.COMPANION_SYNCED_IMMICH_CRED_ID,
                    )
                while (saved == null && System.currentTimeMillis() < deadline) {
                    kotlinx.coroutines.delay(25)
                    saved =
                        container.credentialRepository.getCredentialById(
                            DesktopCompanionClient.COMPANION_SYNCED_IMMICH_CRED_ID,
                        )
                }
                assertNotNull(saved)
                assertEquals("https://immich.example.com", saved?.dataMap?.get("serverUrl"))
            } finally {
                container.shutdownAndAwait()
                appDir.deleteRecursively()
            }
        }

    @Test
    fun applyConfigSync_savesAndPurgesSyncedImmichCredential() =
        runBlocking {
            val appDir = Files.createTempDirectory("zophop_immich_sync_test").toFile()
            val container = DesktopAppContainer(appDir)
            try {
                val withImmich =
                    dev.zophop.plugin.p2p.CompanionConfigSyncPayload(
                        primaryPeerId = "phone-1",
                        immichServerUrl = "https://immich.example.com",
                        immichApiKey = "secret-api-key",
                        immichName = "Home Immich",
                        capabilities = listOf(dev.zophop.plugin.p2p.CompanionCapability.CREDENTIALS_VIEW),
                    )
                container.companionClient.applyEvent(
                    CompanionEventPacket(
                        seq = 0L,
                        epochId = "ep1",
                        eventType = CompanionEventType.CONFIG_SYNC,
                        payloadJson = dev.zophop.domain.model.AppJson.encodeToString(withImmich),
                    ),
                    viaRelay = false,
                )
                val deadline = System.currentTimeMillis() + 2_000L
                var saved =
                    container.credentialRepository.getCredentialById(
                        DesktopCompanionClient.COMPANION_SYNCED_IMMICH_CRED_ID,
                    )
                while (saved == null && System.currentTimeMillis() < deadline) {
                    kotlinx.coroutines.delay(25)
                    saved =
                        container.credentialRepository.getCredentialById(
                            DesktopCompanionClient.COMPANION_SYNCED_IMMICH_CRED_ID,
                        )
                }
                assertNotNull(saved)
                assertEquals(dev.zophop.domain.model.CredentialType.IMMICH_AUTH, saved!!.type)
                assertEquals("Home Immich", saved.name)
                assertEquals("https://immich.example.com", saved.dataMap["serverUrl"])
                assertEquals("secret-api-key", saved.dataMap["apiKey"])

                // Removing Immich on Android must purge the synced credential on Desktop
                val cleared =
                    withImmich.copy(
                        immichServerUrl = "",
                        immichApiKey = "",
                        immichName = "",
                    )
                container.companionClient.applyEvent(
                    CompanionEventPacket(
                        seq = 0L,
                        epochId = "ep1",
                        eventType = CompanionEventType.CONFIG_SYNC,
                        payloadJson = dev.zophop.domain.model.AppJson.encodeToString(cleared),
                    ),
                    viaRelay = false,
                )
                val clearDeadline = System.currentTimeMillis() + 2_000L
                while (
                    container.credentialRepository.getCredentialById(
                        DesktopCompanionClient.COMPANION_SYNCED_IMMICH_CRED_ID,
                    ) != null &&
                    System.currentTimeMillis() < clearDeadline
                ) {
                    kotlinx.coroutines.delay(25)
                }
                assertNull(
                    container.credentialRepository.getCredentialById(
                        DesktopCompanionClient.COMPANION_SYNCED_IMMICH_CRED_ID,
                    ),
                )
            } finally {
                container.shutdownAndAwait()
                appDir.deleteRecursively()
            }
        }

    @Test
    fun chunkedFullSnapshot_preservesPeersAndOnlyFinalizesOnLastChunk() =
        runBlocking {
            val appDir = java.io.File.createTempFile("zophop-desk-chunks-", "").also { it.delete(); it.mkdirs() }
            val container = DesktopAppContainer(appDir)
            try {
                val peer =
                    dev.zophop.plugin.p2p.CompanionPeerSummary(
                        peerId = "peer-1",
                        name = "Alice",
                    )
                val msg1 =
                    dev.zophop.plugin.p2p.CompanionMessageSnapshot(
                        id = "m-1",
                        chatId = "p2p:peer-1",
                        chatTitle = "Alice",
                        sender = "Alice",
                        body = "First",
                        timestamp = 100L,
                    )
                val msg2 =
                    dev.zophop.plugin.p2p.CompanionMessageSnapshot(
                        id = "m-2",
                        chatId = "p2p:peer-1",
                        chatTitle = "Alice",
                        sender = "Alice",
                        body = "Second",
                        timestamp = 200L,
                    )
                val chunk1 =
                    dev.zophop.plugin.p2p.CompanionSyncBatch(
                        requestId = "req-chunk",
                        scope = dev.zophop.plugin.p2p.CompanionSyncScope.FULL_SNAPSHOT,
                        epochId = "ep-c",
                        latestSeq = 0L,
                        hasMore = true,
                        nextPageToken = "chunk:1/2",
                        peers = listOf(peer),
                        messages = listOf(msg1),
                    )
                val chunk2 =
                    dev.zophop.plugin.p2p.CompanionSyncBatch(
                        requestId = "req-chunk",
                        scope = dev.zophop.plugin.p2p.CompanionSyncScope.FULL_SNAPSHOT,
                        epochId = "ep-c",
                        latestSeq = 99L,
                        hasMore = false,
                        nextPageToken = "chunk:2/2",
                        peers = emptyList(),
                        messages = listOf(msg2),
                    )

                container.companionClient.applySyncBatch(chunk1, viaRelay = true)
                assertEquals(1, container.companionClient.syncedPeers.value.size)
                assertFalse(container.companionClient.state.value.snapshotDone)
                assertEquals(0L, container.companionClient.state.value.lastSyncedSeq)
                assertEquals(CompanionConnectionStatus.SYNCING, container.companionClient.state.value.status)

                container.companionClient.applySyncBatch(chunk2, viaRelay = true)
                assertEquals(1, container.companionClient.syncedPeers.value.size)
                assertTrue(container.companionClient.state.value.snapshotDone)
                assertEquals(99L, container.companionClient.state.value.lastSyncedSeq)
                assertEquals(CompanionConnectionStatus.CONNECTED_RELAY, container.companionClient.state.value.status)
                assertNotNull(container.chatRepository.getMessageById("m-1"))
                assertNotNull(container.chatRepository.getMessageById("m-2"))
            } finally {
                container.shutdownAndAwait()
                appDir.deleteRecursively()
            }
        }

    @Test
    fun chunkedFullSnapshot_accumulatesHasMoreOlderCountsAcrossChunksAndClearsOnReset() =
        runBlocking {
            val appDir = java.io.File.createTempFile("zophop-desk-counts-", "").also { it.delete(); it.mkdirs() }
            val container = DesktopAppContainer(appDir)
            try {
                val threshold = dev.zophop.plugin.p2p.P2pConstants.COMPANION_INITIAL_MESSAGES_PER_CHAT
                val firstCount = threshold / 2
                val secondCount = threshold - firstCount
                val peer =
                    dev.zophop.plugin.p2p.CompanionPeerSummary(
                        peerId = "peer-1",
                        name = "Alice",
                    )
                val msgs1 =
                    (1..firstCount).map { i ->
                        dev.zophop.plugin.p2p.CompanionMessageSnapshot(
                            id = "c1-$i",
                            chatId = "p2p:peer-1",
                            chatTitle = "Alice",
                            sender = "Alice",
                            body = "msg $i",
                            timestamp = i.toLong(),
                        )
                    }
                val msgs2 =
                    (1..secondCount).map { i ->
                        dev.zophop.plugin.p2p.CompanionMessageSnapshot(
                            id = "c2-$i",
                            chatId = "p2p:peer-1",
                            chatTitle = "Alice",
                            sender = "Alice",
                            body = "msg ${firstCount + i}",
                            timestamp = (firstCount + i).toLong(),
                        )
                    }
                val chunk1 =
                    dev.zophop.plugin.p2p.CompanionSyncBatch(
                        requestId = "req-count",
                        scope = dev.zophop.plugin.p2p.CompanionSyncScope.FULL_SNAPSHOT,
                        epochId = "ep-1",
                        latestSeq = 0L,
                        hasMore = true,
                        nextPageToken = "chunk:1/2",
                        peers = listOf(peer),
                        messages = msgs1,
                    )
                val chunk2 =
                    dev.zophop.plugin.p2p.CompanionSyncBatch(
                        requestId = "req-count",
                        scope = dev.zophop.plugin.p2p.CompanionSyncScope.FULL_SNAPSHOT,
                        epochId = "ep-1",
                        latestSeq = 55L,
                        hasMore = false,
                        nextPageToken = "chunk:2/2",
                        peers = emptyList(),
                        messages = msgs2,
                    )

                container.companionClient.applySyncBatch(chunk1, viaRelay = true)
                assertFalse(container.companionClient.hasMoreOlderByChat.value["p2p:peer-1"] == true)
                assertEquals(firstCount, container.companionClient.pendingSnapshotCountsByChat["p2p:peer-1"])

                container.companionClient.applySyncBatch(chunk2, viaRelay = true)
                assertTrue(container.companionClient.hasMoreOlderByChat.value["p2p:peer-1"] == true)
                assertTrue(container.companionClient.pendingSnapshotCountsByChat.isEmpty())
                assertEquals("", container.companionClient.pendingSnapshotRequestId)

                // Verify clearInMemoryState resets incomplete snapshot buffers
                container.companionClient.applySyncBatch(chunk1.copy(requestId = "req-reset"), viaRelay = true)
                assertTrue(container.companionClient.pendingSnapshotCountsByChat.isNotEmpty())
                assertEquals("req-reset", container.companionClient.pendingSnapshotRequestId)
                container.companionClient.clearInMemoryState()
                assertTrue(container.companionClient.pendingSnapshotCountsByChat.isEmpty())
                assertEquals("", container.companionClient.pendingSnapshotRequestId)
            } finally {
                container.shutdownAndAwait()
                appDir.deleteRecursively()
            }
        }
}
