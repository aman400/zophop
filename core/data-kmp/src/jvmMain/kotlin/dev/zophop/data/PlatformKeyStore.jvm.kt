package dev.zophop.data

import java.io.File
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

internal actual object PlatformKeyStore {
    private const val SERVICE_NAME = "dev.zophop.db"
    private const val ACCOUNT_NAME = "zophop_db_encryption_key"
    private const val AES_KEY_BYTES = 32
    private const val COMMAND_TIMEOUT_SECONDS = 15L

    @Volatile
    private var cachedOsKey: SecretKey? = null

    @Volatile
    private var cachedTestKey: SecretKey? = null

    actual fun defaultHasKeyStore(): Boolean = detectOsKeyStoreAvailable()

    @Synchronized
    actual fun getOrInitSecretKey(
        hasKeyStore: Boolean,
        isTestEnv: Boolean,
    ): SecretKey =
        when {
            isTestEnv -> cachedTestKey ?: generateJvmTestAesKey().also { cachedTestKey = it }
            hasKeyStore -> cachedOsKey ?: loadOrCreateOsSecretKey().also { cachedOsKey = it }
            else -> error("OS KeyStore is unavailable on desktop; refusing static key fallback")
        }

    private fun detectOsKeyStoreAvailable(): Boolean {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        return when {
            os.contains("mac") -> File("/usr/bin/security").canExecute()
            os.contains("win") -> true
            else -> runCatching { ProcessBuilder("which", "secret-tool").start().waitFor() == 0 }.getOrDefault(false)
        }
    }

    private fun loadOrCreateOsSecretKey(): SecretKey {
        val existingBase64 = readKeyFromOsStore()
        if (!existingBase64.isNullOrBlank()) {
            val decoded = runCatching { Base64.getDecoder().decode(existingBase64.trim()) }.getOrNull()
            if (decoded != null && decoded.size == AES_KEY_BYTES) {
                return SecretKeySpec(decoded, "AES")
            }
        }
        val keyBytes = ByteArray(AES_KEY_BYTES).apply { SecureRandom().nextBytes(this) }
        val encoded = Base64.getEncoder().encodeToString(keyBytes)
        writeKeyToOsStore(encoded)
        return SecretKeySpec(keyBytes, "AES")
    }

    private fun readKeyFromOsStore(): String? {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        return when {
            os.contains("mac") -> runCommand("/usr/bin/security", "find-generic-password", "-s", SERVICE_NAME, "-a", ACCOUNT_NAME, "-w")
            os.contains("win") -> readWindowsDpapiKey()
            else -> runCommand("secret-tool", "lookup", "service", SERVICE_NAME, "account", ACCOUNT_NAME)
        }
    }

    private fun writeKeyToOsStore(encodedKey: String) {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        val ok =
            when {
                os.contains("mac") -> writeMacKeychainKey(encodedKey)
                os.contains("win") -> writeWindowsDpapiKey(encodedKey)
                else -> writeLinuxSecretToolKey(encodedKey)
            }
        check(ok) { "Failed to persist encryption key to OS keystore" }
    }

    private fun writeMacKeychainKey(encodedKey: String): Boolean =
        runCatching {
            // Pass secret via `security -i` stdin so it never appears in process argv (`ps` / audit logs).
            val safeKey = encodedKey.replace("\\", "\\\\").replace("\"", "\\\"")
            val commandLine = "add-generic-password -U -s \"$SERVICE_NAME\" -a \"$ACCOUNT_NAME\" -w \"$safeKey\"\n"
            val proc =
                ProcessBuilder("/usr/bin/security", "-i")
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start()
            proc.outputStream.bufferedWriter().use { it.write(commandLine) }
            val finished = proc.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                false
            } else {
                proc.exitValue() == 0
            }
        }.getOrDefault(false)

    private fun runCommand(vararg command: String): String? =
        runCatching {
            val proc =
                ProcessBuilder(*command)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start()
            val outBuilder = StringBuilder()
            val reader =
                Thread {
                    runCatching { outBuilder.append(proc.inputStream.bufferedReader().readText()) }
                }.apply {
                    isDaemon = true
                    start()
                }
            val finished = proc.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                null
            } else {
                reader.join(1_000L)
                if (proc.exitValue() == 0) outBuilder.toString().trim() else null
            }
        }.getOrNull()

    private fun writeLinuxSecretToolKey(encodedKey: String): Boolean =
        runCatching {
            val proc =
                ProcessBuilder(
                    "secret-tool",
                    "store",
                    "--label=ZopHop Database Key",
                    "service",
                    SERVICE_NAME,
                    "account",
                    ACCOUNT_NAME,
                ).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            proc.outputStream.bufferedWriter().use { it.write(encodedKey) }
            val finished = proc.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                false
            } else {
                proc.exitValue() == 0
            }
        }.getOrDefault(false)

    private fun windowsKeyFile(): File {
        val base = System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home")
        return File(File(base, "ZopHop"), "db.key.dpapi")
    }

    private fun readWindowsDpapiKey(): String? {
        val file = windowsKeyFile()
        if (!file.exists()) return null
        val script =
            """
            Add-Type -AssemblyName System.Security
            ${'$'}bytes = [System.IO.File]::ReadAllBytes('${file.absolutePath.replace("'", "''")}')
            ${'$'}plain = [System.Security.Cryptography.ProtectedData]::Unprotect(${'$'}bytes, ${'$'}null, [System.Security.Cryptography.DataProtectionScope]::CurrentUser)
            [System.Text.Encoding]::UTF8.GetString(${'$'}plain)
            """.trimIndent()
        return runCommand("powershell", "-NoProfile", "-NonInteractive", "-Command", script)
    }

    private fun writeWindowsDpapiKey(encodedKey: String): Boolean {
        val file = windowsKeyFile()
        file.parentFile?.mkdirs()
        // Pass the secret via environment variable so it is never embedded in PowerShell script-block logs.
        val script =
            """
            Add-Type -AssemblyName System.Security
            ${'$'}plain = [System.Text.Encoding]::UTF8.GetBytes(${'$'}env:ZOPHOP_DPAPI_KEY)
            ${'$'}enc = [System.Security.Cryptography.ProtectedData]::Protect(${'$'}plain, ${'$'}null, [System.Security.Cryptography.DataProtectionScope]::CurrentUser)
            [System.IO.File]::WriteAllBytes('${file.absolutePath.replace("'", "''")}', ${'$'}enc)
            """.trimIndent()
        return runCatching {
            val pb =
                ProcessBuilder("powershell", "-NoProfile", "-NonInteractive", "-Command", script)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            pb.environment()["ZOPHOP_DPAPI_KEY"] = encodedKey
            val proc = pb.start()
            val finished = proc.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                false
            } else {
                proc.exitValue() == 0
            }
        }.getOrDefault(false)
    }
}
