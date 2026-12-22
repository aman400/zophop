package dev.zophop.plugin.ntfy

import dev.zophop.plugin.api.PlatformContext

internal expect fun isNtfyInsecureHttpAllowed(appContext: PlatformContext?): Boolean
