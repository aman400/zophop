package dev.zophop.plugin.api

import platform.Foundation.NSDate
import platform.Foundation.NSLock
import platform.Foundation.timeIntervalSince1970

actual interface PlatformParcelable

actual annotation class CommonParcelize

actual interface PlatformParceler<T>

actual annotation class CommonTypeParceler<T, P : PlatformParceler<in T>>

actual object StringPairParceler : PlatformParceler<Pair<String, String>>

actual abstract class PlatformContext

private class SynchronizedMutableMap(
    initial: Map<String, Any>,
) : MutableMap<String, Any> {
    private val lock = NSLock()
    private val delegate = HashMap<String, Any>(initial)

    private inline fun <T> withLock(block: () -> T): T {
        lock.lock()
        return try {
            block()
        } finally {
            lock.unlock()
        }
    }

    override val size: Int
        get() = withLock { delegate.size }

    override fun isEmpty(): Boolean = withLock { delegate.isEmpty() }

    override fun containsKey(key: String): Boolean = withLock { delegate.containsKey(key) }

    override fun containsValue(value: Any): Boolean = withLock { delegate.containsValue(value) }

    override fun get(key: String): Any? = withLock { delegate[key] }

    override fun put(
        key: String,
        value: Any,
    ): Any? = withLock { delegate.put(key, value) }

    override fun remove(key: String): Any? = withLock { delegate.remove(key) }

    override fun putAll(from: Map<out String, Any>) = withLock { delegate.putAll(from) }

    override fun clear() = withLock { delegate.clear() }

    override val keys: MutableSet<String>
        get() = withLock { delegate.keys.toMutableSet() }

    override val values: MutableCollection<Any>
        get() = withLock { delegate.values.toMutableList() }

    override val entries: MutableSet<MutableMap.MutableEntry<String, Any>>
        get() = withLock { delegate.entries.toMutableSet() }

    fun snapshot(): Map<String, Any> = withLock { HashMap(delegate) }
}

internal actual fun createThreadSafeStringAnyMap(initial: Map<String, Any>): MutableMap<String, Any> =
    SynchronizedMutableMap(initial)

internal actual fun threadSafeSnapshot(map: MutableMap<String, Any>): Map<String, Any> =
    if (map is SynchronizedMutableMap) map.snapshot() else HashMap(map)

private const val HEX_DIGITS = "0123456789ABCDEF"

internal actual fun urlEncodeUtf8(value: String): String {
    val bytes = value.encodeToByteArray()
    return buildString(bytes.size) {
        for (byte in bytes) {
            val code = byte.toInt() and 0xFF
            val ch = code.toChar()
            when {
                ch == ' ' -> append('+')
                ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '-' || ch == '_' || ch == '.' || ch == '*' ->
                    append(ch)
                else -> {
                    append('%')
                    append(HEX_DIGITS[code ushr 4])
                    append(HEX_DIGITS[code and 0x0F])
                }
            }
        }
    }
}

internal actual fun miniAppCurrentEpochMillis(): Long =
    (NSDate().timeIntervalSince1970 * 1000.0).toLong()
