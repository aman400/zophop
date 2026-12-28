package dev.zophop.data

import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private const val STREAM_ALGORITHM = "AES/GCM/NoPadding"
private const val STREAM_GCM_TAG_LENGTH = 128
private const val STREAM_GCM_IV_LENGTH = 12

internal fun DatabaseEncryption.isTestRuntime(): Boolean = isJvmTestRuntime()

internal fun DatabaseEncryption.getOrInitSecretKey(
    hasKeyStore: Boolean = PlatformKeyStore.defaultHasKeyStore(),
    isTestEnv: Boolean = isJvmTestRuntime(),
): SecretKey = PlatformKeyStore.getOrInitSecretKey(hasKeyStore = hasKeyStore, isTestEnv = isTestEnv)

fun DatabaseEncryption.initZMedia1DecryptCipher(iv: ByteArray): Cipher {
    require(iv.size == STREAM_GCM_IV_LENGTH) { "Expected $STREAM_GCM_IV_LENGTH-byte GCM IV, got ${iv.size}" }
    return Cipher.getInstance(STREAM_ALGORITHM).apply {
        init(Cipher.DECRYPT_MODE, PlatformKeyStore.getOrInitSecretKey(), GCMParameterSpec(STREAM_GCM_TAG_LENGTH, iv))
    }
}

fun DatabaseEncryption.encryptStream(
    inputStream: InputStream,
    outputStream: OutputStream,
): Boolean =
    try {
        val secretKey = PlatformKeyStore.getOrInitSecretKey()
        val cipher = Cipher.getInstance(STREAM_ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        require(iv != null && iv.size == STREAM_GCM_IV_LENGTH) {
            "Expected $STREAM_GCM_IV_LENGTH-byte GCM IV, got ${iv?.size}"
        }
        outputStream.write(MEDIA_MAGIC)
        outputStream.write(iv)

        val buffer = ByteArray(64 * 1024)
        var bytesRead: Int
        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
            val cipherChunk = cipher.update(buffer, 0, bytesRead)
            if (cipherChunk != null && cipherChunk.isNotEmpty()) {
                outputStream.write(cipherChunk)
            }
        }
        val finalChunk = cipher.doFinal()
        if (finalChunk != null && finalChunk.isNotEmpty()) {
            outputStream.write(finalChunk)
        }
        outputStream.flush()
        true
    } catch (_: Exception) {
        false
    }

fun DatabaseEncryption.decryptStream(
    inputStream: InputStream,
    outputStream: OutputStream,
): Boolean =
    try {
        val magic = readExactStreamBytes(inputStream, MEDIA_MAGIC_LENGTH)
        when {
            magic != null && isZMedia1Magic(magic) -> {
                val iv = readExactStreamBytes(inputStream, STREAM_GCM_IV_LENGTH)
                if (iv != null) {
                    decryptStreamWithIv(inputStream, outputStream, iv)
                    true
                } else {
                    false
                }
            }
            magic != null && isZMedia2Magic(magic) -> {
                decryptZMedia2Stream(inputStream, outputStream)
            }
            else -> false
        }
    } catch (_: Exception) {
        false
    }

private fun DatabaseEncryption.decryptZMedia2Stream(
    inputStream: InputStream,
    outputStream: OutputStream,
): Boolean {
    val header = readZMedia2HeaderFromStream(inputStream) ?: return false
    val totalBlocks = zmedia2BlockCount(header.totalPlainBytes, header.blockPlainSize)
    val plainBuf = ByteArray(header.blockPlainSize)
    var ok = true
    for (blockIdx in 0 until totalBlocks) {
        val expectedPlain = zmedia2BlockPlainLen(blockIdx, header.totalPlainBytes, header.blockPlainSize)
        val slotLen = expectedPlain + DatabaseEncryption.ZMEDIA2_BLOCK_OVERHEAD_BYTES
        val slotBytes = readExactStreamBytes(inputStream, slotLen)
        val decryptedLen =
            if (slotBytes != null) {
                decryptZMedia2BlockInto(slotBytes, slotLen, blockIdx, header.fileNonce, plainBuf)
            } else {
                -1
            }
        if (decryptedLen != expectedPlain) {
            ok = false
            break
        }
        outputStream.write(plainBuf, 0, decryptedLen)
    }
    if (ok) {
        outputStream.flush()
    }
    return ok
}

