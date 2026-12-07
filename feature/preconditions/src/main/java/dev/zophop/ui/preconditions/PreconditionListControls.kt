package dev.zophop.ui.preconditions

import androidx.compose.foundation.BorderStroke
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
import dev.zophop.data.PreconditionEntity
import dev.zophop.data.getStepCount
import dev.zophop.data.hasNodeType
import dev.zophop.domain.model.PreconditionType
import dev.zophop.ui.workflows.WorkflowUiHelper

enum class PreconditionCategoryFilter(
    val label: String,
) {
    ALL("All"),
    ACTIVE("Active"),
    PAUSED("Paused"),
    NETWORK_VPN("Network & VPN"),
    HEALTHCHECK("Healthchecks"),
    HARDWARE_GPS("Hardware & Battery"),
    CHAINED("Chained"),
}

enum class PreconditionSortOption(
    val label: String,
    val shortLabel: String,
) {
    UPDATED_DESC("Recently updated", "Updated"),
    UPDATED_ASC("Oldest updated", "Oldest"),
    NAME_ASC("Name (A–Z)", "A–Z"),
    NAME_DESC("Name (Z–A)", "Z–A"),
    ACTIVE_FIRST("Active first", "Active"),
}

fun filterAndSortPreconditions(
    preconditions: List<PreconditionEntity>,
    searchQuery: String = "",
    categoryFilter: PreconditionCategoryFilter = PreconditionCategoryFilter.ALL,
    sortOption: PreconditionSortOption = PreconditionSortOption.UPDATED_DESC,
): List<PreconditionEntity> {
    val trimmedQuery = searchQuery.trim()
    val filtered =
        preconditions.filter { prec ->
            matchesCategoryFilter(prec, categoryFilter) &&
                matchesPreconditionQuery(prec, trimmedQuery)
        }
    return filtered.sortedWith(preconditionComparator(sortOption))
}

private fun matchesCategoryFilter(
    prec: PreconditionEntity,
    filter: PreconditionCategoryFilter,
): Boolean =
    when (filter) {
        PreconditionCategoryFilter.ALL -> true
        PreconditionCategoryFilter.ACTIVE -> prec.isEnabled
        PreconditionCategoryFilter.PAUSED -> !prec.isEnabled
        PreconditionCategoryFilter.NETWORK_VPN -> prec.hasNodeType("INTERNET_CHECK", "VPN_CHECK")
        PreconditionCategoryFilter.HEALTHCHECK -> prec.hasNodeType("HTTP_ACTION", "HEALTH_CHECK")
        PreconditionCategoryFilter.HARDWARE_GPS ->
            prec.hasNodeType("SIM_CHECK", "GPS_CHECK", "BATTERY_CHECK", "BLUETOOTH_CHECK")
        PreconditionCategoryFilter.CHAINED ->
            prec.getStepCount() > 1 || prec.type == PreconditionType.CHAINED_CHECK.name
    }

private fun matchesPreconditionQuery(
    prec: PreconditionEntity,
    query: String,
): Boolean {
    if (query.isEmpty()) return true
    if (prec.name.contains(query, ignoreCase = true)) return true
    if (prec.id.contains(query, ignoreCase = true)) return true
    if (prec.type.contains(query, ignoreCase = true)) return true
    if (WorkflowUiHelper.getNodeTitle(prec.type).contains(query, ignoreCase = true)) return true
    if (prec.targetUrl.contains(query, ignoreCase = true)) return true
    if (prec.requiredCarrier.contains(query, ignoreCase = true)) return true
    return false
}

private fun preconditionComparator(sortOption: PreconditionSortOption): Comparator<PreconditionEntity> =
    when (sortOption) {
        PreconditionSortOption.UPDATED_DESC ->
            compareByDescending<PreconditionEntity> { it.updatedAt }.thenBy { it.id }
        PreconditionSortOption.UPDATED_ASC ->
            compareBy<PreconditionEntity> { it.updatedAt }.thenBy { it.id }
        PreconditionSortOption.NAME_ASC ->
            compareBy<PreconditionEntity> { it.name.lowercase() }
                .thenByDescending { it.updatedAt }
                .thenBy { it.id }
        PreconditionSortOption.NAME_DESC ->
            compareByDescending<PreconditionEntity> { it.name.lowercase() }
                .thenByDescending { it.updatedAt }
                .thenBy { it.id }
        PreconditionSortOption.ACTIVE_FIRST ->
            compareByDescending<PreconditionEntity> { it.isEnabled }
                .thenByDescending { it.updatedAt }
                .thenBy { it.id }
    }

@Suppress("LongParameterList")
@Composable
fun PreconditionFilterStrip(
    totalCount: Int,
    activeCount: Int,
    categoryFilter: PreconditionCategoryFilter,
    onCategoryFilterChange: (PreconditionCategoryFilter) -> Unit,
    sortOption: PreconditionSortOption,
    hasActiveControls: Boolean,
    onResetFilters: () -> Unit,
    modifier: Modifier = Modifier,
    onSortOptionChange: ((PreconditionSortOption) -> Unit)? = null,
) {
    var showSortDropdown by remember { mutableStateOf(false) }

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(PreconditionCategoryFilter.entries, key = { "prec_cat_${it.name}" }) { filter ->
            val label =
                when (filter) {
                    PreconditionCategoryFilter.ALL -> "All ($totalCount)"
                    PreconditionCategoryFilter.ACTIVE -> "Active ($activeCount)"
                    else -> filter.label
                }
            PreconditionCompactPill(
                label = label,
                selected = categoryFilter == filter,
                onClick = {
                    val next =
                        if (categoryFilter == filter && filter != PreconditionCategoryFilter.ALL) {
                            PreconditionCategoryFilter.ALL
                        } else {
                            filter
                        }
                    onCategoryFilterChange(next)
                },
            )
        }

        if (onSortOptionChange != null && sortOption != PreconditionSortOption.UPDATED_DESC) {
            item(key = "prec_sort_pill") {
                Box {
                    PreconditionCompactPill(
                        label = "Sort: ${sortOption.shortLabel}",
                        selected = true,
                        icon = Icons.AutoMirrored.Filled.Sort,
                        onClick = { showSortDropdown = true },
                    )
                    PreconditionSortDropdownMenu(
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
            item(key = "prec_reset_pill") {
                PreconditionCompactPill(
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
private fun PreconditionCompactPill(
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
fun PreconditionSortDropdownMenu(
    expanded: Boolean,
    selectedOption: PreconditionSortOption,
    onSelect: (PreconditionSortOption) -> Unit,
    onDismiss: () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        PreconditionSortOption.entries.forEach { option ->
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
fun PreconditionFilteredEmptyCard(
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
                text = "No matching preconditions",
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
