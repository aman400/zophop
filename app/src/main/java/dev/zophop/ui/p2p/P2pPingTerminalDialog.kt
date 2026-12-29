package dev.zophop.ui.p2p

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.zophop.core.ui.components.TerminalLogBottomSheet
import dev.zophop.core.ui.components.TerminalLogLevel
import dev.zophop.core.ui.components.TerminalLogLine
import dev.zophop.core.ui.components.TerminalProtocol
import dev.zophop.core.ui.components.TerminalStatItem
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

private data class PingStatsSummary(
    val transmitted: Int,
    val received: Int,
    val lossPercent: Int,
    val minRtt: Long?,
    val avgRtt: Long?,
    val maxRtt: Long?,
)

private fun resolvePingLossLevel(
    transmitted: Int,
    lossPercent: Int,
): TerminalLogLevel =
    when {
        transmitted == 0 -> TerminalLogLevel.INFO
        lossPercent == 0 -> TerminalLogLevel.SUCCESS
        lossPercent < 100 -> TerminalLogLevel.WARN
        else -> TerminalLogLevel.ERROR
    }

private fun buildPingTerminalEntries(
    peer: P2pPeerConfig,
    targetLabel: String,
    packets: List<P2pPingPacketResult>,
    isRunning: Boolean,
    stats: PingStatsSummary,
): List<TerminalLogLine> =
    buildList {
        add(
            TerminalLogLine(
                text = "PING ${peer.name.ifBlank { peer.peerId }} ($targetLabel)",
                level = TerminalLogLevel.INFO,
            ),
        )
        if (peer.fallbackEndpoint.isNotBlank() && peer.fallbackEndpoint != peer.primaryEndpoint) {
            add(
                TerminalLogLine(
                    text = "FALLBACK ${peer.fallbackEndpoint}",
                    level = TerminalLogLevel.INFO,
                ),
            )
        }
        packets.forEach { pkt ->
            if (pkt.isSuccess) {
                val ver = pkt.health?.keyVersion ?: peer.keyVersion
                add(
                    TerminalLogLine(
                        text = "${pkt.payloadBytes} bytes from ${pkt.endpointUsed} (v$ver): seq=${pkt.sequence} time=${pkt.latencyMs} ms",
                        level = TerminalLogLevel.SUCCESS,
                    ),
                )
            } else {
                add(
                    TerminalLogLine(
                        text = "seq=${pkt.sequence} FAIL (${pkt.latencyMs} ms): ${pkt.errorReason}",
                        level = TerminalLogLevel.ERROR,
                    ),
                )
            }
        }
        if (!isRunning && stats.transmitted > 0) {
            add(
                TerminalLogLine(
                    text = "--- ${peer.name.ifBlank { peer.peerId }} ping statistics ---",
                    level = TerminalLogLevel.INFO,
                ),
            )
            add(
                TerminalLogLine(
                    text = "${stats.transmitted} packets transmitted, ${stats.received} received, ${stats.lossPercent}% packet loss",
                    level = resolvePingLossLevel(stats.transmitted, stats.lossPercent),
                ),
            )
            if (stats.minRtt != null && stats.avgRtt != null && stats.maxRtt != null) {
                add(
                    TerminalLogLine(
                        text = "rtt min/avg/max = ${stats.minRtt}/${stats.avgRtt}/${stats.maxRtt} ms",
                        level = TerminalLogLevel.STDOUT,
                    ),
                )
            }
        }
    }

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

    val stats = remember(packets) { computePingStats(packets) }
    val targetLabel = peer.primaryEndpoint.ifBlank { peer.fallbackEndpoint }.ifBlank { "no-endpoint" }
    val peerDisplay = peer.name.ifBlank { peer.deviceName }.ifBlank { peer.peerId }

    val entries =
        remember(packets, isRunning, stats, peer, targetLabel) {
            buildPingTerminalEntries(
                peer = peer,
                targetLabel = targetLabel,
                packets = packets,
                isRunning = isRunning,
                stats = stats,
            )
        }

    val lossLevel = resolvePingLossLevel(stats.transmitted, stats.lossPercent)

    val terminalStats =
        listOf(
            TerminalStatItem(label = "TX", value = "${stats.transmitted}", level = TerminalLogLevel.STDOUT),
            TerminalStatItem(label = "RX", value = "${stats.received}", level = TerminalLogLevel.SUCCESS),
            TerminalStatItem(label = "LOSS", value = "${stats.lossPercent}%", level = lossLevel),
            TerminalStatItem(
                label = "AVG RTT",
                value = stats.avgRtt?.let { "$it ms" } ?: "--",
                level = TerminalLogLevel.COMMAND,
            ),
        )

    val statusBadge =
        if (!isRunning && stats.transmitted > 0) {
            (stats.received > 0) to if (stats.lossPercent == 0) "OK" else "${stats.lossPercent}% LOSS"
        } else {
            null
        }

    val footerHint =
        if (!isRunning && stats.transmitted > 0 && stats.received == 0) {
            "Tip: Ensure ZopHop's P2P listener is running on the peer device, " +
                "Tailscale/Wi-Fi is connected, or use Hello / Re-pair QR if its IP changed."
        } else {
            null
        }

    TerminalLogBottomSheet(
        title = "Ping $peerDisplay",
        subtitle = "Local listener: ${if (serverStatus.isRunning) "Active :${serverStatus.port}" else "Stopped"}",
        protocol = TerminalProtocol.P2P_PING,
        commandLine = "zophop-ping ${peer.peerId.take(12)} --tls-pin --hmac",
        entries = entries,
        isRunning = isRunning,
        activeLineText = inFlightSeq?.let { "Sending probe seq=$it..." },
        statusBadge = statusBadge,
        stats = terminalStats,
        footerHint = footerHint,
        runAgainLabel = "Ping Again",
        onStop = {
            isRunning = false
            runTrigger = 0
        },
        onRunAgain = { runTrigger++ },
        onClear = { packets = emptyList() },
        onDismiss = onDismiss,
        headerControls = {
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
                    colors =
                        FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF60A5FA).copy(alpha = 0.2f),
                            selectedLabelColor = Color(0xFF60A5FA),
                            labelColor = Color(0xFF8B949E),
                        ),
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
                    colors =
                        FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0xFF60A5FA).copy(alpha = 0.2f),
                            selectedLabelColor = Color(0xFF60A5FA),
                            labelColor = Color(0xFF8B949E),
                        ),
                )
            }
        },
    )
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
