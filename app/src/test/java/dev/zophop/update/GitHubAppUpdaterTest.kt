package dev.zophop.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubAppUpdaterTest {
    @Test
    fun isNewerVersion_comparesSemverCorrectly() {
        assertTrue(GitHubAppUpdater.isNewerVersion("v3.12.0", "3.11.0"))
        assertTrue(GitHubAppUpdater.isNewerVersion("3.11.1", "3.11.0"))
        assertTrue(GitHubAppUpdater.isNewerVersion("4.0.0", "3.99.99"))
        assertFalse(GitHubAppUpdater.isNewerVersion("v3.11.0", "3.11.0"))
        assertFalse(GitHubAppUpdater.isNewerVersion("3.10.9", "3.11.0"))
    }

    @Test
    fun parseLatestRelease_extractsApkAssetAndMetadata() {
        val json =
            """
            {
              "tag_name": "v3.12.0",
              "name": "ZopHop v3.12.0",
              "body": "Bug fixes and improvements",
              "html_url": "https://github.com/aman400/zophop/releases/tag/v3.12.0",
              "assets": [
                {
                  "name": "checksums.txt",
                  "browser_download_url": "https://example.com/checksums.txt",
                  "size": 128
                },
                {
                  "name": "zophop-v3.12.0-release.apk",
                  "browser_download_url": "https://github.com/aman400/zophop/releases/download/v3.12.0/zophop-v3.12.0-release.apk",
                  "size": 15728640
                }
              ]
            }
            """.trimIndent()

        val release = GitHubAppUpdater.parseLatestRelease(json)
        assertEquals("v3.12.0", release.tagName)
        assertEquals("3.12.0", release.versionName)
        assertEquals("ZopHop v3.12.0", release.releaseName)
        assertEquals("Bug fixes and improvements", release.releaseNotes)
        assertEquals("zophop-v3.12.0-release.apk", release.apkFileName)
        assertNotNull(release.apkDownloadUrl)
        assertEquals(15728640L, release.apkSizeBytes)
    }

    @Test
    fun parseLatestRelease_withoutApkAssetLeavesApkNull() {
        val json =
            """
            {
              "tag_name": "v3.12.0",
              "name": "ZopHop v3.12.0",
              "html_url": "https://github.com/aman400/zophop/releases/tag/v3.12.0",
              "assets": []
            }
            """.trimIndent()

        val release = GitHubAppUpdater.parseLatestRelease(json)
        assertNull(release.apkDownloadUrl)
        assertNull(release.apkFileName)
    }

    @Test
    fun parseLatestRelease_skipsPluginApksAndSelectsMainZopHopApk() {
        val json =
            """
            {
              "tag_name": "v3.12.0",
              "name": "ZopHop v3.12.0",
              "html_url": "https://github.com/aman400/zophop/releases/tag/v3.12.0",
              "assets": [
                {
                  "name": "ZopHop-SMTP-Plugin-v3.12.0.apk",
                  "browser_download_url": "https://github.com/aman400/zophop/releases/download/v3.12.0/ZopHop-SMTP-Plugin-v3.12.0.apk",
                  "size": 4000000
                },
                {
                  "name": "ZopHop-Telegram-Plugin-v3.12.0.apk",
                  "browser_download_url": "https://github.com/aman400/zophop/releases/download/v3.12.0/ZopHop-Telegram-Plugin-v3.12.0.apk",
                  "size": 5000000
                },
                {
                  "name": "ZopHop-v3.12.0.apk",
                  "browser_download_url": "https://github.com/aman400/zophop/releases/download/v3.12.0/ZopHop-v3.12.0.apk",
                  "size": 15728640
                }
              ]
            }
            """.trimIndent()

        val release = GitHubAppUpdater.parseLatestRelease(json)
        assertEquals("ZopHop-v3.12.0.apk", release.apkFileName)
        assertEquals(
            "https://github.com/aman400/zophop/releases/download/v3.12.0/ZopHop-v3.12.0.apk",
            release.apkDownloadUrl,
        )
        assertEquals(15728640L, release.apkSizeBytes)
    }

    @Test
    fun parseLatestRelease_whenOnlyPluginApksPresentLeavesApkNull() {
        val json =
            """
            {
              "tag_name": "v3.12.0",
              "name": "ZopHop v3.12.0",
              "html_url": "https://github.com/aman400/zophop/releases/tag/v3.12.0",
              "assets": [
                {
                  "name": "ZopHop-SMTP-Plugin-v3.12.0.apk",
                  "browser_download_url": "https://example.com/ZopHop-SMTP-Plugin-v3.12.0.apk",
                  "size": 4000000
                }
              ]
            }
            """.trimIndent()

        val release = GitHubAppUpdater.parseLatestRelease(json)
        assertNull(release.apkDownloadUrl)
        assertNull(release.apkFileName)
    }

    @Test
    fun parseLatestRelease_selectsPrimaryMatchingAbiOverSecondaryAndUniversal() {
        val json = multiAbiReleaseJson()
        val release =
            GitHubAppUpdater.parseLatestRelease(
                jsonBody = json,
                supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
            )
        assertEquals("ZopHop-arm64-v8a-v3.15.0.apk", release.apkFileName)
        assertEquals("arm64-v8a", release.selectedAbi)
        assertEquals(18_000_000L, release.apkSizeBytes)
    }

    @Test
    fun parseLatestRelease_selects32BitArmOn32BitDeviceAndIgnores64Bit() {
        val json = multiAbiReleaseJson()
        val release =
            GitHubAppUpdater.parseLatestRelease(
                jsonBody = json,
                supportedAbis = listOf("armeabi-v7a"),
            )
        assertEquals("ZopHop-armeabi-v7a-v3.15.0.apk", release.apkFileName)
        assertEquals("armeabi-v7a", release.selectedAbi)
    }

    @Test
    fun parseLatestRelease_selectsX86_64WithoutConfusingX86() {
        val json = multiAbiReleaseJson()
        val release =
            GitHubAppUpdater.parseLatestRelease(
                jsonBody = json,
                supportedAbis = listOf("x86_64", "x86"),
            )
        assertEquals("ZopHop-x86_64-v3.15.0.apk", release.apkFileName)
        assertEquals("x86_64", release.selectedAbi)
    }

    @Test
    fun parseLatestRelease_fallsBackToUniversalWhenNoMatchingAbiExists() {
        val json = multiAbiReleaseJson()
        val release =
            GitHubAppUpdater.parseLatestRelease(
                jsonBody = json,
                supportedAbis = listOf("riscv64"),
            )
        assertEquals("ZopHop-v3.15.0.apk", release.apkFileName)
        assertNull(release.selectedAbi)
    }

    private fun multiAbiReleaseJson(): String =
        """
        {
          "tag_name": "v3.15.0",
          "name": "ZopHop v3.15.0",
          "html_url": "https://github.com/aman400/zophop/releases/tag/v3.15.0",
          "assets": [
            {
              "name": "ZopHop-Telegram-Plugin-v3.15.0.apk",
              "browser_download_url": "https://github.com/aman400/zophop/releases/download/v3.15.0/ZopHop-Telegram-Plugin-v3.15.0.apk",
              "size": 5000000
            },
            {
              "name": "ZopHop-v3.15.0.apk",
              "browser_download_url": "https://github.com/aman400/zophop/releases/download/v3.15.0/ZopHop-v3.15.0.apk",
              "size": 45000000
            },
            {
              "name": "ZopHop-armeabi-v7a-v3.15.0.apk",
              "browser_download_url": "https://github.com/aman400/zophop/releases/download/v3.15.0/ZopHop-armeabi-v7a-v3.15.0.apk",
              "size": 16000000
            },
            {
              "name": "ZopHop-arm64-v8a-v3.15.0.apk",
              "browser_download_url": "https://github.com/aman400/zophop/releases/download/v3.15.0/ZopHop-arm64-v8a-v3.15.0.apk",
              "size": 18000000
            },
            {
              "name": "ZopHop-x86-v3.15.0.apk",
              "browser_download_url": "https://github.com/aman400/zophop/releases/download/v3.15.0/ZopHop-x86-v3.15.0.apk",
              "size": 17000000
            },
            {
              "name": "ZopHop-x86_64-v3.15.0.apk",
              "browser_download_url": "https://github.com/aman400/zophop/releases/download/v3.15.0/ZopHop-x86_64-v3.15.0.apk",
              "size": 19000000
            }
          ]
        }
        """.trimIndent()
}
