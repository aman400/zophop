package dev.zophop.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopAppUpdaterTest {
    private val sampleReleaseJson =
        """
        {
          "tag_name": "v4.2.0",
          "name": "ZopHop v4.2.0",
          "body": "Bug fixes and improvements",
          "html_url": "https://github.com/aman400/zophop/releases/tag/v4.2.0",
          "assets": [
            {
              "name": "ZopHop-4.2.0.dmg",
              "browser_download_url": "https://example.com/ZopHop-4.2.0.dmg",
              "size": 12345678
            },
            {
              "name": "ZopHop-4.2.0.msi",
              "browser_download_url": "https://example.com/ZopHop-4.2.0.msi",
              "size": 23456789
            },
            {
              "name": "zophop_4.2.0_amd64.deb",
              "browser_download_url": "https://example.com/zophop_4.2.0_amd64.deb",
              "size": 34567890
            }
          ]
        }
        """.trimIndent()

    @Test
    fun parseLatestRelease_selectsPlatformInstallerAsset() {
        val mac = DesktopAppUpdater.parseLatestRelease(sampleReleaseJson, osName = "Mac OS X")
        assertEquals("4.2.0", mac.versionName)
        assertEquals("ZopHop-4.2.0.dmg", mac.installerFileName)
        assertEquals("https://example.com/ZopHop-4.2.0.dmg", mac.installerDownloadUrl)

        val win = DesktopAppUpdater.parseLatestRelease(sampleReleaseJson, osName = "Windows 11")
        assertEquals("ZopHop-4.2.0.msi", win.installerFileName)

        val linux = DesktopAppUpdater.parseLatestRelease(sampleReleaseJson, osName = "Linux")
        assertEquals("zophop_4.2.0_amd64.deb", linux.installerFileName)

        val unknown = DesktopAppUpdater.parseLatestRelease(sampleReleaseJson, osName = "FreeBSD")
        assertNull(unknown.installerDownloadUrl)
        assertEquals("https://github.com/aman400/zophop/releases/tag/v4.2.0", unknown.htmlUrl)
    }

    @Test
    fun isNewerVersion_comparesSemanticVersionsAndPrerelease() {
        assertTrue(DesktopAppUpdater.isNewerVersion("4.2.0", "4.1.0"))
        assertTrue(DesktopAppUpdater.isNewerVersion("v4.2.1", "4.2.0"))
        assertTrue(DesktopAppUpdater.isNewerVersion("4.2.0", "4.2.0-beta.1"))
        assertFalse(DesktopAppUpdater.isNewerVersion("v4.2.0", "4.2.0"))
        assertFalse(DesktopAppUpdater.isNewerVersion("4.1.9", "4.2.0"))
    }
}
