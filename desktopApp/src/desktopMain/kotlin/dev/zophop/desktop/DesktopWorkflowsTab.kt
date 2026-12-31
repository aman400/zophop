package dev.zophop.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.data.PreconditionEntity
import dev.zophop.data.WorkflowExecutionLogEntity
import dev.zophop.domain.engine.WorkflowExecutionResult
import dev.zophop.domain.engine.plugin.BuiltInPluginRegistry
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowConnection
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.domain.model.generateShortWorkflowId
import dev.zophop.plugin.api.NodeCategory
import dev.zophop.plugin.api.NodePluginManifest
import kotlinx.coroutines.launch
import java.util.UUID

internal enum class DesktopWorkflowStatusFilter(
    val label: String,
) {
    ALL("All"),
    ACTIVE("Active"),
    PAUSED("Paused"),
}

internal data class WorkflowRunBanner(
    val workflowId: String,
    val workflowName: String,
    val status: String,
    val detail: String,
)

internal val QUICK_EMOJI_ICONS = listOf("", "⚡", "🔔", "📨", "🔗", "🛡️", "🤖", "💬")

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WorkflowsCrudSection(
    container: DesktopAppContainer,
    workflows: List<Workflow>,
    preconditions: List<PreconditionEntity>,
    logs: List<WorkflowExecutionLogEntity>,
    onOpenLogsForWorkflow: (String) -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf(DesktopWorkflowStatusFilter.ALL) }
    var showTriggerPicker by remember { mutableStateOf(false) }
    var selectedWorkflowId by remember { mutableStateOf<String?>(null) }
    var draftNewWorkflow by remember { mutableStateOf<Workflow?>(null) }
    var pendingDelete by remember { mutableStateOf<Workflow?>(null) }
    var runningWorkflowIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var runBanner by remember { mutableStateOf<WorkflowRunBanner?>(null) }
    val scope = rememberCoroutineScope()

    val latestLogByWorkflow =
        remember(logs) {
            logs.groupBy { it.workflowId }.mapValues { (_, list) -> list.maxByOrNull { it.timestamp } }
        }

    val combinedWorkflows =
        remember(workflows, draftNewWorkflow) {
            listOfNotNull(draftNewWorkflow) + workflows
        }

    val filteredWorkflows =
        remember(combinedWorkflows, searchQuery, statusFilter) {
            val q = searchQuery.trim()
            combinedWorkflows.filter { wf ->
                val matchesStatus =
                    when (statusFilter) {
                        DesktopWorkflowStatusFilter.ALL -> true
                        DesktopWorkflowStatusFilter.ACTIVE -> wf.isEnabled
                        DesktopWorkflowStatusFilter.PAUSED -> !wf.isEnabled
                    }
                val matchesQuery =
                    q.isEmpty() ||
                        wf.name.contains(q, ignoreCase = true) ||
                        wf.description.contains(q, ignoreCase = true) ||
                        wf.id.contains(q, ignoreCase = true) ||
                        wf.nodes.any {
                            it.name.contains(q, ignoreCase = true) ||
                                friendlyNodeTitle(it.type).contains(q, ignoreCase = true)
                        }
                matchesStatus && matchesQuery
            }
        }

    LaunchedEffect(combinedWorkflows, showTriggerPicker) {
        if (!showTriggerPicker) {
            if (selectedWorkflowId == null || combinedWorkflows.none { it.id == selectedWorkflowId }) {
                selectedWorkflowId = combinedWorkflows.firstOrNull()?.id
            }
        }
    }

    val activeWorkflow =
        combinedWorkflows.firstOrNull { it.id == selectedWorkflowId }
    val isCreatingNew = activeWorkflow != null && activeWorkflow.id == draftNewWorkflow?.id

    DesktopSplitScreenLayout(
        listPane = {
            Column(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AutomationSearchBar(
                            query = searchQuery,
                            placeholder = "Search workflows…",
                            onQueryChange = { searchQuery = it },
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalIconButton(
                            onClick = { showTriggerPicker = true },
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "New Workflow")
                        }
                    }

                    if (combinedWorkflows.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            DesktopWorkflowStatusFilter.entries.forEach { filter ->
                                val count =
                                    when (filter) {
                                        DesktopWorkflowStatusFilter.ALL -> combinedWorkflows.size
                                        DesktopWorkflowStatusFilter.ACTIVE -> combinedWorkflows.count { it.isEnabled }
                                        DesktopWorkflowStatusFilter.PAUSED -> combinedWorkflows.count { !it.isEnabled }
                                    }
                                FilterChip(
                                    selected = statusFilter == filter,
                                    onClick = { statusFilter = filter },
                                    label = { Text("${filter.label} ($count)") },
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                when {
                    combinedWorkflows.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                            AutomationEmptyStateCard(
                                icon = Icons.Default.AccountTree,
                                title = "No workflows yet",
                                subtitle = "Create a workflow to automate actions.",
                                actionLabel = "New Workflow",
                                onAction = { showTriggerPicker = true },
                            )
                        }
                    }
                    filteredWorkflows.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                            AutomationEmptyStateCard(
                                icon = Icons.Default.AccountTree,
                                title = "No matches",
                                subtitle = "Try clearing your search or filters.",
                                actionLabel = "Reset",
                                onAction = {
                                    searchQuery = ""
                                    statusFilter = DesktopWorkflowStatusFilter.ALL
                                },
                            )
                        }
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(
                                filteredWorkflows,
                                key = { it.id },
                                contentType = { "workflow_row" },
                            ) { workflow ->
                                val isDraftRow = workflow.id == draftNewWorkflow?.id
                                val isSelected = !showTriggerPicker && workflow.id == selectedWorkflowId
                                WorkflowListRow(
                                    workflow = workflow,
                                    lastLog = if (isDraftRow) null else latestLogByWorkflow[workflow.id],
                                    isDraft = isDraftRow,
                                    selected = isSelected,
                                    onClick = {
                                        showTriggerPicker = false
                                        selectedWorkflowId = workflow.id
                                    },
                                    onToggle = { enabled ->
                                        if (isDraftRow) {
                                            draftNewWorkflow = draftNewWorkflow?.copy(isEnabled = enabled)
                                        } else {
                                            scope.launch { container.workflowRepository.setWorkflowEnabled(workflow.id, enabled) }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        },
        detailPane = {
            when {
                showTriggerPicker -> {
                    InlineTriggerPickerPane(
                        onCancel = { showTriggerPicker = false },
                        onSelectTrigger = { manifest ->
                            showTriggerPicker = false
                            val triggerConfig =
                                manifest.defaultConfigJson?.takeIf { it.isNotBlank() }
                                    ?: if (manifest.typeId == NodeType.MANUAL_TRIGGER) {
                                        """{"testBody":"Hello from ZopHop Desktop"}"""
                                    } else {
                                        "{}"
                                    }
                            val newDraft =
                                Workflow(
                                    id = generateShortWorkflowId(),
                                    name = "${manifest.displayName} Workflow",
                                    description = "Automated pipeline triggered by ${manifest.displayName}",
                                    isEnabled = true,
                                    nodes =
                                        listOf(
                                            WorkflowNode(
                                                id = "n_${UUID.randomUUID().toString().take(6)}",
                                                type = manifest.typeId,
                                                name = manifest.displayName,
                                                configJson = triggerConfig,
                                            ),
                                        ),
                                )
                            draftNewWorkflow = newDraft
                            selectedWorkflowId = newDraft.id
                        },
                    )
                }
                activeWorkflow != null -> {
                    WorkflowDetailEditorPane(
                        initial = activeWorkflow,
                        isNew = isCreatingNew,
                        availablePreconditions = preconditions,
                        lastLog = if (isCreatingNew) null else latestLogByWorkflow[activeWorkflow.id],
                        isRunning = activeWorkflow.id in runningWorkflowIds,
                        runBanner = runBanner?.takeIf { it.workflowId == activeWorkflow.id },
                        onDismissBanner = { runBanner = null },
                        onDraftChanged = { updatedDraft ->
                            if (isCreatingNew && draftNewWorkflow?.id == updatedDraft.id) {
                                draftNewWorkflow = updatedDraft
                            }
                        },
                        onSave = { updated ->
                            scope.launch {
                                container.workflowRepository.saveWorkflow(updated)
                                if (draftNewWorkflow?.id == updated.id) {
                                    draftNewWorkflow = null
                                }
                                selectedWorkflowId = updated.id
                            }
                        },
                        onDiscardNew = {
                            draftNewWorkflow = null
                            selectedWorkflowId = workflows.firstOrNull()?.id
                        },
                        onRun = { wfToRun ->
                            runningWorkflowIds = runningWorkflowIds + wfToRun.id
                            scope.launch {
                                try {
                                    val result = container.runWorkflowManually(wfToRun)
                                    runBanner =
                                        when (result) {
                                            is WorkflowExecutionResult.Success ->
                                                WorkflowRunBanner(
                                                    workflowId = wfToRun.id,
                                                    workflowName = wfToRun.name,
                                                    status = "SUCCESS",
                                                    detail = result.logs.lastOrNull().orEmpty(),
                                                )
                                            is WorkflowExecutionResult.PreconditionFailed ->
                                                WorkflowRunBanner(
                                                    workflowId = wfToRun.id,
                                                    workflowName = wfToRun.name,
                                                    status = "PRECONDITION_FAILED",
                                                    detail = result.reason,
                                                )
                                            is WorkflowExecutionResult.Failed ->
                                                WorkflowRunBanner(
                                                    workflowId = wfToRun.id,
                                                    workflowName = wfToRun.name,
                                                    status = "FAILED",
                                                    detail = result.reason,
                                                )
                                            is WorkflowExecutionResult.Cancelled ->
                                                WorkflowRunBanner(
                                                    workflowId = wfToRun.id,
                                                    workflowName = wfToRun.name,
                                                    status = "CANCELLED",
                                                    detail = result.logs.lastOrNull().orEmpty(),
                                                )
                                            is WorkflowExecutionResult.Ignored ->
                                                WorkflowRunBanner(
                                                    workflowId = wfToRun.id,
                                                    workflowName = wfToRun.name,
                                                    status = "IGNORED",
                                                    detail = result.reason,
                                                )
                                        }
                                } finally {
                                    runningWorkflowIds = runningWorkflowIds - wfToRun.id
                                }
                            }
                        },
                        onDuplicate = { source ->
                            val duplicatedNodes =
                                source.nodes.map { node ->
                                    node.copy(id = "n_${UUID.randomUUID().toString().take(6)}")
                                }
                            val duplicatedConnections =
                                duplicatedNodes.zipWithNext { a, b ->
                                    WorkflowConnection(fromNodeId = a.id, toNodeId = b.id)
                                }
                            val duplicate =
                                source.copy(
                                    id = generateShortWorkflowId(),
                                    name = "${source.name} (Copy)",
                                    isEnabled = false,
                                    nodes = duplicatedNodes,
                                    connections = duplicatedConnections,
                                )
                            draftNewWorkflow = duplicate
                            selectedWorkflowId = duplicate.id
                        },
                        onViewLogs = { onOpenLogsForWorkflow(activeWorkflow.id) },
                        onDelete = { pendingDelete = activeWorkflow },
                    )
                }
                else -> {
                    DesktopDetailPlaceholder(
                        icon = Icons.Default.AccountTree,
                        title = "Select a workflow",
                        subtitle = "Choose a workflow from the left panel to view and edit its pipeline, or create a new one.",
                        actionLabel = "New Workflow",
                        onAction = { showTriggerPicker = true },
                    )
                }
            }
        },
    )

    pendingDelete?.let { wf ->
        AutomationDeleteConfirmDialog(
            title = "Delete Workflow?",
            message = "Are you sure you want to delete '${wf.name}'? This removes the workflow definition permanently.",
            onConfirm = {
                scope.launch {
                    container.workflowRepository.deleteWorkflow(wf.id)
                    if (selectedWorkflowId == wf.id) selectedWorkflowId = null
                    pendingDelete = null
                }
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WorkflowListRow(
    workflow: Workflow,
    lastLog: WorkflowExecutionLogEntity?,
    isDraft: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val triggerNode = workflow.nodes.firstOrNull()
    val triggerTitle = triggerNode?.let { friendlyNodeTitle(it.type) } ?: "Trigger"
    val triggerIcon = triggerNode?.let { nodeIconForType(it.type) } ?: Icons.Default.PlayArrow
    val preconditionCount = remember(workflow.nodes) { workflow.nodes.sumOf { it.preconditions.size } }

    val containerColor by animateColorAsState(
        targetValue =
            when {
                selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                workflow.isEnabled -> MaterialTheme.colorScheme.surface
                else -> MaterialTheme.colorScheme.surfaceContainerLow
            },
        animationSpec = tween(160),
        label = "WorkflowRowBg",
    )
    val borderColor =
        when {
            selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
            workflow.isEnabled -> MaterialTheme.colorScheme.outlineVariant
            else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        }

    OutlinedCard(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        colors = CardDefaults.outlinedCardColors(containerColor = containerColor),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AutomationIconTile(
                    icon = triggerIcon,
                    enabled = workflow.isEnabled,
                    emoji = workflow.icon,
                    sizeDp = 36,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = workflow.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = triggerTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(
                    checked = workflow.isEnabled,
                    onCheckedChange = onToggle,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (isDraft) {
                    AutomationMetaBadge(
                        text = "Draft",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
                AutomationMetaBadge(
                    text = "${workflow.nodes.size} ${if (workflow.nodes.size == 1) "step" else "steps"}",
                    icon = Icons.Default.AccountTree,
                )
                if (preconditionCount > 0) {
                    AutomationMetaBadge(
                        text = "$preconditionCount",
                        icon = Icons.Default.Shield,
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                lastLog?.let { log ->
                    val (bg, fg) = executionStatusColors(log.status)
                    AutomationMetaBadge(
                        text = friendlyStatusLabel(log.status),
                        containerColor = bg,
                        contentColor = fg,
                    )
                }
            }
        }
    }
}

@Composable
internal fun InlineTriggerPickerPane(
    onCancel: () -> Unit,
    onSelectTrigger: (NodePluginManifest) -> Unit,
) {
    val triggers =
        remember {
            BuiltInPluginRegistry
                .getBuiltInManifests()
                .filter { it.category == NodeCategory.TRIGGER }
        }

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Choose a Trigger", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Pick what starts this automation pipeline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            triggers.forEach { manifest ->
                OutlinedCard(
                    modifier = Modifier.fillMaxWidth().clickable { onSelectTrigger(manifest) },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AutomationIconTile(icon = nodeIconForType(manifest.typeId), enabled = true, sizeDp = 42)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(manifest.displayName, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                            if (manifest.description.isNotBlank()) {
                                Text(
                                    manifest.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