private fun DatabaseEncryption.readZMedia2HeaderFromStream(inputStream: InputStream): DatabaseEncryption.ZMedia2Header? {
    val restHeader = readExactStreamBytes(inputStream, DatabaseEncryption.ZMEDIA2_HEADER_BYTES - MEDIA_MAGIC_LENGTH) ?: return null
    val fullHeader = ByteArray(DatabaseEncryption.ZMEDIA2_HEADER_BYTES)
    System.arraycopy(ZMEDIA2_MAGIC, 0, fullHeader, 0, MEDIA_MAGIC_LENGTH)
    System.arraycopy(restHeader, 0, fullHeader, MEDIA_MAGIC_LENGTH, restHeader.size)
    return parseZMedia2Header(fullHeader)
}

private fun decryptStreamWithIv(
    inputStream: InputStream,
    outputStream: OutputStream,
    iv: ByteArray,
) {
    val cipher = Cipher.getInstance(STREAM_ALGORITHM)
    val spec = GCMParameterSpec(STREAM_GCM_TAG_LENGTH, iv)
    cipher.init(Cipher.DECRYPT_MODE, PlatformKeyStore.getOrInitSecretKey(), spec)

    val buffer = ByteArray(64 * 1024)
    var bytesRead: Int
    while (inputStream.read(buffer).also { bytesRead = it } != -1) {
        val plainChunk = cipher.update(buffer, 0, bytesRead)
        if (plainChunk != null && plainChunk.isNotEmpty()) {
            outputStream.write(plainChunk)
        }
    }
    val finalChunk = cipher.doFinal()
    if (finalChunk != null && finalChunk.isNotEmpty()) {
        outputStream.write(finalChunk)
    }
    outputStream.flush()
}

private fun readExactStreamBytes(
    inputStream: InputStream,
    count: Int,
): ByteArray? {
    val buffer = ByteArray(count)
    return if (readExactStreamBytesInto(inputStream, buffer, count)) buffer else null
}

private fun readExactStreamBytesInto(
    inputStream: InputStream,
    buffer: ByteArray,
    count: Int,
): Boolean {
    var totalRead = 0
    while (totalRead < count) {
        val read = inputStream.read(buffer, totalRead, count - totalRead)
        if (read == -1) break
        totalRead += read
    }
    return totalRead == count
}

fun DatabaseEncryption.encryptStreamWithKey(
    inputStream: InputStream,
    outputStream: OutputStream,
    rawKey: ByteArray,
): Boolean =
    try {
        require(rawKey.size == 32) { "Expected 32-byte AES-256 key, got ${rawKey.size}" }
        val iv = ByteArray(STREAM_GCM_IV_LENGTH).apply { SecureRandom().nextBytes(this) }
        val cipher = Cipher.getInstance(STREAM_ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(rawKey, "AES"), GCMParameterSpec(STREAM_GCM_TAG_LENGTH, iv))
        outputStream.write(MEDIA_MAGIC)
        outputStream.write(iv)
        pipeSingleCipherStream(inputStream, outputStream, cipher)
        true
    } catch (e: Exception) {
        System.err.println("DatabaseEncryption.encryptStreamWithKey failed: ${e.javaClass.simpleName}: ${e.message}")
        false
    }

/**
 * Encrypts a stream into the chunked ZMEDIA2 AES-256-GCM format using [rawKey] (32-byte AES-256 key).
 *
 * Unlike single-stream ZMEDIA1 (which causes Android Conscrypt to buffer the entire payload in memory
 * until `doFinal()`), each block is independently encrypted and finalized using a constant-size buffer
 * (~512 KB for the default 256 KiB block size).
 */
