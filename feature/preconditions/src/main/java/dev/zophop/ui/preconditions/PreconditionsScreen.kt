package dev.zophop.ui.preconditions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.zophop.data.PreconditionEntity
import dev.zophop.data.toDomain
import dev.zophop.domain.engine.NodeExecutionStep
import dev.zophop.domain.engine.PreconditionResult
import dev.zophop.domain.engine.plugin.ExternalPluginRegistry
import dev.zophop.domain.model.AppJson
import dev.zophop.domain.model.Credential
import dev.zophop.domain.model.Precondition
import dev.zophop.domain.model.PreconditionType
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.WorkflowGraph
import dev.zophop.domain.model.WorkflowNode
import dev.zophop.ui.workflows.WorkflowUiHelper
import java.util.UUID

/**
 * Modernized Preconditions Screen.
 */
@Suppress("LongParameterList", "CyclomaticComplexMethod", "ReturnCount")
@Composable
fun PreconditionsScreen(
    preconditions: List<PreconditionEntity> = emptyList(),
    isLoading: Boolean = false,
    credentials: List<Credential> = emptyList(),
    workflows: List<Workflow> = emptyList(),
    isLockEnabled: Boolean = false,
    searchQuery: String = "",
    categoryFilter: PreconditionCategoryFilter? = null,
    onCategoryFilterChange: ((PreconditionCategoryFilter) -> Unit)? = null,
    sortOption: PreconditionSortOption? = null,
    onSortOptionChange: ((PreconditionSortOption) -> Unit)? = null,
    onResetFilters: (() -> Unit)? = null,
    onSavePrecondition: ((PreconditionEntity) -> Unit)? = null,
    onDeletePrecondition: ((String) -> Unit)? = null,
    onTestPreconditionWithProgress: ((PreconditionEntity, (List<NodeExecutionStep>) -> Unit, (PreconditionResult) -> Unit) -> Unit)? = null,
    onCancelTestPrecondition: ((String) -> Unit)? = null,
    onAddPrecondition: (() -> Unit)? = null,
    onEditPrecondition: ((PreconditionEntity) -> Unit)? = null,
) {
    var editingPrecondition by remember { mutableStateOf<PreconditionEntity?>(null) }
    var pendingDeletePrecondition by remember { mutableStateOf<PreconditionEntity?>(null) }
    var pendingTogglePrecondition by remember { mutableStateOf<Pair<PreconditionEntity, Boolean>?>(null) }
    var showCreateTypeSheet by remember { mutableStateOf(false) }

    var localCategoryFilter by rememberSaveable { mutableStateOf(PreconditionCategoryFilter.ALL) }
    var localSortOption by rememberSaveable { mutableStateOf(PreconditionSortOption.UPDATED_DESC) }

    val activeCategoryFilter = categoryFilter ?: localCategoryFilter
    val activeSortOption = sortOption ?: localSortOption

    val applyCategoryFilter: (PreconditionCategoryFilter) -> Unit = { next ->
        if (onCategoryFilterChange != null) onCategoryFilterChange(next) else localCategoryFilter = next
    }
    val applySortOption: (PreconditionSortOption) -> Unit = { next ->
        if (onSortOptionChange != null) onSortOptionChange(next) else localSortOption = next
    }
    val resetAllControls: () -> Unit = {
        localCategoryFilter = PreconditionCategoryFilter.ALL
        localSortOption = PreconditionSortOption.UPDATED_DESC
        onResetFilters?.invoke()
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var pluginRefreshTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    pluginRefreshTick++
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }
    var availableExternalTypeIds by remember { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(pluginRefreshTick) {
        val plugins = ExternalPluginRegistry(context).discoverPlugins()
        availableExternalTypeIds = plugins.map { it.manifest.typeId }.toSet()
    }

    if (isLoading) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp),
            )
        }
        return
    }

    val activeCount = preconditions.count { it.isEnabled }
    val filteredPreconditions =
        remember(preconditions, searchQuery, activeCategoryFilter, activeSortOption) {
            filterAndSortPreconditions(
                preconditions = preconditions,
                searchQuery = searchQuery,
                categoryFilter = activeCategoryFilter,
                sortOption = activeSortOption,
            )
        }
    val hasActiveControls =
        activeCategoryFilter != PreconditionCategoryFilter.ALL ||
            searchQuery.isNotBlank() ||
            activeSortOption != PreconditionSortOption.UPDATED_DESC

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (preconditions.isNotEmpty()) {
                PreconditionFilterStrip(
                    totalCount = preconditions.size,
                    activeCount = activeCount,
                    categoryFilter = activeCategoryFilter,
                    onCategoryFilterChange = applyCategoryFilter,
                    sortOption = activeSortOption,
                    onSortOptionChange = applySortOption,
                    hasActiveControls = hasActiveControls,
                    onResetFilters = resetAllControls,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }

            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f),
                contentPadding =
                    PaddingValues(
                        top = if (preconditions.isNotEmpty()) 6.dp else 12.dp,
                        bottom = 96.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (preconditions.isEmpty()) {
                    item {
                        OutlinedCard(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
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
                                        .padding(32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                    modifier = Modifier.size(40.dp),
                                )
                                Text(
                                    text = "No preconditions configured yet",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    text = "Tap '+ Add Precondition' below to add a network, VPN, or healthcheck rule.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                } else if (filteredPreconditions.isEmpty()) {
                    item {
                        PreconditionFilteredEmptyCard(
                            onResetFilters = resetAllControls,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                } else {
                    items(filteredPreconditions, key = { it.id }) { prec ->
                        val linkedWorkflows =
                            remember(workflows, prec) {
                                workflows.filter { wf ->
                                    wf.nodes.any { node -> node.preconditions.any { p -> p.id == prec.id } }
                                }
                            }

                        val missingPluginCount =
                            remember(prec, availableExternalTypeIds) {
                                countMissingExternalPlugins(prec, availableExternalTypeIds)
                            }

                        PreconditionCardItem(
                            precondition = prec,
                            linkedWorkflowCount = linkedWorkflows.size,
                            missingPluginCount = missingPluginCount,
                            onTestPreconditionWithProgress = onTestPreconditionWithProgress,
                            onCancelTestPrecondition = onCancelTestPrecondition,
                            onToggle = { enabled ->
                                if (!enabled && linkedWorkflows.isNotEmpty()) {
                                    pendingTogglePrecondition = Pair(prec, false)
                                } else {
                                    onSavePrecondition?.invoke(prec.copy(isEnabled = enabled))
                                }
                            },
                            onEdit = {
                                if (onEditPrecondition != null) onEditPrecondition(prec) else editingPrecondition = prec
                            },
                            onDelete = { pendingDeletePrecondition = prec },
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                }
            }
        }

        ExtendedFloatingActionButton(
            onClick = {
                if (onAddPrecondition != null) onAddPrecondition() else showCreateTypeSheet = true
            },
            icon = { Icon(Icons.Default.Add, contentDescription = "Add Precondition") },
            text = { Text("Add Precondition") },
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp),
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }

    if (showCreateTypeSheet) {
        AddChainNodeDialog(
            title = "Select Initial Precondition Check",
            isInitialPrecondition = true,
            onDismiss = { showCreateTypeSheet = false },
            onSelectType = { type ->
                showCreateTypeSheet = false
                val newNodeId = UUID.randomUUID().toString()
                val defaultConfig = WorkflowUiHelper.getDefaultConfigForType(type)
                val initialNode =
                    WorkflowNode(
                        id = newNodeId,
                        name = WorkflowUiHelper.getNodeTitle(type),
                        type = type,
                        isEnabled = true,
                        configJson = defaultConfig,
                    )
                val pipeJson = AppJson.encodeToString(WorkflowGraph(nodes = listOf(initialNode), connections = emptyList()))

                val newEntity =
                    PreconditionEntity(
                        id = UUID.randomUUID().toString(),
                        name = "${WorkflowUiHelper.getNodeTitle(type)} Guard",
                        type = PreconditionType.CHAINED_CHECK.name,
                        isEnabled = true,
                        pipelineJson = pipeJson,
                    )
                if (onEditPrecondition != null) {
                    onEditPrecondition(newEntity)
                } else {
                    editingPrecondition = newEntity
                }
            },
        )
    }

    editingPrecondition?.let { prec ->
        PreconditionEditorScreen(
            precondition = prec,
            credentials = credentials,
            workflows = workflows,
            isLockEnabled = isLockEnabled,
            onTestPreconditionWithProgress = onTestPreconditionWithProgress,
            onCancelTestPrecondition = onCancelTestPrecondition,
            onDismiss = { editingPrecondition = null },
            onSave = { updated ->
                onSavePrecondition?.invoke(updated)
                editingPrecondition = null
            },
        )
        return
    }

    pendingTogglePrecondition?.let { (prec, newEnabled) ->
        val linkedWorkflows =
            remember(workflows, prec) {
                workflows.filter { wf ->
                    wf.nodes.any { node -> node.preconditions.any { p -> p.id == prec.id } }
                }
            }

        AlertDialog(
            onDismissRequest = { pendingTogglePrecondition = null },
            title = { Text("Disable Precondition In Use?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Precondition '${prec.name}' is currently used in ${linkedWorkflows.size} workflow(s):")
                    linkedWorkflows.forEach { wf ->
                        Text("• ${wf.name}", fontWeight = FontWeight.Bold)
                    }
                    Text(
                        "Disabling this precondition will cause any attached nodes in these workflows to automatically bypass/skip this guard check during execution.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSavePrecondition?.invoke(prec.copy(isEnabled = newEnabled))
                        pendingTogglePrecondition = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Disable")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingTogglePrecondition = null
                    },
                ) {
                    Text("Cancel")
                }
            },
        )
        return
    }

    // Confirm Delete Precondition Dialog (Preventing deletion if used by workflows)
    pendingDeletePrecondition?.let { prec ->
        val linkedWorkflows =
            remember(workflows, prec) {
                workflows.filter { wf ->
                    wf.nodes.any { node -> node.preconditions.any { p -> p.id == prec.id } }
                }
            }

        if (linkedWorkflows.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = { pendingDeletePrecondition = null },
                title = { Text("Cannot Delete Precondition") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Precondition '${prec.name}' is currently used in ${linkedWorkflows.size} workflow(s):")
                        linkedWorkflows.forEach { wf ->
                            Text("• ${wf.name}", fontWeight = FontWeight.Bold)
                        }
                        Text(
                            "Please remove this precondition from those workflows before deleting it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = { pendingDeletePrecondition = null }) {
                        Text("OK")
                    }
                },
            )
        } else {
            AlertDialog(
                onDismissRequest = { pendingDeletePrecondition = null },
                title = { Text("Delete Precondition?") },
                text = { Text("Are you sure you want to delete precondition '${prec.name}'?") },
                confirmButton = {
                    Button(
                        onClick = {
                            onDeletePrecondition?.invoke(prec.id)
                            pendingDeletePrecondition = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text("Delete")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDeletePrecondition = null }) {
                        Text("Cancel")
                    }
                },
            )
        }
    }
}

private fun collectPreconditionNodeTypes(nodes: List<WorkflowNode>): Set<String> =
    buildSet {
        nodes.forEach { node ->
            if (node.type.isNotBlank()) add(node.type)
            node.preconditions.forEach { nested ->
                if (nested is Precondition.ChainCheck) {
                    addAll(collectPreconditionNodeTypes(nested.nodes))
                }
            }
        }
    }

internal fun countMissingExternalPlugins(
    precondition: PreconditionEntity,
    availableExternalTypeIds: Set<String>?,
): Int {
    if (availableExternalTypeIds == null) return 0
    val domain = precondition.toDomain() as? Precondition.ChainCheck ?: return 0
    return collectPreconditionNodeTypes(domain.nodes).count { type ->
        ExternalPluginRegistry.isNodeTypeMissingExternalPlugin(type, availableExternalTypeIds)
    }
}
