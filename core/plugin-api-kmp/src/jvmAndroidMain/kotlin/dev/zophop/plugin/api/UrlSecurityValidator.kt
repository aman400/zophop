package dev.zophop.plugin.api

import okhttp3.Dns
import okhttp3.Interceptor
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

object UrlSecurityValidator {
    /**
     * Validates whether a URL meets security requirements.
     * Enforces HTTPS by default and rejects embedded credentials (`user:pass@host`),
     * link-local/metadata addresses (`169.254.0.0/16`, `fe80::/10`), unspecified (`0.0.0.0`, `::`),
     * multicast, and obfuscated integer/octal/hex IP hosts.
     * HTTP is rejected except for localhost, or private/Tailscale IP/local domain addresses
     * when [allowInsecurePrivateHttp] is true.
     */
    fun isValidUrl(
        url: String,
        allowInsecurePrivateHttp: Boolean = false,
    ): Boolean {
        val trimmed = url.trim()
        val uri =
            if (trimmed.isNotBlank()) {
                try {
                    URI.create(trimmed)
                } catch (_: IllegalArgumentException) {
                    null
                }
            } else {
                null
            }
        return uri != null && isValidParsedUri(uri, allowInsecurePrivateHttp)
    }

    /**
     * OkHttp [Dns] wrapper that blocks DNS resolution to metadata, link-local,
     * unspecified, multicast, or disallowed private addresses (DNS rebinding protection).
     */
    fun createSsrfDns(allowInsecurePrivateHttp: () -> Boolean = { false }): Dns =
        Dns { hostname ->
            val addresses = Dns.SYSTEM.lookup(hostname)
            val allowPrivate = allowInsecurePrivateHttp()
            for (addr in addresses) {
                if (isAlwaysBlockedAddress(addr)) {
                    throw IOException("Blocked SSRF target address for host: $hostname")
                }
                if (!allowPrivate && !isExplicitLocalhostName(hostname) && addr.isLoopbackAddress) {
                    throw IOException("Blocked DNS rebinding to loopback address for host: $hostname")
                }
            }
            addresses
        }

    /**
     * Resolves [host] via system DNS and validates every returned [InetAddress] against
     * SSRF restrictions (link-local/metadata, unspecified, multicast, and loopback DNS rebinding).
     */
    @Throws(IOException::class)
    fun resolveAndValidateAddresses(
        host: String,
        allowLoopbackRebinding: Boolean = false,
    ): List<InetAddress> {
        val rawHost = host.trim().lowercase().removePrefix("[").removeSuffix("]").trimEnd('.')
        val unwrappedHost = unwrapIpv4MappedIpv6(rawHost) ?: rawHost
        val hostInvalid =
            rawHost.isBlank() ||
                isMetadataOrLinkLocalOrRestricted(unwrappedHost) ||
                isObfuscatedNumericHost(rawHost)
        if (hostInvalid) {
            throw IOException("Blocked restricted or malformed host: $host")
        }
        val addresses = InetAddress.getAllByName(rawHost).toList()
        val invalidAddress =
            addresses.firstOrNull { addr ->
                val unwrapped = unwrapInetAddress(addr)
                val isLoopbackRebind =
                    !isExplicitLocalhostName(rawHost) &&
                        !isLoopbackIpLiteral(rawHost) &&
                        unwrapped.isLoopbackAddress
                isAlwaysBlockedAddress(addr) || (!allowLoopbackRebinding && isLoopbackRebind)
            }
        if (addresses.isEmpty() || invalidAddress != null) {
            throw IOException("Blocked SSRF target address for host: $host")
        }
        return addresses
    }

    /**
     * OkHttp network [Interceptor] enforcing URL validation (including redirects) and
     * verifying the resolved remote socket [InetAddress] against SSRF/DNS-rebinding rules.
     */
    fun createSsrfNetworkInterceptor(allowInsecurePrivateHttp: () -> Boolean = { false }): Interceptor =
        createSsrfNetworkInterceptorWithPolicy { allowInsecurePrivateHttp() }

    /**
     * OkHttp network [Interceptor] enforcing per-request [allowInsecurePrivateHttpForRequest]
     * policy on URLs (including redirects) and resolved socket addresses.
     */
    fun createSsrfNetworkInterceptorWithPolicy(
        allowInsecurePrivateHttpForRequest: (okhttp3.Request) -> Boolean,
    ): Interceptor =
        Interceptor { chain ->
            val request = chain.request()
            val allowPrivate = allowInsecurePrivateHttpForRequest(request)
            val urlString = request.url.toString()
            if (!isValidUrl(urlString, allowPrivate)) {
                throw IOException("Blocked disallowed or insecure URL: ${request.url.scheme}://${request.url.host}")
            }
            val remoteAddress = chain.connection()?.socket()?.inetAddress
            if (remoteAddress != null) {
                validateResolvedAddress(
                    host = request.url.host,
                    scheme = request.url.scheme,
                    address = remoteAddress,
                    allowInsecurePrivateHttp = allowPrivate,
                )
            }
            chain.proceed(request)
        }

