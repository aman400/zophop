package dev.zophop.plugin.p2p

internal expect fun p2pRandomUuid(): String

internal expect fun p2pCurrentEpochMillis(): Long

internal expect fun p2pDefaultLocalDeviceName(): String

internal expect fun p2pLogDebug(
    tag: String,
    message: String,
)

internal expect fun p2pLogInfo(
    tag: String,
    message: String,
)

internal expect fun p2pLogWarn(
    tag: String,
    message: String,
    error: Throwable? = null,
)

data class GeneratedCertIdentity(
    val certPem: String,
    val privateKeyBase64: String,
    val pinSha256: String,
)

internal expect fun p2pGeneratePeerId(): String

internal expect fun p2pGenerateSelfSignedIdentity(peerId: String): GeneratedCertIdentity

internal expect fun p2pNormalizePin(pin: String): String

internal expect fun p2pSha256Hex(input: ByteArray): String

internal fun p2pIsVpnEndpointUrl(endpoint: String): Boolean {
    val trimmed = endpoint.trim()
    val schemeEnd = trimmed.indexOf("://")
    val afterScheme = if (schemeEnd >= 0) trimmed.substring(schemeEnd + 3) else trimmed
    val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
    val host =
        if (authority.startsWith("[")) {
            authority.substringAfter("[").substringBefore("]").lowercase()
        } else {
            authority.substringBefore(':').lowercase()
        }
    if (host.isBlank()) return false
    if (host.endsWith(".ts.net") || host.endsWith(".tailscale.net")) return true
    if (host.startsWith("fd7a:115c:a1e0:")) return true
    val parts = host.split('.').mapNotNull { it.toIntOrNull() }
    return parts.size == 4 && parts[0] == 100 && parts[1] in 64..127
}
