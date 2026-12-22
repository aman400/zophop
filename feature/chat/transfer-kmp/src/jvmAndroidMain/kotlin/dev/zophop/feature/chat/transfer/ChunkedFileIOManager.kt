package dev.zophop.feature.chat.transfer

import dev.zophop.data.ChatRichLimits
import dev.zophop.data.DatabaseEncryption
import dev.zophop.data.decryptStream
import dev.zophop.data.initZMedia1DecryptCipher
import dev.zophop.plugin.api.PlatformContext
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.BitSet
import java.util.Locale
import javax.crypto.Cipher

object ChunkedFileIOManager {
    private const val STATE_MAGIC = "ZPST1"
    private const val FLUSH_EVERY_BLOCKS = 16
    private const val GCM_IV_LEN = 12
    private const val MAGIC_LEN = 8
    private const val STREAM_CIPHER_BUF_SIZE = 64 * 1024

    class BlockReader internal constructor(
        private val mediaFile: File,
        private val header: DatabaseEncryption.ZMedia2Header?,
        legacyBlockSize: Int,
        legacyTotalBytes: Long,
    ) : Closeable {
        private val raf: RandomAccessFile? =
            if (header != null) RandomAccessFile(mediaFile, "r") else null
        private val channel = raf?.channel
        private val slotScratch: ByteArray? =
            header?.let { ByteArray(it.blockPlainSize + DatabaseEncryption.ZMEDIA2_BLOCK_OVERHEAD_BYTES) }

        private var legacyStream: LegacyZMedia1Reader? = null

        val blockPlainSize: Int = header?.blockPlainSize ?: legacyBlockSize
        val totalPlainBytes: Long = header?.totalPlainBytes ?: legacyTotalBytes
        val totalBlocks: Int = DatabaseEncryption.zmedia2BlockCount(totalPlainBytes, blockPlainSize)

        @Synchronized
        fun readBlock(
            blockIndex: Int,
            reusableOut: ByteArray,
        ): Int {
            if (blockIndex !in 0 until totalBlocks || reusableOut.size < blockPlainSize) return -1
            val h = header
            return if (h != null) {
                readZMedia2Block(h, blockIndex, reusableOut)
            } else {
                readZMedia1Block(blockIndex, reusableOut)
            }
        }

        private fun readZMedia2Block(
            h: DatabaseEncryption.ZMedia2Header,
            blockIndex: Int,
            reusableOut: ByteArray,
        ): Int {
            val ch = channel
            val scratch = slotScratch
            var result = -1
            if (ch != null && scratch != null) {
                val expectedPlain = DatabaseEncryption.zmedia2BlockPlainLen(blockIndex, h.totalPlainBytes, h.blockPlainSize)
                val slotLen = expectedPlain + DatabaseEncryption.ZMEDIA2_BLOCK_OVERHEAD_BYTES
                val offset = DatabaseEncryption.zmedia2BlockOffset(blockIndex, h.blockPlainSize)
                val bb = ByteBuffer.wrap(scratch, 0, slotLen)
                ch.position(offset)
                var eof = false
                while (bb.hasRemaining() && !eof) {
                    val r = ch.read(bb)
                    if (r == -1) eof = true
                }
                if (!eof) {
                    result =
                        DatabaseEncryption.decryptZMedia2BlockInto(
                            slotBytes = scratch,
                            slotLen = slotLen,
                            blockIndex = blockIndex,
                            fileNonce = h.fileNonce,
                            outPlain = reusableOut,
                        )
                }
            }
            return result
        }

        private fun readZMedia1Block(
            blockIndex: Int,
            reusableOut: ByteArray,
        ): Int {
            val current = legacyStream
            val reader =
                if (current == null || current.nextBlockIndex > blockIndex) {
                    current?.close()
                    LegacyZMedia1Reader(mediaFile, blockPlainSize).also { legacyStream = it }
                } else {
                    current
                }
            while (reader.nextBlockIndex < blockIndex) {
                val skipped = reader.readNextBlock(reusableOut)
                if (skipped <= 0) return -1
            }
            return reader.readNextBlock(reusableOut)
        }

        override fun close() {
            runCatching { channel?.close() }
            runCatching { raf?.close() }
            runCatching { legacyStream?.close() }
            legacyStream = null
        }
    }

