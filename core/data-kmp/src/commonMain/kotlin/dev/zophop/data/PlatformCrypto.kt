package dev.zophop.data

internal expect object PlatformCrypto {
    fun encryptAesGcm(
        plainBytes: ByteArray,
        aad: ByteArray? = null,
    ): ByteArray

    fun decryptAesGcm(
        ivAndCiphertext: ByteArray,
        aad: ByteArray? = null,
    ): ByteArray?

    fun encryptAesGcmWithKey(
        plainBytes: ByteArray,
        keyBytes: ByteArray,
        aad: ByteArray? = null,
    ): ByteArray

    fun decryptAesGcmWithKey(
        ivAndCiphertext: ByteArray,
        keyBytes: ByteArray,
        aad: ByteArray? = null,
    ): ByteArray?

    fun hkdfSha256(
        ikm: ByteArray,
        info: ByteArray,
        salt: ByteArray = ByteArray(32),
        outputBytes: Int = 32,
    ): ByteArray
}
