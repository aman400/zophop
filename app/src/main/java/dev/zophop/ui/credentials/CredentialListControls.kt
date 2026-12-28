@file:Suppress("MatchingDeclarationName")

package dev.zophop.ui.credentials

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.CredentialType
import java.util.Locale

enum class CredentialSortOption(
    val label: String,
    val shortLabel: String,
) {
    NAME_ASC("Name (A–Z)", "A–Z"),
    NAME_DESC("Name (Z–A)", "Z–A"),
    CREATED_DESC("Newest created", "Newest"),
    CREATED_ASC("Oldest created", "Oldest"),
    UPDATED_DESC("Recently updated", "Updated"),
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
    if (cred.name.contains(query, ignoreCase = true)) return true
    if (cred.type.contains(query, ignoreCase = true)) return true
    if (cred.type.replace("_", " ").contains(query, ignoreCase = true)) return true
    if (formatCompactCredentialTypeLabel(cred.type).contains(query, ignoreCase = true)) return true
    if (cred.id.contains(query, ignoreCase = true)) return true
    return false
}

private fun credentialComparator(sortOption: CredentialSortOption): Comparator<Credential> =
    when (sortOption) {
        CredentialSortOption.NAME_ASC ->
            compareBy<Credential> { it.name.lowercase(Locale.ROOT) }.thenBy { it.id }
        CredentialSortOption.NAME_DESC ->
            compareByDescending<Credential> { it.name.lowercase(Locale.ROOT) }.thenBy { it.id }
        CredentialSortOption.CREATED_DESC ->
            compareByDescending<Credential> { it.createdAt }
                .thenBy { it.name.lowercase(Locale.ROOT) }
                .thenBy { it.id }
        CredentialSortOption.CREATED_ASC ->
            compareBy<Credential> { it.createdAt }
                .thenBy { it.name.lowercase(Locale.ROOT) }
                .thenBy { it.id }
        CredentialSortOption.UPDATED_DESC ->
            compareByDescending<Credential> { it.updatedAt }
                .thenBy { it.name.lowercase(Locale.ROOT) }
                .thenBy { it.id }
    }

fun extractAvailableCredentialTypes(credentials: List<Credential>): List<String> {
    val present = credentials.map { it.type }.toSet()
    val ordered = CREDENTIAL_TYPE_ORDER.filter { it in present }
    val extras = (present - CREDENTIAL_TYPE_ORDER.toSet()).sorted()
    return ordered + extras
}

fun formatCompactCredentialTypeLabel(type: String): String =
    when (type.uppercase(Locale.ROOT)) {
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
                .lowercase(Locale.ROOT)
                .replaceFirstChar { it.titlecase(Locale.ROOT) }
    }

@Suppress("LongParameterList")
@Composable
fun CredentialFilterStrip(
    totalCount: Int,
    inUseCount: Int,
    inUseOnly: Boolean,
    onInUseOnlyChange: (Boolean) -> Unit,
    typeFilter: String?,
    availableTypes: List<String>,
    onTypeFilterChange: (String?) -> Unit,
    sortOption: CredentialSortOption,
    hasActiveControls: Boolean,
    onResetFilters: () -> Unit,
    modifier: Modifier = Modifier,
    onSortOptionChange: ((CredentialSortOption) -> Unit)? = null,
) {
    var showSortDropdown by remember { mutableStateOf(false) }

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item(key = "cred_all", contentType = "pill") {
            CredentialCompactPill(
                label = "All ($totalCount)",
                selected = !inUseOnly && typeFilter == null,
                onClick = {
                    onInUseOnlyChange(false)
                    onTypeFilterChange(null)
                },
            )
        }

        if (inUseCount > 0 || inUseOnly) {
            item(key = "cred_in_use", contentType = "pill") {
                CredentialCompactPill(
                    label = "In Use ($inUseCount)",
                    selected = inUseOnly,
                    onClick = { onInUseOnlyChange(!inUseOnly) },
                )
            }
        }

        if (availableTypes.size > 1 || typeFilter != null) {
            item(key = "cred_divider", contentType = "divider") {
                Box(
                    modifier =
                        Modifier
                            .padding(horizontal = 2.dp)
                            .width(1.dp)
                            .height(16.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                )
            }
            items(
                items = availableTypes,
                key = { "cred_type_$it" },
                contentType = { "pill" },
            ) { type ->
                val selected = typeFilter.equals(type, ignoreCase = true)
                CredentialCompactPill(
                    label = formatCompactCredentialTypeLabel(type),
                    selected = selected,
                    onClick = { onTypeFilterChange(if (selected) null else type) },
                )
            }
        }

        if (onSortOptionChange != null && sortOption != CredentialSortOption.NAME_ASC) {
            item(key = "cred_sort_pill", contentType = "pill") {
                Box {
                    CredentialCompactPill(
                        label = "Sort: ${sortOption.shortLabel}",
                        selected = true,
                        icon = Icons.AutoMirrored.Filled.Sort,
                        onClick = { showSortDropdown = true },
                    )
                    CredentialSortDropdownMenu(
                        expanded = showSortDropdown,
                        selectedOption = sortOption,
                        onSelect = {
                            showSortDropdown = false
                            onSortOptionChange(it)
                        },
                        onDismiss = { showSortDropdown = false },
                    )
                }
            }
        }

        if (hasActiveControls) {
            item(key = "cred_reset_pill", contentType = "pill") {
                CredentialCompactPill(
                    label = "Reset",
                    selected = false,
                    icon = Icons.Default.Close,
                    onClick = onResetFilters,
                )
            }
        }
    }
}

@Composable
private fun CredentialCompactPill(
    label: String,
    selected: Boolean,
    icon: ImageVector? = null,
    onClick: () -> Unit,
) {
    val containerColor =
        if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        }
    val contentColor =
        if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    val border =
        if (selected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
        }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        contentColor = contentColor,
        border = border,
        modifier = Modifier.height(30.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
fun CredentialSortDropdownMenu(
    expanded: Boolean,
    selectedOption: CredentialSortOption,
    onSelect: (CredentialSortOption) -> Unit,
    onDismiss: () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        CredentialSortOption.entries.forEach { option ->
            val isSelected = option == selectedOption
            DropdownMenuItem(
                text = {
                    Text(
                        text = option.label,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color =
                            if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                    )
                },
                trailingIcon =
                    if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Selected",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        null
                    },
                onClick = { onSelect(option) },
            )
        }
    }
}

@Composable
fun CredentialFilteredEmptyCard(
    onResetFilters: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors =
            CardDefaults.outlinedCardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.SearchOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(36.dp),
            )
            Text(
                text = "No matching credentials",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "Try adjusting your search query or active filters.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(2.dp))
            OutlinedButton(onClick = onResetFilters) {
                Text("Reset Filters")
            }
        }
    }
}