fun DatabaseEncryption.encryptZMedia2StreamWithKey(
    inputStream: InputStream,
    outputStream: OutputStream,
    rawKey: ByteArray,
    totalPlainBytes: Long,
    blockPlainSize: Int = DatabaseEncryption.ZMEDIA2_DEFAULT_BLOCK_SIZE,
    onProgress: ((processedPlainBytes: Long, totalPlainBytes: Long) -> Unit)? = null,
): Boolean {
    val plainBuf = ByteArray(blockPlainSize)
    val slotBuf = ByteArray(blockPlainSize + DatabaseEncryption.ZMEDIA2_BLOCK_OVERHEAD_BYTES)
    return try {
        require(rawKey.size == 32) { "Expected 32-byte AES-256 key, got ${rawKey.size}" }
        val fileNonce = generateZMedia2FileNonce()
        val header = buildZMedia2Header(blockPlainSize, totalPlainBytes, fileNonce)
        val keySpec = SecretKeySpec(rawKey, "AES")
        val random = SecureRandom()
        val cipher = Cipher.getInstance(STREAM_ALGORITHM)
        val totalBlocks = zmedia2BlockCount(totalPlainBytes, blockPlainSize)

        outputStream.write(header)
        var processed = 0L
        for (blockIdx in 0 until totalBlocks) {
            val expectedPlain = zmedia2BlockPlainLen(blockIdx, totalPlainBytes, blockPlainSize)
            if (!readExactStreamBytesInto(inputStream, plainBuf, expectedPlain)) {
                System.err.println(
                    "DatabaseEncryption.encryptZMedia2StreamWithKey: unexpected EOF at block $blockIdx/$totalBlocks",
                )
                return false
            }
            val iv = ByteArray(STREAM_GCM_IV_LENGTH)
            random.nextBytes(iv)
            System.arraycopy(iv, 0, slotBuf, 0, STREAM_GCM_IV_LENGTH)
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(STREAM_GCM_TAG_LENGTH, iv))
            cipher.updateAAD(buildZMedia2Aad(fileNonce, blockIdx, expectedPlain))
            val cipherLen = cipher.doFinal(plainBuf, 0, expectedPlain, slotBuf, STREAM_GCM_IV_LENGTH)
            outputStream.write(slotBuf, 0, STREAM_GCM_IV_LENGTH + cipherLen)
            processed += expectedPlain.toLong()
            onProgress?.invoke(processed, totalPlainBytes)
        }
        if (inputStream.read() != -1) {
            System.err.println(
                "DatabaseEncryption.encryptZMedia2StreamWithKey: input stream exceeded declared $totalPlainBytes bytes",
            )
            return false
        }
        outputStream.flush()
        true
    } catch (e: Exception) {
        System.err.println("DatabaseEncryption.encryptZMedia2StreamWithKey failed: ${e.javaClass.simpleName}: ${e.message}")
        false
    } finally {
        plainBuf.fill(0)
        slotBuf.fill(0)
    }
}

/**
 * Decrypts a ZMEDIA1 or ZMEDIA2 transfer stream encrypted with [rawKey] (32-byte AES-256 key)
 * and writes plaintext to [outputStream]. Returns the lowercase SHA-256 hex digest
 * of the decrypted plaintext on success, or null if the magic/key/tag is invalid.
 */
fun DatabaseEncryption.decryptStreamWithKey(
    inputStream: InputStream,
    outputStream: OutputStream,
    rawKey: ByteArray,
): String? =
    try {
        if (rawKey.size != 32) {
            null
        } else {
            val magic = readExactStreamBytes(inputStream, MEDIA_MAGIC_LENGTH)
            when {
                magic != null && isZMedia1Magic(magic) -> {
                    decryptZMedia1StreamWithKey(inputStream, outputStream, rawKey)
                }
                magic != null && isZMedia2Magic(magic) -> {
                    decryptZMedia2StreamWithKey(inputStream, outputStream, rawKey)
                }
                else -> null
            }
        }
    } catch (e: Exception) {
        System.err.println("DatabaseEncryption.decryptStreamWithKey failed: ${e.javaClass.simpleName}: ${e.message}")
        null
    }

private fun decryptZMedia1StreamWithKey(
    inputStream: InputStream,
    outputStream: OutputStream,
    rawKey: ByteArray,
): String? {
    val transferIv = readExactStreamBytes(inputStream, STREAM_GCM_IV_LENGTH) ?: return null
    val cipher = Cipher.getInstance(STREAM_ALGORITHM)
    cipher.init(
        Cipher.DECRYPT_MODE,
        SecretKeySpec(rawKey, "AES"),
        GCMParameterSpec(STREAM_GCM_TAG_LENGTH, transferIv),
    )
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var bytesRead: Int
    while (inputStream.read(buffer).also { bytesRead = it } != -1) {
        val plain = cipher.update(buffer, 0, bytesRead)
        if (plain != null && plain.isNotEmpty()) {
            digest.update(plain)
            outputStream.write(plain)
        }
    }
    val finalPlain = cipher.doFinal()
    if (finalPlain != null && finalPlain.isNotEmpty()) {
        digest.update(finalPlain)
        outputStream.write(finalPlain)
    }
    outputStream.flush()
    return digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
}

