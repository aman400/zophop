package dev.zophop.plugin.ntfy

import dev.zophop.data.EncryptedSettingsRepository
import dev.zophop.plugin.api.PlatformContext

internal actual fun isNtfyInsecureHttpAllowed(appContext: PlatformContext?): Boolean =
    appContext?.let {
        runCatching { EncryptedSettingsRepository(it).getSettings().allowInsecureHttp }.getOrDefault(false)
    } ?: false
