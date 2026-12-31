package dev.zophop.desktop

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.core.ui.formatShortDateTime
import dev.zophop.core.ui.rememberUse24HourTime
import dev.zophop.data.WorkflowExecutionLogEntity
import dev.zophop.domain.model.Workflow
import kotlinx.coroutines.launch

internal enum class LogStatusFilter(
    val label: String,
    val rawStatus: String?,
) {
    ALL("All", null),
    SUCCESS("Success", "SUCCESS"),
    PRECONDITION_FAILED("Guard Blocked", "PRECONDITION_FAILED"),
    FAILED("Failed", "FAILED"),
    CANCELLED("Cancelled", "CANCELLED"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExecutionLogsSection(
    container: DesktopAppContainer,
    logs: List<WorkflowExecutionLogEntity>,
    workflows: List<Workflow>,
    initialWorkflowFilterId: String?,
    onClearWorkflowFilter: () -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf(LogStatusFilter.ALL) }
    var expandedLogIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmClearWorkflowLogs by remember { mutableStateOf(false) }
    val use24Hour = rememberUse24HourTime()
    val scope = rememberCoroutineScope()

    val workflowNames = remember(workflows) { workflows.associate { it.id to it.name } }
    val scopedLogs =
        remember(logs, initialWorkflowFilterId) {
            if (initialWorkflowFilterId == null) logs else logs.filter { it.workflowId == initialWorkflowFilterId }
        }

    val filteredLogs =
        remember(scopedLogs, searchQuery, statusFilter, workflowNames) {
            val q = searchQuery.trim()
            scopedLogs.filter { log ->
                val matchesStatus =
                    statusFilter.rawStatus == null || log.status.equals(statusFilter.rawStatus, ignoreCase = true)
                val wfName = workflowNames[log.workflowId].orEmpty()
                val matchesQuery =
                    q.isEmpty() ||
                        wfName.contains(q, ignoreCase = true) ||
                        log.workflowId.contains(q, ignoreCase = true) ||
                        log.logs.contains(q, ignoreCase = true) ||
                        log.errorReason.orEmpty().contains(q, ignoreCase = true)
                matchesStatus && matchesQuery
            }
        }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AutomationSearchBar(
                query = searchQuery,
                placeholder = "Search logs, workflows, or errors…",
                onQueryChange = { searchQuery = it },
                modifier = Modifier.weight(1f),
            )
            if (initialWorkflowFilterId != null && scopedLogs.isNotEmpty()) {
                OutlinedButton(
                    onClick = { confirmClearWorkflowLogs = true },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Clear Logs")
                }
            }
        }

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (initialWorkflowFilterId != null) {
                val wfLabel = workflowNames[initialWorkflowFilterId] ?: "#$initialWorkflowFilterId"
                FilterChip(
                    selected = true,
                    onClick = onClearWorkflowFilter,
                    label = { Text("Workflow: $wfLabel") },
                    trailingIcon = {
                        Icon(Icons.Default.Close, contentDescription = "Clear workflow filter", modifier = Modifier.size(14.dp))
                    },
                )
            }
            LogStatusFilter.entries.forEach { filter ->
                val count =
                    if (filter.rawStatus == null) {
                        scopedLogs.size
                    } else {
                        scopedLogs.count { it.status.equals(filter.rawStatus, ignoreCase = true) }
                    }
                if (filter == LogStatusFilter.ALL || count > 0 || statusFilter == filter) {
                    FilterChip(
                        selected = statusFilter == filter,
                        onClick = { statusFilter = filter },
                        label = { Text("${filter.label} ($count)") },
                    )
                }
            }
        }

        when {
            scopedLogs.isEmpty() -> {
                AutomationEmptyStateCard(
                    icon = Icons.Default.History,
                    title = "No execution logs yet",
                    subtitle = "Run any workflow to inspect step-by-step execution output and precondition checks here.",
                )
            }
            filteredLogs.isEmpty() -> {
                AutomationEmptyStateCard(
                    icon = Icons.Default.History,
                    title = "No matching logs",
                    subtitle = "Try clearing your search or switching the status filter.",
                    actionLabel = "Reset Filters",
                    onAction = {
                        searchQuery = ""
                        statusFilter = LogStatusFilter.ALL
                    },
                )
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(
                        filteredLogs,
                        key = { it.id },
                        contentType = { "execution_log_row" },
                    ) { log ->
                        val (statusBg, statusFg) = executionStatusColors(log.status)
                        val isExpanded = log.id in expandedLogIds
                        val wfName = workflowNames[log.workflowId] ?: "Deleted Workflow"
                        OutlinedCard(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp).animateContentSize(animationSpec = tween(180)),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        AutomationMetaBadge(
                                            text = friendlyStatusLabel(log.status),
                                            containerColor = statusBg,
                                            contentColor = statusFg,
                                            borderColor = statusFg.copy(alpha = 0.25f),
                                        )
                                        Text(
                                            text = wfName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                            shape = RoundedCornerShape(6.dp),
                                        ) {
                                            Text(
                                                text = "#${log.workflowId}",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            text = formatShortDateTime(log.timestamp, use24Hour = use24Hour),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        IconButton(
                                            onClick = { scope.launch { container.workflowRepository.deleteExecutionLogById(log.id) } },
                                            modifier = Modifier.size(28.dp),
                                        ) {
                                            Icon(
                                                Icons.Default.Delete,
                                                contentDescription = "Delete log",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }

                                log.errorReason?.takeIf { it.isNotBlank() }?.let { err ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.Default.Error, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Text(err, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }

                                if (log.logs.isNotBlank()) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                                    Row(
                                        modifier =
                                            Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    expandedLogIds =
                                                        if (isExpanded) expandedLogIds - log.id else expandedLogIds + log.id
                                                }.padding(vertical = 2.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = if (isExpanded) "Hide execution output" else "Show execution output",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Icon(
                                            imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    if (isExpanded) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f),
                                            shape = RoundedCornerShape(8.dp),
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            SelectionContainer {
                                                Text(
                                                    text = log.logs,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 11.sp,
                                                    modifier = Modifier.padding(10.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClearWorkflowLogs && initialWorkflowFilterId != null) {
        val wfLabel = workflowNames[initialWorkflowFilterId] ?: "#$initialWorkflowFilterId"
        AutomationDeleteConfirmDialog(
            title = "Clear Workflow Logs?",
            message = "Delete all execution logs for '$wfLabel'?",
            onConfirm = {
                scope.launch {
                    container.workflowRepository.clearLogsForWorkflow(initialWorkflowFilterId)
                    confirmClearWorkflowLogs = false
                }
            },
            onDismiss = { confirmClearWorkflowLogs = false },
        )
    }
}
