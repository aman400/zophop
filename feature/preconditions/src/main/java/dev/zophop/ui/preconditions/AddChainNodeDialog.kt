package dev.zophop.ui.preconditions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.components.NoSwipeBottomSheet
import dev.zophop.domain.engine.plugin.BuiltInPluginRegistry
import dev.zophop.domain.engine.plugin.UnifiedPluginRegistry
import dev.zophop.plugin.api.NodeCategory
import dev.zophop.plugin.api.NodePluginManifest
import dev.zophop.ui.workflows.NodeSearchEmptyState
import dev.zophop.ui.workflows.NodeSearchField
import dev.zophop.ui.workflows.WorkflowUiHelper
import dev.zophop.ui.workflows.matchesNodeSearchQuery

@Composable
fun AddChainNodeDialog(
    title: String = "Select Pipeline Step Node",
    isInitialPrecondition: Boolean = false,
    onDismiss: () -> Unit,
    onSelectType: (String) -> Unit,
) {
    val context = LocalContext.current
    val unifiedRegistry = remember { UnifiedPluginRegistry(context) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var manifests by remember { mutableStateOf(BuiltInPluginRegistry.getBuiltInManifests()) }

    LaunchedEffect(Unit) {
        val all = unifiedRegistry.getAllManifests()
        if (all.isNotEmpty()) {
            manifests = all
        }
    }

    val filteredManifests =
        remember(manifests, searchQuery) {
            manifests.filter { matchesNodeSearchQuery(it, searchQuery) }
        }

    val conditionCheckNodes =
        remember(filteredManifests) {
            filteredManifests.filter {
                it.category == NodeCategory.LOGIC &&
                    (it.typeId.contains("CHECK", ignoreCase = true) || it.displayName.contains("Check", ignoreCase = true))
            }
        }

    val httpNodes =
        remember(filteredManifests) {
            filteredManifests.filter {
                it.typeId.contains("HTTP_ACTION", ignoreCase = true) ||
                    it.typeId.equals("HTTP", ignoreCase = true)
            }
        }

    val logicNodes =
        remember(filteredManifests) {
            filteredManifests.filter {
                it.category == NodeCategory.LOGIC &&
                    !it.typeId.contains("CHECK", ignoreCase = true) &&
                    !it.displayName.contains("Check", ignoreCase = true)
            }
        }

    val actionNodes =
        remember(filteredManifests) {
            filteredManifests.filter { it.category == NodeCategory.ACTION }
        }

    val extractionNodes =
        remember(filteredManifests) {
            filteredManifests.filter { it.category == NodeCategory.EXTRACTION }
        }

    val hasVisibleResults =
        if (isInitialPrecondition) {
            conditionCheckNodes.isNotEmpty() || httpNodes.isNotEmpty()
        } else {
            conditionCheckNodes.isNotEmpty() ||
                logicNodes.isNotEmpty() ||
                actionNodes.isNotEmpty() ||
                extractionNodes.isNotEmpty()
        }

    NoSwipeBottomSheet(
        onDismissRequest = onDismiss,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 16.dp),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close")
                }
            }

            NodeSearchField(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                modifier = Modifier.padding(bottom = 12.dp),
                testTag = "add_chain_node_search_field",
            )

            ChainNodeSelectionList(
                isInitialPrecondition = isInitialPrecondition,
                searchQuery = searchQuery,
                hasVisibleResults = hasVisibleResults,
                conditionCheckNodes = conditionCheckNodes,
                httpNodes = httpNodes,
                logicNodes = logicNodes,
                actionNodes = actionNodes,
                extractionNodes = extractionNodes,
                onClearSearch = { searchQuery = "" },
                onSelectType = onSelectType,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

@Composable
private fun ChainNodeSelectionList(
    isInitialPrecondition: Boolean,
    searchQuery: String,
    hasVisibleResults: Boolean,
    conditionCheckNodes: List<NodePluginManifest>,
    httpNodes: List<NodePluginManifest>,
    logicNodes: List<NodePluginManifest>,
    actionNodes: List<NodePluginManifest>,
    extractionNodes: List<NodePluginManifest>,
    onClearSearch: () -> Unit,
    onSelectType: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!hasVisibleResults && searchQuery.isNotBlank()) {
            NodeSearchEmptyState(
                query = searchQuery,
                onClearSearch = onClearSearch,
            )
        } else if (isInitialPrecondition) {
            ChainNodeCategorySection(
                title = "System & Hardware Checks",
                nodes = conditionCheckNodes,
                onSelectType = onSelectType,
            )
            ChainNodeCategorySection(
                title = "Network & HTTP/HTTPS Checks",
                nodes = httpNodes,
                onSelectType = onSelectType,
            )
        } else {
            ChainNodeCategorySection(
                title = "System & Hardware Checks",
                nodes = conditionCheckNodes,
                onSelectType = onSelectType,
            )
            ChainNodeCategorySection(
                title = "Logic & Filtering",
                nodes = logicNodes,
                onSelectType = onSelectType,
            )
            ChainNodeCategorySection(
                title = "Actions & Delivery",
                nodes = actionNodes,
                onSelectType = onSelectType,
            )
            ChainNodeCategorySection(
                title = "Extraction & Parsing",
                nodes = extractionNodes,
                onSelectType = onSelectType,
            )
        }
    }
}

@Composable
private fun ChainNodeCategorySection(
    title: String,
    nodes: List<NodePluginManifest>,
    onSelectType: (String) -> Unit,
) {
    if (nodes.isEmpty()) return
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
    )
    nodes.forEach { manifest ->
        NodeSelectionCard(manifest = manifest, onClick = { onSelectType(manifest.typeId) })
    }
}

@Composable
fun NodeSelectionCard(
    manifest: NodePluginManifest,
    onClick: () -> Unit,
) {
    OutlinedCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
        colors =
            CardDefaults.outlinedCardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = WorkflowUiHelper.getNodeIcon(manifest.typeId),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = manifest.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = manifest.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun NodeSelectionCard(
    type: String,
    onClick: () -> Unit,
) {
    val manifest = BuiltInPluginRegistry.getBuiltInManifestByTypeId(type)
    if (manifest != null) {
        NodeSelectionCard(manifest = manifest, onClick = onClick)
    } else {
        OutlinedCard(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onClick),
            colors =
                CardDefaults.outlinedCardColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = WorkflowUiHelper.getNodeIcon(type),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = WorkflowUiHelper.getNodeTitle(type),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = WorkflowUiHelper.getNodeDescription(type),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
