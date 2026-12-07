package dev.zophop.plugin.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress

class SecurityValidatorsTest {
    @Test
    fun urlSecurityValidator_rejectsEmbeddedCredentialsAndObfuscatedIps() {
        assertFalse(UrlSecurityValidator.isValidUrl("https://user:pass@example.com/hook"))
        assertFalse(UrlSecurityValidator.isValidUrl("https://user@example.com/hook"))
        assertFalse(UrlSecurityValidator.isValidUrl("http://2130706433/", allowInsecurePrivateHttp = true))
        assertFalse(UrlSecurityValidator.isValidUrl("https://0x7f000001/"))
        assertFalse(UrlSecurityValidator.isValidUrl("http://0177.0.0.1/", allowInsecurePrivateHttp = true))
    }

    @Test
    fun urlSecurityValidator_rejectsMetadataAndRestrictedAddresses() {
        assertFalse(UrlSecurityValidator.isValidUrl("https://169.254.169.254/latest/meta-data"))
        assertFalse(UrlSecurityValidator.isValidUrl("http://169.254.169.254/latest/meta-data", allowInsecurePrivateHttp = true))
        assertFalse(UrlSecurityValidator.isValidUrl("https://0.0.0.0/"))
        assertFalse(UrlSecurityValidator.isValidUrl("https://[::]/"))
        assertFalse(UrlSecurityValidator.isValidUrl("https://[fe80::1]/"))
        assertFalse(UrlSecurityValidator.isValidUrl("https://[::ffff:169.254.169.254]/"))
    }

    @Test
    fun urlSecurityValidator_enforcesHttpsForPublicHostsAndPrivateToggleForLan() {
        assertTrue(UrlSecurityValidator.isValidUrl("https://example.com/webhook"))
        assertFalse(UrlSecurityValidator.isValidUrl("http://example.com/webhook", allowInsecurePrivateHttp = false))
        assertFalse(UrlSecurityValidator.isValidUrl("http://example.com/webhook", allowInsecurePrivateHttp = true))

        assertTrue(UrlSecurityValidator.isValidUrl("http://127.0.0.1:8080/hook", allowInsecurePrivateHttp = false))
        assertTrue(UrlSecurityValidator.isValidUrl("http://localhost:3000/hook", allowInsecurePrivateHttp = false))

        assertFalse(UrlSecurityValidator.isValidUrl("http://192.168.1.50:8080/hook", allowInsecurePrivateHttp = false))
        assertTrue(UrlSecurityValidator.isValidUrl("http://192.168.1.50:8080/hook", allowInsecurePrivateHttp = true))
        assertTrue(UrlSecurityValidator.isValidUrl("http://100.64.0.10/hook", allowInsecurePrivateHttp = true))
        assertTrue(UrlSecurityValidator.isValidUrl("http://my-server.ts.net/hook", allowInsecurePrivateHttp = true))
        assertTrue(UrlSecurityValidator.isValidUrl("http://nas.local/hook", allowInsecurePrivateHttp = true))
    }

    @Test
    fun urlSecurityValidator_validateResolvedAddressBlocksDnsRebindingAndMetadata() {
        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        val metadata = InetAddress.getByAddress(byteArrayOf(169.toByte(), 254.toByte(), 169.toByte(), 254.toByte()))
        val publicIp = InetAddress.getByAddress(byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34))
        val privateIp = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 20))

        assertThrows(IOException::class.java) {
            UrlSecurityValidator.validateResolvedAddress(
                host = "evil.example.com",
                scheme = "https",
                address = loopback,
                allowInsecurePrivateHttp = true,
            )
        }
        assertThrows(IOException::class.java) {
            UrlSecurityValidator.validateResolvedAddress(
                host = "meta.example.com",
                scheme = "https",
                address = metadata,
                allowInsecurePrivateHttp = true,
            )
        }
        assertThrows(IOException::class.java) {
            UrlSecurityValidator.validateResolvedAddress(
                host = "spoofed.local",
                scheme = "http",
                address = publicIp,
                allowInsecurePrivateHttp = true,
            )
        }

        // Valid resolutions pass cleanly
        UrlSecurityValidator.validateResolvedAddress(
            host = "example.com",
            scheme = "https",
            address = publicIp,
            allowInsecurePrivateHttp = false,
        )
        UrlSecurityValidator.validateResolvedAddress(
            host = "192.168.1.20",
            scheme = "http",
            address = privateIp,
            allowInsecurePrivateHttp = true,
        )
    }

    @Test
    fun regexSafety_rejectsRedosPatternsAndEnforcesOperationBudget() {
        assertNotNull(RegexSafety.validatePattern("a".repeat(RegexSafety.MAX_PATTERN_LENGTH + 1)))
        assertNotNull(RegexSafety.validatePattern("(a+)+"))
        assertNotNull(RegexSafety.validatePattern("(.*a)*"))
        assertNotNull(RegexSafety.validatePattern("(a)\\1"))
        assertNotNull(RegexSafety.validatePattern("(?<x>a)\\k<x>"))

        assertNull(RegexSafety.validatePattern("[A-Z]{2}-\\d{4}"))
        val compiled = RegexSafety.safeCompile("^OTP:\\s*(\\d{6})$")
        assertTrue(RegexSafety.safeMatches(compiled, "OTP: 123456"))
        assertEquals("123456", RegexSafety.safeFind(compiled, "OTP: 123456")?.groupValues?.get(1))

        val slowRegex = Regex("a+a+b")
        val input = "a".repeat(100) + "c"
        assertFalse(RegexSafety.safeMatches(slowRegex, input, maxOperations = 200))
        assertFalse(RegexSafety.safeContainsMatchIn(slowRegex, input, maxOperations = 200))
        assertNull(RegexSafety.safeFind(slowRegex, input, maxOperations = 200))
    }

    @Test
    fun urlSecurityValidator_resolveAndValidateAddressesBlocksSsrfTargets() {
        assertThrows(IOException::class.java) {
            UrlSecurityValidator.resolveAndValidateAddresses("169.254.169.254")
        }
        assertThrows(IOException::class.java) {
            UrlSecurityValidator.resolveAndValidateAddresses("0.0.0.0")
        }
        assertThrows(IOException::class.java) {
            UrlSecurityValidator.resolveAndValidateAddresses("2130706433")
        }
        val loopback = UrlSecurityValidator.resolveAndValidateAddresses("127.0.0.1")
        assertTrue(loopback.isNotEmpty())
        assertTrue(loopback.first().isLoopbackAddress)
    }
}
