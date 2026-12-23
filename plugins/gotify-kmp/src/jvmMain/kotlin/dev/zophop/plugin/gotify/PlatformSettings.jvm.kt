package dev.zophop.plugin.gotify

import dev.zophop.data.EncryptedSettingsRepository
import dev.zophop.data.JvmSettingsStorage
import dev.zophop.plugin.api.PlatformContext
import java.io.File

internal actual fun isGotifyInsecureHttpAllowed(appContext: PlatformContext?): Boolean {
    val file = File(System.getProperty("user.home"), ".zophop/settings.properties")
    if (!file.exists()) return false
    return runCatching {
        EncryptedSettingsRepository(JvmSettingsStorage(file)).getSettings().allowInsecureHttp
    }.getOrDefault(false)
}
