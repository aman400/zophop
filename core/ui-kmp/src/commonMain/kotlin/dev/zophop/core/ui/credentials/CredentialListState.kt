package dev.zophop.core.ui.credentials

import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe

enum class CredentialSortOption(
    val label: String,
    val shortLabel: String,
) {
    NAME_ASC("Name (A–Z)", "A–Z"),
    NAME_DESC("Name (Z–A)", "Z–A"),
    CREATED_DESC("Newest created", "Newest"),
    CREATED_ASC("Oldest created", "Oldest"),
    UPDATED_DESC("Recently updated", "Updated"),
    TYPE("Type", "Type"),
}

private val CREDENTIAL_TYPE_ORDER =
    listOf(
        CredentialType.BEARER_TOKEN,
        CredentialType.BASIC_AUTH,
        CredentialType.HEADER_SET,
        CredentialType.NTFY_AUTH,
        CredentialType.GOTIFY_AUTH,
        CredentialType.P2P_PEER,
    )

fun filterAndSortCredentials(
    credentials: List<Credential>,
    linkedCredentialIds: Set<String> = emptySet(),
    searchQuery: String = "",
    inUseOnly: Boolean = false,
    typeFilter: String? = null,
    sortOption: CredentialSortOption = CredentialSortOption.NAME_ASC,
): List<Credential> {
    val trimmedQuery = searchQuery.trim()
    val filtered =
        credentials.filter { cred ->
            (!inUseOnly || cred.id in linkedCredentialIds) &&
                (typeFilter.isNullOrBlank() || cred.type.equals(typeFilter, ignoreCase = true)) &&
                matchesCredentialQuery(cred, trimmedQuery)
        }
    return filtered.sortedWith(credentialComparator(sortOption))
}

private fun matchesCredentialQuery(
    cred: Credential,
    query: String,
): Boolean {
    if (query.isEmpty()) return true
    return cred.name.contains(query, ignoreCase = true) ||
        cred.type.contains(query, ignoreCase = true) ||
        cred.type.replace("_", " ").contains(query, ignoreCase = true) ||
        cred.dataMap["username"].orEmpty().contains(query, ignoreCase = true) ||
        formatCompactCredentialTypeLabel(cred.type).contains(query, ignoreCase = true) ||
        cred.id.contains(query, ignoreCase = true)
}

private fun credentialComparator(sortOption: CredentialSortOption): Comparator<Credential> =
    when (sortOption) {
        CredentialSortOption.NAME_ASC ->
            compareBy<Credential> { it.name.lowercase() }.thenBy { it.id }
        CredentialSortOption.NAME_DESC ->
            compareByDescending<Credential> { it.name.lowercase() }.thenBy { it.id }
        CredentialSortOption.CREATED_DESC ->
            compareByDescending<Credential> { it.createdAt }
                .thenBy { it.name.lowercase() }
                .thenBy { it.id }
        CredentialSortOption.CREATED_ASC ->
            compareBy<Credential> { it.createdAt }
                .thenBy { it.name.lowercase() }
                .thenBy { it.id }
        CredentialSortOption.UPDATED_DESC ->
            compareByDescending<Credential> { it.updatedAt }
                .thenBy { it.name.lowercase() }
                .thenBy { it.id }
        CredentialSortOption.TYPE ->
            compareBy<Credential> { it.type.lowercase() }
                .thenBy { it.name.lowercase() }
                .thenBy { it.id }
    }

fun extractAvailableCredentialTypes(credentials: List<Credential>): List<String> {
    val present = credentials.map { it.type }.toSet()
    val ordered = CREDENTIAL_TYPE_ORDER.filter { it in present }
    val extras = (present - CREDENTIAL_TYPE_ORDER.toSet()).sorted()
    return ordered + extras
}

fun formatCompactCredentialTypeLabel(type: String): String =
    when (type.uppercase()) {
        CredentialType.BEARER_TOKEN -> "Bearer"
        CredentialType.BASIC_AUTH -> "Basic Auth"
        CredentialType.HEADER_SET -> "Headers"
        CredentialType.NTFY_AUTH -> "Ntfy"
        CredentialType.GOTIFY_AUTH -> "Gotify"
        CredentialType.P2P_PEER -> "P2P Peers"
        CredentialType.MAPLIBRE_STYLE -> "MapLibre"
        CredentialType.IMMICH_AUTH -> "Immich"
        else ->
            type
                .replace('_', ' ')
                .lowercase()
                .replaceFirstChar { it.uppercase() }
    }

fun findCredentialLinkedWorkflows(
    workflows: List<Workflow>,
    credentialId: String,
): List<Workflow> =
    workflows.filter { wf ->
        wf.nodes.any { node ->
            parseJsonObjectSafe(node.configJson).optString("credentialId") == credentialId
        }
    }

enum class CredentialProbeProtocol(
    val badge: String,
) {
    HTTP("HTTP"),
    HTTPS("HTTPS"),
    WSS("WSS"),
    SMTP("SMTP"),
    TELEGRAM("TELEGRAM"),
    PING("PING"),
}

enum class CredentialProbeLogLevel {
    INFO,
    STDOUT,
    COMMAND,
    SUCCESS,
    ERROR,
}

fun resolveCredentialHealthcheckProtocol(
    credentialType: String,
    credentialDataMap: Map<String, String>,
): CredentialProbeProtocol =
    when (credentialType.uppercase()) {
        CredentialType.SMTP_AUTH -> CredentialProbeProtocol.SMTP
        CredentialType.RELAY_AUTH -> CredentialProbeProtocol.WSS
        CredentialType.TELEGRAM_AUTH, CredentialType.TELEGRAM_BOT -> CredentialProbeProtocol.TELEGRAM
        "PING" -> CredentialProbeProtocol.PING
        else -> {
            val url =
                credentialDataMap["serverUrl"]
                    ?: credentialDataMap["baseUrl"]
                    ?: credentialDataMap["url"]
                    ?: credentialDataMap["styleUrl"]
                    ?: ""
            if (url.trim().startsWith("http://", ignoreCase = true)) {
                CredentialProbeProtocol.HTTP
            } else {
                CredentialProbeProtocol.HTTPS
            }
        }
    }

fun resolveCredentialHealthcheckTargetHost(
    credentialType: String,
    credentialDataMap: Map<String, String>,
): String =
    credentialDataMap["serverUrl"]
        ?: credentialDataMap["relayUrl"]
        ?: credentialDataMap["host"]
        ?: credentialDataMap["smtpHost"]
        ?: credentialDataMap["styleUrl"]
        ?: credentialDataMap["url"]
        ?: credentialType.uppercase()

fun classifyProbeLogLevel(line: String): CredentialProbeLogLevel =
    when {
        line.contains("PASS:") -> CredentialProbeLogLevel.SUCCESS
        line.contains("FAIL:") -> CredentialProbeLogLevel.ERROR
        line.contains("> ") || line.contains("GET ") || line.contains("TCP ") || line.contains("TLS ") ->
            CredentialProbeLogLevel.COMMAND
        else -> CredentialProbeLogLevel.STDOUT
    }
