package dev.zophop.data

import java.io.File
import java.util.Properties

class JvmSettingsStorage(
    private val file: File,
) : SettingsStorage {
    private val lock = Any()
    private val props = Properties()

    init {
        if (file.exists()) {
            runCatching {
                file.inputStream().use { props.load(it) }
            }
        }
    }

    override fun getString(
        key: String,
        default: String,
    ): String = synchronized(lock) { props.getProperty(key) ?: default }

    override fun putString(
        key: String,
        value: String,
    ) {
        synchronized(lock) {
            props.setProperty(key, value)
            persistLocked()
        }
    }

    override fun getInt(
        key: String,
        default: Int,
    ): Int = synchronized(lock) { props.getProperty(key)?.toIntOrNull() ?: default }

    override fun putInt(
        key: String,
        value: Int,
    ) {
        synchronized(lock) {
            props.setProperty(key, value.toString())
            persistLocked()
        }
    }

    override fun getBoolean(
        key: String,
        default: Boolean,
    ): Boolean = synchronized(lock) { props.getProperty(key)?.toBooleanStrictOrNull() ?: default }

    override fun putBoolean(
        key: String,
        value: Boolean,
    ) {
        synchronized(lock) {
            props.setProperty(key, value.toString())
            persistLocked()
        }
    }

    override fun remove(key: String) {
        synchronized(lock) {
            props.remove(key)
            persistLocked()
        }
    }

    private fun persistLocked() {
        file.parentFile?.mkdirs()
        file.outputStream().use { props.store(it, null) }
        runCatching {
            java.nio.file.Files.setPosixFilePermissions(
                file.toPath(),
                setOf(
                    java.nio.file.attribute.PosixFilePermission.OWNER_READ,
                    java.nio.file.attribute.PosixFilePermission.OWNER_WRITE,
                ),
            )
        }
    }
}
