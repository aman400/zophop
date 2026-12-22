package dev.zophop.plugin.gotify

import dev.zophop.data.EncryptedSettingsRepository
import dev.zophop.plugin.api.PlatformContext

internal actual fun isGotifyInsecureHttpAllowed(appContext: PlatformContext?): Boolean =
    appContext?.let {
        runCatching { EncryptedSettingsRepository(it).getSettings().allowInsecureHttp }.getOrDefault(false)
    } ?: false
