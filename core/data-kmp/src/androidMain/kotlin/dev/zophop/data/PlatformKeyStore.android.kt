package dev.zophop.data

import java.security.KeyStore
import java.security.Security
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

internal actual object PlatformKeyStore {
    private const val KEY_ALIAS = "zophop_db_encryption_key"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"

    @Volatile
    private var cachedKeyStoreKey: SecretKey? = null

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

    private fun getOrGenerateKeyStoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
        keyStore.load(null)
        if (keyStore.containsAlias(KEY_ALIAS)) {
            val entry = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
            if (entry != null) {
                return entry.secretKey
            }
        }
        val keyGenerator = KeyGenerator.getInstance("AES", ANDROID_KEYSTORE)
        val builderClass = Class.forName("android.security.keystore.KeyGenParameterSpec\$Builder")
        val keyPropertiesClass = Class.forName("android.security.keystore.KeyProperties")

        val purposeField =
            keyPropertiesClass.getField("PURPOSE_ENCRYPT").getInt(null) or
                keyPropertiesClass.getField("PURPOSE_DECRYPT").getInt(null)
        val blockModeGcm = keyPropertiesClass.getField("BLOCK_MODE_GCM").get(null) as String
        val paddingNone = keyPropertiesClass.getField("ENCRYPTION_PADDING_NONE").get(null) as String

        val constructor = builderClass.getConstructor(String::class.java, Int::class.javaPrimitiveType)
        val builder = constructor.newInstance(KEY_ALIAS, purposeField)

        builderClass
            .getMethod("setBlockModes", Array<String>::class.java)
            .invoke(builder, arrayOf(blockModeGcm))
        builderClass
            .getMethod("setEncryptionPaddings", Array<String>::class.java)
            .invoke(builder, arrayOf(paddingNone))
        builderClass
            .getMethod("setKeySize", Int::class.javaPrimitiveType)
            .invoke(builder, 256)

        val spec = builderClass.getMethod("build").invoke(builder)
        keyGenerator.javaClass
            .getMethod("init", java.security.spec.AlgorithmParameterSpec::class.java)
            .invoke(keyGenerator, spec)

        return keyGenerator.generateKey()
    }
}
