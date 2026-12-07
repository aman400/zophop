package dev.zophop.ui.workflows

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
import androidx.compose.material.icons.filled.HourglassTop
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
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Workflow

enum class WorkflowStatusFilter(
    val label: String,
) {
    ALL("All"),
    ACTIVE("Active"),
    DISABLED("Disabled"),
    QUEUED("Queued"),
}

enum class WorkflowSortOption(
    val label: String,
    val shortLabel: String,
) {
    CREATED_DESC("Newest created", "Newest"),
    CREATED_ASC("Oldest created", "Oldest"),
    UPDATED_DESC("Recently edited", "Edited"),
    NAME_ASC("Name (A–Z)", "A–Z"),
    NAME_DESC("Name (Z–A)", "Z–A"),
}

private val TRIGGER_DISPLAY_ORDER =
    listOf(
        NodeType.SMS_TRIGGER,
        NodeType.NOTIFICATION_TRIGGER,
        NodeType.MANUAL_TRIGGER,
        NodeType.CALL_TRIGGER,
        NodeType.CRON_TRIGGER,
        NodeType.P2P_MESSAGE_TRIGGER,
    )

fun filterAndSortWorkflows(
    workflows: List<Workflow>,
    searchQuery: String = "",
    statusFilter: WorkflowStatusFilter = WorkflowStatusFilter.ALL,
    triggerFilter: String? = null,
    sortOption: WorkflowSortOption = WorkflowSortOption.CREATED_DESC,
    queuedWorkflowIds: Set<String> = emptySet(),
): List<Workflow> {
    val trimmedQuery = searchQuery.trim()
    val filtered =
        workflows.filter { workflow ->
            matchesStatusFilter(workflow, statusFilter, queuedWorkflowIds) &&
                matchesTriggerFilter(workflow, triggerFilter) &&
                matchesSearchQuery(workflow, trimmedQuery)
        }
    return filtered.sortedWith(workflowComparator(sortOption))
}

private fun matchesStatusFilter(
    workflow: Workflow,
    statusFilter: WorkflowStatusFilter,
    queuedWorkflowIds: Set<String>,
): Boolean =
    when (statusFilter) {
        WorkflowStatusFilter.ALL -> true
        WorkflowStatusFilter.ACTIVE -> workflow.isEnabled
        WorkflowStatusFilter.DISABLED -> !workflow.isEnabled
        WorkflowStatusFilter.QUEUED -> workflow.id in queuedWorkflowIds
    }

private fun matchesTriggerFilter(
    workflow: Workflow,
    triggerFilter: String?,
): Boolean {
    if (triggerFilter.isNullOrBlank()) return true
    return workflow.nodes.firstOrNull()?.type == triggerFilter
}

private fun matchesSearchQuery(
    workflow: Workflow,
    query: String,
): Boolean {
    if (query.isEmpty()) return true
    if (workflow.name.contains(query, ignoreCase = true)) return true
    if (workflow.description.contains(query, ignoreCase = true)) return true
    if (workflow.id.contains(query, ignoreCase = true)) return true
    return workflow.nodes.any { node ->
        node.name.contains(query, ignoreCase = true) ||
            WorkflowUiHelper.getNodeTitle(node.type).contains(query, ignoreCase = true)
    }
}

private fun workflowComparator(sortOption: WorkflowSortOption): Comparator<Workflow> =
    when (sortOption) {
        WorkflowSortOption.CREATED_DESC ->
            compareByDescending<Workflow> { it.createdAt }.thenBy { it.id }
        WorkflowSortOption.CREATED_ASC ->
            compareBy<Workflow> { it.createdAt }.thenBy { it.id }
        WorkflowSortOption.UPDATED_DESC ->
            compareByDescending<Workflow> { it.updatedAt }
                .thenByDescending { it.createdAt }
                .thenBy { it.id }
        WorkflowSortOption.NAME_ASC ->
            compareBy<Workflow> { it.name.lowercase() }
                .thenByDescending { it.createdAt }
                .thenBy { it.id }
        WorkflowSortOption.NAME_DESC ->
            compareByDescending<Workflow> { it.name.lowercase() }
                .thenByDescending { it.createdAt }
                .thenBy { it.id }
    }

