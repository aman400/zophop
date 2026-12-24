package dev.zophop.ui.p2p

import dev.zophop.plugin.p2p.P2pConstants
import dev.zophop.plugin.p2p.P2pPairingPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionPairingValidationTest {
    private val sampleDesktopUri =
        P2pPairingPayload(
            peerId = "desktop-peer-1",
            deviceName = "Work MacBook",
            pinSha256 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            vpnEndpoint = "https://100.64.0.10:8443",
            lanEndpoint = "https://192.168.1.25:8443",
            port = 8443,
            sharedSecret = "secret123",
            pairingToken = "tok123",
            keyVersion = 1,
            role = P2pConstants.PAIRING_ROLE_PEER,
        ).toQrUri()

    @Test
    fun evaluateCompanionUriValidation_emptyAndInvalid() {
        assertEquals(
            CompanionUriValidation.Empty,
            evaluateCompanionUriValidation("   ", localPeerId = "phone-peer-1"),
        )
        assertEquals(
            CompanionUriValidation.InvalidSyntax,
            evaluateCompanionUriValidation("https://example.com/not-zophop", localPeerId = "phone-peer-1"),
        )
    }

    @Test
    fun evaluateCompanionUriValidation_rejectsSelfDevice() {
        assertEquals(
            CompanionUriValidation.SelfDevice,
            evaluateCompanionUriValidation(sampleDesktopUri, localPeerId = "DESKTOP-PEER-1"),
        )
    }

    @Test
    fun evaluateCompanionUriValidation_acceptsValidDesktopUri() {
        val result = evaluateCompanionUriValidation(sampleDesktopUri, localPeerId = "phone-peer-1")
        assertTrue(result is CompanionUriValidation.Ready)
        val payload = (result as CompanionUriValidation.Ready).payload
        assertEquals("desktop-peer-1", payload.peerId)
        assertEquals("Work MacBook", payload.deviceName)
    }
}
