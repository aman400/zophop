package dev.zophop.p2p

import android.app.Application
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.data.PreconditionEntity
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.PreconditionFailurePolicy
import dev.zophop.domain.model.PreconditionType
import dev.zophop.plugin.p2p.DiscoveredMdnsPeer
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pHealthResponse
import dev.zophop.plugin.p2p.P2pMdnsDiscoveryState
import dev.zophop.plugin.p2p.P2pPairingPayload
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pPingPacketResult
import dev.zophop.plugin.p2p.QrCodeCodec
import dev.zophop.ui.TestApp
import dev.zophop.ui.p2p.AutoRenewPairingSessionEffect
import dev.zophop.ui.p2p.CameraXQrScannerSection
import dev.zophop.ui.p2p.ExpandedQrCodeDialog
import dev.zophop.ui.p2p.ListenerStatusCard
import dev.zophop.ui.p2p.NearbyDiscoverySection
import dev.zophop.ui.p2p.NearbyPeerCard
import dev.zophop.ui.p2p.P2pListenerSettingsCard
import dev.zophop.ui.p2p.P2pMeshDevicesCard
import dev.zophop.ui.p2p.P2pMeshDevicesSummary
import dev.zophop.ui.p2p.P2pPeerDeliveryPolicyBottomSheet
import dev.zophop.ui.p2p.P2pPingTerminalDialog
import dev.zophop.ui.p2p.PAIRING_MODE_CONNECT
import dev.zophop.ui.p2p.PAIRING_MODE_MY_QR
import dev.zophop.ui.p2p.PairingModeToggleBar
import dev.zophop.ui.p2p.PairingQrPreviewCard
import dev.zophop.ui.p2p.PairingSuccessContent
import dev.zophop.ui.p2p.ParsedQrValidationBanner
import dev.zophop.ui.p2p.QrAndLinkSection
import dev.zophop.ui.p2p.QrCodeBitmapHelper
import dev.zophop.ui.p2p.QrUriValidation
import dev.zophop.ui.p2p.evaluateQrUriValidation
import dev.zophop.ui.p2p.filterNearbyPeers
import dev.zophop.ui.p2p.partitionNearbyPeers
import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.nio.ByteBuffer

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], application = TestApp::class)
class P2pUiAndBitmapTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun testExtractTightlyPackedYPlaneHandlesRowStridePadding() {
        val width = 4
        val height = 3
        val rowStride = 6
        val padded =
            byteArrayOf(
                1, 2, 3, 4, 99, 99,
                5, 6, 7, 8, 99, 99,
                9, 10, 11, 12, 99, 99,
            )
        val buffer = ByteBuffer.wrap(padded)
        val packed =
            QrCodeBitmapHelper.extractTightlyPackedYPlane(
                buffer = buffer,
                rowStride = rowStride,
                pixelStride = 1,
                width = width,
                height = height,
            )
        assertArrayEquals(
            byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12),
            packed,
        )
    }

    @Test
    fun testGenerateQrBitmapProducesValidImageBitmap() {
        ApplicationProvider.getApplicationContext<Application>()
        val uri =
            P2pPairingPayload(
                peerId = "peer1234",
                deviceName = "Pixel",
                pinSha256 = "sha256/abc=",
                vpnEndpoint = "https://100.64.0.1:8443",
                sharedSecret = "secret123",
            ).toQrUri()
        val img = QrCodeBitmapHelper.generateQrBitmap(uri, 256)
        assertNotNull(img)
        assertNotNull(QrCodeCodec.encodeMatrix(uri, 256))
    }

    @Test
    fun testCameraXQrScannerShowsPermissionCardWhenPermissionNotGranted() {
        composeTestRule.setContent {
            CameraXQrScannerSection(
                onQrCodeDetected = {},
            )
        }
        composeTestRule.onNodeWithText("Camera Permission Required for QR Scanning").assertIsDisplayed()
        composeTestRule.onNodeWithText("Allow Camera").assertIsDisplayed()
    }

    @Test
    fun testP2pListenerSettingsCardInteractions() {
        var selectedMode = P2pConstants.MODE_VPN_AND_LAN
        var pairClicked = false
        composeTestRule.setContent {
            P2pListenerSettingsCard(
                p2pEnabled = true,
                listenPort = 8443,
                networkMode = selectedMode,
                serverStatus =
                    P2pServerStatus(
                        isRunning = true,
                        port = 8443,
                        peerId = "peer-local-1",
                        deviceName = "Pixel",
                        pinSha256 = "sha256/pin",
                        keyVersion = 2,
                        networkMode = selectedMode,
                        vpnEndpoint = "https://100.64.0.10:8443",
                        lanEndpoint = "https://192.168.1.20:8443",
                    ),
                onToggleEnabled = {},
                onApplyPort = {},
                onSelectNetworkMode = { selectedMode = it },
                onRefreshEndpoints = {},
                onOpenPairing = { pairClicked = true },
                onRotateDeviceCert = {},
            )
        }

        composeTestRule.onNodeWithText("Peer-to-Peer (P2P) Mesh Listener").assertIsDisplayed()
        composeTestRule.onNodeWithText("Strict VPN-Only").performClick()
        assertEquals(P2pConstants.MODE_VPN_ONLY, selectedMode)

        composeTestRule.onNodeWithText("Pair Device").performClick()
        assertEquals(true, pairClicked)
    }

    @Test
    fun testP2pPingTerminalDialogComputesPacketTransferAndLoss() {
        val peer =
            P2pPeerConfig(
                credentialId = "cred-1",
                name = "Desk Pixel",
                peerId = "abcdef1234567890",
                deviceName = "Pixel 9",
                primaryEndpoint = "https://100.64.0.2:8443",
                keyVersion = 2,
            )
        composeTestRule.setContent {
            P2pPingTerminalDialog(
                peer = peer,
                serverStatus = P2pServerStatus(isRunning = true, port = 8443),
                createPingClient = { OkHttpClient() },
                onSendPacket = { _, seq, _ ->
                    if (seq == 3) {
                        P2pPingPacketResult(
                            sequence = seq,
                            isSuccess = false,
                            endpointUsed = "https://100.64.0.2:8443",
                            latencyMs = 100L,
                            errorReason = "timeout",
                        )
                    } else {
                        P2pPingPacketResult(
                            sequence = seq,
                            isSuccess = true,
                            endpointUsed = "https://100.64.0.2:8443",
                            latencyMs = 20L,
                            payloadBytes = 94,
                            health =
                                P2pHealthResponse(
                                    peerId = peer.peerId,
                                    deviceName = "Pixel 9",
                                    keyVersion = 2,
                                    networkMode = P2pConstants.MODE_VPN_AND_LAN,
                                ),
                        )
                    }
                },
                onDismiss = {},
            )
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                composeTestRule.onNodeWithText("5 packets transmitted, 4 received, 20% packet loss").assertExists()
                true
            }.getOrDefault(false)
        }
        composeTestRule.onNodeWithText("20%").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("rtt min/avg/max = 20/20/20 ms").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun testP2pMeshDevicesCardDisplaysMergedLocalIdentityAndActions() {
        var pairClicked = false
        var showQrClicked = false
        var rotateClicked = false
        composeTestRule.setContent {
            P2pMeshDevicesCard(
                summary =
                    P2pMeshDevicesSummary(
                        peerId = "local-peer-xyz",
                        keyVersion = 3,
                        isListenerRunning = true,
                        listenPort = 8443,
                        vpnEndpoint = "https://100.64.0.5:8443",
                        pairedPeerCount = 1,
                    ),
                onPairDevice = { pairClicked = true },
                onShowMyQr = { showQrClicked = true },
                onRotateLocalCert = { rotateClicked = true },
            )
        }

        composeTestRule.onNodeWithText("P2P Mesh Devices").assertIsDisplayed()
        composeTestRule.onNodeWithText("1 paired peer • SPKI-pinned mesh").assertIsDisplayed()
        composeTestRule.onNodeWithText("This Device • TLS Key v3").assertDoesNotExist()
        composeTestRule.onNodeWithText("Peer ID: local-peer-xyz").assertDoesNotExist()

        composeTestRule.onNodeWithText("Pair P2P").performClick()
        assertEquals(true, pairClicked)

        composeTestRule.onNodeWithContentDescription("Expand P2P mesh devices").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("This Device • TLS Key v3").assertIsDisplayed()
        composeTestRule.onNodeWithText("Peer ID: local-peer-xyz").assertIsDisplayed()
        composeTestRule.onNodeWithText("Active :8443").assertIsDisplayed()

        composeTestRule.onNodeWithText("Show My QR").performClick()
        composeTestRule.onNodeWithText("Rotate Cert").performClick()

        assertEquals(true, showQrClicked)
        assertEquals(true, rotateClicked)

        composeTestRule.onNodeWithContentDescription("Collapse P2P mesh devices").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("This Device • TLS Key v3").assertDoesNotExist()
    }

    @Test
    fun testPairingModeToggleBarSwitchesBetweenConnectAndMyQr() {
        var currentMode = PAIRING_MODE_CONNECT
        composeTestRule.setContent {
            val modeState = androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(PAIRING_MODE_CONNECT) }
            PairingModeToggleBar(
                selectedMode = modeState.intValue,
                onSelectMode = {
                    currentMode = it
                    modeState.intValue = it
                },
            )
        }

        composeTestRule.onNodeWithText("Connect").assertIsDisplayed()
        composeTestRule.onNodeWithText("My QR & PIN").assertIsDisplayed()
        composeTestRule.onNodeWithText("My QR & PIN").performClick()
        assertEquals(PAIRING_MODE_MY_QR, currentMode)

        composeTestRule.onNodeWithText("Connect").performClick()
        assertEquals(PAIRING_MODE_CONNECT, currentMode)
    }

    @Test
    fun testEvaluateQrUriValidationBlocksDuplicatesAndSelfPair() {
        val pairedCred =
            Credential(
                id = "cred-peer-1",
                name = "Desk Tablet",
                type = CredentialType.P2P_PEER,
                dataMap = mapOf("peerId" to "PEER-ABC-123"),
            )
        val pairedMap = mapOf("peer-abc-123" to pairedCred)

        val duplicatePayload =
            P2pPairingPayload(
                peerId = "peer-abc-123",
                deviceName = "Tab S9",
                pinSha256 = "sha256/abc=",
                sharedSecret = "sec-1",
            )
        val selfPayload =
            P2pPairingPayload(
                peerId = "local-device-id",
                deviceName = "My Phone",
                pinSha256 = "sha256/def=",
                sharedSecret = "sec-2",
            )
        val freshPayload =
            P2pPairingPayload(
                peerId = "brand-new-peer",
                deviceName = "Work Pixel",
                pinSha256 = "sha256/ghi=",
                vpnEndpoint = "https://100.64.0.9:8443",
                sharedSecret = "sec-3",
            )

        val dupResult =
            evaluateQrUriValidation(
                rawUri = duplicatePayload.toQrUri(),
                localPeerId = "local-device-id",
                pairedByPeerId = pairedMap,
                targetRepairCredentialId = null,
            )
        assertTrue(dupResult is QrUriValidation.DuplicateBlocked)

        val crossRepairResult =
            evaluateQrUriValidation(
                rawUri = duplicatePayload.toQrUri(),
                localPeerId = "local-device-id",
                pairedByPeerId = pairedMap,
                targetRepairCredentialId = "other-cred-id",
            )
        assertTrue(crossRepairResult is QrUriValidation.DuplicateBlocked)
        assertTrue((crossRepairResult as QrUriValidation.DuplicateBlocked).isCrossCredentialRepair)

        val sameRepairResult =
            evaluateQrUriValidation(
                rawUri = duplicatePayload.toQrUri(),
                localPeerId = "local-device-id",
                pairedByPeerId = pairedMap,
                targetRepairCredentialId = "cred-peer-1",
            )
        assertTrue(sameRepairResult is QrUriValidation.Ready)

        val selfResult =
            evaluateQrUriValidation(
                rawUri = selfPayload.toQrUri(),
                localPeerId = "LOCAL-DEVICE-ID",
                pairedByPeerId = pairedMap,
                targetRepairCredentialId = null,
            )
        assertTrue(selfResult is QrUriValidation.SelfDevice)

        val freshResult =
            evaluateQrUriValidation(
                rawUri = freshPayload.toQrUri(),
                localPeerId = "local-device-id",
                pairedByPeerId = pairedMap,
                targetRepairCredentialId = null,
            )
        assertTrue(freshResult is QrUriValidation.Ready)

        composeTestRule.setContent {
            androidx.compose.foundation.layout.Column {
                ParsedQrValidationBanner(validation = dupResult)
                ParsedQrValidationBanner(validation = freshResult)
            }
        }
        composeTestRule
            .onNodeWithText("'Desk Tablet' is already paired. Duplicate pairing is disabled — use Re-pair QR in Vault if needed.")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Ready to pair: Work Pixel").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun testNearbyPeerCardBlocksDuplicateAndSupportsInlinePinEntry() {
        val knownPeer =
            DiscoveredMdnsPeer(
                serviceName = "ZopHop-known",
                peerId = "peer-known-1",
                deviceName = "Tablet",
                host = "192.168.1.20",
                port = 8443,
                pinSha256 = "sha256/pin1=",
                vpnEndpoint = "",
                lanEndpoint = "https://192.168.1.20:8443",
            )
        val freshPeer =
            DiscoveredMdnsPeer(
                serviceName = "ZopHop-fresh",
                peerId = "peer-fresh-2",
                deviceName = "Pixel 9",
                host = "192.168.1.30",
                port = 8443,
                pinSha256 = "sha256/pin2=",
                vpnEndpoint = "https://100.64.0.8:8443",
                lanEndpoint = "https://192.168.1.30:8443",
            )
        var refreshClicked = false
        var confirmedPin = ""

        composeTestRule.setContent {
            val pinState = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
            val expandedState = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            androidx.compose.foundation.layout.Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                NearbyPeerCard(
                    peer = knownPeer,
                    existingCredentialName = "Tablet",
                    isDuplicateBlocked = true,
                    isRepairTarget = false,
                    isPinExpanded = false,
                    pinInput = "",
                    aliasInput = "",
                    isRefreshing = false,
                    rowFeedback = "Updated: https://192.168.1.20:8443",
                    isWorking = false,
                    onSelectForPin = {},
                    onCancelPin = {},
                    onPinInputChange = {},
                    onAliasInputChange = {},
                    onConfirmPin = {},
                    onRefreshKnownPeer = { refreshClicked = true },
                )
                NearbyPeerCard(
                    peer = freshPeer,
                    existingCredentialName = null,
                    isDuplicateBlocked = false,
                    isRepairTarget = false,
                    isPinExpanded = expandedState.value,
                    pinInput = pinState.value,
                    aliasInput = freshPeer.deviceName,
                    isRefreshing = false,
                    rowFeedback = null,
                    isWorking = false,
                    onSelectForPin = { expandedState.value = true },
                    onCancelPin = { expandedState.value = false },
                    onPinInputChange = { pinState.value = it },
                    onAliasInputChange = {},
                    onConfirmPin = { confirmedPin = pinState.value },
                    onRefreshKnownPeer = {},
                )
            }
        }

        composeTestRule.onNodeWithText("Already Paired").assertIsDisplayed()
        composeTestRule.onNodeWithText("Updated: https://192.168.1.20:8443").assertIsDisplayed()
        composeTestRule.onNodeWithText("Refresh IP").performClick()
        assertEquals(true, refreshClicked)

        composeTestRule.onNodeWithText("Pair PIN").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("6-Digit PIN shown on Pixel 9").performScrollTo().performTextInput("654321")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Connect & Pair").performScrollTo().performClick()
        assertEquals("654321", confirmedPin)
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun testListenerStatusCardAndPairingSuccessContent() {
        var retryClicked = false
        var doneClicked = false
        var anotherClicked = false
        val pairedPeer =
            P2pPeerConfig(
                credentialId = "cred-9",
                name = "Office Pixel",
                peerId = "peer-office-9",
                deviceName = "Pixel 9",
                primaryEndpoint = "https://100.64.0.9:8443",
                pinSha256 = "sha256/verifiedpin123=",
            )

        composeTestRule.setContent {
            androidx.compose.foundation.layout.Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                ListenerStatusCard(
                    serverStatus =
                        P2pServerStatus(
                            isRunning = false,
                            port = 8443,
                            lastError = "Address already in use",
                        ),
                    isRetryingListener = false,
                    onRetryListener = { retryClicked = true },
                )
                PairingSuccessContent(
                    peer = pairedPeer,
                    isRepair = false,
                    onDone = { doneClicked = true },
                    onPairAnother = { anotherClicked = true },
                )
            }
        }

        composeTestRule.onNodeWithText("P2P Listener Inactive").assertIsDisplayed()
        composeTestRule.onNodeWithText("Retry Listener").performClick()
        assertEquals(true, retryClicked)

        composeTestRule.onNodeWithText("Device Paired!").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Office Pixel is now verified with SPKI-pinned TLS.").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Done").performScrollTo().performClick()
        composeTestRule.onNodeWithText("Pair Another Device").performScrollTo().performClick()
        assertEquals(true, doneClicked)
        assertEquals(true, anotherClicked)
    }

    @Test
    fun testAutoRenewPairingSessionEffectRenewsPinOnExpiry() {
        val initialPayload =
            P2pPairingPayload(
                peerId = "peer-local",
                deviceName = "Pixel",
                pinSha256 = "sha256/abc=",
                pairingToken = "token-1",
                sharedSecret = "secret-1",
            )
        var currentSession =
            ActivePairingSession(
                payload = initialPayload,
                shortPinCode = "111222",
                expiresAtMs = System.currentTimeMillis() + 80L,
            )
        var renewCount = 0

        composeTestRule.setContent {
            val sessionState = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<ActivePairingSession?>(currentSession) }
            AutoRenewPairingSessionEffect(
                session = sessionState.value,
                isActiveTab = true,
                onRenew = {
                    renewCount++
                    ActivePairingSession(
                        payload = initialPayload.copy(pairingToken = "token-2"),
                        shortPinCode = "333444",
                        expiresAtMs = System.currentTimeMillis() + 60_000L,
                    )
                },
                onSessionUpdated = {
                    currentSession = it
                    sessionState.value = it
                },
            )
        }

        composeTestRule.waitUntil(timeoutMillis = 3_000L) {
            renewCount >= 1 && currentSession.shortPinCode == "333444"
        }

        assertEquals(1, renewCount)
        assertEquals("333444", currentSession.shortPinCode)
        assertEquals("token-2", currentSession.payload.pairingToken)
    }

    @Test
    fun testPairingQrCardExpandsAndZoomsInDialog() {
        val uri =
            P2pPairingPayload(
                peerId = "peer1234",
                deviceName = "Pixel 9",
                pinSha256 = "sha256/abc=",
                vpnEndpoint = "https://100.64.0.1:8443",
                sharedSecret = "secret123",
            ).toQrUri()
        val bitmap = QrCodeBitmapHelper.generateQrBitmap(uri, 256)!!

        composeTestRule.setContent {
            val expanded = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            PairingQrPreviewCard(
                qrBitmap = bitmap,
                onExpandClick = { expanded.value = true },
            )
            if (expanded.value) {
                ExpandedQrCodeDialog(
                    qrBitmap = bitmap,
                    deviceName = "Pixel 9",
                    remainingSec = 120L,
                    onDismiss = { expanded.value = false },
                )
            }
        }

        composeTestRule.onNodeWithText("Tap QR to expand & zoom").assertIsDisplayed()
        composeTestRule.onNodeWithTag("pairing_qr_card").performClick()

        composeTestRule.onNodeWithTag("expanded_qr_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("100%").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Zoom in QR").performClick()
        composeTestRule.onNodeWithText("150%").assertIsDisplayed()
        composeTestRule.onNodeWithText("150%").performClick()
        composeTestRule.onNodeWithText("100%").assertIsDisplayed()

        composeTestRule.onNodeWithContentDescription("Close expanded QR").performClick()
        composeTestRule.onNodeWithTag("expanded_qr_dialog").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun testP2pPeerDeliveryPolicyBottomSheetCustomizesResetsAndSavesRules() {
        val peer =
            P2pPeerConfig(
                credentialId = "cred-1",
                name = "Work Pixel",
                peerId = "peer-work-1",
                deviceName = "Pixel 9 Pro",
            )
        val preconditions =
            listOf(
                PreconditionEntity(
                    id = "prec-vpn",
                    name = "Tailscale Tunnel",
                    type = PreconditionType.VPN_CHECK.name,
                    onFailureAction = PreconditionFailurePolicy.QUEUE,
                ),
            )
        var savedVpn: Boolean? = null
        var savedHealth: Boolean? = null
        var savedPreconditions: List<String> = emptyList()
        var savedRetries: Int? = null
        var saveCount = 0

        composeTestRule.setContent {
            P2pPeerDeliveryPolicyBottomSheet(
                peer = peer,
                globalRequireVpn = false,
                globalRequireHealthCheck = true,
                globalPreconditionIds = emptyList(),
                globalMaxAutoRetries = 5,
                availablePreconditions = preconditions,
                onDismiss = {},
                onSave = { vpn, health, precIds, retries ->
                    savedVpn = vpn
                    savedHealth = health
                    savedPreconditions = precIds
                    savedRetries = retries
                    saveCount++
                },
            )
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Queue & Precondition Rules").assertIsDisplayed()
        composeTestRule.onNodeWithText("Work Pixel").assertIsDisplayed()
        composeTestRule.onNodeWithText("Network Path").assertIsDisplayed()
        composeTestRule.onNodeWithText("Reachability Check").assertIsDisplayed()
        composeTestRule.onNodeWithText("Auto-Retry Attempts").assertIsDisplayed()
        composeTestRule.onNodeWithText("Reset").assertDoesNotExist()

        listOf("VPN Only", "Send Directly", "3x", "Tailscale Tunnel").forEach { label ->
            val node = composeTestRule.onNodeWithText(label)
            runCatching { node.performScrollTo() }
            node.assertIsDisplayed()
            node.performClick()
            composeTestRule.waitForIdle()
        }

        composeTestRule.onNodeWithText("Reset").assertIsDisplayed()
        composeTestRule.onNodeWithText("1 custom").let { node ->
            runCatching { node.performScrollTo() }
            node.assertIsDisplayed()
        }

        composeTestRule.onNodeWithText("Save Rules").performClick()
        assertEquals(1, saveCount)
        assertEquals(true, savedVpn)
        assertEquals(false, savedHealth)
        assertEquals(listOf("prec-vpn"), savedPreconditions)
        assertEquals(3, savedRetries)

        composeTestRule.onNodeWithText("Reset").performClick()
        composeTestRule.onNodeWithText("Reset").assertDoesNotExist()
        composeTestRule.onNodeWithText("Save Rules").performClick()
        assertEquals(2, saveCount)
        assertNull(savedVpn)
        assertNull(savedHealth)
        assertEquals(emptyList<String>(), savedPreconditions)
        assertNull(savedRetries)
    }

    @Test
    fun testPartitionAndFilterNearbyPeersHidesPairedAndSupportsSearch() {
        val pairedCred =
            Credential(
                id = "cred-1",
                name = "Saved Tablet",
                type = CredentialType.P2P_PEER,
                dataMap = mapOf("peerId" to "peer-paired-1", "deviceName" to "Galaxy Tab"),
            )
        val repairCred =
            Credential(
                id = "cred-repair",
                name = "Repair Phone",
                type = CredentialType.P2P_PEER,
                dataMap = mapOf("peerId" to "peer-repair-2", "deviceName" to "Pixel 8"),
            )
        val peers =
            listOf(
                DiscoveredMdnsPeer(
                    serviceName = "s1",
                    peerId = "peer-paired-1",
                    deviceName = "Galaxy Tab",
                    host = "192.168.1.10",
                    port = 8443,
                    pinSha256 = "sha256/1=",
                    vpnEndpoint = "",
                    lanEndpoint = "https://192.168.1.10:8443",
                ),
                DiscoveredMdnsPeer(
                    serviceName = "s2",
                    peerId = "peer-z-new",
                    deviceName = "Zeta Laptop",
                    host = "192.168.1.11",
                    port = 8443,
                    pinSha256 = "sha256/2=",
                    vpnEndpoint = "",
                    lanEndpoint = "https://192.168.1.11:8443",
                ),
                DiscoveredMdnsPeer(
                    serviceName = "s3",
                    peerId = "peer-repair-2",
                    deviceName = "Pixel 8",
                    host = "192.168.1.12",
                    port = 8443,
                    pinSha256 = "sha256/3=",
                    vpnEndpoint = "",
                    lanEndpoint = "https://192.168.1.12:8443",
                ),
                DiscoveredMdnsPeer(
                    serviceName = "s4",
                    peerId = "peer-a-new",
                    deviceName = "Alpha Phone",
                    host = "192.168.1.13",
                    port = 8443,
                    pinSha256 = "sha256/4=",
                    vpnEndpoint = "",
                    lanEndpoint = "https://192.168.1.13:8443",
                ),
                DiscoveredMdnsPeer(
                    serviceName = "s4-dup",
                    peerId = "PEER-A-NEW",
                    deviceName = "Alpha Phone",
                    host = "192.168.1.13",
                    port = 8443,
                    pinSha256 = "sha256/4=",
                    vpnEndpoint = "",
                    lanEndpoint = "https://192.168.1.13:8443",
                ),
            )
        val pairedMap = mapOf("peer-paired-1" to pairedCred, "peer-repair-2" to repairCred)
        val partitioned =
            partitionNearbyPeers(
                discoveredPeers = peers,
                pairedByPeerId = pairedMap,
                targetRepairCredentialId = "cred-repair",
            )

        assertEquals(listOf("peer-repair-2", "peer-a-new", "peer-z-new"), partitioned.availablePeers.map { it.peer.peerId })
        assertEquals(listOf("peer-paired-1"), partitioned.alreadyPairedPeers.map { it.peer.peerId })

        val filteredByIp = filterNearbyPeers(partitioned.availablePeers, "192.168.1.11")
        assertEquals(listOf("peer-z-new"), filteredByIp.map { it.peer.peerId })

        val filteredByName = filterNearbyPeers(partitioned.availablePeers, "alpha")
        assertEquals(listOf("peer-a-new"), filteredByName.map { it.peer.peerId })
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun testNearbyDiscoverySectionHidesPairedByDefaultAndHandlesManyDevices() {
        val pairedCred =
            Credential(
                id = "cred-paired",
                name = "Saved Desktop",
                type = CredentialType.P2P_PEER,
                dataMap = mapOf("peerId" to "peer-saved-0", "deviceName" to "Saved Desktop"),
            )
        val discovered =
            listOf(
                DiscoveredMdnsPeer(
                    serviceName = "s0",
                    peerId = "peer-saved-0",
                    deviceName = "Saved Desktop",
                    host = "192.168.1.100",
                    port = 8443,
                    pinSha256 = "sha256/0=",
                    vpnEndpoint = "",
                    lanEndpoint = "https://192.168.1.100:8443",
                ),
            ) +
                (1..5).map { idx ->
                    DiscoveredMdnsPeer(
                        serviceName = "s$idx",
                        peerId = "peer-new-$idx",
                        deviceName = "Device $idx",
                        host = "192.168.1.${100 + idx}",
                        port = 8443,
                        pinSha256 = "sha256/$idx=",
                        vpnEndpoint = "",
                        lanEndpoint = "https://192.168.1.${100 + idx}:8443",
                    )
                }

        composeTestRule.setContent {
            val showAlreadyPaired = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            val query = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
            NearbyDiscoverySection(
                discoveredPeers = discovered,
                discoveryState = P2pMdnsDiscoveryState(isDiscovering = true),
                pairedByPeerId = mapOf("peer-saved-0" to pairedCred),
                targetRepairCredentialId = null,
                showAlreadyPaired = showAlreadyPaired.value,
                peerSearchQuery = query.value,
                selectedPeerForPin = null,
                pinInput = "",
                aliasInput = "",
                refreshingPeerId = null,
                peerRowFeedback = null,
                isWorking = false,
                onRescanMdns = {},
                onToggleShowAlreadyPaired = { showAlreadyPaired.value = !showAlreadyPaired.value },
                onPeerSearchQueryChange = { query.value = it },
                onSelectPeerForPin = {},
                onCancelPin = {},
                onPinInputChange = {},
                onAliasInputChange = {},
                onConfirmPin = {},
                onRefreshKnownPeer = {},
            )
        }

        composeTestRule.onNodeWithText("Nearby Devices (5 new)").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nearby_peers_lazy_list").assertIsDisplayed()
        composeTestRule.onNodeWithText("Saved Desktop").assertDoesNotExist()
        composeTestRule.onNodeWithText("Show 1 already paired").assertIsDisplayed()

        composeTestRule.onNodeWithText("Show 1 already paired").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Hide 1 already paired").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nearby_peers_search_field").performTextInput("192.168.1.100")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Saved Desktop").assertIsDisplayed()
        composeTestRule.onNodeWithText("Already Paired").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp")
    fun testQrAndLinkSectionOpensCameraOnDemand() {
        composeTestRule.setContent {
            val showCamera = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            QrAndLinkSection(
                showCameraScanner = showCamera.value,
                isCameraPaused = false,
                scannerResetKey = 0,
                manualUri = "",
                uriValidation = QrUriValidation.Empty,
                customAlias = "",
                allowOfflineSave = false,
                isWorking = false,
                onToggleCamera = { showCamera.value = !showCamera.value },
                onQrDetected = {},
                onInvalidQrDetected = {},
                onScanAgain = {},
                onManualUriChange = {},
                onPasteUri = {},
                onCustomAliasChange = {},
                onAllowOfflineChange = {},
                onSubmitQr = {},
            )
        }

        composeTestRule.onNodeWithText("Scan QR Code").assertIsDisplayed()
        composeTestRule.onNodeWithText("Paste Link").assertIsDisplayed()
        composeTestRule.onNodeWithTag("camera_permission_card").assertDoesNotExist()

        composeTestRule.onNodeWithText("Scan QR Code").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Close Camera").assertIsDisplayed()
        composeTestRule.onNodeWithTag("camera_permission_card").assertIsDisplayed()

        composeTestRule.onNodeWithText("Close Camera").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Scan QR Code").assertIsDisplayed()
        composeTestRule.onNodeWithTag("camera_permission_card").assertDoesNotExist()
    }
}