    private class LegacyZMedia1Reader(
        mediaFile: File,
        private val blockPlainSize: Int,
    ) : Closeable {
        private val input = FileInputStream(mediaFile)
        private val cipher: Cipher
        private val rawBuf = ByteArray(STREAM_CIPHER_BUF_SIZE)
        private val pendingPlain = ByteArray(blockPlainSize * 2)
        private var pendingStart = 0
        private var pendingEnd = 0
        private var cipherFinished = false
        var nextBlockIndex: Int = 0
            private set

        init {
            val magic = ByteArray(MAGIC_LEN)
            val mRead = readExact(input, magic, MAGIC_LEN)
            val iv = ByteArray(GCM_IV_LEN)
            val ivRead =
                if (mRead == MAGIC_LEN && DatabaseEncryption.isZMedia1Magic(magic)) {
                    readExact(input, iv, GCM_IV_LEN)
                } else {
                    0
                }
            require(ivRead == GCM_IV_LEN) { "Invalid ZMEDIA1 header" }
            cipher = DatabaseEncryption.initZMedia1DecryptCipher(iv)
        }

        fun readNextBlock(out: ByteArray): Int {
            while (pendingEnd - pendingStart < blockPlainSize && !cipherFinished) {
                compactPending()
                val read = input.read(rawBuf)
                val plain =
                    if (read == -1) {
                        cipherFinished = true
                        cipher.doFinal()
                    } else {
                        cipher.update(rawBuf, 0, read)
                    }
                if (plain != null && plain.isNotEmpty()) {
                    System.arraycopy(plain, 0, pendingPlain, pendingEnd, plain.size)
                    pendingEnd += plain.size
                }
            }
            val avail = pendingEnd - pendingStart
            return if (avail <= 0) {
                -1
            } else {
                val toCopy = minOf(avail, blockPlainSize)
                System.arraycopy(pendingPlain, pendingStart, out, 0, toCopy)
                pendingStart += toCopy
                nextBlockIndex++
                toCopy
            }
        }

        private fun compactPending() {
            if (pendingStart > 0) {
                val remaining = pendingEnd - pendingStart
                if (remaining > 0) {
                    System.arraycopy(pendingPlain, pendingStart, pendingPlain, 0, remaining)
                }
                pendingStart = 0
                pendingEnd = remaining
            }
        }

        override fun close() {
            runCatching { input.close() }
        }
    }

    fun openBlockReader(
        context: PlatformContext,
        mediaId: String,
        knownTotalPlainBytes: Long = 0L,
    ): BlockReader? {
        val file = resolveTransferMediaFile(context, mediaId)
        val headerBytes = ByteArray(DatabaseEncryption.ZMEDIA2_HEADER_BYTES)
        val headerRead =
            if (file != null && file.exists() && file.isFile) {
                runCatching { FileInputStream(file).use { it.read(headerBytes) } }.getOrDefault(0)
            } else {
                0
            }
        if (file == null || headerRead < MAGIC_LEN) return null
        val magic = headerBytes.copyOfRange(0, MAGIC_LEN)
        return when {
            DatabaseEncryption.isZMedia2Magic(magic) && headerRead >= DatabaseEncryption.ZMEDIA2_HEADER_BYTES -> {
                DatabaseEncryption.parseZMedia2Header(headerBytes)?.let { parsed ->
                    BlockReader(
                        mediaFile = file,
                        header = parsed,
                        legacyBlockSize = parsed.blockPlainSize,
                        legacyTotalBytes = parsed.totalPlainBytes,
                    )
                }
            }
            DatabaseEncryption.isZMedia1Magic(magic) -> {
                val plainSize =
                    if (knownTotalPlainBytes > 0L) knownTotalPlainBytes else computeZMedia1PlainLength(file)
                plainSize.takeIf { it > 0L }?.let { validSize ->
                    BlockReader(
                        mediaFile = file,
                        header = null,
                        legacyBlockSize = ChatRichLimits.WEBRTC_BLOCK_SIZE_BYTES,
                        legacyTotalBytes = validSize,
                    )
                }
            }
            else -> null
        }
    }

