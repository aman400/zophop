package dev.zophop.plugin.ntfy

import dev.zophop.data.EncryptedSettingsRepository
import dev.zophop.data.JvmSettingsStorage
import dev.zophop.plugin.api.PlatformContext
import java.io.File

internal actual fun isNtfyInsecureHttpAllowed(appContext: PlatformContext?): Boolean {
    val file = File(System.getProperty("user.home"), ".zophop/settings.properties")
    if (!file.exists()) return false
    return runCatching {
        EncryptedSettingsRepository(JvmSettingsStorage(file)).getSettings().allowInsecureHttp
    }.getOrDefault(false)
}