private fun DatabaseEncryption.decryptZMedia2StreamWithKey(
    inputStream: InputStream,
    outputStream: OutputStream,
    rawKey: ByteArray,
): String? {
    val header = readZMedia2HeaderFromStream(inputStream) ?: return null
    val totalBlocks = zmedia2BlockCount(header.totalPlainBytes, header.blockPlainSize)
    val slotBuf = ByteArray(header.blockPlainSize + DatabaseEncryption.ZMEDIA2_BLOCK_OVERHEAD_BYTES)
    val plainBuf = ByteArray(header.blockPlainSize)
    val keySpec = SecretKeySpec(rawKey, "AES")
    val cipher = Cipher.getInstance(STREAM_ALGORITHM)
    val digest = MessageDigest.getInstance("SHA-256")
    return try {
        for (blockIdx in 0 until totalBlocks) {
            val expectedPlain = zmedia2BlockPlainLen(blockIdx, header.totalPlainBytes, header.blockPlainSize)
            val slotLen = expectedPlain + DatabaseEncryption.ZMEDIA2_BLOCK_OVERHEAD_BYTES
            if (!readExactStreamBytesInto(inputStream, slotBuf, slotLen)) {
                return null
            }
            cipher.init(
                Cipher.DECRYPT_MODE,
                keySpec,
                GCMParameterSpec(STREAM_GCM_TAG_LENGTH, slotBuf, 0, STREAM_GCM_IV_LENGTH),
            )
            cipher.updateAAD(buildZMedia2Aad(header.fileNonce, blockIdx, expectedPlain))
            val written =
                cipher.doFinal(
                    slotBuf,
                    STREAM_GCM_IV_LENGTH,
                    slotLen - STREAM_GCM_IV_LENGTH,
                    plainBuf,
                    0,
                )
            if (written != expectedPlain) {
                return null
            }
            digest.update(plainBuf, 0, written)
            outputStream.write(plainBuf, 0, written)
        }
        if (inputStream.read() != -1) {
            return null
        }
        outputStream.flush()
        digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
    } finally {
        plainBuf.fill(0)
        slotBuf.fill(0)
    }
}

fun DatabaseEncryption.reencryptLocalToTransferStream(
    inputStream: InputStream,
    outputStream: OutputStream,
    transferKey: ByteArray,
): Boolean =
    try {
        val magic = readExactStreamBytes(inputStream, MEDIA_MAGIC_LENGTH)
        when {
            magic != null && isZMedia1Magic(magic) -> {
                val iv = readExactStreamBytes(inputStream, STREAM_GCM_IV_LENGTH)
                if (iv != null) {
                    reencryptZMedia1ToTransfer(inputStream, outputStream, iv, transferKey)
                    true
                } else {
                    false
                }
            }
            magic != null && isZMedia2Magic(magic) -> {
                reencryptZMedia2ToTransfer(inputStream, outputStream, transferKey)
            }
            else -> false
        }
    } catch (_: Exception) {
        false
    }

private fun reencryptZMedia1ToTransfer(
    inputStream: InputStream,
    outputStream: OutputStream,
    iv: ByteArray,
    transferKey: ByteArray,
) {
    val decryptCipher = Cipher.getInstance(STREAM_ALGORITHM)
    decryptCipher.init(Cipher.DECRYPT_MODE, PlatformKeyStore.getOrInitSecretKey(), GCMParameterSpec(STREAM_GCM_TAG_LENGTH, iv))

    val transferIv = ByteArray(STREAM_GCM_IV_LENGTH).apply { SecureRandom().nextBytes(this) }
    val encryptCipher = Cipher.getInstance(STREAM_ALGORITHM)
    encryptCipher.init(
        Cipher.ENCRYPT_MODE,
        SecretKeySpec(transferKey, "AES"),
        GCMParameterSpec(STREAM_GCM_TAG_LENGTH, transferIv),
    )
    outputStream.write(DatabaseEncryption.MEDIA_MAGIC)
    outputStream.write(transferIv)
    pipeCipherToCipher(inputStream, outputStream, decryptCipher, encryptCipher, digest = null)
}

private fun DatabaseEncryption.reencryptZMedia2ToTransfer(
    inputStream: InputStream,
    outputStream: OutputStream,
    transferKey: ByteArray,
): Boolean {
    val header = readZMedia2HeaderFromStream(inputStream) ?: return false

    val transferIv = ByteArray(STREAM_GCM_IV_LENGTH).apply { SecureRandom().nextBytes(this) }
    val encryptCipher = Cipher.getInstance(STREAM_ALGORITHM)
    encryptCipher.init(
        Cipher.ENCRYPT_MODE,
        SecretKeySpec(transferKey, "AES"),
        GCMParameterSpec(STREAM_GCM_TAG_LENGTH, transferIv),
    )
    outputStream.write(MEDIA_MAGIC)
    outputStream.write(transferIv)

    val totalBlocks = zmedia2BlockCount(header.totalPlainBytes, header.blockPlainSize)
    val plainBuf = ByteArray(header.blockPlainSize)
    var ok = true
    for (blockIdx in 0 until totalBlocks) {
        val expectedPlain = zmedia2BlockPlainLen(blockIdx, header.totalPlainBytes, header.blockPlainSize)
        val slotLen = expectedPlain + DatabaseEncryption.ZMEDIA2_BLOCK_OVERHEAD_BYTES
        val slotBytes = readExactStreamBytes(inputStream, slotLen)
        val decryptedLen =
            if (slotBytes != null) {
                decryptZMedia2BlockInto(slotBytes, slotLen, blockIdx, header.fileNonce, plainBuf)
            } else {
                -1
            }
        if (decryptedLen != expectedPlain) {
            ok = false
            break
        }
        val encrypted = encryptCipher.update(plainBuf, 0, decryptedLen)
        if (encrypted != null && encrypted.isNotEmpty()) {
            outputStream.write(encrypted)
        }
    }
    if (ok) {
        val finalEnc = encryptCipher.doFinal()
        if (finalEnc != null && finalEnc.isNotEmpty()) {
            outputStream.write(finalEnc)
        }
        outputStream.flush()
    }
    return ok
}

