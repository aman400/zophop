package dev.zophop.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Http
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.domain.model.CredentialType
import dev.zophop.domain.model.NodeType
import dev.zophop.domain.model.PreconditionType

private const val TAB_WORKFLOWS = 0
private const val TAB_PRECONDITIONS = 1
private const val TAB_LOGS = 2

@Composable
fun DesktopAutomationHubPane(container: DesktopAppContainer) {
    var subTab by remember { mutableIntStateOf(TAB_WORKFLOWS) }
    var logsFilterWorkflowId by remember { mutableStateOf<String?>(null) }

    val workflows by container.workflowRepository.getAllWorkflowsFlow().collectAsState(emptyList())
    val preconditions by container.preconditionRepository.getAllPreconditionsFlow().collectAsState(emptyList())
    val logs by container.workflowRepository.getRecentExecutionLogsFlow(100).collectAsState(emptyList())

    Column(modifier = Modifier.fillMaxSize()) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AutomationIconTile(
                            icon = Icons.Default.AccountTree,
                            enabled = true,
                            sizeDp = 34,
                        )
                        Column {
                            Text(
                                text = "Workflows",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            val activeWfCount = workflows.count { it.isEnabled }
                            val activePcCount = preconditions.count { it.isEnabled }
                            Text(
                                text = "$activeWfCount/${workflows.size} workflows active • " +
                                    "$activePcCount/${preconditions.size} preconditions enabled",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                PrimaryTabRow(
                    selectedTabIndex = subTab,
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.primary,
                    divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) },
                ) {
                    HubTab(
                        selected = subTab == TAB_WORKFLOWS,
                        icon = Icons.Default.AccountTree,
                        label = "Workflows",
                        count = workflows.size,
                        onClick = { subTab = TAB_WORKFLOWS },
                    )
                    HubTab(
                        selected = subTab == TAB_PRECONDITIONS,
                        icon = Icons.Default.Shield,
                        label = "Preconditions",
                        count = preconditions.size,
                        onClick = { subTab = TAB_PRECONDITIONS },
                    )
                    HubTab(
                        selected = subTab == TAB_LOGS,
                        icon = Icons.Default.History,
                        label = "Logs",
                        count = logs.size,
                        onClick = {
                            logsFilterWorkflowId = null
                            subTab = TAB_LOGS
                        },
                    )
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (subTab) {
                TAB_WORKFLOWS ->
                    WorkflowsCrudSection(
                        container = container,
                        workflows = workflows,
                        preconditions = preconditions,
                        logs = logs,
                        onOpenLogsForWorkflow = { workflowId ->
                            logsFilterWorkflowId = workflowId
                            subTab = TAB_LOGS
                        },
                    )
                TAB_PRECONDITIONS ->
                    PreconditionsCrudSection(
                        container = container,
                        preconditions = preconditions,
                        workflows = workflows,
                    )
                TAB_LOGS ->
                    Box(modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp)) {
                        ExecutionLogsSection(
                            container = container,
                            logs = logs,
                            workflows = workflows,
                            initialWorkflowFilterId = logsFilterWorkflowId,
                            onClearWorkflowFilter = { logsFilterWorkflowId = null },
                        )
                    }
            }
        }
    }
}

@Composable
internal fun DesktopSplitScreenLayout(
    listPane: @Composable () -> Unit,
    detailPane: @Composable () -> Unit,
) {
    Row(modifier = Modifier.fillMaxSize()) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.width(360.dp).fillMaxHeight(),
        ) {
            listPane()
        }
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Box(modifier = Modifier.weight(1f).fillMaxHeight().graphicsLayer()) {
            detailPane()
        }
    }
}

@Composable
internal fun DesktopDetailPlaceholder(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Box(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        AutomationEmptyStateCard(
            icon = icon,
            title = title,
            subtitle = subtitle,
            actionLabel = actionLabel,
            onAction = onAction,
        )
    }
}

@Composable
private fun HubTab(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    count: Int,
    onClick: () -> Unit,
) {
    Tab(
        selected = selected,
        onClick = onClick,
        text = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = label,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (count > 0) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color =
                            if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                    ) {
                        Text(
                            text = count.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color =
                                if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        },
    )
}

