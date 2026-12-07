package dev.zophop.p2p

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.data.PreconditionEntity
import dev.zophop.domain.model.PreconditionFailurePolicy
import dev.zophop.domain.model.PreconditionType
import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pHealthResponse
import dev.zophop.plugin.p2p.P2pPairingPayload
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pPingPacketResult
import dev.zophop.plugin.p2p.QrCodeCodec
import dev.zophop.ui.TestApp
import dev.zophop.ui.p2p.AutoRenewPairingSessionEffect
import dev.zophop.ui.p2p.CameraXQrScannerSection
import dev.zophop.ui.p2p.ExpandedQrCodeDialog
import dev.zophop.ui.p2p.P2pListenerSettingsCard
import dev.zophop.ui.p2p.P2pMeshDevicesCard
import dev.zophop.ui.p2p.P2pMeshDevicesSummary
import dev.zophop.ui.p2p.P2pPeerDeliveryPolicyBottomSheet
import dev.zophop.ui.p2p.P2pPingTerminalDialog
import dev.zophop.ui.p2p.PairingBottomBarState
import dev.zophop.ui.p2p.PairingQrPreviewCard
import dev.zophop.ui.p2p.PairingSheetBottomBar
import dev.zophop.ui.p2p.QrCodeBitmapHelper
import okhttp3.OkHttpClient
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
    fun testPairingSheetBottomBarRendersStickyActionsPerTab() {
        var copyClicked = false
        var regenerateClicked = false
        var submitQrClicked = false
        var rescanClicked = false
        var confirmPinClicked = false

        composeTestRule.setContent {
            androidx.compose.foundation.layout.Column {
                PairingSheetBottomBar(
                    state =
                        PairingBottomBarState(
                            selectedTab = 0,
                            hasSession = true,
                            canSubmitQr = false,
                            hasSelectedPinPeer = false,
                            canConfirmPin = false,
                            isWorking = false,
                        ),
                    onCopyUri = { copyClicked = true },
                    onRegenerateQr = { regenerateClicked = true },
                    onSubmitQr = {},
                    onRescanMdns = {},
                    onCancelPin = {},
                    onConfirmPin = {},
                )
                PairingSheetBottomBar(
                    state =
                        PairingBottomBarState(
                            selectedTab = 1,
                            hasSession = false,
                            canSubmitQr = true,
                            hasSelectedPinPeer = false,
                            canConfirmPin = false,
                            isWorking = false,
                        ),
                    onCopyUri = {},
                    onRegenerateQr = {},
                    onSubmitQr = { submitQrClicked = true },
                    onRescanMdns = {},
                    onCancelPin = {},
                    onConfirmPin = {},
                )
                PairingSheetBottomBar(
                    state =
                        PairingBottomBarState(
                            selectedTab = 2,
                            hasSession = false,
                            canSubmitQr = false,
                            hasSelectedPinPeer = false,
                            canConfirmPin = false,
                            isWorking = false,
                        ),
                    onCopyUri = {},
                    onRegenerateQr = {},
                    onSubmitQr = {},
                    onRescanMdns = { rescanClicked = true },
                    onCancelPin = {},
                    onConfirmPin = {},
                )
                PairingSheetBottomBar(
                    state =
                        PairingBottomBarState(
                            selectedTab = 2,
                            hasSession = false,
                            canSubmitQr = false,
                            hasSelectedPinPeer = true,
                            canConfirmPin = true,
                            isWorking = false,
                        ),
                    onCopyUri = {},
                    onRegenerateQr = {},
                    onSubmitQr = {},
                    onRescanMdns = {},
                    onCancelPin = {},
                    onConfirmPin = { confirmPinClicked = true },
                )
            }
        }

        composeTestRule.onNodeWithText("Copy URI").performClick()
        composeTestRule.onNodeWithText("Regenerate").performClick()
        composeTestRule.onNodeWithText("Pair via Scanned / Pasted QR").performClick()
        composeTestRule.onNodeWithText("Rescan Nearby Peers").performClick()
        composeTestRule.onNodeWithText("Confirm Pair").performClick()

        assertEquals(true, copyClicked)
        assertEquals(true, regenerateClicked)
        assertEquals(true, submitQrClicked)
        assertEquals(true, rescanClicked)
        assertEquals(true, confirmPinClicked)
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
}