    internal fun validateResolvedAddress(
        host: String,
        scheme: String,
        address: InetAddress,
        allowInsecurePrivateHttp: Boolean,
    ) {
        val unwrapped = unwrapInetAddress(address)
        val isPrivateIp = isPrivateAddress(unwrapped)
        val rejectionReason =
            when {
                isAlwaysBlockedAddress(address) ->
                    "Blocked SSRF network connection to restricted address for $host"
                scheme.equals("http", ignoreCase = true) && !unwrapped.isLoopbackAddress && !allowInsecurePrivateHttp ->
                    "Blocked insecure HTTP connection to non-loopback address for $host"
                scheme.equals("http", ignoreCase = true) && !unwrapped.isLoopbackAddress && !isPrivateIp ->
                    "Blocked HTTP connection to public address for $host"
                !isExplicitLocalhostName(host) && unwrapped.isLoopbackAddress && !isLoopbackIpLiteral(host) ->
                    "Blocked DNS rebinding to loopback address for $host"
                else -> null
            }
        if (rejectionReason != null) {
            throw IOException(rejectionReason)
        }
    }

    private fun isValidParsedUri(
        uri: URI,
        allowInsecurePrivateHttp: Boolean,
    ): Boolean {
        val hasEmbeddedUserInfo = uri.rawUserInfo != null || uri.rawAuthority?.contains('@') == true
        val scheme = uri.scheme?.lowercase()
        val rawHost = uri.host?.lowercase()?.removePrefix("[")?.removeSuffix("]")?.trimEnd('.') ?: ""
        val unwrappedHost = unwrapIpv4MappedIpv6(rawHost) ?: rawHost
        val hostAllowed =
            !hasEmbeddedUserInfo &&
                rawHost.isNotBlank() &&
                !isMetadataOrLinkLocalOrRestricted(unwrappedHost) &&
                !isObfuscatedNumericHost(rawHost)
        return hostAllowed &&
            when (scheme) {
                "https" -> true
                "http" ->
                    isLocalhost(unwrappedHost) ||
                        (allowInsecurePrivateHttp && (isPrivateIp(unwrappedHost) || isLocalDomain(rawHost)))
                else -> false
            }
    }

    private fun isAlwaysBlockedAddress(address: InetAddress): Boolean {
        val unwrapped = unwrapInetAddress(address)
        val isRestrictedFlag =
            unwrapped.isAnyLocalAddress ||
                unwrapped.isLinkLocalAddress ||
                unwrapped.isMulticastAddress
        val bytes = unwrapped.address
        val isRestrictedBytes =
            when (bytes.size) {
                4 -> {
                    val b0 = bytes[0].toInt() and 0xFF
                    val b1 = bytes[1].toInt() and 0xFF
                    // 0.0.0.0/8 ("this" network) and 169.254.0.0/16 (link-local / cloud metadata)
                    b0 == 0 || (b0 == 169 && b1 == 254)
                }
                16 -> {
                    val firstWord = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
                    // fe80::/10 link-local, ff00::/8 multicast
                    (firstWord and 0xFFC0) == 0xFE80 || (bytes[0].toInt() and 0xFF) == 0xFF
                }
                else -> false
            }
        return isRestrictedFlag || isRestrictedBytes
    }

    fun isPrivateAddress(address: InetAddress): Boolean {
        val bytes = address.address
        return address.isSiteLocalAddress ||
            when (bytes.size) {
                4 -> {
                    val b0 = bytes[0].toInt() and 0xFF
                    val b1 = bytes[1].toInt() and 0xFF
                    b0 == 10 ||
                        (b0 == 172 && b1 in 16..31) ||
                        (b0 == 192 && b1 == 168) ||
                        (b0 == 100 && b1 in 64..127)
                }
                16 -> {
                    val b0 = bytes[0].toInt() and 0xFF
                    // Unique Local IPv6 Address fc00::/7
                    (b0 and 0xFE) == 0xFC
                }
                else -> false
            }
    }

