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
}