fun extractAvailableTriggerTypes(workflows: List<Workflow>): List<String> {
    val present = workflows.mapNotNull { it.nodes.firstOrNull()?.type }.toSet()
    val ordered = TRIGGER_DISPLAY_ORDER.filter { it in present }
    val extras = (present - TRIGGER_DISPLAY_ORDER.toSet()).sorted()
    return ordered + extras
}

fun formatCompactTriggerLabel(type: String): String =
    when (type) {
        NodeType.SMS_TRIGGER -> "SMS"
        NodeType.NOTIFICATION_TRIGGER -> "Notif"
        NodeType.MANUAL_TRIGGER -> "Manual"
        NodeType.CALL_TRIGGER -> "Call"
        NodeType.CRON_TRIGGER -> "Schedule"
        NodeType.P2P_MESSAGE_TRIGGER -> "P2P"
        else -> WorkflowUiHelper.getNodeTitle(type)
    }

@Suppress("LongParameterList")
@Composable
fun WorkflowFilterStrip(
    statusFilter: WorkflowStatusFilter,
    onStatusFilterChange: (WorkflowStatusFilter) -> Unit,
    triggerFilter: String?,
    availableTriggerTypes: List<String>,
    onTriggerFilterChange: (String?) -> Unit,
    sortOption: WorkflowSortOption,
    onSortOptionChange: ((WorkflowSortOption) -> Unit)? = null,
    showQueuedChip: Boolean,
    hasActiveControls: Boolean,
    onResetFilters: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showSortDropdown by remember { mutableStateOf(false) }

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val visibleStatuses =
            WorkflowStatusFilter.entries.filter { filter ->
                filter != WorkflowStatusFilter.QUEUED || showQueuedChip || statusFilter == WorkflowStatusFilter.QUEUED
            }
        items(visibleStatuses, key = { "status_${it.name}" }) { filter ->
            CompactFilterPill(
                label = filter.label,
                selected = statusFilter == filter,
                icon = if (filter == WorkflowStatusFilter.QUEUED) Icons.Default.HourglassTop else null,
                onClick = {
                    val next =
                        if (statusFilter == filter && filter != WorkflowStatusFilter.ALL) {
                            WorkflowStatusFilter.ALL
                        } else {
                            filter
                        }
                    onStatusFilterChange(next)
                },
            )
        }

        if (availableTriggerTypes.size > 1 || triggerFilter != null) {
            item(key = "filter_divider") {
                Box(
                    modifier =
                        Modifier
                            .padding(horizontal = 2.dp)
                            .width(1.dp)
                            .height(16.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                )
            }
            items(availableTriggerTypes, key = { "trigger_$it" }) { triggerType ->
                val selected = triggerFilter == triggerType
                CompactFilterPill(
                    label = formatCompactTriggerLabel(triggerType),
                    selected = selected,
                    icon = WorkflowUiHelper.getNodeIcon(triggerType),
                    onClick = {
                        onTriggerFilterChange(if (selected) null else triggerType)
                    },
                )
            }
        }

        if (onSortOptionChange != null && sortOption != WorkflowSortOption.CREATED_DESC) {
            item(key = "sort_pill") {
                Box {
                    CompactFilterPill(
                        label = "Sort: ${sortOption.shortLabel}",
                        selected = true,
                        icon = Icons.AutoMirrored.Filled.Sort,
                        onClick = { showSortDropdown = true },
                    )
                    WorkflowSortDropdownMenu(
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
            item(key = "reset_pill") {
                CompactFilterPill(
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
private fun CompactFilterPill(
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
fun WorkflowSortDropdownMenu(
    expanded: Boolean,
    selectedOption: WorkflowSortOption,
    onSelect: (WorkflowSortOption) -> Unit,
    onDismiss: () -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        WorkflowSortOption.entries.forEach { option ->
            val isSelected = option == selectedOption
            DropdownMenuItem(
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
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
                    }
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
fun WorkflowFilteredEmptyCard(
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
                text = "No matching workflows",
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
