package dev.zophop.ui.p2p

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.zophop.p2p.P2pServerStatus
import dev.zophop.plugin.p2p.P2pPeerConfig
import dev.zophop.plugin.p2p.P2pPingPacketResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import kotlin.time.Duration.Companion.milliseconds

private const val DEFAULT_BURST_COUNT = 5
private const val INTER_PACKET_DELAY_MS = 350L

private val TerminalBg = Color(0xFF0D1117)
private val TerminalSurface = Color(0xFF161B22)
private val TerminalHeaderColor = Color(0xFF8B949E)
private val TerminalTextColor = Color(0xFFE6EDF3)
private val TerminalGreen = Color(0xFF4ADE80)
private val TerminalRed = Color(0xFFF87171)
private val TerminalAmber = Color(0xFFFBBF24)
private val TerminalBlue = Color(0xFF60A5FA)

private data class PingStatsSummary(
    val transmitted: Int,
    val received: Int,
    val lossPercent: Int,
    val minRtt: Long?,
    val avgRtt: Long?,
    val maxRtt: Long?,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun P2pPingTerminalDialog(
    peer: P2pPeerConfig,
    serverStatus: P2pServerStatus,
    createPingClient: (P2pPeerConfig) -> OkHttpClient,
    onSendPacket: suspend (peer: P2pPeerConfig, sequence: Int, existingClient: OkHttpClient?) -> P2pPingPacketResult,
    onDismiss: () -> Unit,
) {
    var runTrigger by remember { mutableIntStateOf(1) }
    var continuousMode by remember { mutableStateOf(false) }
    var isRunning by remember { mutableStateOf(true) }
    var inFlightSeq by remember { mutableStateOf<Int?>(null) }
    var packets by remember { mutableStateOf<List<P2pPingPacketResult>>(emptyList()) }
    val terminalScrollState = rememberScrollState()

    LaunchedEffect(runTrigger, continuousMode) {
        if (runTrigger <= 0) return@LaunchedEffect
        isRunning = true
        packets = emptyList()
        inFlightSeq = null
        val client = createPingClient(peer)
        val maxCount = if (continuousMode) Int.MAX_VALUE else DEFAULT_BURST_COUNT
        try {
            var seq = 1
            while (seq <= maxCount && isRunning) {
                inFlightSeq = seq
                val result = onSendPacket(peer, seq, client)
                inFlightSeq = null
                packets = packets + result
                if (seq < maxCount && isRunning) {
                    delay(INTER_PACKET_DELAY_MS.milliseconds)
                }
                seq++
            }
        } finally {
            inFlightSeq = null
            isRunning = false
            withContext(NonCancellable + Dispatchers.IO) {
                runCatching { client.connectionPool.evictAll() }
            }
        }
    }

    LaunchedEffect(packets.size, inFlightSeq) {
        terminalScrollState.animateScrollTo(terminalScrollState.maxValue)
    }

    val stats = remember(packets) { computePingStats(packets) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier =
                    Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PingDialogHeader(
                    peer = peer,
                    serverStatus = serverStatus,
                    isRunning = isRunning,
                    onDismiss = onDismiss,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = !continuousMode,
                        onClick = {
                            if (continuousMode) {
                                continuousMode = false
                                runTrigger++
                            }
                        },
                        label = { Text("5 Packets", fontSize = 11.sp) },
                    )
                    FilterChip(
                        selected = continuousMode,
                        onClick = {
                            if (!continuousMode) {
                                continuousMode = true
                                runTrigger++
                            }
                        },
                        label = { Text("Continuous", fontSize = 11.sp) },
                    )
                }

                TerminalOutputBox(
                    peer = peer,
                    packets = packets,
                    stats = stats,
                    isRunning = isRunning,
                    inFlightSeq = inFlightSeq,
                    scrollState = terminalScrollState,
                )

                PingStatsSummaryBar(stats = stats)

                if (!isRunning && stats.transmitted > 0 && stats.received == 0) {
                    Text(
                        text =
                            "Tip: Ensure ZopHop's P2P listener is running on the peer device, " +
                                "Tailscale/Wi-Fi is connected, or use Hello / Re-pair QR if its IP changed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                PingDialogActions(
                    isRunning = isRunning,
                    onStop = {
                        isRunning = false
                        runTrigger = 0
                    },
                    onRestart = { runTrigger++ },
                    onDismiss = onDismiss,
                )
            }
        }
    }
}

private fun computePingStats(packets: List<P2pPingPacketResult>): PingStatsSummary {
    val transmitted = packets.size
    val received = packets.count { it.isSuccess }
    val lost = (transmitted - received).coerceAtLeast(0)
    val lossPercent = if (transmitted > 0) (lost * 100) / transmitted else 0
    val rtts = packets.filter { it.isSuccess }.map { it.latencyMs }
    return PingStatsSummary(
        transmitted = transmitted,
        received = received,
        lossPercent = lossPercent,
        minRtt = rtts.minOrNull(),
        avgRtt = if (rtts.isNotEmpty()) rtts.sum() / rtts.size else null,
        maxRtt = rtts.maxOrNull(),
    )
}

