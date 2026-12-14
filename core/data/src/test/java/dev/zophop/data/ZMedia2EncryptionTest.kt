package dev.zophop.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class ZMedia2EncryptionTest {
    @Test
    fun zmedia2Header_andBlockMath_roundTripsAndValidatesBounds() {
        val nonce = DatabaseEncryption.generateZMedia2FileNonce()
        val totalBytes = 600_000L
        val blockSize = DatabaseEncryption.ZMEDIA2_DEFAULT_BLOCK_SIZE
        val headerBytes = DatabaseEncryption.buildZMedia2Header(blockSize, totalBytes, nonce)

        assertEquals(DatabaseEncryption.ZMEDIA2_HEADER_BYTES, headerBytes.size)
        val parsed = DatabaseEncryption.parseZMedia2Header(headerBytes)
        assertNotNull(parsed)
        assertEquals(blockSize, parsed?.blockPlainSize)
        assertEquals(totalBytes, parsed?.totalPlainBytes)
        assertArrayEquals(nonce, parsed?.fileNonce)

        assertEquals(3, DatabaseEncryption.zmedia2BlockCount(totalBytes, blockSize))
        assertEquals(262_144, DatabaseEncryption.zmedia2BlockPlainLen(0, totalBytes, blockSize))
        assertEquals(262_144, DatabaseEncryption.zmedia2BlockPlainLen(1, totalBytes, blockSize))
        assertEquals(75_712, DatabaseEncryption.zmedia2BlockPlainLen(2, totalBytes, blockSize))

        val expectedSlotStride = blockSize.toLong() + DatabaseEncryption.ZMEDIA2_BLOCK_OVERHEAD_BYTES
        assertEquals(DatabaseEncryption.ZMEDIA2_HEADER_BYTES.toLong(), DatabaseEncryption.zmedia2BlockOffset(0, blockSize))
        assertEquals(
            DatabaseEncryption.ZMEDIA2_HEADER_BYTES.toLong() + expectedSlotStride,
            DatabaseEncryption.zmedia2BlockOffset(1, blockSize),
        )
    }

    @Test
    fun zmedia2Block_encryptDecrypt_rejectsSwapTamperingAndCrossFileSwap() {
        val nonceA = DatabaseEncryption.generateZMedia2FileNonce()
        val nonceB = DatabaseEncryption.generateZMedia2FileNonce()
        val plain = ByteArray(16_384) { (it * 13 + 7).toByte() }

        val slot =
            DatabaseEncryption.encryptZMedia2Block(
                plainBytes = plain,
                offset = 0,
                length = plain.size,
                blockIndex = 2,
                fileNonce = nonceA,
            )

        val decrypted = DatabaseEncryption.decryptZMedia2Block(slot, slot.size, blockIndex = 2, fileNonce = nonceA)
        assertArrayEquals(plain, decrypted)

        // Block index reorder / swap fails AAD verification
        assertNull(DatabaseEncryption.decryptZMedia2Block(slot, slot.size, blockIndex = 1, fileNonce = nonceA))

        // Cross-file block splice fails AAD verification
        assertNull(DatabaseEncryption.decryptZMedia2Block(slot, slot.size, blockIndex = 2, fileNonce = nonceB))

        // Ciphertext tamper fails GCM tag verification
        val tamperedCipher = slot.copyOf()
        tamperedCipher[tamperedCipher.lastIndex] = (tamperedCipher.last().toInt() xor 0xFF).toByte()
        assertNull(DatabaseEncryption.decryptZMedia2Block(tamperedCipher, tamperedCipher.size, blockIndex = 2, fileNonce = nonceA))
    }

    @Test
    fun streamDecryptAndReencrypt_supportsBothZMedia1AndZMedia2() {
        // ZMEDIA1 stream
        val smallPlain = ByteArray(40_000) { (it % 233).toByte() }
        val z1Out = ByteArrayOutputStream()
        assertTrue(DatabaseEncryption.encryptStream(ByteArrayInputStream(smallPlain), z1Out))
        val z1Decrypted = ByteArrayOutputStream()
        assertTrue(DatabaseEncryption.decryptStream(ByteArrayInputStream(z1Out.toByteArray()), z1Decrypted))
        assertArrayEquals(smallPlain, z1Decrypted.toByteArray())

        // ZMEDIA2 multi-block stream
        val blockSize = DatabaseEncryption.ZMEDIA2_DEFAULT_BLOCK_SIZE
        val largePlain = ByteArray(blockSize * 2 + 17_123) { ((it * 7) % 251).toByte() }
        val fileNonce = DatabaseEncryption.generateZMedia2FileNonce()
        val z2Out = ByteArrayOutputStream()
        z2Out.write(DatabaseEncryption.buildZMedia2Header(blockSize, largePlain.size.toLong(), fileNonce))
        var offset = 0
        var idx = 0
        while (offset < largePlain.size) {
            val len = minOf(blockSize, largePlain.size - offset)
            z2Out.write(DatabaseEncryption.encryptZMedia2Block(largePlain, offset, len, idx, fileNonce))
            offset += len
            idx++
        }
        val z2Bytes = z2Out.toByteArray()

        val z2Decrypted = ByteArrayOutputStream()
        assertTrue(DatabaseEncryption.decryptStream(ByteArrayInputStream(z2Bytes), z2Decrypted))
        assertArrayEquals(largePlain, z2Decrypted.toByteArray())

        val transferKey = DatabaseEncryption.generateTransferKey()
        val reencrypted = ByteArrayOutputStream()
        assertTrue(DatabaseEncryption.reencryptLocalToTransferStream(ByteArrayInputStream(z2Bytes), reencrypted, transferKey))

        val reimportedLocal = ByteArrayOutputStream()
        val shaHex =
            DatabaseEncryption.reencryptTransferToLocalStream(
                ByteArrayInputStream(reencrypted.toByteArray()),
                reimportedLocal,
                transferKey,
            )
        assertNotNull(shaHex)
        assertEquals(ChatRichContentCodec.sha256Hex(largePlain), shaHex)

        val finalPlain = ByteArrayOutputStream()
        assertTrue(DatabaseEncryption.decryptStream(ByteArrayInputStream(reimportedLocal.toByteArray()), finalPlain))
        assertArrayEquals(largePlain, finalPlain.toByteArray())
    }
}
