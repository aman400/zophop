package dev.zophop.network

import dev.zophop.plugin.api.UrlSecurityValidator

object UrlValidator {
    /**
     * Validates whether a URL meets security requirements.
     * Enforces HTTPS by default and rejects embedded credentials (`user:pass@host`)
     * or link-local metadata addresses (`169.254.0.0/16`, `fe80::/10`).
     * HTTP is rejected except for localhost, or private/Tailscale IP addresses
     * when [allowInsecurePrivateHttp] is true.
     */
    fun isValidUrl(
        url: String,
        allowInsecurePrivateHttp: Boolean = false,
    ): Boolean = UrlSecurityValidator.isValidUrl(url, allowInsecurePrivateHttp)
}