@Composable
private fun PingDialogHeader(
    peer: P2pPeerConfig,
    serverStatus: P2pServerStatus,
    isRunning: Boolean,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                imageVector = Icons.Default.Terminal,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Column {
                Text(
                    text = "Ping ${peer.name.ifBlank { peer.deviceName }}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Local listener: ${if (serverStatus.isRunning) "Active :${serverStatus.port}" else "Stopped"}",
                    style = MaterialTheme.typography.labelSmall,
                    color =
                        if (serverStatus.isRunning) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                )
            }
        }
        if (isRunning) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.5.dp,
            )
            Spacer(modifier = Modifier.width(6.dp))
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Default.Close, contentDescription = "Close")
        }
    }
}

@Composable
private fun TerminalOutputBox(
    peer: P2pPeerConfig,
    packets: List<P2pPingPacketResult>,
    stats: PingStatsSummary,
    isRunning: Boolean,
    inFlightSeq: Int?,
    scrollState: ScrollState,
) {
    val targetLabel = peer.primaryEndpoint.ifBlank { peer.fallbackEndpoint }.ifBlank { "no-endpoint" }
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 150.dp, max = 210.dp)
                .background(TerminalBg, RoundedCornerShape(12.dp))
                .padding(12.dp),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "$ zophop-ping ${peer.peerId.take(12)} --tls-pin --hmac",
                color = TerminalBlue,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
            )
            Text(
                text = "PING ${peer.name.ifBlank { peer.peerId }} ($targetLabel)",
                color = TerminalHeaderColor,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
            )
            if (peer.fallbackEndpoint.isNotBlank() && peer.fallbackEndpoint != peer.primaryEndpoint) {
                Text(
                    text = "FALLBACK ${peer.fallbackEndpoint}",
                    color = TerminalHeaderColor,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                )
            }

            packets.forEach { pkt ->
                if (pkt.isSuccess) {
                    val ver = pkt.health?.keyVersion ?: peer.keyVersion
                    Text(
                        text = "${pkt.payloadBytes} bytes from ${pkt.endpointUsed} (v$ver): seq=${pkt.sequence} time=${pkt.latencyMs} ms",
                        color = TerminalGreen,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                    )
                } else {
                    Text(
                        text = "seq=${pkt.sequence} FAIL (${pkt.latencyMs} ms): ${pkt.errorReason}",
                        color = TerminalRed,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                    )
                }
            }

            if (isRunning && inFlightSeq != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 2.dp,
                        color = TerminalBlue,
                    )
                    Text(
                        text = "Sending probe seq=$inFlightSeq...",
                        color = TerminalTextColor,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                    )
                }
            }

            if (!isRunning && stats.transmitted > 0) {
                TerminalSummaryLines(peer = peer, stats = stats)
            }
        }
    }
}

@Composable
private fun TerminalSummaryLines(
    peer: P2pPeerConfig,
    stats: PingStatsSummary,
) {
    val lossColor =
        when {
            stats.lossPercent == 0 -> TerminalGreen
            stats.lossPercent < 100 -> TerminalAmber
            else -> TerminalRed
        }
    Text(
        text = "--- ${peer.name.ifBlank { peer.peerId }} ping statistics ---",
        color = TerminalHeaderColor,
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        modifier = Modifier.padding(top = 4.dp),
    )
    Text(
        text = "${stats.transmitted} packets transmitted, ${stats.received} received, ${stats.lossPercent}% packet loss",
        color = lossColor,
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
    )
    if (stats.minRtt != null && stats.avgRtt != null && stats.maxRtt != null) {
        Text(
            text = "rtt min/avg/max = ${stats.minRtt}/${stats.avgRtt}/${stats.maxRtt} ms",
            color = TerminalTextColor,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun PingStatsSummaryBar(stats: PingStatsSummary) {
    val lossColor =
        when {
            stats.transmitted == 0 -> TerminalHeaderColor
            stats.lossPercent == 0 -> TerminalGreen
            stats.lossPercent < 100 -> TerminalAmber
            else -> TerminalRed
        }
    Surface(
        color = TerminalSurface,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            PingStatColumn(label = "TX", value = "${stats.transmitted}", color = TerminalTextColor)
            PingStatColumn(label = "RX", value = "${stats.received}", color = TerminalGreen)
            PingStatColumn(label = "LOSS", value = "${stats.lossPercent}%", color = lossColor)
            PingStatColumn(
                label = "AVG RTT",
                value = stats.avgRtt?.let { "$it ms" } ?: "--",
                color = TerminalBlue,
            )
        }
    }
}

@Composable
private fun PingDialogActions(
    isRunning: Boolean,
    onStop: () -> Unit,
    onRestart: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (isRunning) {
            Button(
                onClick = onStop,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Stop")
            }
        } else {
            Button(
                onClick = onRestart,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Ping Again")
            }
        }
        OutlinedButton(
            onClick = onDismiss,
            modifier = Modifier.weight(1f),
        ) {
            Text("Close")
        }
    }
}

@Composable
private fun PingStatColumn(
    label: String,
    value: String,
    color: Color,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            color = TerminalHeaderColor,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = value,
            color = color,
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}
