package dev.zophop.ui.chats

import android.content.Context
import android.media.MediaDataSource
import android.util.Log
import dev.zophop.data.ChatMediaStore
import dev.zophop.data.DatabaseEncryption
import java.io.File
import java.io.RandomAccessFile
import java.util.LinkedHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Random-access, buffered [MediaDataSource] for ZMEDIA2 block-encrypted videos.
 * Decrypts only the blocks currently needed for playback/seeking and prefetches
 * upcoming blocks on a background thread so video playback starts immediately
 * without decrypting the entire file to disk first.
 *
 * Disk reads are synchronized narrowly under [ioLock] while AES-GCM decryption
 * executes outside [ioLock], preventing background prefetch from stalling the
 * `MediaPlayer` decoder thread on interleaved audio/video reads or seeks.
 */
class ZMedia2MediaDataSource private constructor(
    private val file: File,
    private val header: DatabaseEncryption.ZMedia2Header,
    private val totalBlocks: Int,
) : MediaDataSource() {
    private val lock = Any()
    private val ioLock = Any()
    private val closed = AtomicBoolean(false)
    private val raf = RandomAccessFile(file, "r")
    private val inFlightPrefetch = ConcurrentHashMap.newKeySet<Int>()
    private val blockCache =
        object : LinkedHashMap<Int, ByteArray>(CACHE_CAPACITY_BLOCKS, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, ByteArray>?): Boolean =
                size > CACHE_CAPACITY_BLOCKS
        }
    private val prefetchExecutor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "ZMedia2Prefetch").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY - 1
            }
        }

    @Volatile
    private var lastPrefetchedBlock = -1

    override fun getSize(): Long = header.totalPlainBytes

    override fun readAt(
        position: Long,
        buffer: ByteArray,
        offset: Int,
        size: Int,
    ): Int {
        if (closed.get() || position < 0L || size <= 0) return -1
        if (offset < 0 || offset > buffer.size || size > buffer.size - offset) return -1
        if (position >= header.totalPlainBytes) return -1

        val blockSize = header.blockPlainSize.toLong()
        val maxReadable = minOf(size.toLong(), header.totalPlainBytes - position).toInt()
        var copied = 0
        var lastBlockIdx = -1

        while (copied < maxReadable && !closed.get()) {
            val curPos = position + copied
            val blockIdx = (curPos / blockSize).toInt()
            val offsetInBlock = (curPos % blockSize).toInt()
            val plain = getOrDecryptBlock(blockIdx) ?: return if (copied > 0) copied else -1
            val available = plain.size - offsetInBlock
            if (available <= 0) break
            val toCopy = minOf(available, maxReadable - copied)
            System.arraycopy(plain, offsetInBlock, buffer, offset + copied, toCopy)
            copied += toCopy
            lastBlockIdx = blockIdx
        }

        if (lastBlockIdx >= 0) {
            schedulePrefetch(lastBlockIdx)
        }
        return if (copied > 0) copied else -1
    }

    private fun getOrDecryptBlock(blockIdx: Int): ByteArray? {
        if (blockIdx !in 0 until totalBlocks || closed.get()) return null
        val cached = getCachedBlock(blockIdx)
        return cached ?: run {
            // Read encrypted slot under narrow ioLock, then decrypt AES-GCM lock-free on the calling thread.
            val plain = readAndDecryptBlock(blockIdx)
            if (plain == null) {
                null
            } else {
                synchronized(lock) {
                    if (closed.get()) {
                        null
                    } else {
                        blockCache[blockIdx] = plain
                        plain
                    }
                }
            }
        }
    }

    private fun getCachedBlock(blockIdx: Int): ByteArray? =
        synchronized(lock) {
            if (closed.get()) null else blockCache[blockIdx]
        }

    private fun readAndDecryptBlock(blockIdx: Int): ByteArray? {
        val expectedPlain =
            DatabaseEncryption.zmedia2BlockPlainLen(
                blockIdx,
                header.totalPlainBytes,
                header.blockPlainSize,
            )
        val slotLen = expectedPlain + DatabaseEncryption.ZMEDIA2_BLOCK_OVERHEAD_BYTES
        val fileOffset = DatabaseEncryption.zmedia2BlockOffset(blockIdx, header.blockPlainSize)
        val slotBytes = ByteArray(slotLen)
        val readOk =
            synchronized(ioLock) {
                if (closed.get()) {
                    false
                } else {
                    runCatching {
                        raf.seek(fileOffset)
                        raf.readFully(slotBytes, 0, slotLen)
                        true
                    }.getOrDefault(false)
                }
            }
        if (!readOk || closed.get()) return null
        return DatabaseEncryption.decryptZMedia2Block(
            slotBytes = slotBytes,
            slotLen = slotLen,
            blockIndex = blockIdx,
            fileNonce = header.fileNonce,
        )
    }

    private fun schedulePrefetch(currentBlockIdx: Int) {
        val nextStart = currentBlockIdx + 1
        if (nextStart >= totalBlocks || closed.get() || nextStart == lastPrefetchedBlock) return
        lastPrefetchedBlock = nextStart
        val endInclusive = minOf(totalBlocks - 1, nextStart + PREFETCH_AHEAD_BLOCKS - 1)
        val toFetch =
            (nextStart..endInclusive).filter { idx ->
                !inFlightPrefetch.contains(idx) && getCachedBlock(idx) == null
            }
        if (toFetch.isNotEmpty()) {
            toFetch.forEach { inFlightPrefetch.add(it) }
            runCatching {
                prefetchExecutor.execute {
                    for (idx in toFetch) {
                        try {
                            if (closed.get()) break
                            if (getCachedBlock(idx) == null) {
                                getOrDecryptBlock(idx)
                            }
                        } finally {
                            inFlightPrefetch.remove(idx)
                        }
                    }
                }
            }.onFailure {
                toFetch.forEach { inFlightPrefetch.remove(it) }
            }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        prefetchExecutor.shutdownNow()
        inFlightPrefetch.clear()
        synchronized(lock) {
            blockCache.clear()
        }
        synchronized(ioLock) {
            runCatching { raf.close() }
        }
    }

    companion object {
        private const val TAG = "ZMedia2MediaDataSource"

        // 24 x 256 KiB = 6 MiB LRU cache prevents thrashing on interleaved audio/video tracks & seeks.
        private const val CACHE_CAPACITY_BLOCKS = 24

        // 6 x 256 KiB = 1.5 MiB lookahead keeps high-bitrate 1080p streams buffered smoothly.
        private const val PREFETCH_AHEAD_BLOCKS = 6

        /**
         * Opens a streaming [ZMedia2MediaDataSource] for [mediaId] if the local encrypted
         * file uses the random-access ZMEDIA2 container format, or returns `null` if missing
         * or stored in the legacy single-stream ZMEDIA1 format.
         */
        fun open(
            context: Context,
            mediaId: String,
        ): ZMedia2MediaDataSource? {
            val file = if (mediaId.isNotBlank()) ChatMediaStore.getMediaFile(context, mediaId) else null
            val canProbe =
                file != null && file.exists() && file.isFile && file.length() >= DatabaseEncryption.ZMEDIA2_HEADER_BYTES
            return if (!canProbe) {
                null
            } else {
                runCatching {
                    val headerBytes = ByteArray(DatabaseEncryption.ZMEDIA2_HEADER_BYTES)
                    RandomAccessFile(file, "r").use { probe ->
                        probe.readFully(headerBytes)
                    }
                    val header = DatabaseEncryption.parseZMedia2Header(headerBytes)
                    val totalBlocks =
                        header?.let {
                            DatabaseEncryption.zmedia2BlockCount(it.totalPlainBytes, it.blockPlainSize)
                        } ?: 0
                    if (header != null && totalBlocks > 0) {
                        ZMedia2MediaDataSource(file = file, header = header, totalBlocks = totalBlocks)
                    } else {
                        null
                    }
                }.onFailure { err ->
                    Log.w(TAG, "Falling back from streaming playback for $mediaId", err)
                }.getOrNull()
            }
        }
    }
}
