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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.data.PreconditionEntity
import dev.zophop.data.WorkflowExecutionLogEntity
import dev.zophop.data.toDomain
import dev.zophop.domain.engine.WorkflowExecutionResult
import dev.zophop.domain.engine.plugin.BuiltInPluginRegistry
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.Precondition
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowConnection
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.domain.model.generateShortWorkflowId
import dev.zophop.domain.model.optString
import dev.zophop.domain.model.parseJsonObjectSafe
import dev.zophop.plugin.api.ConfigFieldSpec
import dev.zophop.plugin.api.NodeCategory
import dev.zophop.plugin.api.NodePluginManifest
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.util.UUID

private enum class DesktopWorkflowStatusFilter(
    val label: String,
) {
    ALL("All"),
    ACTIVE("Active"),
    PAUSED("Paused"),
}

private data class WorkflowRunBanner(
    val workflowId: String,
    val workflowName: String,
    val status: String,
    val detail: String,
)

private val QUICK_EMOJI_ICONS = listOf("", "⚡", "🔔", "📨", "🔗", "🛡️", "🤖", "💬")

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
private fun WorkflowListRow(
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
private fun InlineTriggerPickerPane(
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkflowDetailEditorPane(
    initial: Workflow,
    isNew: Boolean,
    availablePreconditions: List<PreconditionEntity>,
    lastLog: WorkflowExecutionLogEntity?,
    isRunning: Boolean,
    runBanner: WorkflowRunBanner?,
    onDismissBanner: () -> Unit,
    onDraftChanged: (Workflow) -> Unit,
    onSave: (Workflow) -> Unit,
    onDiscardNew: () -> Unit,
    onRun: (Workflow) -> Unit,
    onDuplicate: (Workflow) -> Unit,
    onViewLogs: () -> Unit,
    onDelete: () -> Unit,
) {
    var name by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.name) }
    var description by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.description) }
    var icon by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.icon) }
    var isEnabled by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.isEnabled) }
    var nodes by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.nodes) }
    var editingNodeIdx by remember(initial.id) { mutableStateOf<Int?>(null) }
    var showAddStepPicker by remember(initial.id) { mutableStateOf(false) }
    val allManifests = remember { BuiltInPluginRegistry.getBuiltInManifests() }

    val buildCurrentWorkflow: () -> Workflow = {
        val connections =
            nodes.zipWithNext { a, b ->
                WorkflowConnection(fromNodeId = a.id, toNodeId = b.id)
            }
        initial.copy(
            name = name.trim(),
            description = description.trim(),
            icon = icon,
            isEnabled = isEnabled,
            nodes = nodes,
            connections = connections,
        )
    }

    LaunchedEffect(isNew, name, description, icon, isEnabled, nodes, initial.isEnabled) {
        if (isNew) {
            // Keep sidebar draft row synced with in-memory edits without persisting to DB.
            val current = buildCurrentWorkflow()
            if (current != initial) {
                onDraftChanged(current)
            }
        }
    }

    // Keep editor switch synced when user toggles the Draft row switch directly in the sidebar.
    LaunchedEffect(initial.id, initial.isEnabled) {
        if (isNew && initial.isEnabled != isEnabled) {
            isEnabled = initial.isEnabled
        }
    }

    val isDirty =
        isNew ||
            name != initial.name ||
            description != initial.description ||
            icon != initial.icon ||
            isEnabled != initial.isEnabled ||
            nodes != initial.nodes

    val activeEditIdx = editingNodeIdx
    if (activeEditIdx != null) {
        val node = nodes.getOrNull(activeEditIdx)
        if (node != null) {
            val manifest = allManifests.firstOrNull { it.typeId == node.type }
            InlineNodeConfigPane(
                node = node,
                manifest = manifest,
                availablePreconditions = availablePreconditions,
                onBack = { editingNodeIdx = null },
                onApply = { updatedNode ->
                    nodes = nodes.mapIndexed { i, existing -> if (i == activeEditIdx) updatedNode else existing }
                    editingNodeIdx = null
                },
            )
            return
        }
    }

    if (showAddStepPicker) {
        val activeTriggerType =
            nodes.firstOrNull { it.type.contains("TRIGGER", ignoreCase = true) }?.type
                ?: nodes.firstOrNull()?.type
        val addableManifests =
            remember(allManifests, activeTriggerType) {
                // Match Android AddNodeScreen: allow only regular nodes compatible with the active trigger.
                allManifests.filter { it.isRegularNode() && it.isSupportedByTrigger(activeTriggerType) }
            }
        InlineAddStepPane(
            manifests = addableManifests,
            onBack = { showAddStepPicker = false },
            onSelectManifest = { manifest ->
                if (!manifest.isRegularNode()) return@InlineAddStepPane
                nodes =
                    nodes +
                    WorkflowNode(
                        id = "n_${UUID.randomUUID().toString().take(6)}",
                        type = manifest.typeId,
                        name = manifest.displayName,
                        configJson = manifest.defaultConfigJson.orEmpty().ifBlank { "{}" },
                    )
                showAddStepPicker = false
            },
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Sticky header bar matching Chats header
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AutomationIconTile(
                    icon = nodes.firstOrNull()?.let { nodeIconForType(it.type) } ?: Icons.Default.AccountTree,
                    enabled = isEnabled,
                    emoji = icon,
                    sizeDp = 38,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = name.ifBlank { "Untitled Workflow" },
                            style = MaterialTheme.typography.titleMedium,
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
                                text = if (isNew) "DRAFT" else "#${initial.id}",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        if (!isNew && isDirty) {
                            AutomationMetaBadge(
                                text = "Unsaved",
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                    }
                    lastLog?.let { log ->
                        val (bg, fg) = executionStatusColors(log.status)
                        AutomationMetaBadge(
                            text = "Last: ${friendlyStatusLabel(log.status)}",
                            containerColor = bg,
                            contentColor = fg,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onViewLogs),
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = isEnabled, onCheckedChange = { isEnabled = it })
                    if (!isNew) {
                        OutlinedButton(
                            onClick = { onRun(buildCurrentWorkflow()) },
                            enabled = !isRunning && nodes.isNotEmpty(),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            if (isRunning) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                            }
                            Spacer(Modifier.width(4.dp))
                            Text(if (isRunning) "Running…" else "Run", fontSize = 12.sp)
                        }
                        IconButton(onClick = onViewLogs, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Default.History, contentDescription = "View logs", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onDuplicate(buildCurrentWorkflow()) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Duplicate", modifier = Modifier.size(17.dp))
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Delete",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        TextButton(onClick = onDiscardNew) { Text("Discard") }
                    }
                    Button(
                        enabled = name.isNotBlank() && nodes.isNotEmpty() && isDirty,
                        shape = RoundedCornerShape(10.dp),
                        onClick = { onSave(buildCurrentWorkflow()) },
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            runBanner?.let { banner ->
                val (bg, fg) = executionStatusColors(banner.status)
                Surface(
                    color = bg,
                    contentColor = fg,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(0.5.dp, fg.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Run result — ${friendlyStatusLabel(banner.status)}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            if (banner.detail.isNotBlank()) {
                                Text(
                                    text = banner.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        TextButton(onClick = onViewLogs) {
                            Text("View Logs", color = fg, fontWeight = FontWeight.SemiBold)
                        }
                        IconButton(onClick = onDismissBanner, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            // General info card
            OutlinedCard(
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Details", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it },
                            label = { Text("Workflow Name") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                        )
                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it },
                            label = { Text("Description (optional)") },
                            modifier = Modifier.weight(1.2f),
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Icon:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        QUICK_EMOJI_ICONS.forEach { candidate ->
                            FilterChip(
                                selected = icon == candidate,
                                onClick = { icon = candidate },
                                label = { Text(candidate.ifBlank { "Auto" }) },
                            )
                        }
                    }
                }
            }

            // Pipeline steps card
            OutlinedCard(
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "Pipeline Steps (${nodes.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                "Click any step to configure fields & guards",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        FilledTonalButton(
                            onClick = { showAddStepPicker = true },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Step", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    nodes.forEachIndexed { index, node ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            OutlinedCard(
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)),
                                colors =
                                    CardDefaults.outlinedCardColors(
                                        containerColor =
                                            if (index == 0) {
                                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                                            } else {
                                                MaterialTheme.colorScheme.surfaceContainerLow
                                            },
                                    ),
                                modifier = Modifier.fillMaxWidth().clickable { editingNodeIdx = index },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AutomationIconTile(
                                        icon = nodeIconForType(node.type),
                                        enabled = node.isEnabled,
                                        sizeDp = 36,
                                    )
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = "${index + 1}. ${node.name.ifBlank { friendlyNodeTitle(node.type) }}",
                                            fontWeight = FontWeight.SemiBold,
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = friendlyNodeTitle(node.type),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            if (!node.isEnabled) {
                                                AutomationMetaBadge(text = "Disabled")
                                            }
                                            if (node.preconditions.isNotEmpty()) {
                                                AutomationMetaBadge(
                                                    text = "${node.preconditions.size} guard${if (node.preconditions.size == 1) "" else "s"}",
                                                    icon = Icons.Default.Shield,
                                                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                                )
                                            }
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        val isTriggerStep = index == 0
                                        if (!isTriggerStep) {
                                            IconButton(
                                                enabled = index > 1,
                                                onClick = {
                                                    val mutable = nodes.toMutableList()
                                                    val moved = mutable.removeAt(index)
                                                    mutable.add(index - 1, moved)
                                                    nodes = mutable
                                                },
                                                modifier = Modifier.size(32.dp),
                                            ) {
                                                Icon(Icons.Default.ArrowUpward, contentDescription = "Move up", modifier = Modifier.size(16.dp))
                                            }
                                            IconButton(
                                                enabled = index < nodes.lastIndex,
                                                onClick = {
                                                    val mutable = nodes.toMutableList()
                                                    val moved = mutable.removeAt(index)
                                                    mutable.add(index + 1, moved)
                                                    nodes = mutable
                                                },
                                                modifier = Modifier.size(32.dp),
                                            ) {
                                                Icon(Icons.Default.ArrowDownward, contentDescription = "Move down", modifier = Modifier.size(16.dp))
                                            }
                                        }
                                        IconButton(
                                            onClick = { editingNodeIdx = index },
                                            modifier = Modifier.size(32.dp),
                                        ) {
                                            Icon(Icons.Default.Edit, contentDescription = "Configure step", modifier = Modifier.size(16.dp))
                                        }
                                        if (!isTriggerStep && nodes.size > 1) {
                                            IconButton(
                                                onClick = { nodes = nodes.filterIndexed { i, _ -> i != index } },
                                                modifier = Modifier.size(32.dp),
                                            ) {
                                                Icon(
                                                    Icons.Default.Delete,
                                                    contentDescription = "Remove step",
                                                    tint = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            if (index < nodes.lastIndex) {
                                Icon(
                                    Icons.Default.ArrowDownward,
                                    contentDescription = null,
                                    modifier = Modifier.padding(vertical = 2.dp).size(14.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                                )
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = { showAddStepPicker = true },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Step", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

private val ADD_STEP_CATEGORY_ORDER =
    listOf(
        NodeCategory.ACTION to "Actions",
        NodeCategory.EXTRACTION to "Extraction",
        NodeCategory.LOGIC to "Logic",
    )

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InlineAddStepPane(
    manifests: List<NodePluginManifest>,
    onBack: () -> Unit,
    onSelectManifest: (NodePluginManifest) -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<NodeCategory?>(null) }

    val filtered =
        remember(manifests, searchQuery, selectedCategory) {
            val q = searchQuery.trim()
            manifests.filter { manifest ->
                val matchesCat = selectedCategory == null || manifest.category == selectedCategory
                val matchesQuery =
                    q.isEmpty() ||
                        manifest.displayName.contains(q, ignoreCase = true) ||
                        manifest.typeId.contains(q, ignoreCase = true)
                matchesCat && matchesQuery
            }
        }

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to workflow")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Add Step", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Choose a node to append to the pipeline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AutomationSearchBar(
                query = searchQuery,
                placeholder = "Search steps…",
                onQueryChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { selectedCategory = null },
                    label = { Text("All") },
                )
                ADD_STEP_CATEGORY_ORDER.forEach { (cat, label) ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(label) },
                    )
                }
            }

            if (filtered.isEmpty()) {
                AutomationEmptyStateCard(
                    icon = Icons.Default.AccountTree,
                    title = "No matching steps",
                    subtitle = "Try a different search term or category.",
                    actionLabel = "Reset",
                    onAction = {
                        searchQuery = ""
                        selectedCategory = null
                    },
                )
            } else {
                val groups =
                    if (selectedCategory != null || searchQuery.isNotBlank()) {
                        listOf(null to filtered)
                    } else {
                        ADD_STEP_CATEGORY_ORDER.mapNotNull { (cat, label) ->
                            val items = filtered.filter { it.category == cat }
                            if (items.isEmpty()) null else label to items
                        }
                    }

                groups.forEach { (sectionLabel, items) ->
                    if (sectionLabel != null) {
                        Text(
                            text = sectionLabel.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp, start = 4.dp),
                        )
                    }
                    OutlinedCard(
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            items.forEachIndexed { idx, manifest ->
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable { onSelectManifest(manifest) }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AutomationIconTile(
                                        icon = nodeIconForType(manifest.typeId),
                                        enabled = true,
                                        sizeDp = 32,
                                    )
                                    Text(
                                        text = manifest.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = "Add",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                if (idx < items.lastIndex) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InlineNodeConfigPane(
    node: WorkflowNode,
    manifest: NodePluginManifest?,
    availablePreconditions: List<PreconditionEntity>,
    onBack: () -> Unit,
    onApply: (WorkflowNode) -> Unit,
) {
    val parsed = remember(node.configJson) { parseJsonObjectSafe(node.configJson) }
    val hasSchema = manifest != null && manifest.configSchema.isNotEmpty()
    var useRawJson by remember(node.id) { mutableStateOf(!hasSchema) }
    var nodeName by remember(node.id) { mutableStateOf(node.name) }
    var nodeEnabled by remember(node.id) { mutableStateOf(node.isEnabled) }
    var selectedPreconditionIds by remember(node.id) {
        mutableStateOf(node.preconditions.map { it.id }.filter { it.isNotBlank() }.toSet())
    }
    val fieldValues =
        remember(node.id) {
            mutableStateMapOf<String, String>().apply {
                manifest?.configSchema?.forEach { spec ->
                    put(spec.key, parsed.optString(spec.key, ""))
                }
            }
        }
    val revealedSecrets = remember { mutableStateMapOf<String, Boolean>() }
    var rawJson by remember(node.id) { mutableStateOf(node.configJson.ifBlank { "{}" }) }

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to workflow")
                }
                AutomationIconTile(icon = nodeIconForType(node.type), enabled = nodeEnabled, sizeDp = 36)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = nodeName.ifBlank { friendlyNodeTitle(node.type) },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = friendlyNodeTitle(node.type),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = nodeEnabled, onCheckedChange = { nodeEnabled = it })
                Button(
                    shape = RoundedCornerShape(10.dp),
                    onClick = {
                        val nextJson =
                            if (!useRawJson && manifest != null && hasSchema) {
                                buildJsonObject {
                                    fieldValues.forEach { (k, v) ->
                                        if (v.isNotBlank()) put(k, JsonPrimitive(v))
                                    }
                                }.toString()
                            } else {
                                rawJson
                            }
                        val attachedPreconditions: List<Precondition> =
                            availablePreconditions
                                .filter { it.id in selectedPreconditionIds }
                                .map { it.toDomain() }
                        onApply(
                            node.copy(
                                name = nodeName.trim().ifBlank { node.name },
                                isEnabled = nodeEnabled,
                                configJson = nextJson,
                                preconditions = attachedPreconditions,
                            ),
                        )
                    },
                ) {
                    Text("Apply Step")
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedCard(
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = nodeName,
                        onValueChange = { nodeName = it },
                        label = { Text("Step Label") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                    )
                    if (hasSchema) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !useRawJson,
                                onClick = { useRawJson = false },
                                label = { Text("Form") },
                            )
                            FilterChip(
                                selected = useRawJson,
                                onClick = {
                                    if (!useRawJson) {
                                        rawJson =
                                            buildJsonObject {
                                                fieldValues.forEach { (k, v) ->
                                                    if (v.isNotBlank()) put(k, JsonPrimitive(v))
                                                }
                                            }.toString()
                                    }
                                    useRawJson = true
                                },
                                label = { Text("Raw JSON") },
                            )
                        }
                    }

                    if (!useRawJson && manifest != null && hasSchema) {
                        manifest.configSchema.forEach { spec ->
                            ConfigFieldInput(
                                spec = spec,
                                value = fieldValues[spec.key].orEmpty(),
                                isRevealed = revealedSecrets[spec.key] == true,
                                onValueChange = { fieldValues[spec.key] = it },
                                onToggleReveal = { revealedSecrets[spec.key] = revealedSecrets[spec.key] != true },
                            )
                        }
                    } else {
                        OutlinedTextField(
                            value = rawJson,
                            onValueChange = { rawJson = it },
                            label = { Text("Config JSON") },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                            minLines = 6,
                            shape = RoundedCornerShape(10.dp),
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        )
                    }
                }
            }

            if (availablePreconditions.isNotEmpty()) {
                OutlinedCard(
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Precondition Guards (${selectedPreconditionIds.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            availablePreconditions.forEach { prec ->
                                val selected = prec.id in selectedPreconditionIds
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        selectedPreconditionIds =
                                            if (selected) selectedPreconditionIds - prec.id else selectedPreconditionIds + prec.id
                                    },
                                    leadingIcon = {
                                        Icon(
                                            preconditionIconForType(prec.type),
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    },
                                    label = { Text(prec.name) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfigFieldInput(
    spec: ConfigFieldSpec,
    value: String,
    isRevealed: Boolean,
    onValueChange: (String) -> Unit,
    onToggleReveal: () -> Unit,
) {
    val label = spec.label.ifBlank { spec.key }
    when (spec) {
        is ConfigFieldSpec.DropdownField -> {
            var expanded by remember { mutableStateOf(false) }
            val currentDisplay = spec.options.firstOrNull { it.first == value }?.second ?: value.ifBlank { "Select…" }
            Box(modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = currentDisplay,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(label) },
                    supportingText = spec.tooltip?.takeIf { it.isNotBlank() }?.let { tip -> { Text(tip) } },
                    trailingIcon = {
                        IconButton(onClick = { expanded = true }) {
                            Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Options")
                        }
                    },
                    modifier = Modifier.fillMaxWidth().clickable { expanded = true },
                    shape = RoundedCornerShape(10.dp),
                )
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    spec.options.forEach { (optionKey, optionLabel) ->
                        DropdownMenuItem(
                            text = { Text(optionLabel) },
                            onClick = {
                                onValueChange(optionKey)
                                expanded = false
                            },
                        )
                    }
                }
            }
        }
        is ConfigFieldSpec.CodeTemplateField -> {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = { Text(label) },
                supportingText = spec.tooltip?.takeIf { it.isNotBlank() }?.let { tip -> { Text(tip) } },
                modifier = Modifier.fillMaxWidth(),
                minLines = spec.minLines.coerceAtLeast(3),
                singleLine = spec.singleLine,
                shape = RoundedCornerShape(10.dp),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            )
        }
        is ConfigFieldSpec.TextField -> {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = { Text(label) },
                placeholder = spec.placeholder?.takeIf { it.isNotBlank() }?.let { ph -> { Text(ph) } },
                supportingText = spec.tooltip?.takeIf { it.isNotBlank() }?.let { tip -> { Text(tip) } },
                modifier = Modifier.fillMaxWidth(),
                singleLine = spec.singleLine,
                minLines = spec.minLines,
                shape = RoundedCornerShape(10.dp),
                visualTransformation =
                    if (spec.isSecret && !isRevealed) {
                        PasswordVisualTransformation()
                    } else {
                        VisualTransformation.None
                    },
                trailingIcon =
                    if (spec.isSecret) {
                        {
                            IconButton(onClick = onToggleReveal) {
                                Icon(
                                    imageVector = if (isRevealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (isRevealed) "Hide value" else "Show value",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    } else {
                        null
                    },
            )
        }
    }
}
