package dev.zophop.desktop

import org.junit.Assert.assertThrows
import org.junit.Test

class DesktopCloudBackupCompatibilityTest {
    @Test
    fun validateDesktopCloudVersions_acceptsV1AndPreAadAndRejectsUnsupported() {
        validateDesktopCloudVersions(schemaVersion = 1, aadVersion = 0)
        validateDesktopCloudVersions(schemaVersion = 1, aadVersion = 1)

        assertThrows(IllegalArgumentException::class.java) {
            validateDesktopCloudVersions(schemaVersion = 0, aadVersion = 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateDesktopCloudVersions(schemaVersion = 2, aadVersion = 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateDesktopCloudVersions(schemaVersion = 1, aadVersion = -1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateDesktopCloudVersions(schemaVersion = 1, aadVersion = 2)
        }
    }

    @Test
    fun validateDesktopBundleVersion_acceptsV1AndRejectsUnsupported() {
        validateDesktopBundleVersion(version = 1)

        assertThrows(IllegalArgumentException::class.java) {
            validateDesktopBundleVersion(version = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateDesktopBundleVersion(version = 2)
        }
    }
}
