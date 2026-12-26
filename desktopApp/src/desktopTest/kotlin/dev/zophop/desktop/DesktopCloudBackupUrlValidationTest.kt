package dev.zophop.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DesktopCloudBackupUrlValidationTest {
    @Test
    fun resolveTargetUrl_respectsAllowInsecurePrivateHttpForTailscaleAndLan() {
        val strictClient = DesktopCloudBackupClient(allowInsecurePrivateHttp = { false })
        val privateHttpClient = DesktopCloudBackupClient(allowInsecurePrivateHttp = { true })

        val serverUrl = "http://localhost:8081"
        val tailscalePresigned =
            DesktopPresignedTarget(
                key = "config/abc.enc",
                url = "http://100.64.0.13:9000/zophop-backups/config/abc.enc?X-Amz-Signature=deadbeef",
                useRawPath = false,
            )
        val lanPresigned =
            DesktopPresignedTarget(
                key = "config/abc.enc",
                url = "http://192.168.1.25:9000/zophop-backups/config/abc.enc?X-Amz-Signature=deadbeef",
                useRawPath = false,
            )
        val publicHttpPresigned =
            DesktopPresignedTarget(
                key = "config/abc.enc",
                url = "http://example.com/zophop-backups/config/abc.enc",
                useRawPath = false,
            )
        val metadataPresigned =
            DesktopPresignedTarget(
                key = "config/abc.enc",
                url = "http://169.254.169.254/latest/meta-data/",
                useRawPath = false,
            )
        val httpsPresigned =
            DesktopPresignedTarget(
                key = "config/abc.enc",
                url = "https://backups.example.com/zophop-backups/config/abc.enc?X-Amz-Signature=deadbeef",
                useRawPath = false,
            )

        // Loopback server + HTTPS target always work
        assertEquals("http://localhost:8081", strictClient.normalizeServerUrl(serverUrl))
        assertEquals(httpsPresigned.url, strictClient.resolveTargetUrl(serverUrl, httpsPresigned))

        // Tailscale/LAN HTTP rejected when flag is off, allowed when flag is on
        assertThrows(IllegalArgumentException::class.java) {
            strictClient.resolveTargetUrl(serverUrl, tailscalePresigned)
        }
        assertThrows(IllegalArgumentException::class.java) {
            strictClient.resolveTargetUrl(serverUrl, lanPresigned)
        }
        assertEquals(tailscalePresigned.url, privateHttpClient.resolveTargetUrl(serverUrl, tailscalePresigned))
        assertEquals(lanPresigned.url, privateHttpClient.resolveTargetUrl(serverUrl, lanPresigned))

        // Public cleartext HTTP & cloud metadata always rejected
        assertThrows(IllegalArgumentException::class.java) {
            privateHttpClient.resolveTargetUrl(serverUrl, publicHttpPresigned)
        }
        assertThrows(IllegalArgumentException::class.java) {
            privateHttpClient.resolveTargetUrl(serverUrl, metadataPresigned)
        }
    }
}