    private fun computeZMedia1PlainLength(file: File): Long {
        var total = 0L
        val counting =
            object : OutputStream() {
                override fun write(b: Int) {
                    total++
                }

                override fun write(
                    b: ByteArray,
                    off: Int,
                    len: Int,
                ) {
                    total += len
                }
            }
        val ok =
            runCatching {
                file.inputStream().use { DatabaseEncryption.decryptStream(it, counting) }
            }.getOrDefault(false)
        return if (ok) total else -1L
    }

    class ResumableBlockWriter(
        private val partFile: File,
        private val stateFile: File,
        val transferId: String,
        val mediaId: String,
        val totalPlainBytes: Long,
        val blockPlainSize: Int,
        val expectedFileSha256: String,
    ) : Closeable {
        val totalBlocks: Int = DatabaseEncryption.zmedia2BlockCount(totalPlainBytes, blockPlainSize)
        private val bitmapByteCount = (totalBlocks + 7) / 8
        private val receivedBitmap: BitSet
        private val fileNonce: ByteArray
        private val raf: RandomAccessFile
        private val channel: FileChannel
        private var dirtyWrites = 0
        private var closed = false

        init {
            partFile.parentFile?.let { parent ->
                if (!parent.exists()) parent.mkdirs()
            }
            val loaded = loadMatchingState()
            if (loaded != null && partFile.exists() && partFile.length() >= DatabaseEncryption.ZMEDIA2_HEADER_BYTES) {
                fileNonce = loaded.first
                receivedBitmap = loaded.second
                raf = RandomAccessFile(partFile, "rw")
                channel = raf.channel
            } else {
                fileNonce = DatabaseEncryption.generateZMedia2FileNonce()
                receivedBitmap = BitSet(totalBlocks)
                if (partFile.exists()) partFile.delete()
                raf = RandomAccessFile(partFile, "rw")
                channel = raf.channel
                val header =
                    DatabaseEncryption.buildZMedia2Header(
                        blockPlainSize = blockPlainSize,
                        totalPlainBytes = totalPlainBytes,
                        fileNonce = fileNonce,
                    )
                raf.seek(0L)
                raf.write(header)
                persistStateNow()
            }
        }

        @Synchronized
        fun getReceivedBitmap(): BitSet = receivedBitmap.clone() as BitSet

        @Synchronized
        fun getReceivedCount(): Int = receivedBitmap.cardinality()

        @Synchronized
        fun getContiguousCompletedBlocks(): Int =
            receivedBitmap.nextClearBit(0).coerceAtMost(totalBlocks)

        @Synchronized
        fun getReceivedAboveContiguous(limit: Int = 64): List<Int> {
            val contiguous = getContiguousCompletedBlocks()
            if (contiguous >= totalBlocks) return emptyList()
            val out = ArrayList<Int>(minOf(limit, 32))
            var idx = receivedBitmap.nextSetBit(contiguous)
            while (idx in 0 until totalBlocks && out.size < limit) {
                out.add(idx)
                idx = receivedBitmap.nextSetBit(idx + 1)
            }
            return out
        }

        @Synchronized
        fun getNextMissingBlockIndex(fromIndex: Int = 0): Int {
            val next = receivedBitmap.nextClearBit(fromIndex.coerceAtLeast(0))
            return if (next < totalBlocks) next else -1
        }

        @Synchronized
        fun isBlockReceived(blockIndex: Int): Boolean =
            blockIndex in 0 until totalBlocks && receivedBitmap.get(blockIndex)

        @Synchronized
        fun writeBlock(
            blockIndex: Int,
            plainBytes: ByteArray,
            length: Int,
        ): Boolean {
            val expectedLen =
                if (!closed && blockIndex in 0 until totalBlocks) {
                    DatabaseEncryption.zmedia2BlockPlainLen(blockIndex, totalPlainBytes, blockPlainSize)
                } else {
                    -1
                }
            val validArgs = expectedLen > 0 && length == expectedLen && length <= plainBytes.size
            if (!validArgs) return false

            val encryptedSlot =
                DatabaseEncryption.encryptZMedia2Block(
                    plainBytes = plainBytes,
                    offset = 0,
                    length = length,
                    blockIndex = blockIndex,
                    fileNonce = fileNonce,
                )
            val offset = DatabaseEncryption.zmedia2BlockOffset(blockIndex, blockPlainSize)
            channel.position(offset)
            val bb = ByteBuffer.wrap(encryptedSlot)
            while (bb.hasRemaining()) {
                channel.write(bb)
            }

            receivedBitmap.set(blockIndex)
            dirtyWrites++
            if (dirtyWrites >= FLUSH_EVERY_BLOCKS) {
                persistStateNow()
                dirtyWrites = 0
            }
            return true
        }

        @Synchronized
        fun flushState() {
            if (!closed && dirtyWrites > 0) {
                persistStateNow()
                dirtyWrites = 0
            }
        }

        @Synchronized
        fun commitIfComplete(targetEncryptedFile: File): Boolean {
            if (closed || receivedBitmap.cardinality() < totalBlocks) return false
            persistStateNow()
            dirtyWrites = 0
            channel.force(true)

            val committed =
                if (verifyAssembledSha256()) {
                    closed = true
                    runCatching { channel.close() }
                    runCatching { raf.close() }
                    commitTransferPartFile(partFile, stateFile, targetEncryptedFile)
                } else {
                    false
                }
            return committed
        }

        private fun verifyAssembledSha256(): Boolean {
            val digest = MessageDigest.getInstance("SHA-256")
            val scratch = ByteArray(blockPlainSize + DatabaseEncryption.ZMEDIA2_BLOCK_OVERHEAD_BYTES)
            val plainOut = ByteArray(blockPlainSize)
            var valid = true
            var blockIdx = 0
            while (blockIdx < totalBlocks && valid) {
                val expectedPlain = DatabaseEncryption.zmedia2BlockPlainLen(blockIdx, totalPlainBytes, blockPlainSize)
                val slotLen = expectedPlain + DatabaseEncryption.ZMEDIA2_BLOCK_OVERHEAD_BYTES
                val offset = DatabaseEncryption.zmedia2BlockOffset(blockIdx, blockPlainSize)
                channel.position(offset)
                val bb = ByteBuffer.wrap(scratch, 0, slotLen)
                var eof = false
                while (bb.hasRemaining() && !eof) {
                    if (channel.read(bb) == -1) eof = true
                }
                val decryptedLen =
                    if (!eof) {
                        DatabaseEncryption.decryptZMedia2BlockInto(
                            slotBytes = scratch,
                            slotLen = slotLen,
                            blockIndex = blockIdx,
                            fileNonce = fileNonce,
                            outPlain = plainOut,
                        )
                    } else {
                        -1
                    }
                if (decryptedLen != expectedPlain) {
                    valid = false
                } else {
                    digest.update(plainOut, 0, decryptedLen)
                    blockIdx++
                }
            }
            if (!valid) return false
            val actualHex = digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
            return expectedFileSha256.isBlank() || actualHex.equals(expectedFileSha256.trim(), ignoreCase = true)
        }

        private fun loadMatchingState(): Pair<ByteArray, BitSet>? {
            if (!stateFile.exists() || !stateFile.isFile) return null
            return runCatching {
                DataInputStream(stateFile.inputStream().buffered()).use { dis ->
                    val magic = ByteArray(STATE_MAGIC.length)
                    dis.readFully(magic)
                    val savedTransferId = dis.readUTF()
                    val savedMediaId = dis.readUTF()
                    val savedTotal = dis.readLong()
                    val savedBlock = dis.readInt()
                    val savedSha = dis.readUTF()
                    val nonceLen = dis.readInt()
                    val savedNonce =
                        if (nonceLen == DatabaseEncryption.ZMEDIA2_NONCE_BYTES) {
                            ByteArray(nonceLen).also { dis.readFully(it) }
                        } else {
                            null
                        }
                    val bmpLen = if (savedNonce != null) dis.readInt() else -1
                    val bmpBytes =
                        if (bmpLen == bitmapByteCount) {
                            ByteArray(bmpLen).also { dis.readFully(it) }
                        } else {
                            null
                        }
                    val headerValid = magic.decodeToString() == STATE_MAGIC && savedNonce != null && bmpBytes != null
                    val metadataMatches =
                        savedMediaId == mediaId &&
                            savedTotal == totalPlainBytes &&
                            savedBlock == blockPlainSize &&
                            (expectedFileSha256.isBlank() || savedSha.equals(expectedFileSha256, ignoreCase = true)) &&
                            (transferId.isBlank() || savedTransferId == transferId)
                    if (headerValid && metadataMatches) {
                        savedNonce to BitSet.valueOf(bmpBytes)
                    } else {
                        null
                    }
                }
            }.getOrNull()
        }

        private fun persistStateNow() {
            val tmp = File(stateFile.parentFile, "${stateFile.name}.tmp")
            val rawBitmap = receivedBitmap.toByteArray()
            val fixedBitmap = ByteArray(bitmapByteCount)
            System.arraycopy(rawBitmap, 0, fixedBitmap, 0, minOf(rawBitmap.size, fixedBitmap.size))
            runCatching {
                DataOutputStream(tmp.outputStream().buffered()).use { dos ->
                    dos.writeBytes(STATE_MAGIC)
                    dos.writeUTF(transferId)
                    dos.writeUTF(mediaId)
                    dos.writeLong(totalPlainBytes)
                    dos.writeInt(blockPlainSize)
                    dos.writeUTF(expectedFileSha256)
                    dos.writeInt(fileNonce.size)
                    dos.write(fileNonce)
                    dos.writeInt(fixedBitmap.size)
                    dos.write(fixedBitmap)
                    dos.flush()
                }
                if (stateFile.exists()) stateFile.delete()
                if (!tmp.renameTo(stateFile)) {
                    tmp.copyTo(stateFile, overwrite = true)
                    tmp.delete()
                }
            }.onFailure {
                tmp.delete()
            }
        }

        override fun close() {
            if (closed) return
            flushState()
            closed = true
            runCatching { channel.close() }
            runCatching { raf.close() }
        }
    }

