package dev.zophop.desktop

import dev.zophop.data.JvmSettingsStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

sealed interface DesktopAuthResult {
    data object Success : DesktopAuthResult

    data object Cancelled : DesktopAuthResult

    data object Unavailable : DesktopAuthResult

    data class Failed(
        val message: String,
    ) : DesktopAuthResult
}

/**
 * Manages desktop vault authentication using native OS owner verification when available:
 * - macOS: LocalAuthentication (Touch ID / Apple Watch / Login Password) via JXA
 * - Windows: Windows Hello (UserConsentVerifier) via PowerShell
 * - Linux: Polkit (pkexec) system password prompt
 *
 * When OS authentication is unavailable or as an extra/fallback factor, supports a local
 * custom passcode hashed with salted PBKDF2-HMAC-SHA256 (with automatic migration from
 * legacy unsalted SHA-256 hashes).
 */
class DesktopVaultAuthManager(
    private val settingsStorage: JvmSettingsStorage,
    private val osAuthDetector: () -> Boolean = ::detectOsAuthAvailable,
    private val osAuthRunner: suspend (reason: String) -> DesktopAuthResult = ::runNativeOsAuth,
) {
    private val osName = System.getProperty("os.name").orEmpty().lowercase()

    val isOsAuthAvailable: Boolean = osAuthDetector()

    val osAuthMethodLabel: String =
        when {
            "mac" in osName || "darwin" in osName -> "Touch ID / System Password"
            "win" in osName -> "Windows Hello / PIN"
            "nux" in osName || "nix" in osName -> "System Password"
            else -> "System Authentication"
        }

    private val _hasPasscode =
        MutableStateFlow(settingsStorage.getString(VAULT_PASSCODE_HASH_KEY, "").isNotBlank())
    val hasPasscode: StateFlow<Boolean> = _hasPasscode.asStateFlow()

    private val _isOsAuthEnabled =
        MutableStateFlow(
            if (!isOsAuthAvailable) {
                false
            } else {
                settingsStorage.getBoolean(VAULT_OS_AUTH_ENABLED_KEY, true)
            },
        )
    val isOsAuthEnabled: StateFlow<Boolean> = _isOsAuthEnabled.asStateFlow()

    private val _isVaultUnlocked =
        MutableStateFlow(!(_isOsAuthEnabled.value || _hasPasscode.value))
    val isVaultUnlocked: StateFlow<Boolean> = _isVaultUnlocked.asStateFlow()

    private val _isAuthenticating = MutableStateFlow(false)
    val isAuthenticating: StateFlow<Boolean> = _isAuthenticating.asStateFlow()

    fun isAuthConfigured(): Boolean = (_isOsAuthEnabled.value && isOsAuthAvailable) || _hasPasscode.value

    fun lockVault() {
        if (isAuthConfigured()) {
            _isVaultUnlocked.value = false
        }
    }

    fun setOsAuthEnabled(enabled: Boolean) {
        val effective = enabled && isOsAuthAvailable
        settingsStorage.putBoolean(VAULT_OS_AUTH_ENABLED_KEY, effective)
        _isOsAuthEnabled.value = effective
        if (!isAuthConfigured()) {
            _isVaultUnlocked.value = true
        }
    }

    fun setPasscode(passcode: String) {
        require(passcode.length >= MIN_PASSCODE_LENGTH) {
            "Passcode must be at least $MIN_PASSCODE_LENGTH characters."
        }
        val encoded = hashPasscodePbkdf2(passcode)
        settingsStorage.putString(VAULT_PASSCODE_HASH_KEY, encoded)
        _hasPasscode.value = true
        _isVaultUnlocked.value = true
    }

    fun clearPasscode() {
        settingsStorage.putString(VAULT_PASSCODE_HASH_KEY, "")
        _hasPasscode.value = false
        if (!isAuthConfigured()) {
            _isVaultUnlocked.value = true
        }
    }

    private var failedAttempts = 0
    private var lockedUntilMs = 0L

    fun verifyPasscode(passcode: String): Boolean {
        val now = System.currentTimeMillis()
        if (now < lockedUntilMs) return false
        val stored = settingsStorage.getString(VAULT_PASSCODE_HASH_KEY, "")
        if (stored.isBlank() || passcode.isEmpty()) return false
        val matched =
            if (stored.startsWith(PBKDF2_PREFIX)) {
                verifyPbkdf2Hash(passcode, stored)
            } else {
                val legacyCandidate = sha256Hex(passcode).toByteArray(Charsets.UTF_8)
                val storedBytes = stored.lowercase().toByteArray(Charsets.UTF_8)
                val legacyMatched = MessageDigest.isEqual(legacyCandidate, storedBytes)
                if (legacyMatched) {
                    // Transparently upgrade legacy unsalted SHA-256 hash to salted PBKDF2
                    settingsStorage.putString(VAULT_PASSCODE_HASH_KEY, hashPasscodePbkdf2(passcode))
                }
                legacyMatched
            }
        if (matched) {
            failedAttempts = 0
            lockedUntilMs = 0L
        } else {
            failedAttempts++
            if (failedAttempts >= MAX_FAILED_ATTEMPTS) {
                lockedUntilMs = now + LOCKOUT_DURATION_MS
                failedAttempts = 0
            }
        }
        return matched
    }

    fun unlockWithPasscode(passcode: String): Boolean {
        val ok = verifyPasscode(passcode)
        if (ok) {
            _isVaultUnlocked.value = true
        }
        return ok
    }

    suspend fun authenticateWithOs(reason: String): DesktopAuthResult {
        if (!isOsAuthAvailable) return DesktopAuthResult.Unavailable
        _isAuthenticating.value = true
        return try {
            val result = osAuthRunner(reason)
            if (result is DesktopAuthResult.Success) {
                _isVaultUnlocked.value = true
            }
            result
        } finally {
            _isAuthenticating.value = false
        }
    }

    companion object {
        const val VAULT_PASSCODE_HASH_KEY = "desktop_vault_passcode_hash"
        const val VAULT_OS_AUTH_ENABLED_KEY = "desktop_vault_os_auth_enabled"
        const val MIN_PASSCODE_LENGTH = 6

        private const val MAX_FAILED_ATTEMPTS = 5
        private const val LOCKOUT_DURATION_MS = 30_000L
        private const val PBKDF2_PREFIX = "pbkdf2$"
        private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
        private const val PBKDF2_ITERATIONS = 120_000
        private const val PBKDF2_MIN_ITERATIONS = 50_000
        private const val PBKDF2_MAX_ITERATIONS = 1_000_000
        private const val PBKDF2_KEY_BITS = 256
        private const val SALT_BYTES = 16
        private const val OS_AUTH_TIMEOUT_SECONDS = 65L

        internal fun hashPasscodePbkdf2(passcode: String): String {
            val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
            val derived = derivePbkdf2(passcode, salt, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS)
            return "$PBKDF2_PREFIX$PBKDF2_ITERATIONS$${salt.toHex()}$${derived.toHex()}"
        }

        private fun verifyPbkdf2Hash(
            passcode: String,
            stored: String,
        ): Boolean {
            val parts = stored.split('$')
            if (parts.size != 4 || parts[0] != "pbkdf2") return false
            val iterations = parts[1].toIntOrNull() ?: return false
            val salt = parts[2].hexToBytesOrNull() ?: return false
            val expected = parts[3].hexToBytesOrNull() ?: return false
            if (iterations !in PBKDF2_MIN_ITERATIONS..PBKDF2_MAX_ITERATIONS || expected.isEmpty()) return false
            val actual = derivePbkdf2(passcode, salt, iterations, expected.size * 8)
            return MessageDigest.isEqual(actual, expected)
        }

        private fun derivePbkdf2(
            passcode: String,
            salt: ByteArray,
            iterations: Int,
            keyBits: Int,
        ): ByteArray {
            val spec = PBEKeySpec(passcode.toCharArray(), salt, iterations, keyBits)
            return try {
                SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }
        }

        internal fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return digest.toHex()
        }

        private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

        private fun String.hexToBytesOrNull(): ByteArray? {
            if (length % 2 != 0) return null
            return runCatching {
                ByteArray(length / 2) { idx ->
                    substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
                }
            }.getOrNull()
        }

        private fun sanitizeForScript(raw: String): String =
            raw
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("'", "")
                .replace("\n", " ")
                .replace("\r", " ")
                .take(160)

        fun detectOsAuthAvailable(): Boolean {
            val os = System.getProperty("os.name").orEmpty().lowercase()
            return when {
                "mac" in os || "darwin" in os -> detectMacAuthAvailable()
                "win" in os -> detectWindowsHelloAvailable()
                "nux" in os || "nix" in os -> detectLinuxPolkitAvailable()
                else -> false
            }
        }

        private fun detectMacAuthAvailable(): Boolean =
            runCatching {
                val script =
                    """
                    ObjC.import("LocalAuthentication");
                    var ctx = $.LAContext.alloc.init;
                    ctx.canEvaluatePolicyError(2, null) ? "AVAILABLE" : "UNAVAILABLE";
                    """.trimIndent()
                val proc = ProcessBuilder("osascript", "-l", "JavaScript", "-e", script).redirectErrorStream(true).start()
                val finished = proc.waitFor(5, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    false
                } else {
                    proc.inputStream.bufferedReader().readText().trim().endsWith("AVAILABLE")
                }
            }.getOrDefault(false)

        private fun detectWindowsHelloAvailable(): Boolean =
            runCatching {
                val script =
                    """
                    Add-Type -AssemblyName System.Runtime.WindowsRuntime
                    ${'$'}asTaskGeneric = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
                        ${'$'}_.Name -eq 'AsTask' -and ${'$'}_.GetParameters().Count -eq 1 -and ${'$'}_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
                    })[0]
                    [Windows.Security.Credentials.UI.UserConsentVerifier,Windows.Security.Credentials.UI,ContentType=WindowsRuntime] | Out-Null
                    ${'$'}op = [Windows.Security.Credentials.UI.UserConsentVerifier]::CheckAvailabilityAsync()
                    ${'$'}task = ${'$'}asTaskGeneric.MakeGenericMethod([Windows.Security.Credentials.UI.UserConsentVerifierAvailability]).Invoke(${'$'}null, @(${'$'}op))
                    ${'$'}result = ${'$'}task.GetAwaiter().GetResult()
                    if (${'$'}result -eq [Windows.Security.Credentials.UI.UserConsentVerifierAvailability]::Available) { 'AVAILABLE' } else { 'UNAVAILABLE' }
                    """.trimIndent()
                val proc =
                    ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command", script)
                        .redirectErrorStream(true)
                        .start()
                val finished = proc.waitFor(8, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    false
                } else {
                    proc.inputStream.bufferedReader().readText().trim().endsWith("AVAILABLE")
                }
            }.getOrDefault(false)

        private fun detectLinuxPolkitAvailable(): Boolean {
            val hasGraphicalSession =
                !System.getenv("DISPLAY").isNullOrBlank() || !System.getenv("WAYLAND_DISPLAY").isNullOrBlank()
            if (!hasGraphicalSession) return false
            return runCatching {
                val proc = ProcessBuilder("which", "pkexec").redirectErrorStream(true).start()
                val finished = proc.waitFor(3, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    false
                } else {
                    proc.exitValue() == 0
                }
            }.getOrDefault(false)
        }

        suspend fun runNativeOsAuth(reason: String): DesktopAuthResult =
            withContext(Dispatchers.IO) {
                val os = System.getProperty("os.name").orEmpty().lowercase()
                when {
                    "mac" in os || "darwin" in os -> runMacLocalAuth(reason)
                    "win" in os -> runWindowsHelloAuth(reason)
                    "nux" in os || "nix" in os -> runLinuxPolkitAuth()
                    else -> DesktopAuthResult.Unavailable
                }
            }

        private fun runMacLocalAuth(reason: String): DesktopAuthResult {
            val safeReason = sanitizeForScript(reason.ifBlank { "Authenticate to view protected credentials in ZopHop." })
            val script =
                """
                (function() {
                    ObjC.import("LocalAuthentication");
                    ObjC.import("Foundation");
                    var ctx = $.LAContext.alloc.init;
                    if (!ctx.canEvaluatePolicyError(2, null)) {
                        return "UNAVAILABLE";
                    }
                    var done = false;
                    var authed = false;
                    var errMsg = "";
                    ctx.evaluatePolicyLocalizedReasonReply(2, "$safeReason", function(success, err) {
                        authed = Boolean(success);
                        if (err && !success) {
                            errMsg = ObjC.unwrap(err.localizedDescription) || "";
                        }
                        done = true;
                    });
                    var deadline = Date.now() + 60000;
                    while (!done && Date.now() < deadline) {
                        $.NSRunLoop.currentRunLoop.runUntilDate($.NSDate.dateWithTimeIntervalSinceNow(0.05));
                    }
                    if (!done) return "TIMEOUT";
                    if (authed) return "SUCCESS";
                    if (errMsg.toLowerCase().indexOf("cancel") >= 0) return "CANCELLED";
                    return "FAILED:" + errMsg;
                })();
                """.trimIndent()
            return runCatching {
                val proc = ProcessBuilder("osascript", "-l", "JavaScript", "-e", script).redirectErrorStream(true).start()
                val finished = proc.waitFor(OS_AUTH_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    return@runCatching DesktopAuthResult.Failed("Authentication timed out.")
                }
                val output =
                    proc.inputStream
                        .bufferedReader()
                        .readText()
                        .lineSequence()
                        .map { it.trim() }
                        .lastOrNull { it.isNotEmpty() }
                        .orEmpty()
                when {
                    output == "SUCCESS" -> DesktopAuthResult.Success
                    output == "CANCELLED" -> DesktopAuthResult.Cancelled
                    output == "UNAVAILABLE" -> DesktopAuthResult.Unavailable
                    output == "TIMEOUT" -> DesktopAuthResult.Failed("Authentication timed out.")
                    output.startsWith("FAILED:") ->
                        DesktopAuthResult.Failed(output.removePrefix("FAILED:").ifBlank { "Authentication failed." })
                    proc.exitValue() != 0 -> DesktopAuthResult.Failed("System authentication could not be completed.")
                    else -> DesktopAuthResult.Failed("Authentication was not granted.")
                }
            }.getOrElse { error ->
                DesktopAuthResult.Failed(error.message ?: "System authentication error.")
            }
        }

        private fun runWindowsHelloAuth(reason: String): DesktopAuthResult {
            val safeReason = sanitizeForScript(reason.ifBlank { "Authenticate to view protected credentials in ZopHop." })
            val script =
                """
                Add-Type -AssemblyName System.Runtime.WindowsRuntime
                ${'$'}asTaskGeneric = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
                    ${'$'}_.Name -eq 'AsTask' -and ${'$'}_.GetParameters().Count -eq 1 -and ${'$'}_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
                })[0]
                [Windows.Security.Credentials.UI.UserConsentVerifier,Windows.Security.Credentials.UI,ContentType=WindowsRuntime] | Out-Null
                ${'$'}op = [Windows.Security.Credentials.UI.UserConsentVerifier]::RequestVerificationAsync('$safeReason')
                ${'$'}task = ${'$'}asTaskGeneric.MakeGenericMethod([Windows.Security.Credentials.UI.UserConsentVerificationResult]).Invoke(${'$'}null, @(${'$'}op))
                ${'$'}task.GetAwaiter().GetResult().ToString()
                """.trimIndent()
            return runCatching {
                val proc =
                    ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command", script)
                        .redirectErrorStream(true)
                        .start()
                val finished = proc.waitFor(OS_AUTH_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    return@runCatching DesktopAuthResult.Failed("Authentication timed out.")
                }
                val result =
                    proc.inputStream
                        .bufferedReader()
                        .readText()
                        .lineSequence()
                        .map { it.trim() }
                        .lastOrNull { it.isNotEmpty() }
                        .orEmpty()
                when (result) {
                    "Verified" -> DesktopAuthResult.Success
                    "Canceled" -> DesktopAuthResult.Cancelled
                    "DeviceNotPresent", "NotConfiguredForUser", "DisabledByPolicy" -> DesktopAuthResult.Unavailable
                    else -> DesktopAuthResult.Failed("Windows Hello verification failed ($result).")
                }
            }.getOrElse { error ->
                DesktopAuthResult.Failed(error.message ?: "Windows Hello error.")
            }
        }

        private fun runLinuxPolkitAuth(): DesktopAuthResult =
            runCatching {
                val proc = ProcessBuilder("pkexec", "/bin/true").redirectErrorStream(true).start()
                val finished = proc.waitFor(OS_AUTH_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    return@runCatching DesktopAuthResult.Failed("Authentication timed out.")
                }
                when (proc.exitValue()) {
                    0 -> DesktopAuthResult.Success
                    126, 127 -> DesktopAuthResult.Cancelled
                    else -> DesktopAuthResult.Failed("System authentication failed.")
                }
            }.getOrElse { error ->
                DesktopAuthResult.Failed(error.message ?: "System authentication error.")
            }
    }
}
