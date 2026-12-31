@file:Suppress("MatchingDeclarationName")

package dev.zophop.ui.credentials

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.zophop.core.ui.components.TerminalLogBottomSheet
import dev.zophop.core.ui.components.TerminalLogLevel
import dev.zophop.core.ui.components.TerminalLogLine
import dev.zophop.core.ui.components.TerminalProtocol
import dev.zophop.core.ui.components.TerminalStatItem
import dev.zophop.core.ui.credentials.CredentialProbeLogLevel
import dev.zophop.core.ui.credentials.CredentialProbeProtocol
import dev.zophop.core.ui.credentials.classifyProbeLogLevel
import dev.zophop.core.ui.credentials.resolveCredentialHealthcheckProtocol
import dev.zophop.core.ui.credentials.resolveCredentialHealthcheckTargetHost
import dev.zophop.domain.engine.CredentialHealthChecker
import dev.zophop.domain.engine.CredentialHealthcheckReport
import java.util.Locale

@Composable
fun CredentialHealthcheckSection(
    credentialType: String,
    credentialDataMap: Map<String, String>,
) {
    var showTerminalSheet by remember { mutableStateOf(false) }
    var lastReport by remember(credentialType, credentialDataMap) {
        mutableStateOf<CredentialHealthcheckReport?>(null)
    }

    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Service Healthcheck",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Button(
                onClick = { showTerminalSheet = true },
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Terminal,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(if (lastReport == null) "Check Health" else "Open Diagnostic Terminal")
            }
            lastReport?.let { report ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (report.ok) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = if (report.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "${report.summary} (${report.latencyMs}ms)",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (report.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }

    if (showTerminalSheet) {
        CredentialHealthcheckTerminalSheet(
            credentialType = credentialType,
            credentialDataMap = credentialDataMap,
            onCompleted = { lastReport = it },
            onDismiss = { showTerminalSheet = false },
        )
    }
}

private fun CredentialProbeProtocol.toTerminalProtocol(): TerminalProtocol =
    when (this) {
        CredentialProbeProtocol.HTTP -> TerminalProtocol.HTTP
        CredentialProbeProtocol.HTTPS -> TerminalProtocol.HTTPS
        CredentialProbeProtocol.WSS -> TerminalProtocol.WSS
        CredentialProbeProtocol.SMTP -> TerminalProtocol.SMTP
        CredentialProbeProtocol.TELEGRAM -> TerminalProtocol.TELEGRAM
        CredentialProbeProtocol.PING -> TerminalProtocol.PING
    }

private fun CredentialProbeLogLevel.toTerminalLevel(): TerminalLogLevel =
    when (this) {
        CredentialProbeLogLevel.INFO -> TerminalLogLevel.INFO
        CredentialProbeLogLevel.STDOUT -> TerminalLogLevel.STDOUT
        CredentialProbeLogLevel.COMMAND -> TerminalLogLevel.COMMAND
        CredentialProbeLogLevel.SUCCESS -> TerminalLogLevel.SUCCESS
        CredentialProbeLogLevel.ERROR -> TerminalLogLevel.ERROR
    }

@Composable
fun CredentialHealthcheckTerminalSheet(
    credentialType: String,
    credentialDataMap: Map<String, String>,
    onCompleted: ((CredentialHealthcheckReport) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val upperType = credentialType.uppercase(Locale.ROOT)
    val protocol =
        remember(upperType, credentialDataMap) {
            resolveCredentialHealthcheckProtocol(upperType, credentialDataMap).toTerminalProtocol()
        }
    val targetHost =
        remember(upperType, credentialDataMap) {
            resolveCredentialHealthcheckTargetHost(upperType, credentialDataMap)
        }
    val commandLine = "zophop-probe --protocol ${protocol.badge.lowercase(Locale.ROOT)} --type $upperType"

    var runTrigger by remember { mutableIntStateOf(1) }
    var isRunning by remember { mutableStateOf(true) }
    var entries by remember { mutableStateOf<List<TerminalLogLine>>(emptyList()) }
    var report by remember { mutableStateOf<CredentialHealthcheckReport?>(null) }

    LaunchedEffect(runTrigger) {
        if (runTrigger <= 0) return@LaunchedEffect
        isRunning = true
        report = null
        entries = emptyList()
        val res =
            CredentialHealthChecker.checkHealthWithLogs(
                type = credentialType,
                dataMap = credentialDataMap,
                onLog = { line ->
                    entries = entries + TerminalLogLine(text = line, level = classifyProbeLogLevel(line).toTerminalLevel())
                },
            )
        report = res
        isRunning = false
        onCompleted?.invoke(res)
    }

    val stats =
        buildList {
            add(TerminalStatItem("PROTOCOL", protocol.badge, TerminalLogLevel.COMMAND))
            report?.let {
                add(
                    TerminalStatItem(
                        label = "STATUS",
                        value = if (it.ok) "PASS" else "FAIL",
                        level = if (it.ok) TerminalLogLevel.SUCCESS else TerminalLogLevel.ERROR,
                    ),
                )
                add(TerminalStatItem("LATENCY", "${it.latencyMs} ms", TerminalLogLevel.STDOUT))
            } ?: run {
                add(TerminalStatItem("STATUS", "PROBING", TerminalLogLevel.INFO))
                add(TerminalStatItem("LATENCY", "--", TerminalLogLevel.INFO))
            }
        }

    TerminalLogBottomSheet(
        title = "$upperType Healthcheck",
        subtitle = targetHost.ifBlank { null },
        protocol = protocol,
        commandLine = commandLine,
        entries = entries,
        isRunning = isRunning,
        activeLineText = "Probing ${protocol.badge} endpoint...",
        statusBadge = report?.let { it.ok to if (it.ok) "PASS" else "FAIL" },
        stats = stats,
        runAgainLabel = "Run Probe",
        onRunAgain = { runTrigger++ },
        onClear = {
            entries = emptyList()
            report = null
        },
        onDismiss = onDismiss,
    )
}