@Composable
internal fun AutomationIconTile(
    icon: ImageVector,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    emoji: String = "",
    sizeDp: Int = 40,
    containerColor: Color =
        if (enabled) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
    contentColor: Color =
        if (enabled) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
        modifier = modifier.size(sizeDp.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (emoji.isNotBlank()) {
                Text(text = emoji, fontSize = (sizeDp * 0.45f).sp)
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size((sizeDp * 0.48f).dp),
                )
            }
        }
    }
}

@Composable
internal fun AutomationMetaBadge(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    borderColor: Color? = null,
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(6.dp),
        border = borderColor?.let { BorderStroke(0.5.dp, it) },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(12.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
internal fun AutomationSearchBar(
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.height(40.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle =
                        MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(24.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Clear search",
                        modifier = Modifier.size(15.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
internal fun AutomationEmptyStateCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.size(56.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.size(28.dp),
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(4.dp))
                Button(onClick = onAction, shape = RoundedCornerShape(10.dp)) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
internal fun AutomationDeleteConfirmDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text("Delete")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
internal fun executionStatusColors(status: String): Pair<Color, Color> =
    when (status.uppercase()) {
        "SUCCESS" ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        "PRECONDITION_FAILED", "QUEUED", "IGNORED" ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        "FAILED", "ERROR" ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        else ->
            MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
    }

internal fun friendlyStatusLabel(status: String): String =
    when (status.uppercase()) {
        "SUCCESS" -> "Success"
        "PRECONDITION_FAILED" -> "Guard Blocked"
        "FAILED" -> "Failed"
        "CANCELLED" -> "Cancelled"
        "QUEUED" -> "Queued"
        "IGNORED" -> "Ignored"
        else -> status.replace('_', ' ').lowercase().replaceFirstChar { it.titlecase() }
    }

internal fun nodeIconForType(type: String): ImageVector =
    when (type.uppercase()) {
        NodeType.MANUAL_TRIGGER -> Icons.Default.PlayArrow
        NodeType.SMS_TRIGGER, NodeType.SEND_SMS_ACTION -> Icons.Default.Sms
        NodeType.NOTIFICATION_TRIGGER, NodeType.SEND_NOTIFICATION_ACTION, NodeType.COMPANION_NOTIFICATION_ACTION -> Icons.Default.Notifications
        NodeType.CRON_TRIGGER -> Icons.Default.Schedule
        NodeType.CALL_TRIGGER, NodeType.ANSWER_CALL_ACTION, NodeType.DISCONNECT_CALL_ACTION -> Icons.Default.Call
        NodeType.P2P_MESSAGE_TRIGGER, NodeType.P2P_MESSAGE_ACTION, NodeType.MESSAGE_SINK_ACTION -> Icons.AutoMirrored.Filled.Chat
        NodeType.HTTP_ACTION, "HEALTH_CHECK" -> Icons.Default.Http
        NodeType.NTFY_ACTION, NodeType.GOTIFY_ACTION, "TELEGRAM_ACTION" -> Icons.AutoMirrored.Filled.Send
        "SMTP_ACTION" -> Icons.Default.Email
        NodeType.JSON_PARSER, NodeType.PARSE_NOTIFICATION -> Icons.Default.DataObject
        NodeType.REGEX_PARSER, NodeType.TEMPLATE_FORMATTER -> Icons.Default.Code
        NodeType.CONDITION -> Icons.Default.AccountTree
        NodeType.INTERNET_CHECK -> Icons.Default.Wifi
        NodeType.VPN_CHECK -> Icons.Default.VpnKey
        NodeType.GPS_CHECK -> Icons.Default.LocationOn
        NodeType.BATTERY_CHECK -> Icons.Default.BatteryChargingFull
        NodeType.SIM_CHECK -> Icons.Default.SimCard
        else -> Icons.Default.Bolt
    }

internal fun friendlyNodeTitle(type: String): String =
    when (type.uppercase()) {
        NodeType.MANUAL_TRIGGER -> "Manual Trigger"
        NodeType.SMS_TRIGGER -> "SMS Trigger"
        NodeType.NOTIFICATION_TRIGGER -> "Notification Trigger"
        NodeType.CRON_TRIGGER -> "Schedule Trigger"
        NodeType.CALL_TRIGGER -> "Call Trigger"
        NodeType.P2P_MESSAGE_TRIGGER -> "P2P Message Trigger"
        NodeType.PARSE_NOTIFICATION -> "Parse Notification"
        NodeType.REGEX_PARSER -> "Regex Extractor"
        NodeType.JSON_PARSER -> "JSON Parser"
        NodeType.TEMPLATE_FORMATTER -> "Template Formatter"
        NodeType.CONDITION -> "Condition Branch"
        NodeType.HTTP_ACTION -> "HTTP Request"
        NodeType.NTFY_ACTION -> "Send via ntfy"
        NodeType.GOTIFY_ACTION -> "Send via Gotify"
        NodeType.SEND_NOTIFICATION_ACTION -> "Local Notification"
        NodeType.COMPANION_NOTIFICATION_ACTION -> "Notify Companion"
        NodeType.SEND_SMS_ACTION -> "Send SMS"
        NodeType.P2P_MESSAGE_ACTION -> "Send P2P Message"
        NodeType.MESSAGE_SINK_ACTION -> "Save to Chat"
        "TELEGRAM_ACTION" -> "Send via Telegram"
        "SMTP_ACTION" -> "Send Email (SMTP)"
        else -> type.replace('_', ' ').lowercase().split(' ').joinToString(" ") { w ->
            w.replaceFirstChar { it.titlecase() }
        }
    }

internal fun preconditionIconForType(type: String): ImageVector =
    when (type.uppercase()) {
        PreconditionType.INTERNET_CHECK.name -> Icons.Default.Wifi
        PreconditionType.VPN_CHECK.name -> Icons.Default.VpnKey
        PreconditionType.HEALTH_CHECK.name -> Icons.Default.MonitorHeart
        PreconditionType.BATTERY_CHECK.name -> Icons.Default.BatteryChargingFull
        PreconditionType.GPS_CHECK.name -> Icons.Default.LocationOn
        PreconditionType.SIM_CHECK.name -> Icons.Default.SimCard
        PreconditionType.CHAINED_CHECK.name -> Icons.Default.AccountTree
        else -> Icons.Default.Shield
    }

internal fun friendlyPreconditionTypeLabel(type: String): String =
    when (type.uppercase()) {
        PreconditionType.INTERNET_CHECK.name -> "Internet Check"
        PreconditionType.VPN_CHECK.name -> "VPN Check"
        PreconditionType.HEALTH_CHECK.name -> "Health Check"
        PreconditionType.BATTERY_CHECK.name -> "Battery Check"
        PreconditionType.GPS_CHECK.name -> "GPS Check"
        PreconditionType.SIM_CHECK.name -> "SIM Check"
        PreconditionType.CHAINED_CHECK.name -> "Chained Pipeline"
        else -> type.replace('_', ' ').lowercase().replaceFirstChar { it.titlecase() }
    }

internal fun credentialIconForType(type: String): ImageVector =
    when (type.uppercase()) {
        CredentialType.NTFY_AUTH, CredentialType.GOTIFY_AUTH -> Icons.Default.Notifications
        CredentialType.TELEGRAM_AUTH -> Icons.AutoMirrored.Filled.Send
        CredentialType.SMTP_AUTH -> Icons.Default.Email
        CredentialType.P2P_IDENTITY, CredentialType.P2P_PEER -> Icons.Default.Shield
        CredentialType.IMMICH_AUTH -> Icons.Default.PhotoLibrary
        CredentialType.BASIC_AUTH, CredentialType.BEARER_TOKEN, CredentialType.HEADER_SET -> Icons.Default.Key
        else -> Icons.Default.VpnKey
    }

internal fun friendlyCredentialTypeLabel(type: String): String =
    when (type.uppercase()) {
        CredentialType.NTFY_AUTH -> "ntfy"
        CredentialType.GOTIFY_AUTH -> "Gotify"
        CredentialType.TELEGRAM_AUTH -> "Telegram"
        CredentialType.SMTP_AUTH -> "SMTP Email"
        CredentialType.BEARER_TOKEN -> "Bearer Token"
        CredentialType.BASIC_AUTH -> "Basic Auth"
        CredentialType.HEADER_SET -> "Header Set"
        CredentialType.RELAY_AUTH -> "Relay Auth"
        CredentialType.BLOB_AUTH -> "ZopHop Server"
        CredentialType.IMMICH_AUTH -> "Immich"
        CredentialType.MAPLIBRE_STYLE -> "Map Style"
        CredentialType.P2P_IDENTITY -> "Local P2P Identity"
        CredentialType.P2P_PEER -> "Paired Peer"
        else -> type.replace('_', ' ').lowercase().replaceFirstChar { it.titlecase() }
    }
