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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.data.PreconditionEntity
import dev.zophop.data.toDomain
import dev.zophop.domain.engine.PreconditionResult
import dev.zophop.domain.model.PreconditionFailurePolicy
import dev.zophop.domain.model.PreconditionType
import dev.zophop.domain.model.RetryStrategy
import dev.zophop.domain.model.Workflow
import dev.zophop.domain.model.generateShortWorkflowId
import kotlinx.coroutines.launch

private enum class DesktopPreconditionFilter(
    val label: String,
) {
    ALL("All"),
    ACTIVE("Active"),
    PAUSED("Paused"),
    NETWORK_VPN("Network & VPN"),
    HEALTHCHECK("Health"),
    HARDWARE("Hardware"),
    CHAINED("Chained"),
}

private val EDITABLE_PRECONDITION_TYPES =
    listOf(
        PreconditionType.INTERNET_CHECK.name,
        PreconditionType.VPN_CHECK.name,
        PreconditionType.HEALTH_CHECK.name,
        PreconditionType.BATTERY_CHECK.name,
        PreconditionType.GPS_CHECK.name,
        PreconditionType.SIM_CHECK.name,
    )

private val PRECONDITION_QUICK_EMOJIS = listOf("", "🌐", "🔒", "❤️", "🔋", "📍", "📶", "🛡️")
private val HTTP_METHODS = listOf("GET", "POST", "HEAD")
private val RETRY_STRATEGIES =
    listOf(
        RetryStrategy.FIXED to "Fixed",
        RetryStrategy.LINEAR to "Linear",
        RetryStrategy.EXPONENTIAL to "Exponential",
        RetryStrategy.RANDOMIZED to "Randomized",
    )

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PreconditionsCrudSection(
    container: DesktopAppContainer,
    preconditions: List<PreconditionEntity>,
    workflows: List<Workflow>,
) {
    var searchQuery by remember { mutableStateOf("") }
    var categoryFilter by remember { mutableStateOf(DesktopPreconditionFilter.ALL) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var draftNew by remember { mutableStateOf<PreconditionEntity?>(null) }
    var pendingDelete by remember { mutableStateOf<PreconditionEntity?>(null) }
    var testingIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val testResults = remember { mutableStateMapOf<String, PreconditionResult>() }
    val scope = rememberCoroutineScope()

    val linkedWorkflowCounts =
        remember(workflows) {
            val counts = mutableMapOf<String, Int>()
            workflows.forEach { wf ->
                val uniqueIds = wf.nodes.flatMap { it.preconditions }.map { it.id }.filter { it.isNotBlank() }.toSet()
                uniqueIds.forEach { id -> counts[id] = (counts[id] ?: 0) + 1 }
            }
            counts
        }

    val filteredPreconditions =
        remember(preconditions, searchQuery, categoryFilter) {
            val q = searchQuery.trim()
            preconditions.filter { prec ->
                val matchesCat = matchesDesktopPreconditionFilter(prec, categoryFilter)
                val matchesQuery =
                    q.isEmpty() ||
                        prec.name.contains(q, ignoreCase = true) ||
                        prec.id.contains(q, ignoreCase = true) ||
                        friendlyPreconditionTypeLabel(prec.type).contains(q, ignoreCase = true) ||
                        prec.targetUrl.contains(q, ignoreCase = true)
                matchesCat && matchesQuery
            }
        }

    LaunchedEffect(preconditions, draftNew) {
        if (draftNew == null) {
            if (selectedId == null || preconditions.none { it.id == selectedId }) {
                selectedId = preconditions.firstOrNull()?.id
            }
        }
    }

    val activeEntity = draftNew ?: preconditions.firstOrNull { it.id == selectedId }
    val isCreatingNew = draftNew != null
    val startCreate: () -> Unit = {
        draftNew =
            PreconditionEntity(
                id = generateShortWorkflowId(),
                name = "Internet Check",
                type = PreconditionType.INTERNET_CHECK.name,
            )
    }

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
                            placeholder = "Search preconditions…",
                            onQueryChange = { searchQuery = it },
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalIconButton(onClick = startCreate, modifier = Modifier.size(44.dp)) {
                            Icon(Icons.Default.Add, contentDescription = "New Precondition")
                        }
                    }

                    if (preconditions.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            DesktopPreconditionFilter.entries.forEach { filter ->
                                val count = preconditions.count { matchesDesktopPreconditionFilter(it, filter) }
                                if (filter == DesktopPreconditionFilter.ALL || count > 0 || categoryFilter == filter) {
                                    FilterChip(
                                        selected = categoryFilter == filter,
                                        onClick = { categoryFilter = filter },
                                        label = { Text("${filter.label} ($count)") },
                                    )
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                when {
                    preconditions.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                            AutomationEmptyStateCard(
                                icon = Icons.Default.Shield,
                                title = "No preconditions yet",
                                subtitle = "Create reusable guards for your workflows.",
                                actionLabel = "New Precondition",
                                onAction = startCreate,
                            )
                        }
                    }
                    filteredPreconditions.isEmpty() -> {
                        Box(modifier = Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                            AutomationEmptyStateCard(
                                icon = Icons.Default.Shield,
                                title = "No matches",
                                subtitle = "Try clearing your search or filters.",
                                actionLabel = "Reset",
                                onAction = {
                                    searchQuery = ""
                                    categoryFilter = DesktopPreconditionFilter.ALL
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
                                filteredPreconditions,
                                key = { it.id },
                                contentType = { "precondition_row" },
                            ) { entity ->
                                val isSelected = draftNew == null && entity.id == selectedId
                                PreconditionListRow(
                                    entity = entity,
                                    linkedWorkflowCount = linkedWorkflowCounts[entity.id] ?: 0,
                                    testResult = testResults[entity.id],
                                    selected = isSelected,
                                    onClick = {
                                        draftNew = null
                                        selectedId = entity.id
                                    },
                                    onToggle = { enabled ->
                                        scope.launch {
                                            container.preconditionRepository.savePrecondition(entity.copy(isEnabled = enabled))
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
            if (activeEntity != null) {
                PreconditionDetailEditorPane(
                    initial = activeEntity,
                    isNew = isCreatingNew,
                    linkedWorkflowCount = linkedWorkflowCounts[activeEntity.id] ?: 0,
                    isTesting = activeEntity.id in testingIds,
                    testResult = testResults[activeEntity.id],
                    onTest = { entityToTest ->
                        testingIds = testingIds + entityToTest.id
                        scope.launch {
                            try {
                                testResults[entityToTest.id] = container.preconditionEvaluator.evaluate(entityToTest.toDomain())
                            } finally {
                                testingIds = testingIds - entityToTest.id
                            }
                        }
                    },
                    onDismissResult = { testResults.remove(activeEntity.id) },
                    onSave = { updated ->
                        scope.launch {
                            container.preconditionRepository.savePrecondition(updated)
                            testResults.remove(updated.id)
                            draftNew = null
                            selectedId = updated.id
                        }
                    },
                    onDiscardNew = {
                        draftNew = null
                        selectedId = preconditions.firstOrNull()?.id
                    },
                    onDelete = { pendingDelete = activeEntity },
                )
            } else {
                DesktopDetailPlaceholder(
                    icon = Icons.Default.Shield,
                    title = "Select a precondition",
                    subtitle = "Choose a precondition on the left to configure and test it, or create a new guard.",
                    actionLabel = "New Precondition",
                    onAction = startCreate,
                )
            }
        },
    )

    pendingDelete?.let { entity ->
        val linked = linkedWorkflowCounts[entity.id] ?: 0
        val warningSuffix =
            if (linked > 0) {
                " It is currently referenced by $linked workflow${if (linked == 1) "" else "s"}."
            } else {
                ""
            }
        AutomationDeleteConfirmDialog(
            title = "Delete Precondition?",
            message = "Are you sure you want to delete '${entity.name}'?$warningSuffix",
            onConfirm = {
                scope.launch {
                    container.preconditionRepository.deletePrecondition(entity.id)
                    testResults.remove(entity.id)
                    if (selectedId == entity.id) selectedId = null
                    pendingDelete = null
                }
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

private fun matchesDesktopPreconditionFilter(
    prec: PreconditionEntity,
    filter: DesktopPreconditionFilter,
): Boolean {
    val category =
        when (filter) {
            DesktopPreconditionFilter.ALL -> dev.zophop.core.ui.preconditions.PreconditionFilterCategory.ALL
            DesktopPreconditionFilter.ACTIVE -> dev.zophop.core.ui.preconditions.PreconditionFilterCategory.ACTIVE
            DesktopPreconditionFilter.PAUSED -> dev.zophop.core.ui.preconditions.PreconditionFilterCategory.PAUSED
            DesktopPreconditionFilter.NETWORK_VPN -> dev.zophop.core.ui.preconditions.PreconditionFilterCategory.NETWORK_VPN
            DesktopPreconditionFilter.HEALTHCHECK -> dev.zophop.core.ui.preconditions.PreconditionFilterCategory.HEALTHCHECK
            DesktopPreconditionFilter.HARDWARE -> dev.zophop.core.ui.preconditions.PreconditionFilterCategory.HARDWARE
            DesktopPreconditionFilter.CHAINED -> dev.zophop.core.ui.preconditions.PreconditionFilterCategory.CHAINED
        }
    return dev.zophop.core.ui.preconditions.matchesPreconditionFilter(prec, category)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreconditionListRow(
    entity: PreconditionEntity,
    linkedWorkflowCount: Int,
    testResult: PreconditionResult?,
    selected: Boolean,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val containerColor by animateColorAsState(
        targetValue =
            when {
                selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                entity.isEnabled -> MaterialTheme.colorScheme.surface
                else -> MaterialTheme.colorScheme.surfaceContainerLow
            },
        animationSpec = tween(160),
        label = "PreconditionRowBg",
    )
    val borderColor =
        when {
            selected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
            entity.isEnabled -> MaterialTheme.colorScheme.outlineVariant
            else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        }

    OutlinedCard(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        colors = CardDefaults.outlinedCardColors(containerColor = containerColor),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AutomationIconTile(
                    icon = preconditionIconForType(entity.type),
                    enabled = entity.isEnabled,
                    emoji = entity.icon,
                    sizeDp = 36,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = entity.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = friendlyPreconditionTypeLabel(entity.type),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(checked = entity.isEnabled, onCheckedChange = onToggle)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                testResult?.let { PreconditionStatusBadge(it) }
                if (linkedWorkflowCount > 0) {
                    AutomationMetaBadge(
                        text = "$linkedWorkflowCount",
                        icon = Icons.Default.AccountTree,
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                when (entity.onFailureAction.uppercase()) {
                    PreconditionFailurePolicy.RETRY ->
                        AutomationMetaBadge(text = "Retry ${entity.maxRetries}×", icon = Icons.Default.Refresh)
                    PreconditionFailurePolicy.QUEUE ->
                        AutomationMetaBadge(text = "Queue ${entity.queueTimeoutMinutes}m", icon = Icons.Default.HourglassTop)
                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun PreconditionStatusBadge(result: PreconditionResult) {
    val isPassed = result is PreconditionResult.Passed
    val bg = if (isPassed) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer
    val fg = if (isPassed) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer
    AutomationMetaBadge(
        text = if (isPassed) "Verified" else "Failed",
        icon = if (isPassed) Icons.Default.CheckCircle else Icons.Default.Error,
        containerColor = bg,
        contentColor = fg,
        borderColor = fg.copy(alpha = 0.25f),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PreconditionDetailEditorPane(
    initial: PreconditionEntity,
    isNew: Boolean,
    linkedWorkflowCount: Int,
    isTesting: Boolean,
    testResult: PreconditionResult?,
    onTest: (PreconditionEntity) -> Unit,
    onDismissResult: () -> Unit,
    onSave: (PreconditionEntity) -> Unit,
    onDiscardNew: () -> Unit,
    onDelete: () -> Unit,
) {
    var name by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.name) }
    var icon by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.icon) }
    var type by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.type) }
    var isEnabled by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.isEnabled) }
    var targetUrl by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.targetUrl) }
    var method by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.method.ifBlank { "GET" }) }
    var headers by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.headers) }
    var expectedStatus by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.expectedStatus.toString()) }
    var requiredCarrier by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.requiredCarrier) }
    var minBattery by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.minBatteryPercent.toString()) }
    var requireCharging by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.requireCharging) }
    var onFailureAction by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.onFailureAction) }
    var maxRetries by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.maxRetries.toString()) }
    var retryInterval by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.retryIntervalSeconds.toString()) }
    var retryStrategy by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.retryStrategy) }
    var queueTimeout by remember(initial.id, initial.updatedAt) { mutableStateOf(initial.queueTimeoutMinutes.toString()) }

    val buildEntity: () -> PreconditionEntity = {
        initial.copy(
            name = name.trim(),
            icon = icon,
            type = type,
            isEnabled = isEnabled,
            targetUrl = targetUrl.trim(),
            method = method,
            headers = headers.trim(),
            expectedStatus = expectedStatus.toIntOrNull()?.coerceIn(100, 599) ?: 200,
            requiredCarrier = requiredCarrier.trim(),
            minBatteryPercent = minBattery.toIntOrNull()?.coerceIn(1, 100) ?: 15,
            requireCharging = requireCharging,
            onFailureAction = onFailureAction,
            maxRetries = maxRetries.toIntOrNull()?.coerceIn(1, 20) ?: 3,
            retryIntervalSeconds = retryInterval.toIntOrNull()?.coerceIn(1, 3600) ?: 30,
            retryStrategy = retryStrategy,
            queueTimeoutMinutes = queueTimeout.toIntOrNull()?.coerceIn(1, 1440) ?: 10,
        )
    }

    val isHealthCheck = type == PreconditionType.HEALTH_CHECK.name
    val isBatteryCheck = type == PreconditionType.BATTERY_CHECK.name
    val isSimCheck = type == PreconditionType.SIM_CHECK.name
    val isMobileOnlyType =
        type == PreconditionType.SIM_CHECK.name ||
            type == PreconditionType.GPS_CHECK.name ||
            type == PreconditionType.BATTERY_CHECK.name
    val canSave = name.isNotBlank() && (!isHealthCheck || targetUrl.isNotBlank())
    val isDirty =
        isNew ||
            name != initial.name ||
            icon != initial.icon ||
            type != initial.type ||
            isEnabled != initial.isEnabled ||
            targetUrl != initial.targetUrl ||
            method != initial.method ||
            headers != initial.headers ||
            expectedStatus != initial.expectedStatus.toString() ||
            requiredCarrier != initial.requiredCarrier ||
            minBattery != initial.minBatteryPercent.toString() ||
            requireCharging != initial.requireCharging ||
            onFailureAction != initial.onFailureAction ||
            maxRetries != initial.maxRetries.toString() ||
            retryInterval != initial.retryIntervalSeconds.toString() ||
            retryStrategy != initial.retryStrategy ||
            queueTimeout != initial.queueTimeoutMinutes.toString()

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AutomationIconTile(icon = preconditionIconForType(type), enabled = isEnabled, emoji = icon, sizeDp = 38)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = name.ifBlank { "Untitled Precondition" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (isNew) {
                            AutomationMetaBadge(text = "NEW")
                        } else if (isDirty) {
                            AutomationMetaBadge(
                                text = "Unsaved",
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                        testResult?.let { PreconditionStatusBadge(it) }
                    }
                    val subtitle =
                        if (linkedWorkflowCount > 0) {
                            "${friendlyPreconditionTypeLabel(type)} • Used by $linkedWorkflowCount workflow${if (linkedWorkflowCount == 1) "" else "s"}"
                        } else {
                            friendlyPreconditionTypeLabel(type)
                        }
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = isEnabled, onCheckedChange = { isEnabled = it })
                    OutlinedButton(
                        onClick = { onTest(buildEntity()) },
                        enabled = !isTesting && (!isHealthCheck || targetUrl.isNotBlank()),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        if (isTesting) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(15.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(if (isTesting) "Testing…" else "Test", fontSize = 12.sp)
                    }
                    if (!isNew) {
                        IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Delete",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        TextButton(onClick = onDiscardNew) { Text("Cancel") }
                    }
                    Button(
                        enabled = canSave && isDirty,
                        shape = RoundedCornerShape(10.dp),
                        onClick = { onSave(buildEntity()) },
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
            testResult?.let { res ->
                val isPassed = res is PreconditionResult.Passed
                val bg =
                    if (isPassed) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                    }
                val fg =
                    if (isPassed) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onErrorContainer
                    }
                Surface(color = bg, contentColor = fg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = if (isPassed) Icons.Default.CheckCircle else Icons.Default.Error,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text =
                                when (res) {
                                    is PreconditionResult.Passed -> "Check passed — ready to guard workflows."
                                    is PreconditionResult.Failed -> res.reason.ifBlank { "Check failed." }
                                },
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onDismissResult, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Dismiss", modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }

            // General & type card
            OutlinedCard(
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Details & Check Type", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Precondition Name") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Icon:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        PRECONDITION_QUICK_EMOJIS.forEach { candidate ->
                            FilterChip(
                                selected = icon == candidate,
                                onClick = { icon = candidate },
                                label = { Text(candidate.ifBlank { "Auto" }) },
                            )
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        EDITABLE_PRECONDITION_TYPES.forEach { t ->
                            FilterChip(
                                selected = type == t,
                                onClick = {
                                    type = t
                                    if (name.isBlank() || EDITABLE_PRECONDITION_TYPES.any { name == friendlyPreconditionTypeLabel(it) }) {
                                        name = friendlyPreconditionTypeLabel(t)
                                    }
                                },
                                leadingIcon = {
                                    Icon(preconditionIconForType(t), contentDescription = null, modifier = Modifier.size(15.dp))
                                },
                                label = { Text(friendlyPreconditionTypeLabel(t)) },
                            )
                        }
                    }
                    if (isMobileOnlyType) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Note: Hardware checks (SIM, GPS, Battery) are primarily enforced on Android devices; Desktop stores and syncs them.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                }
            }

            // Type-specific config card
            if (isHealthCheck || isBatteryCheck || isSimCheck) {
                OutlinedCard(
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text =
                                when {
                                    isHealthCheck -> "Healthcheck Endpoint"
                                    isBatteryCheck -> "Battery Requirement"
                                    else -> "SIM Requirement"
                                },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        if (isHealthCheck) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                HTTP_METHODS.forEach { m ->
                                    FilterChip(selected = method == m, onClick = { method = m }, label = { Text(m) })
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedTextField(
                                    value = targetUrl,
                                    onValueChange = { targetUrl = it },
                                    label = { Text("HTTPS URL") },
                                    placeholder = { Text("https://example.com/health") },
                                    modifier = Modifier.weight(2f),
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                )
                                OutlinedTextField(
                                    value = expectedStatus,
                                    onValueChange = { expectedStatus = it.filter(Char::isDigit) },
                                    label = { Text("Expected Status") },
                                    modifier = Modifier.weight(0.8f),
                                    singleLine = true,
                                    shape = RoundedCornerShape(10.dp),
                                )
                            }
                            OutlinedTextField(
                                value = headers,
                                onValueChange = { headers = it },
                                label = { Text("Optional Headers (JSON)") },
                                placeholder = { Text("""{"Accept":"application/json"}""") },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 3,
                                shape = RoundedCornerShape(10.dp),
                                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            )
                        }
                        if (isBatteryCheck) {
                            OutlinedTextField(
                                value = minBattery,
                                onValueChange = { minBattery = it.filter(Char::isDigit) },
                                label = { Text("Minimum Battery %") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Require charging", style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = requireCharging, onCheckedChange = { requireCharging = it })
                            }
                        }
                        if (isSimCheck) {
                            OutlinedTextField(
                                value = requiredCarrier,
                                onValueChange = { requiredCarrier = it },
                                label = { Text("Required Carrier Name") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                            )
                        }
                    }
                }
            }

            // Failure policy card
            OutlinedCard(
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("When Check Fails", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(
                            selected = onFailureAction == PreconditionFailurePolicy.FAIL_IMMEDIATELY,
                            onClick = { onFailureAction = PreconditionFailurePolicy.FAIL_IMMEDIATELY },
                            label = { Text("Fail Immediately") },
                        )
                        FilterChip(
                            selected = onFailureAction == PreconditionFailurePolicy.RETRY,
                            onClick = { onFailureAction = PreconditionFailurePolicy.RETRY },
                            label = { Text("Retry") },
                        )
                        FilterChip(
                            selected = onFailureAction == PreconditionFailurePolicy.QUEUE,
                            onClick = { onFailureAction = PreconditionFailurePolicy.QUEUE },
                            label = { Text("Queue") },
                        )
                    }
                    if (onFailureAction == PreconditionFailurePolicy.RETRY) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(
                                value = maxRetries,
                                onValueChange = { maxRetries = it.filter(Char::isDigit) },
                                label = { Text("Max Retries") },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                            )
                            OutlinedTextField(
                                value = retryInterval,
                                onValueChange = { retryInterval = it.filter(Char::isDigit) },
                                label = { Text("Interval (sec)") },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                shape = RoundedCornerShape(10.dp),
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            RETRY_STRATEGIES.forEach { (key, label) ->
                                FilterChip(
                                    selected = retryStrategy == key,
                                    onClick = { retryStrategy = key },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                    if (onFailureAction == PreconditionFailurePolicy.QUEUE) {
                        OutlinedTextField(
                            value = queueTimeout,
                            onValueChange = { queueTimeout = it.filter(Char::isDigit) },
                            label = { Text("Queue Timeout (minutes)") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                        )
                    }
                }
            }
        }
    }
}