    private fun unwrapInetAddress(address: InetAddress): InetAddress {
        if (address is Inet6Address) {
            val bytes = address.address
            val isMapped =
                bytes.size == 16 &&
                    (0..9).all { bytes[it] == 0.toByte() } &&
                    bytes[10] == 0xFF.toByte() &&
                    bytes[11] == 0xFF.toByte()
            if (isMapped) {
                val ipv4Bytes = bytes.copyOfRange(12, 16)
                return Inet4Address.getByAddress(ipv4Bytes)
            }
        }
        return address
    }

    private fun unwrapIpv4MappedIpv6(host: String): String? {
        val mapped = host.removePrefix("::ffff:")
        val hexParts = mapped.split(":")
        val high = hexParts.getOrNull(0)?.toIntOrNull(16)
        val low = hexParts.getOrNull(1)?.toIntOrNull(16)
        return when {
            !host.startsWith("::ffff:") -> null
            parseStrictIpv4(mapped) != null -> mapped
            hexParts.size == 2 && high != null && low != null && high in 0..0xFFFF && low in 0..0xFFFF ->
                "${(high ushr 8) and 0xFF}.${high and 0xFF}.${(low ushr 8) and 0xFF}.${low and 0xFF}"
            else -> null
        }
    }

    private fun isMetadataOrLinkLocalOrRestricted(host: String): Boolean {
        val ipv4 = parseStrictIpv4(host)
        return if (ipv4 != null) {
            val b0 = ipv4[0]
            val b1 = ipv4[1]
            // 0.0.0.0/8, 169.254.0.0/16, 224.0.0.0/4+ multicast/reserved
            b0 == 0 || (b0 == 169 && b1 == 254) || b0 >= 224
        } else {
            host == "::" ||
                host == "0:0:0:0:0:0:0:0" ||
                isLinkLocalOrMulticastIpv6Host(host)
        }
    }

    private fun isLinkLocalOrMulticastIpv6Host(host: String): Boolean {
        val firstSegment = if (host.contains(':')) host.substringBefore(':').toIntOrNull(16) else null
        return firstSegment != null && ((firstSegment and 0xFFC0) == 0xFE80 || (firstSegment and 0xFF00) == 0xFF00)
    }

    private fun isObfuscatedNumericHost(host: String): Boolean {
        val isAllDigits = host.all { it.isDigit() }
        val isHexScalar = host.startsWith("0x") && host.substring(2).all { it in '0'..'9' || it in 'a'..'f' }
        val parts = host.split(".")
        val looksLikeFourNumericParts =
            parts.size == 4 &&
                parts.all { part -> part.isNotEmpty() && part.all { it.isDigit() } } &&
                parseStrictIpv4(host) == null
        return isAllDigits || isHexScalar || looksLikeFourNumericParts
    }

    private fun isExplicitLocalhostName(host: String): Boolean {
        val normalized = host.lowercase().removePrefix("[").removeSuffix("]").trimEnd('.')
        return isLocalhost(normalized)
    }

    private fun isLoopbackIpLiteral(host: String): Boolean {
        val normalized = host.lowercase().removePrefix("[").removeSuffix("]").trimEnd('.')
        val unwrapped = unwrapIpv4MappedIpv6(normalized) ?: normalized
        return unwrapped == "127.0.0.1" || unwrapped == "::1" || unwrapped == "0:0:0:0:0:0:0:1"
    }

    private fun isLocalhost(host: String): Boolean =
        host == "localhost" ||
            host == "127.0.0.1" ||
            host == "::1" ||
            host == "0:0:0:0:0:0:0:1"

    private fun isLocalDomain(host: String): Boolean =
        host.endsWith(".local") ||
            host.endsWith(".lan") ||
            host.endsWith(".internal") ||
            host.endsWith(".ts.net") ||
            host.endsWith(".tailscale.net")

    private fun isPrivateIp(host: String): Boolean {
        val ipParts = parseStrictIpv4(host) ?: return false
        val p1 = ipParts[0]
        val p2 = ipParts[1]
        return when (p1) {
            10 -> true
            172 -> p2 in 16..31
            192 -> p2 == 168
            100 -> p2 in 64..127
            else -> false
        }
    }

    private fun parseStrictIpv4(host: String): IntArray? {
        val parts = host.split(".")
        val parsed =
            if (parts.size == 4) {
                parts.mapNotNull { part ->
                    if (part.isEmpty() || (part.length > 1 && part.startsWith('0'))) {
                        null
                    } else {
                        part.toIntOrNull()?.takeIf { it in 0..255 }
                    }
                }
            } else {
                emptyList()
            }
        return if (parsed.size == 4) parsed.toIntArray() else null
    }
}