    fun openResumableWriter(
        context: PlatformContext,
        transferId: String,
        mediaId: String,
        totalPlainBytes: Long,
        expectedFileSha256: String,
        blockPlainSize: Int = ChatRichLimits.WEBRTC_BLOCK_SIZE_BYTES,
    ): ResumableBlockWriter? {
        val validSize = totalPlainBytes > 0L
        val parts = if (validSize) resolveTransferPartFiles(context, mediaId) else null
        val usable = parts?.first?.parentFile?.usableSpace ?: 0L
        val required =
            if (totalPlainBytes <= Long.MAX_VALUE - ChatRichLimits.MIN_FREE_DISK_MARGIN_BYTES) {
                totalPlainBytes + ChatRichLimits.MIN_FREE_DISK_MARGIN_BYTES
            } else {
                Long.MAX_VALUE
            }
        val hasSpace = usable <= 0L || usable >= required
        return parts?.takeIf { hasSpace }?.let {
            ResumableBlockWriter(
                partFile = it.first,
                stateFile = it.second,
                transferId = transferId,
                mediaId = mediaId,
                totalPlainBytes = totalPlainBytes,
                blockPlainSize = blockPlainSize,
                expectedFileSha256 = expectedFileSha256,
            )
        }
    }

    private fun readExact(
        input: InputStream,
        dest: ByteArray,
        count: Int,
    ): Int {
        var total = 0
        while (total < count) {
            val r = input.read(dest, total, count - total)
            if (r == -1) break
            total += r
        }
        return total
    }
}
