package dev.zophop.feature.calls.domain

data class IceValidationResult(
    val isValid: Boolean,
    val invalidUrls: List<String> = emptyList(),
    val errorMessage: String = "",
)

object IceServerConfigParser {
    private val stunSchemes = setOf("stun", "stuns")
    private val turnSchemes = setOf("turn", "turns")

    fun parseUrlList(raw: String): List<String> =
        raw
            .split(",", "\n", ";")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    fun isValidStunUrl(url: String): Boolean = isValidIceUri(url, stunSchemes)

    fun isValidTurnUrl(url: String): Boolean = isValidIceUri(url, turnSchemes)

    fun validate(
        stunUrlsRaw: String,
        turnUrlRaw: String,
    ): IceValidationResult {
        val stunList = parseUrlList(stunUrlsRaw)
        val turnList = parseUrlList(turnUrlRaw)
        val invalidStun = stunList.filterNot(::isValidStunUrl)
        val invalidTurn = turnList.filterNot(::isValidTurnUrl)
        val invalidAll = invalidStun + invalidTurn
        val message =
            when {
                invalidStun.isNotEmpty() ->
                    "Invalid STUN URL: ${invalidStun.first()} (expected stun:host:port)"
                invalidTurn.isNotEmpty() ->
                    "Invalid TURN URL: ${invalidTurn.first()} (expected turn: or turns: URI)"
                else -> ""
            }
        return IceValidationResult(
            isValid = invalidAll.isEmpty(),
            invalidUrls = invalidAll,
            errorMessage = message,
        )
    }

    fun buildIceConfig(
        enabled: Boolean,
        stunUrlsRaw: String,
        turnUrlRaw: String,
        turnUsername: String,
        turnPassword: String,
        forceRelay: Boolean,
    ): CallIceConfig {
        if (!enabled) return CallIceConfig()

        val servers = mutableListOf<CallIceServer>()
        val validStun = parseUrlList(stunUrlsRaw).filter(::isValidStunUrl)
        if (validStun.isNotEmpty()) {
            servers.add(CallIceServer(urls = validStun))
        }

        val validTurn = parseUrlList(turnUrlRaw).filter(::isValidTurnUrl)
        if (validTurn.isNotEmpty()) {
            servers.add(
                CallIceServer(
                    urls = validTurn,
                    username = turnUsername.trim(),
                    credential = turnPassword,
                ),
            )
        }

        val canForceRelay = forceRelay && validTurn.isNotEmpty()
        return CallIceConfig(
            iceServers = servers,
            forceRelay = canForceRelay,
        )
    }

    private fun isValidIceUri(
        raw: String,
        allowedSchemes: Set<String>,
    ): Boolean {
        val trimmed = raw.trim()
        val colonIdx = trimmed.indexOf(':')
        var valid = false
        if (trimmed.isNotEmpty() && trimmed.none { it.isWhitespace() } && colonIdx > 0) {
            val scheme = trimmed.substring(0, colonIdx).lowercase()
            val afterColon = trimmed.substring(colonIdx + 1)
            if (scheme in allowedSchemes && afterColon.isNotBlank() && !afterColon.startsWith("//")) {
                valid = isValidHostPortAuthority(afterColon.substringBefore('?'))
            }
        }
        return valid
    }

    private fun isValidHostPortAuthority(authority: String): Boolean {
        if (authority.isBlank() || authority.contains('/')) return false
        val host: String
        val portStr: String?
        if (authority.startsWith("[")) {
            val closeBracket = authority.indexOf(']')
            if (closeBracket <= 1) return false
            host = authority.substring(1, closeBracket)
            val rest = authority.substring(closeBracket + 1)
            portStr =
                when {
                    rest.isEmpty() -> null
                    rest.startsWith(":") -> rest.substring(1)
                    else -> return false
                }
        } else {
            val colonIdx = authority.indexOf(':')
            if (colonIdx == -1) {
                host = authority
                portStr = null
            } else {
                if (authority.indexOf(':', colonIdx + 1) != -1) return false
                host = authority.substring(0, colonIdx)
                portStr = authority.substring(colonIdx + 1)
            }
        }
        val port = if (portStr == null) null else portStr.toIntOrNull() ?: return false
        return host.isNotBlank() && (port == null || port in 1..65535)
    }
}