fun DatabaseEncryption.reencryptTransferToLocalStream(
    inputStream: InputStream,
    outputStream: OutputStream,
    transferKey: ByteArray,
): String? =
    try {
        val transferIv = readMediaHeaderIv(inputStream)
        if (transferIv != null) {
            val decryptCipher = Cipher.getInstance(STREAM_ALGORITHM)
            decryptCipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(transferKey, "AES"),
                GCMParameterSpec(STREAM_GCM_TAG_LENGTH, transferIv),
            )

            val encryptCipher = Cipher.getInstance(STREAM_ALGORITHM)
            encryptCipher.init(Cipher.ENCRYPT_MODE, PlatformKeyStore.getOrInitSecretKey())
            val localIv = encryptCipher.iv
            require(localIv != null && localIv.size == STREAM_GCM_IV_LENGTH) {
                "Expected $STREAM_GCM_IV_LENGTH-byte GCM IV, got ${localIv?.size}"
            }
            outputStream.write(MEDIA_MAGIC)
            outputStream.write(localIv)

            val digest = MessageDigest.getInstance("SHA-256")
            pipeCipherToCipher(inputStream, outputStream, decryptCipher, encryptCipher, digest = digest)
            digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
        } else {
            null
        }
    } catch (_: Exception) {
        null
    }

private fun DatabaseEncryption.readMediaHeaderIv(inputStream: InputStream): ByteArray? {
    val magic = readExactStreamBytes(inputStream, MEDIA_MAGIC_LENGTH)
    val isValidMagic = magic != null && magic.contentEquals(MEDIA_MAGIC)
    return if (isValidMagic) readExactStreamBytes(inputStream, STREAM_GCM_IV_LENGTH) else null
}

private fun pipeSingleCipherStream(
    inputStream: InputStream,
    outputStream: OutputStream,
    cipher: Cipher,
) {
    val buffer = ByteArray(64 * 1024)
    var bytesRead: Int
    while (inputStream.read(buffer).also { bytesRead = it } != -1) {
        val outChunk = cipher.update(buffer, 0, bytesRead)
        if (outChunk != null && outChunk.isNotEmpty()) {
            outputStream.write(outChunk)
        }
    }
    val finalChunk = cipher.doFinal()
    if (finalChunk != null && finalChunk.isNotEmpty()) {
        outputStream.write(finalChunk)
    }
    outputStream.flush()
}

private fun pipeCipherToCipher(
    inputStream: InputStream,
    outputStream: OutputStream,
    decryptCipher: Cipher,
    encryptCipher: Cipher,
    digest: MessageDigest?,
) {
    val buffer = ByteArray(64 * 1024)
    var bytesRead: Int
    while (inputStream.read(buffer).also { bytesRead = it } != -1) {
        val plain = decryptCipher.update(buffer, 0, bytesRead)
        writeTransformedPlain(plain, outputStream, encryptCipher, digest)
    }
    val finalPlain = decryptCipher.doFinal()
    writeTransformedPlain(finalPlain, outputStream, encryptCipher, digest)
    val finalEnc = encryptCipher.doFinal()
    if (finalEnc != null && finalEnc.isNotEmpty()) {
        outputStream.write(finalEnc)
    }
    outputStream.flush()
}

private fun writeTransformedPlain(
    plain: ByteArray?,
    outputStream: OutputStream,
    encryptCipher: Cipher,
    digest: MessageDigest?,
) {
    if (plain == null || plain.isEmpty()) return
    digest?.update(plain)
    val encrypted = encryptCipher.update(plain)
    if (encrypted != null && encrypted.isNotEmpty()) {
        outputStream.write(encrypted)
    }
}
