package dev.zophop.data

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import androidx.core.content.edit
import java.security.KeyStore
import java.security.Security
import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

internal actual object PlatformKeyStore {
    private const val KEY_ALIAS = "zophop_db_encryption_key"
    private const val VAULT_BIOMETRIC_KEY_ALIAS = "zophop_vault_biometric_key"
    private const val DB_PASSPHRASE_PREFS = "zophop_db_key_store"
    private const val DB_PASSPHRASE_KEY = "sqlcipher_passphrase_v1"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"

    @Volatile
    private var cachedKeyStoreKey: SecretKey? = null

    @Volatile
    private var cachedVaultKey: SecretKey? = null

    @Volatile
    private var cachedTestKey: SecretKey? = null

    actual fun defaultHasKeyStore(): Boolean = Security.getProvider(ANDROID_KEYSTORE) != null

    @Synchronized
    actual fun getOrInitSecretKey(
        hasKeyStore: Boolean,
        isTestEnv: Boolean,
    ): SecretKey =
        when {
            hasKeyStore -> cachedKeyStoreKey ?: getOrGenerateKeyStoreKey().also { cachedKeyStoreKey = it }
            isTestEnv -> cachedTestKey ?: generateJvmTestAesKey().also { cachedTestKey = it }
            else -> error("AndroidKeyStore provider is unavailable; refusing static key fallback")
        }

    /**
     * Tier-2 hardware-backed AES-256-GCM key for Credentials Vault and `BIOMETRIC_LOCK_REQUIRED`
     * mini apps. Attempts StrongBox when available and falls back to TEE Keystore gracefully.
     */
    @Synchronized
    fun getOrInitVaultBiometricKey(
        context: Context,
        requireUserAuth: Boolean = true,
    ): SecretKey {
        cachedVaultKey?.let { return it }
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(VAULT_BIOMETRIC_KEY_ALIAS)) {
            val entry = keyStore.getEntry(VAULT_BIOMETRIC_KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
            if (entry != null) {
                cachedVaultKey = entry.secretKey
                return entry.secretKey
            }
        }
        val hasStrongBox =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        val generated =
            if (hasStrongBox) {
                try {
                    generateVaultKey(useStrongBox = true, requireUserAuth = requireUserAuth)
                } catch (_: StrongBoxUnavailableException) {
                    generateVaultKey(useStrongBox = false, requireUserAuth = requireUserAuth)
                }
            } else {
                generateVaultKey(useStrongBox = false, requireUserAuth = requireUserAuth)
            }
        cachedVaultKey = generated
        return generated
    }

    /**
     * Returns a random 32-byte SQLCipher passphrase wrapped by the Tier-1 Android KeyStore key.
     * Zeroes out plaintext copies only at caller discretion after passing to SQLCipher.
     */
    @Synchronized
    fun getOrCreateSqlCipherPassphrase(context: Context): ByteArray {
        val prefs = context.applicationContext.getSharedPreferences(DB_PASSPHRASE_PREFS, Context.MODE_PRIVATE)
        val existing = prefs.getString(DB_PASSPHRASE_KEY, null)
        if (!existing.isNullOrBlank()) {
            val res =
                DatabaseEncryption.decryptResult(
                    cipherText = existing,
                    purpose = CryptoPurpose.SETTINGS,
                    aadContext = "sqlcipher:zophop_db",
                )
            if (res is DecryptResult.Success) {
                val decoded = runCatching { Base64.getDecoder().decode(res.plainText) }.getOrNull()
                if (decoded != null && decoded.size == 32) return decoded
            }
            error("Unable to unwrap SQLCipher database key; refusing to create a conflicting key")
        }
        val raw = secureRandomBytes(32)
        val wrapped =
            DatabaseEncryption.encryptV2(
                plainText = Base64.getEncoder().encodeToString(raw),
                purpose = CryptoPurpose.SETTINGS,
                aadContext = "sqlcipher:zophop_db",
            )
        prefs.edit(commit = true) { putString(DB_PASSPHRASE_KEY, wrapped) }
        return raw
    }

    private fun generateVaultKey(
        useStrongBox: Boolean,
        requireUserAuth: Boolean,
    ): SecretKey {
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val builder =
            KeyGenParameterSpec
                .Builder(
                    VAULT_BIOMETRIC_KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(requireUserAuth)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && useStrongBox) {
            builder.setIsStrongBoxBacked(true)
        }
        keyGenerator.init(builder.build())
        return keyGenerator.generateKey()
    }

    private fun getOrGenerateKeyStoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
        keyStore.load(null)
        if (keyStore.containsAlias(KEY_ALIAS)) {
            val entry = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
            if (entry != null) {
                return entry.secretKey
            }
        }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec =
            KeyGenParameterSpec
                .Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }
}
