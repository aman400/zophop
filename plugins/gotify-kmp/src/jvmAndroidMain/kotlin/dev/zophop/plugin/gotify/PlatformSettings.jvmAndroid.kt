package dev.zophop.plugin.gotify

import dev.zophop.plugin.api.PlatformContext

internal expect fun isGotifyInsecureHttpAllowed(appContext: PlatformContext?): Boolean
